package com.questwave.player.helpers.diagnostics;

/**
 * Counts the screens that are started and lets a thread sleep while there is none. A thread
 * that keeps waking up in a background process costs enough processor time for Android to
 * close the app ("excessive cpu").
 */
final class ScreenGate {
    private int started;

    synchronized void screenStarted() {
        started++;
        notifyAll();
    }

    /** @return the number of screens still started */
    synchronized int screenStopped() {
        return --started;
    }

    synchronized boolean isShown() {
        return started > 0;
    }

    /** Returns at once while a screen is started, otherwise when the next one starts. */
    synchronized void awaitShown() throws InterruptedException {
        while (started <= 0) {
            wait();
        }
    }
}
