package com.questwave.player.helpers.diagnostics;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.questwave.player.BuildConfig;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * Crash details for debug builds. Everything stays on the device: the player sees
 * the report on the next start and decides whether to send it to anybody.
 */
public final class CrashReport {
    private static final String TAG = "CrashReport";
    private static final String FILE_NAME = "last_crash.txt";
    private static final String PREFS_NAME = "crash_report";
    private static final String SEEN_UNTIL = "seenUntil";
    private static final int MAX_LENGTH = 12000;

    public static void install(@NonNull Context context) {
        var appContext = context.getApplicationContext();
        var previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                record(appContext, "Thread " + thread.getName() + "\n"
                        + Log.getStackTraceString(error));
            } catch (Throwable ignored) {
                // Reporting must never hide the original crash.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    /** Appends a note for the next start. Written at once: the process may be dying. */
    public static void record(@NonNull Context context, @NonNull String text) {
        var entry = new Date() + ", " + memory(context) + "\n" + text + "\n";
        try (var out = new FileOutputStream(file(context), true)) {
            out.write(entry.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            Log.e(TAG, "Cannot write the crash report", ex);
        }
    }

    /** @return a report on crashes not yet seen, or <code>null</code> */
    @Nullable
    public static String collect(@NonNull Context context) {
        var body = new StringBuilder();
        var file = file(context);
        if (file.isFile()) {
            try (var in = new FileInputStream(file)) {
                body.append(new String(read(in), StandardCharsets.UTF_8));
            } catch (IOException ex) {
                Log.e(TAG, "Cannot read the crash report", ex);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            appendExitReasons(context, body);
        }
        if (body.length() == 0) return null;

        var report = "Questwave " + BuildConfig.VERSION_NAME
                + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), "
                + Build.MANUFACTURER + " " + Build.MODEL + "\n\n" + body;
        return report.length() > MAX_LENGTH ? report.substring(0, MAX_LENGTH) : report;
    }

    public static void markSeen(@NonNull Context context) {
        var file = file(context);
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "Cannot delete the crash report");
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(SEEN_UNTIL, System.currentTimeMillis())
                .apply();
    }

    // The system also knows about native crashes and low memory kills, which no
    // handler inside the app can see.
    @RequiresApi(Build.VERSION_CODES.R)
    private static void appendExitReasons(Context context, StringBuilder body) {
        var seenUntil = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(SEEN_UNTIL, 0);
        var manager = context.getSystemService(ActivityManager.class);
        var reported = 0;
        for (var info : manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 8)) {
            if (info.getTimestamp() <= seenUntil || !isFailure(info)) continue;
            body.append('\n').append(new Date(info.getTimestamp()))
                    .append("\nExit reason ").append(reasonName(info.getReason()))
                    .append(", status ").append(info.getStatus())
                    .append(", importance ").append(info.getImportance())
                    .append("\nMemory used: PSS ").append(info.getPss() / 1024)
                    .append(" MB, RSS ").append(info.getRss() / 1024).append(" MB\n");
            if (info.getDescription() != null) {
                body.append(info.getDescription()).append('\n');
            }
            if (info.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try (var in = info.getTraceInputStream()) {
                    if (in != null) {
                        body.append(TombstoneText.extract(read(in), 80)).append('\n');
                    }
                } catch (IOException ex) {
                    Log.e(TAG, "Cannot read the native trace", ex);
                }
            }
            if (++reported == 2) break;
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static boolean isFailure(ApplicationExitInfo info) {
        return switch (info.getReason()) {
            case ApplicationExitInfo.REASON_CRASH,
                 ApplicationExitInfo.REASON_CRASH_NATIVE,
                 ApplicationExitInfo.REASON_ANR,
                 ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
                 ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> true;
            // Normal for a background app; a failure only while the player was looking.
            case ApplicationExitInfo.REASON_LOW_MEMORY,
                 ApplicationExitInfo.REASON_SIGNALED,
                 ApplicationExitInfo.REASON_DEPENDENCY_DIED,
                 ApplicationExitInfo.REASON_OTHER ->
                    info.getImportance()
                            <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE;
            default -> false;
        };
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static String reasonName(int reason) {
        return switch (reason) {
            case ApplicationExitInfo.REASON_CRASH -> "CRASH (Java)";
            case ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE";
            case ApplicationExitInfo.REASON_ANR -> "ANR (not responding)";
            case ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY";
            case ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE";
            default -> Integer.toString(reason);
        };
    }

    private static String memory(Context context) {
        var info = new ActivityManager.MemoryInfo();
        context.getSystemService(ActivityManager.class).getMemoryInfo(info);
        var runtime = Runtime.getRuntime();
        return "free RAM " + (info.availMem >> 20) + " MB"
                + (info.lowMemory ? " (low)" : "")
                + ", Java heap " + ((runtime.totalMemory() - runtime.freeMemory()) >> 20)
                + "/" + (runtime.maxMemory() >> 20) + " MB";
    }

    private static File file(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    private static byte[] read(InputStream in) throws IOException {
        var out = new ByteArrayOutputStream();
        var buffer = new byte[8192];
        int count;
        // A tombstone can be large; the useful part is well within this limit.
        while (out.size() < (1 << 20) && (count = in.read(buffer)) != -1) {
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }
}
