package com.questwave.player.helpers.diagnostics;

import androidx.annotation.NonNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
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
    private static final Set<String> ALWAYS = setOf(
            "AutofillManager", "AutofillClientController", "ViewRootImplExtImpl",
            "IJankManager", "QualityInfo", "WindowOnBackDispatcher", "ImeTracker",
            "VelocityTracker", "ImeBackDispatcher", "SchedAssist", "MagnifierExtImpl",
            "AssistStructure", "RemoteInputConnectionImpl", "AudioCapabilities",
            "VideoCapabilities", "ResourcesManagerExtImpl", "SystemSensorManagerExtImpl",
            "ColorModeChangeItem", "ReflectedParamUpdater", "DynamicFramerate",
            "ExtensionsLoader", "GraphicsEnvironment", "AdrenoGLES-0", "qdgralloc",
            "skia", "TextView", "View", "nativeloader", "MediaCodecList",
            // Vendor telemetry and binder bookkeeping around the video decoder.
            "AtlasEventUploadUtils", "hw-BpHwBinder");

    /** Tags whose messages are kept only at level E. */
    private static final Set<String> ERRORS_ONLY = setOf(
            "BufferQueueProducer", "BufferQueueConsumer", "BLASTBufferQueue", "SurfaceView",
            "SurfaceControl", "SurfaceUtils", "HWUI", "libEGL", "InsetsController",
            "WindowManager", "ActivityThread", "Activity", "ViewRootImpl",
            "Codec2Client", "Codec2-OutputBufferQueue", "CCodecConfig",
            "BufferPoolAccessor2.0", "cr_MediaCodecBridge", "ColorUtils", "CCodec", "AString");

    private LogcatNoise() {
    }

    /** {@code Set.of} needs API 30; the app supports API 26. */
    private static Set<String> setOf(String... tags) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(tags)));
    }

    /**
     * @param line               a line in the {@code logcat -v threadtime} format
     * @param strictModeListens  true when StrictMode reports go to the log through our own
     *                           listener (Android 9+), so its own logcat copy is a duplicate
     */
    public static boolean isNoise(@NonNull String line, boolean strictModeListens) {
        return noiseTag(line , strictModeListens) != null;
    }

    /**
     * Like {@link #isNoise} but says which tag the cut line belonged to, so that the log can
     * tell at the end how much was cut and from where.
     *
     * @return the tag of a line that is cut, {@code null} for a line that is kept
     */
    public static String noiseTag(@NonNull String line, boolean strictModeListens) {
        // "12-05 17:58:39.959 19317 19494 D HWUI    : message"
        var pos = 0;
        var level = ' ';
        for (var field = 0; field < 5; field++) {
            while (pos < line.length() && line.charAt(pos) == ' ') pos++;
            var start = pos;
            while (pos < line.length() && line.charAt(pos) != ' ') pos++;
            if (start == pos) return null;
            if (field == 4) {
                if (pos - start != 1) return null;
                level = line.charAt(start);
            }
        }
        while (pos < line.length() && line.charAt(pos) == ' ') pos++;
        var colon = line.indexOf(": ", pos);
        // A continuation line of a multi-line message has the tag and nothing after it.
        if (colon < 0 && line.endsWith(":")) colon = line.length() - 1;
        if (colon < 0) return null;
        var tag = line.substring(pos, colon).trim();
        if (tag.isEmpty()) return null;
        // "DynamicFramerate [FRTCConfigManager]": the tag is the part before the bracket.
        var bracket = tag.indexOf(" [");
        if (bracket > 0) tag = tag.substring(0 , bracket);
        var message = colon + 2 <= line.length() ? line.substring(colon + 2) : "";

        return isCut(tag , level , message , strictModeListens) ? tag : null;
    }

    private static boolean isCut(String tag , char level , String message , boolean strictModeListens) {
        if (ALWAYS.contains(tag) || tag.startsWith("Oplus")) return true;
        if (tag.equals("StrictMode")) return strictModeListens;
        // Errors that the decoder of the phone reports for every video and that say nothing
        // about the player: a missing vendor service, a buffer queue that is closed on release.
        if (tag.equals("MediaCodec")) return message.startsWith("Media Quality Service not found");
        if (tag.equals("BufferQueueProducer") && message.contains("[MediaCodec.release]")) return true;
        if (ERRORS_ONLY.contains(tag) || tag.startsWith("VRI[")) return level != 'E';
        if (tag.equals("libc")) return message.startsWith("Access denied finding property");
        if (tag.equals("uestwave.player")) {
            // The OnePlus system code (scroll bar, window decor, task description, WebView
            // assets) asks for resource 0 on many screens; a stack taken in the player showed
            // that every one of these calls is inside the phone's framework.
            return message.startsWith("Invalid resource ID 0x00000000")
                    || message.startsWith("AssetManager2(")
                    || message.startsWith("Late-enabling -Xcheck:jni")
                    || message.startsWith("Using generational")
                    || message.startsWith("Unknown bits set in runtime_flags")
                    || message.startsWith("Failed to query component interface for required system");
        }
        return false;
    }
}
