package com.questwave.player.helpers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.questwave.player.helpers.utils.StringUtil;

import org.junit.Test;

public class StringUtilTest {

    @Test
    public void nullEmptyAndWhiteSpaceAreBlank() {
        assertTrue(StringUtil.isBlank(null));
        assertTrue(StringUtil.isBlank(""));
        assertTrue(StringUtil.isBlank(" \t\r\n"));
        assertTrue(StringUtil.isBlank("\u2003\u2028"));
    }

    @Test
    public void textIsNotBlank() {
        assertFalse(StringUtil.isBlank("a"));
        assertFalse(StringUtil.isBlank("  <br>  "));
        assertFalse(StringUtil.isBlank("\uD83D\uDE00"));
    }
}
