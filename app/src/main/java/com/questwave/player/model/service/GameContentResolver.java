package com.questwave.player.model.service;

import static com.questwave.player.helpers.utils.FileUtil.documentWrap;
import static com.questwave.player.helpers.utils.FileUtil.findFileOrDirectory;
import static com.questwave.player.helpers.utils.PathUtil.normalizeInsideRoot;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import com.anggrayudi.storage.FileWrapper;
import com.anggrayudi.storage.file.DocumentFileCompat;

public class GameContentResolver {
    private DocumentFile gameDir;
    private Context context;

    public void setGameDir(@NonNull DocumentFile gameDir ,
                           @NonNull Context context) {
        this.gameDir = gameDir;
        this.context = context;
    }

    @Nullable
    public FileWrapper.Document getFile(String relPath) {
        // Empty after resolving ".." means the path would leave the game folder.
        var safePath = normalizeInsideRoot(relPath);
        if (safePath == null) return null;

        var tempFile = findFileOrDirectory(gameDir , normalizeContentPath(relPath));
        if (tempFile == null) {
            var fullPathToGameDir = documentWrap(gameDir).getAbsolutePath(context);
            tempFile = DocumentFileCompat.fromFullPath(
                    context , fullPathToGameDir  + "/" + safePath);
        }

        try {
            return documentWrap(tempFile);
        } catch (NullPointerException e) {
            Log.d(this.getClass().getSimpleName() , "Error: " , e);
            return null;
        }
    }

    /**
     * Leads to the normal form of the path to the game resource (melodies, images).
     *
     * @implNote Removes "./" from the beginning of the path, replaces all occurrences of "\" with "/".
     */
    public static String normalizeContentPath(String path) {
        if (path == null) return null;
        var result = path;
        if (result.startsWith("./")) {
            result = result.substring(2);
        }
        return result.replace("\\", "/");
    }
}
