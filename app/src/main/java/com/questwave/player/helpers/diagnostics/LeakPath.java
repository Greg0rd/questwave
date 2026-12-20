package com.questwave.player.helpers.diagnostics;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.Reference;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Looks for a chain of references from some root objects to one object, to answer "who keeps
 * this destroyed activity alive". Only the app's own objects (and the few library classes it
 * hands work to) are walked: the system's objects are not reachable by reflection, so "no
 * path" means that the holder is outside the app's own objects.
 */
final class LeakPath {
    private static final String[] WALKED_PACKAGES = {
            "com.questwave.", "androidx.lifecycle.", "androidx.databinding.",
            "com.anggrayudi.", "com.squareup.picasso.", "java.util.concurrent.", "java.lang.Thread"
    };

    private LeakPath() {
    }

    private static final class Node {
        final Object value;
        final Node parent;
        final String edge;

        Node(Object value, Node parent, String edge) {
            this.value = value;
            this.parent = parent;
            this.edge = edge;
        }
    }

    /** @return the chain as text, or null if no path was found within {@code maxObjects} */
    @Nullable
    static String find(@NonNull Object target, @NonNull Collection<?> roots, int maxObjects) {
        var seen = new IdentityHashMap<Object, Boolean>();
        var queue = new ArrayDeque<Node>();
        for (var root : roots) {
            if (root != null && seen.put(root, Boolean.TRUE) == null) {
                queue.add(new Node(root, null, null));
            }
        }
        while (!queue.isEmpty() && seen.size() <= maxObjects) {
            var node = queue.poll();
            var found = new ArrayList<Node>();
            expand(node, target, seen, queue, found);
            if (!found.isEmpty()) return describe(found.get(0));
        }
        return null;
    }

    private static void expand(Node node, Object target, IdentityHashMap<Object, Boolean> seen,
                               ArrayDeque<Node> queue, ArrayList<Node> found) {
        var value = node.value;
        if (value instanceof Reference<?>) return; // a weak or soft reference holds nothing
        if (value instanceof AtomicReference<?>) {
            visit(node, ((AtomicReference<?>) value).get(), "get()", target, seen, queue, found);
        } else if (value instanceof Map<?, ?>) {
            int i = 0;
            try {
                for (var entry : new ArrayList<Map.Entry<?, ?>>(((Map<?, ?>) value).entrySet())) {
                    visit(node, entry.getKey(), "key" + i, target, seen, queue, found);
                    visit(node, entry.getValue(), "value" + i, target, seen, queue, found);
                    i++;
                }
            } catch (RuntimeException ignored) {
                // changed while being read
            }
        } else if (value instanceof Collection<?>) {
            int i = 0;
            try {
                for (var item : new ArrayList<Object>((Collection<?>) value)) {
                    visit(node, item, "[" + i++ + "]", target, seen, queue, found);
                }
            } catch (RuntimeException ignored) {
                // changed while being read
            }
        } else if (value.getClass().isArray()) {
            if (!value.getClass().getComponentType().isPrimitive()) {
                int length = Math.min(Array.getLength(value), 10_000);
                for (int i = 0; i < length; i++) {
                    visit(node, Array.get(value, i), "[" + i + "]", target, seen, queue, found);
                }
            }
        } else if (isWalked(value.getClass())) {
            for (var type = value.getClass(); type != null && type != Object.class;
                 type = type.getSuperclass()) {
                Field[] fields;
                try {
                    fields = type.getDeclaredFields();
                } catch (Throwable ex) {
                    continue;
                }
                for (var field : fields) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                        continue;
                    }
                    try {
                        field.setAccessible(true);
                        visit(node, field.get(value), field.getName(), target, seen, queue, found);
                    } catch (Throwable ignored) {
                        // not readable: skip the field
                    }
                }
            }
        }
    }

    private static void visit(Node parent, Object child, String edge, Object target,
                              IdentityHashMap<Object, Boolean> seen, ArrayDeque<Node> queue,
                              ArrayList<Node> found) {
        if (child == null || !found.isEmpty()) return;
        if (child == target) {
            found.add(new Node(child, parent, edge));
            return;
        }
        if (seen.put(child, Boolean.TRUE) == null) {
            queue.add(new Node(child, parent, edge));
        }
    }

    private static boolean isWalked(Class<?> type) {
        // A thread keeps what it runs: its task and the executor behind it
        if (Thread.class.isAssignableFrom(type)) return true;
        var name = type.getName();
        for (var prefix : WALKED_PACKAGES) {
            if (name.startsWith(prefix)) return true;
        }
        return false;
    }

    private static String describe(Node last) {
        var parts = new ArrayList<String>();
        for (var node = last; node != null; node = node.parent) {
            var label = node.value.getClass().getSimpleName();
            if (label.isEmpty()) label = node.value.getClass().getName();
            parts.add(0, node.edge == null ? label : "." + node.edge + " -> " + label);
        }
        return String.join(" ", parts);
    }
}
