package com.questwave.player.helpers.utils;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import com.anggrayudi.storage.FileWrapper;
import com.anggrayudi.storage.file.MimeType;

import com.questwave.player.model.workers.WorkerException;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.DecimalFormat;

public final class FileUtil {
    private static final String TAG = FileUtil.class.getSimpleName();

    public static FileWrapper.Document documentWrap(DocumentFile inputFile) {
        return new FileWrapper.Document(inputFile);
    }

    public static <T> boolean isWritableFile(T file) {
        if (file == null) {
            return false;
        }
        if (file instanceof File tempFile) {
            return tempFile.exists() && tempFile.canWrite();
        } else if (file instanceof DocumentFile tempFile) {
            return tempFile.exists() && tempFile.isFile() && tempFile.canWrite();
        }
        return false;
    }

    public static <T> boolean isWritableDirectory(T dir) {
        if (dir == null) {
            return false;
        }
        if (dir instanceof File tempDir) {
            return tempDir.exists() && tempDir.isDirectory() && tempDir.canWrite();
        } else if (dir instanceof DocumentFile tempFile) {
            return tempFile.exists() && tempFile.isDirectory() && tempFile.canWrite();
        }
        return false;
    }

    @Nullable
    public static DocumentFile createFindDFile(DocumentFile parentDir ,
                                               String mimeType ,
                                               String displayName) {
        if (!isWritableDirectory(parentDir)) {
            return null;
        }

        var checkFile = parentDir.findFile(displayName);
        if (checkFile == null) {
            var tempFile = parentDir.createFile(mimeType , displayName);
            if (isWritableFile(tempFile)) {
                Log.i(TAG , "File created");
                return tempFile;
            }
        }
        return checkFile;
    }

    @Nullable
    public static File createFindFolder(File parentDir , String name) {
        if (!isWritableDirectory(parentDir)) {
            return null;
        }

        var checkDir = findFileOrDirectory(parentDir , name);
        if (checkDir == null) {
            var newDir = new File(parentDir , name);
            if (newDir.mkdir()) {
                Log.i(TAG , "Directory created");
                return newDir;
            } else {
                Log.i(TAG , "Directory not created");
                return null;
            }
        }
        return checkDir;
    }

    @Nullable
    public static DocumentFile createFindDFolder(DocumentFile parentDir ,
                                                 String displayName) {
        if (!isWritableDirectory(parentDir)) {
            return null;
        }

        var checkDir = findFileOrDirectory(parentDir , displayName);
        if (checkDir == null) {
            var tempDir = parentDir.createDirectory(displayName);
            if (isWritableDirectory(tempDir)) {
                Log.i(TAG , "Directory created");
                return tempDir;
            } else {
                Log.e(TAG , "Directory not created");
            }
        }
        return checkDir;
    }

    @Nullable
    public static File findFileOrDirectory(File parentDir , final String name) {
        var files = parentDir.listFiles((dir , filename) -> filename.equalsIgnoreCase(name));
        if (files == null || files.length == 0) return null;
        return files[0];
    }

    public static DocumentFile findFileOrDirectory(DocumentFile parentDir , final String name) {
        return parentDir.findFile(name);
    }

    @Nullable
    public static String readFileAsString(Context context , DocumentFile file) {
        var result = new StringBuilder();
        try (var in = context.getContentResolver().openInputStream(file.getUri())) {
            if (in == null) {
                Log.w(TAG , "Cannot open " + file.getUri());
                return null;
            }
            var inReader = new InputStreamReader(in);
            try (var bufReader = new BufferedReader(inReader)) {
                String line;
                while ((line = bufReader.readLine()) != null) {
                    result.append(line);
                }
            }
        } catch (IOException ex) {
            Log.e(TAG , "Error reading a file" , ex);
            return null;
        }
        return result.toString();
    }

