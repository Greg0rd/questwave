package com.questwave.player.helpers.utils;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.util.Locale;

public final class DirUtil {

    @SuppressWarnings("ConstantConditions")
    public static <T> boolean doesDirectoryContainGameFiles(T dir) {
        if (dir == null) {
            return false;
        }
        if (dir instanceof File tempDir) {
            var files = tempDir.listFiles(); // one listing: every call is a provider query
            if (files == null) {
                return false;
            }
            for (var file : files) {
                var name = file.getName();
                if (name == null) {
                    continue;
                }
                var lcName = name.toLowerCase(Locale.ROOT);
                if (lcName.endsWith(".qsp") || lcName.endsWith(".gam"))
                    return true;
            }
        } else if (dir instanceof DocumentFile tempDir) {
            var files = tempDir.listFiles(); // one listing: every call is a provider query
            if (files == null) {
                return false;
            }
            for (var file : files) {
                var name = file.getName();
                if (name == null) {
                    continue;
                }
                var lcName = name.toLowerCase(Locale.ROOT);
                if (lcName.endsWith(".qsp") || lcName.endsWith(".gam"))
                    return true;
            }
        }
        return false;
    }

    public static long dirSize(DocumentFile dir) {
        if (dir.exists()) {
            long result = 0;
            var fileList = dir.listFiles();
            for (var file : fileList) {
                if (file.isDirectory()) {
                    result += dirSize(file);
                } else {
                    result += file.length();
                }
            }
            return result;
        }
        return 0;
    }
}
