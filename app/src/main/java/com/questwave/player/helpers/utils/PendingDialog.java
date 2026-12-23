package com.questwave.player.helpers.utils;

import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The dialog whose answer the engine thread is waiting for. A screen can be recreated from a
 * state saved before the dialog was shown; this lets the new screen show it again instead of
 * leaving the engine waiting for good. Used on the UI thread only.
 */
public final class PendingDialog<T> {
    private String tag;
    private Supplier<T> factory;

    public void set(String tag, Supplier<T> factory) {
        this.tag = tag;
        this.factory = factory;
    }

    /** The answer has been given. */
    public void clear() {
        tag = null;
        factory = null;
    }

    /** @return the tag of the awaited dialog, or <code>null</code> if none is awaited */
    public String tag() {
        return tag;
    }

    /** @return the awaited dialog, made anew, or <code>null</code> if there is nothing to show */
    public T createMissing(Predicate<String> isShown) {
        return factory == null || isShown.test(tag) ? null : factory.get();
    }
}