    /**
     * Deletes the folder with everything inside it.
     *
     * @return true only if the folder and all its content are gone; a file that could not
     *         be deleted, an unreadable folder or an unsupported type gives false
     */
    public static <T> boolean deleteDirectory(T dir) {
        if (dir instanceof File delDir) {
            var children = delDir.listFiles();
            if (children == null) {
                Log.e(TAG , "Cannot list " + delDir.getName());
                return false;
            }
            var ok = true;
            for (var file : children) {
                if (file.isDirectory()) {
                    ok &= deleteDirectory(file);
                } else if (!file.delete()) {
                    Log.e(TAG , "File not deleted: " + file.getName());
                    ok = false;
                }
            }
            if (!delDir.delete()) {
                Log.e(TAG , "Directory not deleted: " + delDir.getName());
                ok = false;
            }
            return ok;
        } else if (dir instanceof DocumentFile delDir) {
            try {
                var ok = true;
                for (var file : delDir.listFiles()) {
                    if (file.isDirectory()) {
                        ok &= deleteDirectory(file);
                    } else if (!file.delete()) {
                        Log.e(TAG , "File not deleted: " + file.getName());
                        ok = false;
                    }
                }
                if (!delDir.delete()) {
                    Log.e(TAG , "Directory not deleted: " + delDir.getName());
                    ok = false;
                }
                return ok;
            } catch (RuntimeException e) {
                Log.e(TAG , "Error: " , e);
                return false;
            }
        }
        return false;
    }

    @Nullable
    public static byte[] getFileContents(String path) {
        var file = new File(path);
        try (var in = new FileInputStream(file)) {
            try (var out = new ByteArrayOutputStream()) {
                StreamUtil.copy(in , out);
                return out.toByteArray();
            }
        } catch (IOException ex) {
            Log.e(TAG , "Error reading file: " + path , ex);
            return null;
        }
    }

    @NonNull
    public static String formatFileSize(long size ,
                                        int numCountInfo) {
        if (size <= 0) {
            return "0";
        }
        var units = new String[0];
        if (numCountInfo == 1000) {
            units = new String[]{"B" , "KB" , "MB" , "GB" , "TB"};
        } else if (numCountInfo == 1024) {
            units = new String[]{"B" , "KiB" , "MiB" , "GiB" , "TiB"};
        }
        var digitGroups = (int) (Math.log10(size) / Math.log10(numCountInfo));
        return new DecimalFormat("#,##0.#").format(size /
                Math.pow(numCountInfo , digitGroups))
                + " " + units[digitGroups];
    }

    public static void copyFileOrDirectory(Context context ,
                                           @NonNull DocumentFile srcFile ,
                                           DocumentFile destDir) {
        if (srcFile.isDirectory()) {
            var subDestDir = createFindDFolder(destDir , srcFile.getName());
            for (var subSrcFile : srcFile.listFiles()) {
                copyFileOrDirectory(context , subSrcFile , subDestDir);
            }
        } else if (srcFile.isFile()) {
            copyFile(context , srcFile , destDir);
        }
    }

    /** True when both documents are the same file, even if the URIs are written differently. */
    public static boolean isSameFile(@NonNull DocumentFile first , @NonNull DocumentFile second) {
        var a = first.getUri();
        var b = second.getUri();
        if (a.equals(b)) return true;
        if (!java.util.Objects.equals(a.getAuthority() , b.getAuthority())) return false;
        try {
            return android.provider.DocumentsContract.getDocumentId(a)
                    .equals(android.provider.DocumentsContract.getDocumentId(b));
        } catch (IllegalArgumentException | UnsupportedOperationException ex) {
            // Not document URIs (file:// on old Android): compare the paths.
            return a.getPath() != null && a.getPath().equals(b.getPath());
        }
    }

    public static void copyFile(Context context ,
                                @NonNull DocumentFile srcFile ,
                                @NonNull DocumentFile destDir) {
        var destFile = createFindDFile(destDir , MimeType.UNKNOWN , srcFile.getName());
        if (destFile == null) {
            throw new WorkerException("CGF");
        }
        if (isSameFile(srcFile , destFile)) {
            // Opening the target for writing would truncate the source that is being read.
            Log.w(TAG , "Skipped copying a file onto itself: " + srcFile.getName());
            return;
        }
        try (var in = context.getContentResolver().openInputStream(srcFile.getUri());
             // "wt" truncates the target; plain "w" does not for every provider, so a
             // shorter file could keep the tail of the old one.
             var out = context.getContentResolver().openOutputStream(destFile.getUri() , "wt")) {
            if (in == null || out == null) {
                throw new IOException();
            }
            StreamUtil.copy(in , out);
        } catch (IOException ex) {
            throw new WorkerException("CGF");
        }
    }
}
