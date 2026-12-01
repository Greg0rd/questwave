package com.questwave.player.helpers;

import static com.questwave.player.helpers.utils.LinkUtil.browserAddress;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class LinkUtilTest {

    @Test
    public void webLinksAreOpenedUnchanged() {
        assertEquals("https://example.org/a?q=%26x", browserAddress("https://example.org/a?q=%26x"));
        assertEquals("HTTP://example.org", browserAddress("HTTP://example.org"));
    }

    @Test
    public void addressesWrittenWithoutSchemeUseHttps() {
        assertEquals("https://www.example.org/a", browserAddress("file:///www.example.org/a"));
        assertEquals("https://www.example.org", browserAddress("file://www.example.org"));
    }

    @Test
    public void everythingElseIsNotAWebAddress() {
        assertNull(browserAddress("file:///page.html"));
        assertNull(browserAddress("file:///storage/emulated/0/secret.txt"));
        assertNull(browserAddress("intent://scan/#Intent;end"));
        assertNull(browserAddress("content://some.provider/1"));
        assertNull(browserAddress("mailto:someone"));
        assertNull(browserAddress(""));
    }
}
