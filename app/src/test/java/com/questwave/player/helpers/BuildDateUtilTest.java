package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.questwave.player.helpers.utils.BuildDateUtil;

import org.junit.Test;

import java.util.Locale;

public class BuildDateUtilTest {

    @Test
    public void keepsTheDayAndTimeOfTheStamp() {
        String text = BuildDateUtil.localize("Dec  7 2026, 09:17:17" , Locale.US);
        assertTrue(text , text.contains("Dec 7, 2026"));
        assertTrue(text , text.contains("9:17"));
    }

    @Test
    public void russianStampHasNoEnglishMonth() {
        String text = BuildDateUtil.localize("Dec  7 2026, 03:54:57" , new Locale("ru" , "RU"));
        assertTrue(text , text.contains("2026"));
        assertTrue(text , text.contains("3:54") || text.contains("03:54"));
        assertTrue(text , !text.contains("Dec"));
    }

    @Test
    public void unknownTextStaysAsItIs() {
        assertEquals("not a date" , BuildDateUtil.localize("not a date" , Locale.US));
        assertNull(BuildDateUtil.localize(null , Locale.US));
    }
}
