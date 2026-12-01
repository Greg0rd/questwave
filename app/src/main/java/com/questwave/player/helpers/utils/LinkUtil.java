package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

public final class LinkUtil {
    private static final String BASE = "file:///";

    /**
     * @param url a link followed in game HTML, already resolved against its
     * {@code file:///} base
     * @return the web address to open in a browser, or <code>null</code> if the link
     * does not lead to the web
     */
    @Nullable
    public static String browserAddress(@NonNull String url) {
        var lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http:") || lower.startsWith("https:")) return url;
        // "www.site.org" or "//www.site.org" written without a scheme.
        if (lower.startsWith(BASE + "www.")) return "https://" + url.substring(BASE.length());
        if (lower.startsWith("file://www.")) return "https://" + url.substring("file://".length());
        return null;
    }
}
