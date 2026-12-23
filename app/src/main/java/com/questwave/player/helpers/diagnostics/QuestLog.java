package com.questwave.player.helpers.diagnostics;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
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
import androidx.preference.PreferenceManager;

import com.questwave.player.R;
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
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Diagnostic logger for Questwave.
 *
 * <p>In debug builds, writes a rotating log file containing:
 * <ul>
 *   <li>filtered logcat stream of this process;</li>
 *   <li>app-relevant StrictMode violations (ignoring vendor ROM noise);</li>
 *   <li>main-thread watchdog with targeted stack traces;</li>
 *   <li>activity lifecycle, configuration changes and memory trim events;</li>
 *   <li>periodic resource heartbeat (heap, native heap, PSS, threads, open FDs);</li>
 *   <li>previous process exit reasons, native tombstones and ANR traces;</li>
 *   <li>uncaught exceptions with OOM memory reserve and breadcrumb dump.</li>
 * </ul>
 *
 * <p>In release builds, avoids background logcat/StrictMode overhead while keeping
 * an in-memory ring buffer of recent events and flushing crash/ANR diagnostics on failure.
 */
public final class QuestLog {
    private static final String TAG = "QuestLog";
    private static final String APP_PACKAGE = "com.questwave.player";
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final int KEEP_FILES = 4;
    private static final int KEEP_MEDIA_FILES = 12;
    private static final String MEDIA_FOLDER = "Questwave-logs";
    private static final int QUEUE_LIMIT = 20000;
    private static final int BREADCRUMB_LIMIT = 200;
    private static final long TICK_MS = 100;
    private static final long SLOW_MS = 700;
    private static final long ANR_MS = 4000;
    private static final long HEARTBEAT_MS = 15000;
    private static final String QSP_THREAD = "libQsp";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS");
    private static final LinkedBlockingQueue<Object> QUEUE = new LinkedBlockingQueue<>(QUEUE_LIMIT);
    private static final ArrayDeque<String> BREADCRUMBS = new ArrayDeque<>(BREADCRUMB_LIMIT);
    private static final AtomicInteger DROPPED = new AtomicInteger();
    /** Counters and maxima for the summary line at the end of a session. */
    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>
            COUNTS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>
            MAXES = new java.util.concurrent.ConcurrentHashMap<>();
    /** System lines that were cut from the log, by tag. */
    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>
            CUT = new java.util.concurrent.ConcurrentHashMap<>();
    private static final ScreenGate SCREENS = new ScreenGate();

    /** Emergency memory reserve released on uncaught exceptions so OOM crashes can still be logged. */
    @SuppressWarnings("unused")
    private static volatile byte[] oomReserve = new byte[64 * 1024];

    private static volatile boolean started;
    private static volatile Application application; // lives as long as the process
    private static volatile boolean fullMode;
    private static volatile long lastTick = SystemClock.uptimeMillis();
    private static volatile WeakReference<Thread> qspThreadRef = new WeakReference<>(null);

    private QuestLog() {
    }

    // region Public API

    /** Key of the setting "Write a log"; the logger is off unless it is switched on there. */
    public static final String PREF_ENABLED = "debugLog";

