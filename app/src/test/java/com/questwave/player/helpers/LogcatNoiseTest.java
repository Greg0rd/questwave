package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.questwave.player.helpers.diagnostics.LogcatNoise;

import org.junit.Test;

public class LogcatNoiseTest {
    private static String line(String level, String tag, String message) {
        return "12-05 17:58:39.959 19317 19494 " + level + " " + String.format("%-8s", tag) + ": " + message;
    }

    @Test
    public void dropsVendorAndRenderPlumbing() {
        assertTrue(LogcatNoise.isNoise(line("V", "AutofillManager", "notifyViewEntered"), true));
        assertTrue(LogcatNoise.isNoise(line("E", "IJankManager", "slideSceneEnd unknown scene"), true));
        assertTrue(LogcatNoise.isNoise(line("D", "OplusScrollToTopManager", "x"), true));
        assertTrue(LogcatNoise.isNoise(line("E", "OplusBracketLog", "x"), true));
        assertTrue(LogcatNoise.isNoise(line("D", "HWUI", "createSurface"), true));
        assertTrue(LogcatNoise.isNoise(line("W", "VRI[GameActivity]", "updateBlastSurfaceIfNeeded"), true));
        assertTrue(LogcatNoise.isNoise(line("W", "libc", "Access denied finding property \"x\""), true));
        assertTrue(LogcatNoise.isNoise(line("I", "uestwave.player", "AssetManager2(0x1) locale list"), true));
    }

    @Test
    public void keepsErrorsOfRenderTagsAndUnknownTags() {
        assertFalse(LogcatNoise.isNoise(line("E", "BufferQueueProducer", "queueBuffer: abandoned"), true));
        assertFalse(LogcatNoise.isNoise(line("E", "VRI[GameActivity]", "boom"), true));
        assertFalse(LogcatNoise.isNoise(line("W", "chromium", "[ERROR:x] failed"), true));
        assertFalse(LogcatNoise.isNoise(line("I", "MediaPlayer", "prepare"), true));
        assertFalse(LogcatNoise.isNoise(line("E", "AndroidRuntime", "FATAL EXCEPTION"), true));
        assertFalse(LogcatNoise.isNoise(line("W", "libc", "Fatal signal 11"), true));
        assertFalse(LogcatNoise.isNoise(line("I", "GameActivity", "Game created"), true));
    }

    @Test
    public void strictModeCopyIsDroppedOnlyWhenTheListenerReportsIt() {
        var strict = line("E", "StrictMode", "A resource was acquired at attached stack trace");
        assertTrue(LogcatNoise.isNoise(strict, true));
        assertFalse(LogcatNoise.isNoise(strict, false));
    }

    @Test
    public void keepsLinesThatCannotBeParsed() {
        assertFalse(LogcatNoise.isNoise("--------- beginning of main", true));
        assertFalse(LogcatNoise.isNoise("\tat com.questwave.player.X.y(X.java:1)", true));
        assertFalse(LogcatNoise.isNoise("", true));
    }

    @Test
    public void cutsVideoDecoderPlumbingButNotItsErrors() {
        assertTrue(LogcatNoise.isNoise(line("W", "AtlasEventUploadUtils", "upload"), true));
        assertTrue(LogcatNoise.isNoise(line("I", "CCodec", "allocate"), true));
        assertTrue(LogcatNoise.isNoise(line("W", "cr_MediaCodecBridge", "x"), true));
        assertFalse(LogcatNoise.isNoise(line("E", "CCodec", "failed to allocate"), true));
        assertFalse(LogcatNoise.isNoise(line("E", "cr_MediaCodecBridge", "Failed to create MediaCodec"), true));
    }

    @Test
    public void cutsOnlyKnownMessagesOfTagsThatAlsoCarryRealErrors() {
        assertTrue(LogcatNoise.isNoise(line("W", "MediaCodec", "Media Quality Service not found"), true));
        assertFalse(LogcatNoise.isNoise(line("E", "MediaCodec", "Codec reported err 0x80001001"), true));
        assertTrue(LogcatNoise.isNoise(line("E", "BufferQueueProducer",
                "[MediaCodec.release] disconnect: not connected (req=0)"), true));
        assertFalse(LogcatNoise.isNoise(line("E", "BufferQueueProducer", "queueBuffer: abandoned"), true));
        assertTrue(LogcatNoise.isNoise(line("W", "uestwave.player",
                "Failed to query component interface for required system resources: 6"), true));
        assertFalse(LogcatNoise.isNoise(line("W", "uestwave.player", "Something else"), true));
    }

    @Test
    public void bracketSuffixAndContinuationLinesBelongToTheTag() {
        assertTrue(LogcatNoise.isNoise(line("D", "DynamicFramerate [FRTCConfigManager]", "x"), true));
        assertTrue(LogcatNoise.isNoise("12-05 17:58:39.959 19317 19494 D DynamicFramerate:", true));
    }

    @Test
    public void saysWhichTagWasCut() {
        assertEquals("HWUI", LogcatNoise.noiseTag(line("D", "HWUI", "createSurface"), true));
        assertNull(LogcatNoise.noiseTag(line("E", "HWUI", "boom"), true));
        assertNull(LogcatNoise.noiseTag(line("I", "GameActivity", "Game created"), true));
        assertNull(LogcatNoise.noiseTag("garbage", true));
    }

    @Test
    public void vendorInvalidResourceIdIsCut() {
        assertEquals("uestwave.player", LogcatNoise.noiseTag(
                line("E", "uestwave.player", "Invalid resource ID 0x00000000."), true));
        assertNull(LogcatNoise.noiseTag(
                line("E", "uestwave.player", "Invalid resource ID 0x7f010001."), true));
    }
}
