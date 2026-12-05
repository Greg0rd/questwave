package com.questwave.player.helpers.diagnostics;

import androidx.annotation.NonNull;

import java.util.Set;

/**
 * Decides which lines of the process logcat are system plumbing that never helps to
 * find a problem of the player: vendor UI shells (Oplus*), autofill, buffer queues,
 * the render pipeline and so on. On a real phone they made about 90 % of the lines
 * of the log file and hid the lines of the game.
 *
 * <p>Warnings and errors of unknown tags are always kept; only known tags are cut.
 * Lines that cannot be parsed (stack trace continuations, headers) are kept.
 */
public final class LogcatNoise {
    /** Tags that are dropped at every level. */
    private static final Set<String> ALWAYS = Set.of(
            "AutofillManager", "AutofillClientController", "ViewRootImplExtImpl",
            "IJankManager", "QualityInfo", "WindowOnBackDispatcher", "ImeTracker",
            "VelocityTracker", "ImeBackDispatcher", "SchedAssist", "MagnifierExtImpl",
            "AssistStructure", "RemoteInputConnectionImpl", "AudioCapabilities",
            "VideoCapabilities", "ResourcesManagerExtImpl", "SystemSensorManagerExtImpl",
            "ColorModeChangeItem", "ReflectedParamUpdater", "DynamicFramerate",
            "ExtensionsLoader", "GraphicsEnvironment", "AdrenoGLES-0", "qdgralloc",
            "skia", "TextView", "View", "nativeloader", "MediaCodecList");

    /** Tags whose messages are kept only at level E. */
    private static final Set<String> ERRORS_ONLY = Set.of(
            "BufferQueueProducer", "BufferQueueConsumer", "BLASTBufferQueue", "SurfaceView",
            "SurfaceControl", "SurfaceUtils", "HWUI", "libEGL", "InsetsController",
            "WindowManager", "ActivityThread", "Activity", "ViewRootImpl",
            "Codec2Client", "Codec2-OutputBufferQueue", "CCodecConfig",
            "BufferPoolAccessor2.0");

    private LogcatNoise() {
    }

    /**
     * @param line               a line in the {@code logcat -v threadtime} format
     * @param strictModeListens  true when StrictMode reports go to the log through our own
     *                           listener (Android 9+), so its own logcat copy is a duplicate
     */
    public static boolean isNoise(@NonNull String line, boolean strictModeListens) {
        // "12-05 17:58:39.959 19317 19494 D HWUI    : message"
        var pos = 0;
        var level = ' ';
        for (var field = 0; field < 5; field++) {
            while (pos < line.length() && line.charAt(pos) == ' ') pos++;
            var start = pos;
            while (pos < line.length() && line.charAt(pos) != ' ') pos++;
            if (start == pos) return false;
            if (field == 4) {
                if (pos - start != 1) return false;
                level = line.charAt(start);
            }
        }
        while (pos < line.length() && line.charAt(pos) == ' ') pos++;
        var colon = line.indexOf(": ", pos);
        if (colon < 0) return false;
        var tag = line.substring(pos, colon).trim();
        if (tag.isEmpty()) return false;
        var message = line.substring(colon + 2);

        if (ALWAYS.contains(tag) || tag.startsWith("Oplus")) return true;
        if (tag.equals("StrictMode")) return strictModeListens;
        if (ERRORS_ONLY.contains(tag) || tag.startsWith("VRI[")) return level != 'E';
        if (tag.equals("libc")) return message.startsWith("Access denied finding property");
        if (tag.equals("uestwave.player")) {
            return message.startsWith("AssetManager2(")
                    || message.startsWith("Late-enabling -Xcheck:jni")
                    || message.startsWith("Using generational")
                    || message.startsWith("Unknown bits set in runtime_flags");
        }
        return false;
    }
}
