package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;

public final class SafeFileWriter {
    static final String TEMP_SUFFIX = ".qwtmp";

    /**
     * Replaces the contents of an existing file so that it holds either the old or the
     * new data, even if writing fails or the process is killed half way: the data goes
     * to a temporary file next to it, which is then renamed over the target.
     *
     * @return <code>false</code> if the file cannot be replaced this way; nothing has
     * been changed, and the caller may write to the file directly
     * @throws IOException if writing the new data failed; the old file is intact
     */
    public static boolean replace(@NonNull File target, @NonNull byte[] data) throws IOException {
        var parent = target.getParentFile();
        if (parent == null || !target.isFile()) return false;

        var temp = new File(parent, target.getName() + TEMP_SUFFIX);
        FileOutputStream out;
        try {
            out = new FileOutputStream(temp);
        } catch (FileNotFoundException | SecurityException ex) {
            return false;
        }

        var written = false;
        try (var stream = out) {
            stream.write(data);
            stream.getFD().sync();
            written = true;
        } finally {
            if (!written) temp.delete();
        }

        if (temp.renameTo(target)) return true;
        temp.delete();
        return false;
    }
}
