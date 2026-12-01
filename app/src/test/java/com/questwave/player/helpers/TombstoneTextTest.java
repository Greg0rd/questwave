package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;

import com.questwave.player.helpers.diagnostics.TombstoneText;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class TombstoneTextTest {

    @Test
    public void keepsOnlyFragmentsDescribingTheCrash() {
        var trace = "\u0001\u0002SIGSEGV\u0000unrelated text\u0000qspMemClear\u0000"
                + "libndkqsp.so\u0000ab\u0000libndkqsp.so";

        var result = TombstoneText.extract(trace.getBytes(StandardCharsets.ISO_8859_1), 10);

        assertEquals("SIGSEGV\nqspMemClear\nlibndkqsp.so", result);
    }

    @Test
    public void limitsTheNumberOfLines() {
        var trace = "a.so\u0000b.so\u0000c.so".getBytes(StandardCharsets.ISO_8859_1);

        assertEquals("a.so\nb.so", TombstoneText.extract(trace, 2));
    }
}
