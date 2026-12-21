package com.questwave.player.helpers.utils;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.anggrayudi.storage.file.DocumentFileCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Opens a file of a game that is known by its path (a picture, a gif or a video that a game
 * shows in a dialog or in a list). Without "all files access" the system refuses to open such
 * a file by its path, but the player may read it through the game folder the user chose.
 */
public final class MediaSource {
    private static final int CACHE_SIZE = 256;

    // Only files that cannot be opened by their path are looked up through the folder
    // permission; the lookup asks another process, so its result is kept.
    private static final Map<String, Uri> FOLDER_URIS =
            new LinkedHashMap<>(CACHE_SIZE , 0.75f , true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Uri> eldest) {
                    return size() > CACHE_SIZE;
                }
            };

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MediaSource() {
    }

    /**
     * Gives the Uri of a file to the callback on the main thread. A screen that binds many
     * pictures must not touch the disk on the main thread, so the lookup is made there only
     * when it is free: with "all files access" the path works, and a known folder Uri is kept.
     * Otherwise the lookup runs in the background.
     */
    public static void resolve(@NonNull Context context , @NonNull String path ,
                               @NonNull Consumer<Uri> onResolved) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                || Environment.isExternalStorageManager()) {
            onResolved.accept(Uri.fromFile(new File(path)));
            return;
        }
        synchronized (FOLDER_URIS) {
            var known = FOLDER_URIS.get(path);
            if (known != null) {
                onResolved.accept(known);
                return;
            }
        }
        final var appContext = context.getApplicationContext();
        Io.FILES.execute(() -> {
            var uri = toUri(appContext , path);
            MAIN.post(() -> onResolved.accept(uri));
        });
    }

    /**
     * @return a <code>file:</code> Uri when the file can be read by its path, otherwise a
     * <code>content:</code> Uri of the same file in the chosen game folder; if there is none,
     * the <code>file:</code> Uri, which then fails like before
     */
    @NonNull
    public static Uri toUri(@NonNull Context context , @NonNull String path) {
        var file = new File(path);
        if (file.canRead()) return Uri.fromFile(file);
        synchronized (FOLDER_URIS) {
            var known = FOLDER_URIS.get(path);
            if (known != null) return known;
        }
        try {
            var normalized = Paths.get(path).normalize().toString();
            var document = DocumentFileCompat.fromFullPath(context , normalized);
            if (document != null && document.isFile()) {
                var uri = document.getUri();
                synchronized (FOLDER_URIS) {
                    FOLDER_URIS.put(path , uri);
                }
                return uri;
            }
        } catch (RuntimeException ignored) {
            // falls back to the file Uri
        }
        return Uri.fromFile(file);
    }

    /** Opens the file for reading, by its path or through the game folder. */
    @NonNull
    public static InputStream open(@NonNull Context context , @NonNull String path)
            throws IOException {
        var uri = toUri(context , path);
        if ("file".equals(uri.getScheme())) return new FileInputStream(new File(path));
        var stream = context.getContentResolver().openInputStream(uri);
        if (stream == null) throw new FileNotFoundException(path);
        return stream;
    }
}
