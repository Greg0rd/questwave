package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayDeque;

public final class PathUtil {
    /**
     * Normalises a path which must stay inside a root folder, such as a resource
     * requested by game HTML. Both separators are accepted.
     *
     * @return the relative path without empty, "." and ".." segments, or <code>null</code>
     * if there is nothing left, or the path would leave the root
     */
    @Nullable
    public static String normalizeInsideRoot(@Nullable String path) {
        if (path == null || path.indexOf('\0') >= 0) return null;
        var segments = new ArrayDeque<String>();
        for (var segment : path.replace('\\', '/').split("/")) {
            if (segment.isEmpty() || segment.equals(".")) continue;
            if (segment.equals("..")) {
                if (segments.pollLast() == null) return null;
            } else {
                segments.addLast(segment);
            }
        }
        return segments.isEmpty() ? null : String.join("/", segments);
    }

    /**
     * @return whether a full path stays under the root folder once "." and ".." segments
     * are resolved; <code>false</code> if the root is unknown
     */
    public static boolean isInsideRoot(@Nullable String path, @Nullable String rootPath) {
        var normalized = normalizeInsideRoot(path);
        var root = normalizeInsideRoot(rootPath);
        return normalized != null && root != null && normalized.startsWith(root + "/");
    }

    /**
     * Game HTML may refer to a resource by its full path. Makes such a path relative
     * to the game folder; any other path is returned unchanged.
     *
     * @param path result of {@link #normalizeInsideRoot(String)}
     * @param rootPath absolute path of the game folder
     */
    @NonNull
    public static String stripRootPrefix(@NonNull String path, @Nullable String rootPath) {
        var root = normalizeInsideRoot(rootPath);
        return root != null && path.startsWith(root + "/")
                ? path.substring(root.length() + 1)
                : path;
    }

    @NonNull
    public static String normalizeFolderName(@NonNull String name) {
        var result = name.endsWith("...") ? name.substring(0, name.length() - 3) : name;
        // A folder name is one path component: separators and control characters go too.
        result = result.replaceAll("[:\"?*|<> /\\\\\\p{Cntrl}]", "_")
                .replace("__", "_");
        // "", "." and ".." would name the folder itself or its parent.
        return result.replace(".", "").isEmpty() ? "_" : result;
    }

    @NonNull
    public static String getFilename(@NonNull String path) {
        var idx = path.lastIndexOf('/');
        return idx == -1 ? path : path.substring(idx + 1);
    }

    @Nullable
    public static String getExtension(@NonNull String path) {
        var idx = path.lastIndexOf('.');
        return idx == -1 ? null : path.substring(idx + 1);
    }

    @NonNull
    public static String removeExtension(@NonNull String path) {
        var idx = path.lastIndexOf('.');
        return idx != -1 ? path.substring(0, idx) : path;
    }

    @NonNull
    public static String removeTrailingSlash(@NonNull String path) {
        var idx = path.lastIndexOf('/');
        return idx == -1 ? path : path.substring(0, idx);
    }
}