    /** Whether the log is on: the setting "Write a log"; off by default, on by default in the debug build. */
    public static boolean isEnabledInSettings(@NonNull Context context) {
        try {
            return PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean(PREF_ENABLED,
                            context.getResources().getBoolean(R.bool.debug_log_default));
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** True when the log is being written in full (the detailed diagnostics check this). */
    public static boolean isFull() {
        return fullMode;
    }

    /** Starts the logger. Safe to call more than once. */
    public static synchronized void start(@NonNull Application app) {
        if (started) return;
        fullMode = isEnabledInSettings(app);
        var media = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
        var context = app.getApplicationContext();
        application = app;
        started = true;

        // Resolving/creating the log directory can touch external storage. Do it in the
        // writer thread rather than delaying Application.onCreate() on the main thread.
        startThread("QuestLog-writer", () -> writerLoop(context, media));
        installUncaughtHandler();
        installLifecycleLogging(app);

        if (fullMode) {
            write('I', TAG, header(app, media, BuildConfig.DEBUG ? "DEBUG (full)" : "RELEASE (log switched on in the settings)"));
            installStrictMode();
            startThread("QuestLog-startup-diag", () -> {
                logPreviousExitsSafe(app);
                startThread("QuestLog-logcat", QuestLog::logcatLoop);
                watchdogLoop();
            });
        } else {
            // In release builds, only record previous exit reasons if the last run ended abnormally.
            startThread("QuestLog-startup-diag", () -> logAbnormalPreviousExits(app, media));
        }
    }

    /** A noteworthy event of the player (game started, folder chosen, ...). */
    public static void event(@NonNull String tag, @NonNull String message) {
        var line = format('I', tag, message);
        recordBreadcrumb(line);
        if (fullMode) {
            enqueue(line);
        }
    }

    /** Counts one thing for the summary ("saves", "loads", ...). Cheap, works without the log. */
    public static void count(@NonNull String key) {
        COUNTS.computeIfAbsent(key , k -> new java.util.concurrent.atomic.AtomicLong()).incrementAndGet();
    }

    /** Remembers the biggest value of something for the summary ("saveMs", ...). */
    public static void max(@NonNull String key , long value) {
        MAXES.computeIfAbsent(key , k -> new java.util.concurrent.atomic.AtomicLong())
                .accumulateAndGet(value , Math::max);
    }

    private static long counted(String key) {
        var value = COUNTS.get(key);
        return value == null ? 0 : value.get();
    }

    private static long maximum(String key) {
        var value = MAXES.get(key);
        return value == null ? 0 : value.get();
    }

    /**
     * One line that says how the session went, written when the app goes to the background
     * (the last chance before the system may end the process). It is cumulative: the last
     * "Summary" line of a file covers everything before it.
     */
    private static void writeSummary() {
        if (!fullMode) return;
        var cutTotal = 0L;
        var cutTags = new java.util.ArrayList<java.util.Map.Entry<String, java.util.concurrent.atomic.AtomicLong>>(
                CUT.entrySet());
        for (var entry : cutTags) cutTotal += entry.getValue().get();
        cutTags.sort((a , b) -> Long.compare(b.getValue().get() , a.getValue().get()));
        var top = new StringBuilder();
        for (var i = 0; i < Math.min(3 , cutTags.size()); i++) {
            if (i > 0) top.append(", ");
            top.append(cutTags.get(i).getKey()).append(' ').append(cutTags.get(i).getValue().get());
        }
        var runtime = Runtime.getRuntime();
        write('I' , "Summary" , "saves " + counted("saves") + " (longest " + maximum("saveMs") + " ms)"
                + ", loads " + counted("loads") + " (longest " + maximum("loadMs") + " ms)"
                + ", autosaves " + counted("autosaves")
                + ", deleted saves " + counted("deleted")
                + ", long scripts " + counted("longScripts") + " (longest " + maximum("scriptMs") + " ms)"
                + ", game errors " + counted("gameErrors")
                + ", warnings " + counted("warnings") + ", errors " + counted("errors")
                + ", peak heap " + maximum("heapMb") + " MB"
                + ", dropped lines " + DROPPED.get()
                + "; cut from the log: " + cutTotal + " system lines"
                + (top.length() == 0 ? "" : " (" + top + ")")
                + ", " + counted("vendorStrictMode") + " StrictMode reports of the phone maker's shell");
    }

    /** An error that the code handled but that somebody should see. */
    public static void error(@NonNull String tag, @NonNull String message, @Nullable Throwable error) {
        count("errors");
        var body = error == null ? message : message + "\n" + Log.getStackTraceString(error);
        var line = format('E', tag, body);
        recordBreadcrumb(line);
        if (fullMode) {
            enqueue(line);
        }
    }

    private static volatile int engineTid;

    /** The engine thread tells its own thread id, so that its CPU use can be read later. */
    public static void registerEngineThread(int tid) {
        engineTid = tid;
    }

    private static String readSmall(String path) throws IOException {
        try (var in = new java.io.FileInputStream(path)) {
            var buffer = new byte[2048];
            var length = in.read(buffer);
            return length <= 0 ? "" : new String(buffer, 0, length, StandardCharsets.UTF_8).trim();
        }
    }

    /**
     * Writes how much the engine thread really works: the CPU time it has used since it was started,
     * page faults and the core it runs on. It tells a script that computes (the CPU time grows as fast as the
     * clock) from one that waits for something (it does not).
     */
    public static void logEngineCpu() {
        if (!started) return;
        var tid = engineTid;
        if (tid == 0) return;
        try {
            var stat = readSmall("/proc/self/task/" + tid + "/stat");
            var f = stat.substring(stat.lastIndexOf(')') + 2).split(" ");
            if (f.length < 37) return;
            // The numbers of the fields are the ones of proc(5), counted from 3.
            var tick = android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK);
            if (tick <= 0) tick = 100;
            var core = f[36];
            var freq = "";
            try {
                var now = Long.parseLong(readSmall("/sys/devices/system/cpu/cpu" + core + "/cpufreq/scaling_cur_freq"));
                var max = Long.parseLong(readSmall("/sys/devices/system/cpu/cpu" + core + "/cpufreq/cpuinfo_max_freq"));
                freq = " (" + now / 1000 + " of " + max / 1000 + " MHz)";
            } catch (IOException | RuntimeException ignored) {
                // The system does not let an app read it on every phone.
            }
            write('I', "EngineCpu", "state " + f[0] + ", CPU time " + Long.parseLong(f[11]) * 1000 / tick
                    + " ms user + " + Long.parseLong(f[12]) * 1000 / tick + " ms system, page faults "
                    + f[7] + " minor / " + f[9] + " major, on core " + core + freq + ", nice " + f[16]);
        } catch (IOException | RuntimeException e) {
            write('W', "EngineCpu", "Cannot read the CPU use of the engine thread: " + e);
        }
    }

    /** Writes where the engine thread is right now (for a script that runs too long). */
    public static void dumpEngineThread(@NonNull String reason) {
        if (!started) return;
        var qsp = findQspThread(true);
        if (qsp == null) {
            write('W', "Engine", "The engine thread is not found (" + reason + ")");
            return;
        }
        write('W', "Engine", "Why: " + reason);
        dumpThread('W', "Engine", qsp);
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

    // region Writing & Breadcrumbs

    private static void recordBreadcrumb(String formattedLine) {
        synchronized (BREADCRUMBS) {
            if (BREADCRUMBS.size() >= BREADCRUMB_LIMIT) {
                BREADCRUMBS.removeFirst();
            }
            BREADCRUMBS.addLast(formattedLine);
        }
    }

    private static void write(char level, String tag, String message) {
        if (!started) return;
        if (level == 'W') count("warnings");
        var line = format(level, tag, message);
        recordBreadcrumb(line);
        enqueue(line);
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

    private static void writerLoop(Context context, boolean media) {
        final File directory;
        try {
            directory = chooseDirectory(context);
        } catch (RuntimeException ex) {
            Log.e(TAG, "Cannot resolve the diagnostic log directory", ex);
            return;
        }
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

    // endregion Writing & Breadcrumbs

    // region Sources

    @SuppressWarnings("deprecation")
    private static File chooseDirectory(Context context) {
        try {
            var wide = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                    && context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
            if (wide) {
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

    private static String header(Context context, boolean media, String mode) {
        var manager = context.getSystemService(ActivityManager.class);
        return "=== Session start " + new Date() + " [" + mode + "] ===\n"
                + "Questwave " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"
                + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + ", " + Build.MANUFACTURER + " " + Build.MODEL
                + ", ABIs " + String.join(",", Build.SUPPORTED_ABIS)
                + ", memory class " + (manager == null ? "?" : manager.getMemoryClass()) + " MB"
                + ", locale " + Locale.getDefault()
                + "\nLog folder: " + (media ? "Downloads/" + MEDIA_FOLDER
                        : "app log directory (external storage or internal fallback)");
    }

    private static void installUncaughtHandler() {
        var previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            // Release reserve immediately so OOM crashes have enough heap to format and flush.
            oomReserve = null;
            try {
                // Ensure the queue has space even if a tight loop flooded it right before the crash.
                QUEUE.clear();
                if (!fullMode) {
                    enqueue(format('F', "Crash", "=== Release Crash Report ==="));
                }
                enqueue(format('F', "Crash", "Uncaught exception in thread \"" + thread.getName() + "\"\n"
                        + Log.getStackTraceString(error)));
                dumpThread('F', "Crash", Looper.getMainLooper().getThread());
                var qsp = findQspThread(false);
                if (qsp != null && qsp != thread) {
                    dumpThread('F', "Crash", qsp);
                }
                synchronized (BREADCRUMBS) {
                    if (!BREADCRUMBS.isEmpty()) {
                        enqueue(format('F', "Crash", "Recent breadcrumbs (" + BREADCRUMBS.size() + "):"));
                        for (var crumb : BREADCRUMBS) {
                            enqueue("  " + crumb);
                        }
                    }
                }
                flushNow(1500);
            } catch (Throwable ignored) {
                // Reporting must never hide the original crash.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    /**
     * StrictMode logs disk/network use on the main thread and resource leaks.
     * On API 28+, filters out vendor ROM framework noise (e.g., OplusUIFirstManager)
     * that does not involve Questwave code.
     */
    private static void installStrictMode() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                        .detectAll()
                        .penaltyListener(Runnable::run, violation -> {
                            var trace = Log.getStackTraceString(violation);
                            if (isAppRelevantViolation(trace)) {
                                write('W', "StrictMode", trace);
                            }
                        })
                        .build());
                StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder()
                        .detectAll()
                        .penaltyListener(Runnable::run, violation -> {
                            var trace = Log.getStackTraceString(violation);
                            if (isAppRelevantViolation(trace)) {
                                write('W', "StrictModeVm", trace);
                            }
                        })
                        .build());
            } else {
                StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                        .detectAll().penaltyLog().build());
                StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder()
                        .detectAll().penaltyLog().build());
            }
        } catch (RuntimeException ex) {
            write('W', TAG, "StrictMode is not available: " + ex);
        }
    }

    private static boolean isAppRelevantViolation(String trace) {
        if (!trace.contains(APP_PACKAGE)) return false;
        // The leak probe forces a collection by itself.
        if (trace.contains("watchForLeak")) return false;
        // The read of the disk is made by the shell of the phone maker (its theme check, for
        // instance) and our code is only on the stack because it asked for a colour.
        if (trace.contains("OplusUIFirstManager") || trace.contains("android.content.res.Oplus")
                || trace.contains("oplus.android.")) {
            count("vendorStrictMode");
            return false;
        }
        return true;
    }

    /**
     * A destroyed activity must be collected soon. Twenty seconds later, after a forced
     * collection, report the ones that are still alive: that is a leak, and the line says
     * which activity and how many are alive at once.
     */
    private static void watchForLeak(Activity activity) {
        final var label = name(activity);
        final var ref = new java.lang.ref.WeakReference<>(activity);
        final var handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final var destroyedAt = SystemClock.uptimeMillis();
        handler.postDelayed(() -> {
            Runtime.getRuntime().gc();
            if (ref.get() == null) {
                write('I', "Leak", label + " was collected");
                return;
            }
            write('W', "Leak", label + " is still alive 20 s after onDestroy");
            logLeakPath(label, ref);
            // A late release is not a leak: look once more a minute later.
            handler.postDelayed(() -> {
                Runtime.getRuntime().gc();
                var seconds = (SystemClock.uptimeMillis() - destroyedAt) / 1000;
                if (ref.get() == null) {
                    write('I', "Leak", label + " was released late, within " + seconds + " s");
                } else {
                    write('E', "Leak", label + " is STILL alive " + seconds
                            + " s after onDestroy: a real leak");
                    logLeakPath(label, ref);
                }
            }, 40000);
        }, 20000);
    }

    /**
     * Says in the log what keeps the activity alive, as far as the app's own objects go: the
     * search runs on a thread of its own and reads fields by reflection. No path found means
     * that the holder is in the system (or the phone maker's) code.
     */
    private static void logLeakPath(String label, java.lang.ref.WeakReference<Activity> ref) {
        var app = application;
        if (app == null) return;
        var thread = new Thread(() -> {
            try {
                var target = ref.get();
                if (target == null) return;
                var roots = new java.util.ArrayList<Object>();
                roots.add(app);
                roots.addAll(Thread.getAllStackTraces().keySet());
                var path = LeakPath.find(target, roots, 300_000);
                write('I', "Leak", label + (path == null
                        ? " is not reachable from fields of the app's objects or threads: held by the system or by a local variable of a running thread"
                        : " is kept by: " + path));
            } catch (Throwable ex) {
                write('W', "Leak", "The search for the holder of " + label + " failed: " + ex);
            }
        }, "leak-path");
        thread.setDaemon(true);
        thread.start();
    }

    private static void installLifecycleLogging(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
                logLife(name(activity) + " created, restored=" + (state != null));
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                lastTick = SystemClock.uptimeMillis();
                SCREENS.screenStarted();
                if (fullMode) startMainTick();
                logLife(name(activity) + " started");
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                logLife(name(activity) + " resumed");
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
                logLife(name(activity) + " paused");
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                var left = SCREENS.screenStopped();
                logLife(name(activity) + " stopped");
                if (left <= 0) writeSummary();
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) {
                logLife(name(activity) + " saves its state");
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
                logLife(name(activity) + " destroyed, finishing=" + activity.isFinishing()
                        + ", changingConfigurations=" + activity.isChangingConfigurations());
                watchForLeak(activity);
            }
        });
        app.registerComponentCallbacks(new ComponentCallbacks2() {
            @Override
            public void onTrimMemory(int level) {
                var msg = "onTrimMemory level " + level;
                recordBreadcrumb(format('W', "Memory", msg));
                if (fullMode) write('W', "Memory", msg);
            }

            @Override
            public void onConfigurationChanged(@NonNull Configuration newConfig) {
                var msg = "orientation " + newConfig.orientation
                        + ", uiMode " + newConfig.uiMode
                        + ", screen " + newConfig.screenWidthDp + "x" + newConfig.screenHeightDp + " dp"
                        + ", locale " + newConfig.getLocales();
                recordBreadcrumb(format('I', "Config", msg));
                if (fullMode) write('I', "Config", msg);
            }

            @Override
            public void onLowMemory() {
                recordBreadcrumb(format('W', "Memory", "onLowMemory"));
                if (fullMode) write('W', "Memory", "onLowMemory");
            }
        });
    }

    private static void logLife(String message) {
        var line = format('I', "Life", message);
        recordBreadcrumb(line);
        if (fullMode) enqueue(line);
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
                    command.add("-T");
                    command.add("1");
                }
                process = new ProcessBuilder(command).redirectErrorStream(true).start();
                try (var reader = new BufferedReader(new InputStreamReader(
                        process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    final var strictModeListens = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
                    while ((line = reader.readLine()) != null) {
                        var cutTag = LogcatNoise.noiseTag(line , strictModeListens);
                        if (cutTag != null) {
                            CUT.computeIfAbsent(cutTag , k -> new java.util.concurrent.atomic.AtomicLong())
                                    .incrementAndGet();
                            continue;
                        }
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

    /** Proof that the main thread is alive; ticks only while a screen is started. */
    private static final Runnable MAIN_TICK = new Runnable() {
        @Override
        public void run() {
            lastTick = SystemClock.uptimeMillis();
            if (SCREENS.isShown()) MainHandler.INSTANCE.postDelayed(this, TICK_MS);
        }
    };

    /** Made on first use: the unit tests load this class without a main looper. */
    private static final class MainHandler {
        static final Handler INSTANCE = new Handler(Looper.getMainLooper());
    }

    private static void startMainTick() {
        MainHandler.INSTANCE.removeCallbacks(MAIN_TICK);
        MainHandler.INSTANCE.post(MAIN_TICK);
    }

    private static void watchdogLoop() {
        var slow = false;
        var anr = false;
        var blockedSince = 0L;
        var nextHeartbeat = SystemClock.uptimeMillis() + HEARTBEAT_MS;
        while (true) {
            try {
                // In the background nothing is watched, and no timer may run: see ScreenGate.
                SCREENS.awaitShown();
                Thread.sleep(TICK_MS);
            } catch (InterruptedException ex) {
                return;
            }
            var now = SystemClock.uptimeMillis();
            if (!SCREENS.isShown()) {
                slow = false;
                anr = false;
                continue;
            }
            var age = now - lastTick;
            if (age >= SLOW_MS && !slow) {
                slow = true;
                blockedSince = lastTick;
                write('W', "Watchdog", "The main thread did not answer for " + age + " ms");
                // Only dump the main thread on minor stalls to avoid safepoint-pausing all VM threads.
                dumpThread('W', "Watchdog", Looper.getMainLooper().getThread());
            }
            if (age >= ANR_MS && !anr) {
                anr = true;
                write('E', "Watchdog", "The main thread has been blocked for " + age
                        + " ms: Android may show \"not responding\"");
                dumpThread('E', "Watchdog", Looper.getMainLooper().getThread());
                var qsp = findQspThread(true);
                if (qsp != null) {
                    dumpThread('E', "Watchdog", qsp);
                }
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
        max("heapMb" , megabytes(runtime.totalMemory() - runtime.freeMemory()));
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

    @Nullable
    private static Thread findQspThread(boolean allowGlobalScan) {
        var cached = qspThreadRef.get();
        if (cached != null && cached.isAlive()) {
            return cached;
        }
        if (!allowGlobalScan) {
            return null;
        }
        for (var thread : Thread.getAllStackTraces().keySet()) {
            if (QSP_THREAD.equals(thread.getName())) {
                qspThreadRef = new WeakReference<>(thread);
                return thread;
            }
        }
        return null;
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

    private static void logPreviousExitsSafe(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            logPreviousExits(context, false);
        } catch (RuntimeException ex) {
            write('W', TAG, "Cannot read the reasons of earlier exits: " + ex);
        }
    }

    private static void logAbnormalPreviousExits(Context context, boolean media) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            var manager = context.getSystemService(ActivityManager.class);
            if (manager == null) return;
            var reasons = manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 1);
            if (reasons.isEmpty()) return;
            var lastReason = reasons.get(0).getReason();
            if (lastReason == ApplicationExitInfo.REASON_CRASH
                    || lastReason == ApplicationExitInfo.REASON_CRASH_NATIVE
                    || lastReason == ApplicationExitInfo.REASON_ANR
                    || lastReason == ApplicationExitInfo.REASON_LOW_MEMORY) {
                enqueue(format('I', TAG, header(context, media, "RELEASE (post-crash)")));
                logPreviousExits(context, true);
                flushNow(1500);
            }
        } catch (RuntimeException ignored) {
            // Never disrupt release startup.
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static void logPreviousExits(Context context, boolean abnormalOnly) {
        var manager = context.getSystemService(ActivityManager.class);
        if (manager == null) return;
        for (var info : manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 5)) {
            var reason = info.getReason();
            if (abnormalOnly
                    && reason != ApplicationExitInfo.REASON_CRASH
                    && reason != ApplicationExitInfo.REASON_CRASH_NATIVE
                    && reason != ApplicationExitInfo.REASON_ANR
                    && reason != ApplicationExitInfo.REASON_LOW_MEMORY) {
                continue;
            }
            enqueue(format('I', "PreviousExit", new Date(info.getTimestamp())
                    + ": " + reasonName(reason)
                    + ", status " + info.getStatus()
                    + ", importance " + info.getImportance()
                    + ", PSS " + (info.getPss() / 1024) + " MB, RSS " + (info.getRss() / 1024) + " MB"
                    + (info.getDescription() == null ? "" : ", " + info.getDescription())));

            if (reason == ApplicationExitInfo.REASON_CRASH_NATIVE
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try (var in = info.getTraceInputStream()) {
                    if (in != null) {
                        enqueue(format('I', "PreviousExit", "Native crash:\n"
                                + TombstoneText.extract(readLimited(in), 80)));
                    }
                } catch (IOException ex) {
                    enqueue(format('W', "PreviousExit", "Cannot read the native trace: " + ex));
                }
            } else if (reason == ApplicationExitInfo.REASON_ANR) {
                try (var in = info.getTraceInputStream()) {
                    if (in != null) {
                        enqueue(format('I', "PreviousExit", "ANR trace (excerpt):\n"
                                + extractAnrExcerpt(in, 90)));
                    }
                } catch (IOException ex) {
                    enqueue(format('W', "PreviousExit", "Cannot read the ANR trace: " + ex));
                }
            }
        }
    }

    private static String extractAnrExcerpt(InputStream in, int maxLines) throws IOException {
        var out = new StringBuilder();
        try (var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            var count = 0;
            while ((line = reader.readLine()) != null && count < maxLines) {
                out.append("    ").append(line).append('\n');
                count++;
            }
            if (line != null) {
                out.append("    ... (truncated)");
            }
        }
        return out.toString();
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