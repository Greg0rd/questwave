package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The one background executor for long file operations (installing and deleting games).
 * A single thread keeps those operations in order, so two of them never work on the same
 * folder at once. The thread ends after 30 seconds without work, so nothing stays behind.
 */
public final class Io {
    public static final ExecutorService FILES = create();

    private Io() {
    }

    @NonNull
    private static ExecutorService create() {
        var pool = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
            var thread = new Thread(runnable, "questwave-files");
            thread.setDaemon(true);
            return thread;
        });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
}
