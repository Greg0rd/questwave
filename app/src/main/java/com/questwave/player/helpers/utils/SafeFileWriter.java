package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;

public final class SafeFileWriter {
    static final String TEMP_SUFFIX = ".qwtmp";
    private static final String BACKUP_SUFFIX = ".qwbak";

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

    /** Opens a document for writing from the start. */
    public interface DocumentOpener {
        @Nullable
        OutputStream open(@NonNull DocumentFile document) throws IOException;
    }

    /** Returns the files of a folder that have one of the names, by name. */
    public interface DocumentLookup {
        @NonNull
        Map<String, DocumentFile> find(@NonNull DocumentFile folder,
                                       @NonNull Collection<String> names);
    }

    /**
     * The same for a file that can only be reached through a folder the user chose. There is
     * no atomic rename over an existing document, so the order is: write a temporary file,
     * rename the old one to "name.qwbak", rename the new one to "name", delete the old one.
     * At every moment either "name" or "name.qwbak" holds a complete previous save.
     *
     * @return <code>false</code> if the file cannot be replaced this way; the old file is
     * unchanged, and the caller may write to it directly
     * @throws IOException if writing the new data failed (the old file is intact), or if the
     * old file could only be left as "name.qwbak"
     */
    public static boolean replace(@NonNull DocumentFile parent, @NonNull String name,
                                  @NonNull byte[] data, @NonNull DocumentLookup lookup,
                                  @NonNull DocumentOpener opener) throws IOException {
        var tempName = name + TEMP_SUFFIX;
        var backupName = name + BACKUP_SUFFIX;
        // The folder is read once for all three names.
        var found = lookup.find(parent, Arrays.asList(name, tempName, backupName));
        var old = found.get(name);
        // Nothing to protect in a file that is missing or still empty.
        if (old == null || !old.isFile() || old.length() == 0) return false;

        var stale = found.get(tempName);
        if (stale != null) stale.delete();
        var temp = parent.createFile("application/octet-stream", tempName);
        if (temp == null) return false;

        var written = false;
        try {
            var out = opener.open(temp);
            if (out == null) return false;
            try (var stream = out) {
                stream.write(data);
            }
            written = true;
        } finally {
            if (!written) temp.delete();
        }

        var staleBackup = found.get(backupName);
        if (staleBackup != null) staleBackup.delete();
        if (!old.renameTo(backupName)) {
            temp.delete();
            return false;
        }
        if (!temp.renameTo(name)) {
            temp.delete();
            if (!old.renameTo(name)) {
                throw new IOException("The previous save is kept as " + backupName);
            }
            return false;
        }
        old.delete();
        return true;
    }
}
