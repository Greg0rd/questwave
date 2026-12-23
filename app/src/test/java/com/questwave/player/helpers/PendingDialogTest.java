package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.questwave.player.helpers.utils.PendingDialog;

import org.junit.Test;

public class PendingDialogTest {
    private final PendingDialog<String> sut = new PendingDialog<>();

    @Test
    public void nothingToShowWithoutARequest() {
        assertNull(sut.createMissing(tag -> false));
    }

    @Test
    public void lostDialogIsMadeAgain() {
        sut.set("menu", () -> "a menu");

        assertEquals("a menu", sut.createMissing(tag -> false));
        assertEquals("menu", sut.tag());
    }

    @Test
    public void dialogOnScreenIsNotDoubled() {
        sut.set("menu", () -> "a menu");

        assertNull(sut.createMissing("menu"::equals));
    }

    @Test
    public void answeredDialogDoesNotComeBack() {
        sut.set("menu", () -> "a menu");
        sut.clear();

        assertNull(sut.createMissing(tag -> false));
        assertNull(sut.tag());
    }
}
