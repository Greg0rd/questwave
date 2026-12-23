package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds the files of a game by folder and name. A folder is read once, and its other files are
 * then found without asking the system again. Names are matched without regard to case, as the
 * shared storage does. May be used by several threads: a folder is still read only once.
 */
public final class FolderIndex<T> {
    /** Reads the files of a folder, by name; empty if the folder cannot be read. */
    public interface Reader<T> {
        @NonNull
        Map<String, T> read(@NonNull String folder);
    }

    private final Map<String, Map<String, T>> folders = new ConcurrentHashMap<>();
    private final Reader<T> reader;

    public FolderIndex(@NonNull Reader<T> reader) {
        this.reader = reader;
    }

    /**
     * @return <code>null</code> if the folder as it was read has no such file; it is not read
     * again for that, so that a picture the game lacks stays as cheap as one search
     */
    @Nullable
    public T find(@NonNull String folder, @NonNull String name) {
        var files = folders.computeIfAbsent(folder, this::read);
        return files == null ? null : files.get(name.toLowerCase(Locale.ROOT));
    }

    /** Drops what is known about a folder, for when one of its files could not be opened. */
    public void forget(@NonNull String folder) {
        folders.remove(folder);
    }

    public void clear() {
        folders.clear();
    }

    /** @return <code>null</code>, so that nothing is remembered, for a folder without files */
    @Nullable
    private Map<String, T> read(String folder) {
        var files = reader.read(folder);
        if (files.isEmpty()) return null;
        var byName = new HashMap<String, T>();
        for (var file : files.entrySet()) {
            byName.put(file.getKey().toLowerCase(Locale.ROOT), file.getValue());
        }
        return byName;
    }
}
