package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Sizing of the images in game HTML, according to the player's settings. */
public final class ImageStyle {
    public static final int DEFAULT_SIZE = 400;
    private static final int MAX_SIZE = 10000;

    /**
     * Both limits are upper bounds which keep the aspect ratio, so an image is never
     * stretched or enlarged. An automatic width means "no wider than the screen".
     */
    @NonNull
    public static String of(boolean autoWidth, int width, boolean autoHeight, int height) {
        if (autoWidth && autoHeight) {
            return "display: inline; height: auto; max-width: 100%;";
        }
        var maxWidth = autoWidth ? "max-width: 100%;" : "max-width: " + width + "px;";
        if (autoHeight) {
            return maxWidth + " height: auto;";
        }
        return maxWidth + " max-height: " + height + "px; width: auto; height: auto;";
    }

    /** @return the size typed in the settings, or the default if it is not usable */
    public static int parseSize(@Nullable String text) {
        if (text == null) return DEFAULT_SIZE;
        try {
            var size = Integer.parseInt(text.trim());
            return size > 0 ? Math.min(size, MAX_SIZE) : DEFAULT_SIZE;
        } catch (NumberFormatException ex) {
            return DEFAULT_SIZE;
        }
    }
}
