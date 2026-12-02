package com.questwave.player.helpers.diagnostics;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StrictMode;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.questwave.player.BuildConfig;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A thorough diagnostic log for debug builds. It is off in release builds.
 *
 * <p>Everything stays on the device, in a rotating text file. The sources are:
 * <ul>
 *   <li>the whole logcat stream of this process (every {@code Log.*} call of the app and
 *   its libraries, native {@code __android_log_print}, WebView console, StrictMode reports);</li>
 *   <li>uncaught exceptions, written and flushed before the process dies;</li>
 *   <li>a watchdog for the main thread: when it does not answer for a while, the stack
 *   of the main thread and of the QSP thread is written down;</li>
 *   <li>activity lifecycle, configuration changes and memory trim requests;</li>
 *   <li>a periodic line with memory, threads and open files, to see leaks growing;</li>
 *   <li>the reasons why the previous process ended;</li>
 *   <li>events written with {@link #event}, {@link #error}.</li>
 * </ul>
 */
public final class QuestLog {
    private static final String TAG = "QuestLog";
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final int KEEP_FILES = 4;
    private static final int KEEP_MEDIA_FILES = 12;
    private static final String MEDIA_FOLDER = "Questwave-logs";
    private static final int QUEUE_LIMIT = 20000;
    private static final long TICK_MS = 100;
    private static final long SLOW_MS = 700;
    private static final long ANR_MS = 4000;
    private static final long HEARTBEAT_MS = 15000;
    private static final String QSP_THREAD = "libQsp";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS");
    private static final LinkedBlockingQueue<Object> QUEUE = new LinkedBlockingQueue<>(QUEUE_LIMIT);
    private static final AtomicInteger DROPPED = new AtomicInteger();
    private static final AtomicInteger STARTED_ACTIVITIES = new AtomicInteger();

    private static volatile boolean started;
    private static volatile long lastTick = SystemClock.uptimeMillis();
    private static File logDir;

    private QuestLog() {
    }

    // region Public API

    /** Starts the log. Safe to call more than once; does nothing in release builds. */
    public static synchronized void start(@NonNull Application app) {
        if (started || !BuildConfig.DEBUG) return;
        logDir = chooseDirectory(app);
        // From Android 10 the log goes to Downloads through MediaStore, which needs no
        // permission and is visible in every file manager.
        var media = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
        var context = app.getApplicationContext();
        started = true;

        startThread("QuestLog-writer", () -> writerLoop(context, logDir, media));
        write('I', TAG, header(app, media));

        installUncaughtHandler();
        installStrictMode();
        installLifecycleLogging(app);
        startThread("QuestLog-logcat", QuestLog::logcatLoop);
        startThread("QuestLog-watchdog", () -> watchdogLoop(app));
    }

    /** A noteworthy event of the player (game started, folder chosen, ...). */
    public static void event(@NonNull String tag, @NonNull String message) {
        write('I', tag, message);
    }

    /** An error that the code handled but that somebody should see. */
    public static void error(@NonNull String tag, @NonNull String message, @Nullable Throwable error) {
        write('E', tag, error == null ? message : message + "\n" + Log.getStackTraceString(error));
    }

    /** Waits (at most {@code timeoutMs}) until everything written so far is in the file. */
    public static void flushNow(long timeoutMs) {
        if (!started) return;
        var latch = new CountDownLatch(1);
        if (!QUEUE.offer(latch)) return;
        try {
            //noinspection ResultOfMethodCallIgnored
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    // endregion Public API

    // region Writing

    private static void write(char level, String tag, String message) {
        if (!started) return;
        enqueue(format(level, tag, message));
    }

    private static void enqueue(String line) {
        if (!QUEUE.offer(line)) {
            DROPPED.incrementAndGet();
        }
    }

    private static String format(char level, String tag, String message) {
        return TIME.format(LocalDateTime.now()) + ' '
                + android.os.Process.myPid() + '-' + android.os.Process.myTid()
                + ' ' + level + '/' + tag + ": " + message;
    }

    private static String fileName(int index) {
        return index == 0 ? "questwave-log.txt" : "questwave-log." + index + ".txt";
    }

    private static void writerLoop(Context context, File directory, boolean media) {
        var sink = new Sink(context, directory, media);
        while (true) {
            Object item;
            try {
                item = QUEUE.take();
            } catch (InterruptedException ex) {
                return;
            }
            try {
                while (item != null) {
                    if (item instanceof String line) {
                        sink.write(line);
                    } else if (item instanceof CountDownLatch latch) {
                        sink.flush();
                        latch.countDown();
                    }
                    item = QUEUE.poll();
                }
                var lost = DROPPED.getAndSet(0);
                if (lost > 0) {
                    sink.write(format('W', TAG, lost + " log lines were dropped: the queue was full"));
                }
                sink.flush();
            } catch (IOException | RuntimeException ex) {
                sink.close();
                Log.e(TAG, "Cannot write the log file", ex);
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException interrupted) {
                    return;
                }
            }
        }
    }

    /** The current log file: in Downloads through MediaStore, or in a folder of the app. */
    private static final class Sink {
        private final Context context;
        private final File directory;
        private final String session =
                DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
        private boolean media;
        private int part;
        private Writer out;
        private long size;

        Sink(Context context, File directory, boolean media) {
            this.context = context;
            this.directory = directory;
            this.media = media;
        }

        void write(String line) throws IOException {
            if (out == null) open();
            out.write(line);
            out.write('\n');
            size += line.length() + 1L;
            if (size >= MAX_FILE_BYTES) {
                close();
                if (media) {
                    part++;
                } else {
                    rotate();
                }
            }
        }

        void flush() throws IOException {
            if (out != null) out.flush();
        }

        void close() {
            try {
                if (out != null) out.close();
            } catch (IOException ignored) {
                // Nothing more can be done for a file that cannot be closed.
            }
            out = null;
        }

        private void open() throws IOException {
            if (media && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    openMedia();
                    return;
                } catch (IOException | RuntimeException ex) {
                    media = false;
                    Log.w(TAG, "Downloads is not available, the app folder is used", ex);
                }
                openFile();
                out.write(format('W', TAG, "Downloads was not available. Log folder: " + directory));
                out.write('\n');
                return;
            }
            openFile();
        }

        private void openFile() throws IOException {
            var file = new File(directory, fileName(0));
            size = file.length();
            out = new BufferedWriter(new OutputStreamWriter(
                    new FileOutputStream(file, true), StandardCharsets.UTF_8));
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        private void openMedia() throws IOException {
            var resolver = context.getContentResolver();
            var values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME,
                    "questwave-log-" + session + "-" + part + ".txt");
            values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/" + MEDIA_FOLDER);
            var uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("MediaStore refused the log file");
            var stream = resolver.openOutputStream(uri, "wa");
            if (stream == null) throw new IOException("Cannot open " + uri);
            size = 0;
            out = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8));
            pruneMedia();
        }

        /** Keeps the newest files of the app in the log folder, deletes the rest. */
        @RequiresApi(Build.VERSION_CODES.Q)
        private void pruneMedia() {
            var resolver = context.getContentResolver();
            var base = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            try (var cursor = resolver.query(base,
                    new String[]{MediaStore.MediaColumns._ID},
                    MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ? AND "
                            + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                    new String[]{"questwave-log-%", Environment.DIRECTORY_DOWNLOADS + "/" + MEDIA_FOLDER + "%"},
                    MediaStore.MediaColumns._ID + " DESC")) {
                if (cursor == null) return;
                var index = 0;
                while (cursor.moveToNext()) {
                    if (++index > KEEP_MEDIA_FILES) {
                        resolver.delete(ContentUris.withAppendedId(base, cursor.getLong(0)), null, null);
                    }
                }
            } catch (RuntimeException ex) {
                Log.w(TAG, "Cannot remove old log files", ex);
            }
        }

        private void rotate() {
            //noinspection ResultOfMethodCallIgnored
            new File(directory, fileName(KEEP_FILES - 1)).delete();
            for (var i = KEEP_FILES - 2; i >= 0; i--) {
                var from = new File(directory, fileName(i));
                if (from.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    from.renameTo(new File(directory, fileName(i + 1)));
                }
            }
        }
    }

    // endregion Writing

    // region Sources

    @SuppressWarnings("deprecation")
    private static File chooseDirectory(Context context) {
        try {
            // Android 10 and newer use MediaStore (see start()); this is for Android 8 and 9.
            var wide = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                    && context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
            if (wide) {
                // Easy to find with any file manager.
                var downloads = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS);
                var dir = new File(downloads, MEDIA_FOLDER);
                if ((dir.isDirectory() || dir.mkdirs()) && dir.canWrite()) return dir;
            }
        } catch (RuntimeException ex) {
            Log.w(TAG, "Public log folder is not available", ex);
        }
        var external = context.getExternalFilesDir("logs");
        if (external != null && (external.isDirectory() || external.mkdirs())) return external;
        var internal = new File(context.getFilesDir(), "logs");
        //noinspection ResultOfMethodCallIgnored
        internal.mkdirs();
        return internal;
    }

    private static String header(Context context, boolean media) {
        var manager = context.getSystemService(ActivityManager.class);
        return "=== Session start " + new Date() + " ===\n"
                + "Questwave " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"
                + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + ", " + Build.MANUFACTURER + " " + Build.MODEL
                + ", ABIs " + String.join(",", Build.SUPPORTED_ABIS)
                + ", memory class " + (manager == null ? "?" : manager.getMemoryClass()) + " MB"
                + ", locale " + Locale.getDefault()
                + "\nLog folder: " + (media ? "Downloads/" + MEDIA_FOLDER : logDir);
    }

    private static void installUncaughtHandler() {
        var previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                write('F', "Crash", "Uncaught exception in thread \"" + thread.getName() + "\"\n"
                        + Log.getStackTraceString(error));
                dumpThread('F', "Crash", Looper.getMainLooper().getThread());
                flushNow(1500);
            } catch (Throwable ignored) {
                // Reporting must never hide the original crash.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    /** StrictMode only logs: disk and network use on the main thread, leaks, unclosed files. */
    private static void installStrictMode() {
        try {
            StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                    .detectAll().penaltyLog().build());
            StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder()
                    .detectAll().penaltyLog().build());
        } catch (RuntimeException ex) {
            write('W', TAG, "StrictMode is not available: " + ex);
        }
    }

    private static void installLifecycleLogging(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
                write('I', "Life", name(activity) + " created, restored=" + (state != null));
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                lastTick = SystemClock.uptimeMillis();
                STARTED_ACTIVITIES.incrementAndGet();
                write('I', "Life", name(activity) + " started");
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                write('I', "Life", name(activity) + " resumed");
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
                write('I', "Life", name(activity) + " paused");
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                STARTED_ACTIVITIES.decrementAndGet();
                write('I', "Life", name(activity) + " stopped");
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) {
                write('I', "Life", name(activity) + " saves its state");
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
                write('I', "Life", name(activity) + " destroyed, finishing=" + activity.isFinishing()
                        + ", changingConfigurations=" + activity.isChangingConfigurations());
            }
        });
        app.registerComponentCallbacks(new ComponentCallbacks2() {
            @Override
            public void onTrimMemory(int level) {
                write('W', "Memory", "onTrimMemory level " + level);
            }

            @Override
            public void onConfigurationChanged(@NonNull Configuration newConfig) {
                write('I', "Config", "orientation " + newConfig.orientation
                        + ", uiMode " + newConfig.uiMode
                        + ", screen " + newConfig.screenWidthDp + "x" + newConfig.screenHeightDp + " dp"
                        + ", locale " + newConfig.getLocales());
            }

            @Override
            public void onLowMemory() {
                write('W', "Memory", "onLowMemory");
            }
        });
    }

    private static String name(Activity activity) {
        return activity.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(activity));
    }

    private static void logcatLoop() {
        for (var attempt = 0; attempt < 3; attempt++) {
            java.lang.Process process = null;
            try {
                var command = new java.util.ArrayList<String>();
                command.add("logcat");
                command.add("-v");
                command.add("threadtime");
                command.add("--pid=" + android.os.Process.myPid());
                if (attempt > 0) {
                    // After a restart do not copy the whole buffer once more.
                    command.add("-T");
                    command.add("1");
                }
                process = new ProcessBuilder(command).redirectErrorStream(true).start();
                try (var reader = new BufferedReader(new InputStreamReader(
                        process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        enqueue(line);
                    }
                }
                write('W', TAG, "The logcat stream ended");
            } catch (IOException | RuntimeException ex) {
                write('W', TAG, "The logcat reader failed: " + ex);
            } finally {
                if (process != null) process.destroy();
            }
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ex) {
                return;
            }
        }
    }

    private static void watchdogLoop(Application app) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                logPreviousExits(app);
            } catch (RuntimeException ex) {
                write('W', TAG, "Cannot read the reasons of earlier exits: " + ex);
            }
        }

        var main = new Handler(Looper.getMainLooper());
        main.post(new Runnable() {
            @Override
            public void run() {
                lastTick = SystemClock.uptimeMillis();
                main.postDelayed(this, TICK_MS);
            }
        });

        var slow = false;
        var anr = false;
        var blockedSince = 0L;
        var nextHeartbeat = SystemClock.uptimeMillis() + HEARTBEAT_MS;
        while (true) {
            try {
                Thread.sleep(TICK_MS);
            } catch (InterruptedException ex) {
                return;
            }
            var now = SystemClock.uptimeMillis();
            if (STARTED_ACTIVITIES.get() <= 0) {
                // Nothing is shown: the process may be frozen, so a gap means nothing.
                slow = false;
                anr = false;
                continue;
            }
            var age = now - lastTick;
            if (age >= SLOW_MS && !slow) {
                slow = true;
                blockedSince = lastTick;
                write('W', "Watchdog", "The main thread did not answer for " + age + " ms");
                dumpThread('W', "Watchdog", Looper.getMainLooper().getThread());
                dumpNamedThread('W', "Watchdog", QSP_THREAD);
            }
            if (age >= ANR_MS && !anr) {
                anr = true;
                write('E', "Watchdog", "The main thread has been blocked for " + age
                        + " ms: Android may show \"not responding\"");
                dumpThread('E', "Watchdog", Looper.getMainLooper().getThread());
                dumpNamedThread('E', "Watchdog", QSP_THREAD);
            }
            if (age < SLOW_MS && slow) {
                write('I', "Watchdog", "The main thread answers again, it was blocked for about "
                        + (lastTick - blockedSince) + " ms");
                slow = false;
                anr = false;
            }
            if (now >= nextHeartbeat) {
                nextHeartbeat = now + HEARTBEAT_MS;
                heartbeat();
            }
        }
    }

    private static void heartbeat() {
        var runtime = Runtime.getRuntime();
        write('I', "Heartbeat", "heap " + megabytes(runtime.totalMemory() - runtime.freeMemory())
                + "/" + megabytes(runtime.maxMemory()) + " MB"
                + ", native heap " + megabytes(Debug.getNativeHeapAllocatedSize()) + " MB"
                + ", PSS " + (Debug.getPss() / 1024) + " MB"
                + ", threads " + threadCount()
                + ", open files " + openFileCount());
    }

    private static long megabytes(long bytes) {
        return bytes / (1024 * 1024);
    }

    private static String threadCount() {
        try (var reader = new BufferedReader(new java.io.FileReader("/proc/self/status"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("Threads:")) return line.substring(8).trim();
            }
        } catch (IOException | RuntimeException ignored) {
            // Falls through to "?".
        }
        return "?";
    }

    private static String openFileCount() {
        var files = new File("/proc/self/fd").list();
        return files == null ? "?" : String.valueOf(files.length);
    }

    private static void dumpNamedThread(char level, String tag, String name) {
        for (var thread : Thread.getAllStackTraces().keySet()) {
            if (name.equals(thread.getName())) {
                dumpThread(level, tag, thread);
                return;
            }
        }
    }

    private static void dumpThread(char level, String tag, Thread thread) {
        var trace = thread.getStackTrace();
        var text = new StringBuilder("Stack of \"").append(thread.getName())
                .append("\" (").append(thread.getState()).append("):");
        for (var element : trace) {
            text.append("\n    at ").append(element);
        }
        write(level, tag, text.toString());
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static void logPreviousExits(Context context) {
        var manager = context.getSystemService(ActivityManager.class);
        if (manager == null) return;
        for (var info : manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 5)) {
            write('I', "PreviousExit", new Date(info.getTimestamp())
                    + ": " + reasonName(info.getReason())
                    + ", status " + info.getStatus()
                    + ", importance " + info.getImportance()
                    + ", PSS " + (info.getPss() / 1024) + " MB, RSS " + (info.getRss() / 1024) + " MB"
                    + (info.getDescription() == null ? "" : ", " + info.getDescription()));
            if (info.getReason() == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try (var in = info.getTraceInputStream()) {
                    if (in != null) {
                        write('I', "PreviousExit", "Native crash:\n"
                                + TombstoneText.extract(readLimited(in), 80));
                    }
                } catch (IOException ex) {
                    write('W', "PreviousExit", "Cannot read the native trace: " + ex);
                }
            }
        }
    }

    private static byte[] readLimited(InputStream in) throws IOException {
        var out = new ByteArrayOutputStream();
        var buffer = new byte[8192];
        int count;
        while ((count = in.read(buffer)) > 0 && out.size() < 1024 * 1024) {
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }

    /** Numbers of ApplicationExitInfo.REASON_*; some exist only on newer Android versions. */
    private static String reasonName(int reason) {
        return switch (reason) {
            case 1 -> "EXIT_SELF (the app closed itself)";
            case 2 -> "SIGNALED (killed by a signal)";
            case 3 -> "LOW_MEMORY (killed by the system)";
            case 4 -> "CRASH (Java)";
            case 5 -> "CRASH_NATIVE";
            case 6 -> "ANR (not responding)";
            case 7 -> "INITIALIZATION_FAILURE";
            case 8 -> "PERMISSION_CHANGE";
            case 9 -> "EXCESSIVE_RESOURCE_USAGE";
            case 10 -> "USER_REQUESTED";
            case 11 -> "USER_STOPPED";
            case 12 -> "DEPENDENCY_DIED";
            case 13 -> "OTHER";
            case 14 -> "FREEZER";
            case 15 -> "PACKAGE_STATE_CHANGE";
            case 16 -> "PACKAGE_UPDATED";
            default -> "reason " + reason;
        };
    }

    private static void startThread(String name, Runnable body) {
        var thread = new Thread(body, name);
        thread.setDaemon(true);
        thread.start();
    }

    // endregion Sources
}
