package com.questwave.player.model.libQP;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class SaveHeaderTest {

    private static byte[] utf16(String text) {
        return text.getBytes(StandardCharsets.UTF_16LE);
    }

    @Test
    public void readsTheVersionOfAnEngine595Save() {
        var data = utf16("QSPSAVEDGAME\r\n5.9.5\r\nsome game data");
        assertEquals("5.9.5", SaveHeader.versionOf(data));
        assertEquals(QspEngine.QSP_5_9_5, SaveHeader.engineOf(data));
    }

    @Test
    public void readsTheVersionOfAnEngine570Save() {
        var data = utf16("QSPSAVEDGAME\r\n5.7.0\r\nsome game data");
        assertEquals("5.7.0", SaveHeader.versionOf(data));
        assertEquals(QspEngine.QSP_5_7_0, SaveHeader.engineOf(data));
    }

    @Test
    public void readsASaveWrittenAsSingleByteText() {
        var data = "QSPSAVEDGAME\n5.7.0\nrest".getBytes(StandardCharsets.UTF_8);
        assertEquals(QspEngine.QSP_5_7_0, SaveHeader.engineOf(data));
    }

    @Test
    public void unknownVersionHasNoEngineButKeepsItsVersion() {
        var data = utf16("QSPSAVEDGAME\r\n4.0.1\r\n");
        assertEquals("4.0.1", SaveHeader.versionOf(data));
        assertNull(SaveHeader.engineOf(data));
    }

    @Test
    public void dataThatIsNotASaveGivesNothing() {
        assertNull(SaveHeader.versionOf(null));
        assertNull(SaveHeader.versionOf(new byte[0]));
        assertNull(SaveHeader.versionOf(new byte[]{1, 2, 3}));
        assertNull(SaveHeader.versionOf(utf16("NOTASAVE\r\n5.9.5\r\n")));
        assertNull(SaveHeader.versionOf(utf16("QSPSAVEDGAME")));
        assertNull(SaveHeader.engineOf(new byte[]{(byte) 0xFF, (byte) 0xFE, 0, 0, 0, 0}));
    }

    @Test
    public void aTruncatedHeaderDoesNotFail() {
        var data = utf16("QSPSAVEDGAME\r\n5.9");
        // The version line is cut short: it is read as it is and matches no engine.
        assertNull(SaveHeader.engineOf(data));
    }

    @Test
    public void readsTheVersionOfAGameFile() {
        assertEquals("5.7.0" ,
                SaveHeader.gameVersionOf(utf16("QSPGAME\r\n5.7.0\r\npassword")));
        assertNull(SaveHeader.gameVersionOf(utf16("QSPSAVEDGAME\r\n5.7.0\r\n")));
        assertNull(SaveHeader.versionOf(utf16("QSPGAME\r\n5.7.0\r\n")));
        assertNull(SaveHeader.gameVersionOf(new byte[]{1, 2, 3, 4, 5}));
    }
}
