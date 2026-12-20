package com.questwave.player.helpers.diagnostics;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class LeakPathTest {
    private static final class Screen {
    }

    private static final class Holder {
        Object listener;
    }

    private static final class Singleton {
        final List<Object> listeners = new ArrayList<>();
        final AtomicReference<Object> current = new AtomicReference<>();
        final WeakReference<Object> weak;

        Singleton(Object weakTarget) {
            weak = new WeakReference<>(weakTarget);
        }
    }

    @Test
    public void findsThePathThroughFieldsListsAndLambdas() {
        var screen = new Screen();
        var holder = new Holder();
        Runnable callback = () -> System.out.println(screen);
        holder.listener = callback;
        var singleton = new Singleton(null);
        singleton.listeners.add(holder);

        var path = LeakPath.find(screen, List.of(singleton), 1000);

        assertNotNull(path);
        assertTrue(path, path.startsWith("Singleton"));
        assertTrue(path, path.contains(".listeners -> "));
        assertTrue(path, path.contains(".listener -> "));
        assertTrue(path, path.endsWith("-> Screen"));
    }

    @Test
    public void findsThePathThroughAnAtomicReference() {
        var screen = new Screen();
        var singleton = new Singleton(null);
        singleton.current.set(screen);

        var path = LeakPath.find(screen, List.of(singleton), 1000);

        assertNotNull(path);
        assertTrue(path, path.contains(".get() -> Screen"));
    }

    @Test
    public void aWeakReferenceIsNotAPath() {
        var screen = new Screen();
        var singleton = new Singleton(screen);

        assertNull(LeakPath.find(screen, List.of(singleton), 1000));
    }

    @Test
    public void reportsNoPathWhenNothingHoldsTheObject() {
        var screen = new Screen();
        var singleton = new Singleton(null);
        singleton.listeners.add(new Holder());

        assertNull(LeakPath.find(screen, List.of(singleton), 1000));
    }

    @Test
    public void survivesCyclesAndStopsAtTheLimit() {
        var a = new Holder();
        var b = new Holder();
        a.listener = b;
        b.listener = a;

        assertNull(LeakPath.find(new Screen(), List.of(a), 10));
    }
}
