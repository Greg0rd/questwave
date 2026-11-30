package com.questwave.player.helpers.utils;

/**
 * Tracks the dialog answer the engine thread is blocked on, so the thread can be
 * released when the screen that should provide the answer goes away.
 * Only the single engine thread waits, so at most one wait is pending at a time.
 */
public final class PendingAnswer {
    private Runnable release;
    private boolean closed;

    /**
     * @param release unblocks the waiting thread with a default answer
     * @return <code>false</code> if already closed: nobody will answer, do not wait
     */
    public synchronized boolean register(Runnable release) {
        if (closed) return false;
        this.release = release;
        return true;
    }

    /** The wait has finished. */
    public synchronized void clear() {
        release = null;
    }

    /** Releases the pending wait, if any, and refuses all further ones. */
    public synchronized void close() {
        closed = true;
        if (release != null) release.run();
        release = null;
    }
}
