package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;

import com.questwave.player.helpers.utils.ImageStyle;

import org.junit.Test;

public class ImageStyleTest {

    @Test
    public void defaultSettingsKeepTheOldStyle() {
        assertEquals("display: inline; height: auto; max-width: 100%;",
                ImageStyle.of(true, 100, true, 100));
    }

    @Test
    public void ownSizesAreAppliedSeparatelyAndTogether() {
        assertEquals("max-width: 300px; height: auto;",
                ImageStyle.of(false, 300, true, 200));
        assertEquals("max-width: 100%; max-height: 200px; width: auto; height: auto;",
                ImageStyle.of(true, 300, false, 200));
        assertEquals("max-width: 300px; max-height: 200px; width: auto; height: auto;",
                ImageStyle.of(false, 300, false, 200));
    }

    @Test
    public void unusableSizesFallBackToTheDefault() {
        assertEquals(250, ImageStyle.parseSize(" 250 "));
        assertEquals(400, ImageStyle.parseSize(null));
        assertEquals(400, ImageStyle.parseSize(""));
        assertEquals(400, ImageStyle.parseSize("big"));
        assertEquals(400, ImageStyle.parseSize("0"));
        assertEquals(400, ImageStyle.parseSize("-5"));
        assertEquals(400, ImageStyle.parseSize("99999999999"));
        assertEquals(10000, ImageStyle.parseSize("20000"));
    }
}
