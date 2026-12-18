package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;

import org.jetbrains.annotations.Contract;

public final class StringUtil {
    public static boolean isNotEmpty(String str) {
        return str != null && !str.isEmpty();
    }

    public static boolean isNullOrEmpty(String str) {
        return str == null || str.isEmpty();
    }

    /**
     * Same as {@code String.isBlank()} (Java 11, Android 13+), which is not available through the
     * API level 26 the app supports: true for null, an empty string and a string of white
     * space only.
     */
    public static boolean isBlank(String str) {
        if (str == null) return true;
        for (int i = 0; i < str.length(); ) {
            int cp = str.codePointAt(i);
            if (!Character.isWhitespace(cp)) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    @NonNull
    @Contract(value = "!null -> param1", pure = true)
    public static String getStringOrEmpty(String str) {
        return str != null ? str : "";
    }
}
