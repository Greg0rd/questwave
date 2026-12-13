package com.questwave.player.model.libQP;

import androidx.annotation.Nullable;

/**
 * Reads which engine made a save.
 *
 * <p>Every QSP save starts with the text lines {@code QSPSAVEDGAME} and the version of the
 * engine that wrote it, e.g. {@code 5.9.5}, as UTF-16 (little endian). That is the "engine
 * mark" of a save: it is written by the engine itself, so it is there for saves of every
 * slot, for saves loaded from a file, and for saves of other players. QSP 5.7.0 and QSP
 * 5.9.5 do not load each other's saves, so the mark is checked before a save is handed to
 * the engine.
 */
public final class SaveHeader {
    private static final String MAGIC = "QSPSAVEDGAME";
    private static final String GAME_MAGIC = "QSPGAME";
    // The two lines are far shorter than this; more is never read.
    private static final int MAX_HEADER_BYTES = 128;

    private SaveHeader() {
    }

    /**
     * The engine version written into the save (e.g. "5.9.5"), or null when the data
     * does not look like a QSP save.
     */
    @Nullable
    public static String versionOf(@Nullable byte[] data) {
        return versionAfter(data , MAGIC);
    }

    /**
     * The version written into a game file (a {@code .qsp}): the second line after
     * {@code QSPGAME}. It is the version of the tool that built the game, which says
     * little about the engine a game needs, so it is only written to the log.
     */
    @Nullable
    public static String gameVersionOf(@Nullable byte[] data) {
        return versionAfter(data , GAME_MAGIC);
    }

    @Nullable
    private static String versionAfter(@Nullable byte[] data , String magic) {
        if (data == null || data.length < 4) return null;
        var text = decodeHeader(data);
        if (text == null) return null;

        var lines = text.split("\r\n|\r|\n" , 3);
        if (lines.length < 2 || !magic.equals(lines[0])) return null;
        var version = lines[1].trim();
        return version.isEmpty() ? null : version;
    }

    /**
     * The engine that made the save, or null when it is not a QSP save or comes from an
     * engine Questwave does not have.
     */
    @Nullable
    public static QspEngine engineOf(@Nullable byte[] data) {
        return QspEngine.fromVersion(versionOf(data));
    }

    @Nullable
    private static String decodeHeader(byte[] data) {
        var length = Math.min(data.length , MAX_HEADER_BYTES);
        // UTF-16LE with the characters of the header in the ASCII range: every second
        // byte is zero. The engines write exactly this on Android.
        if (data.length >= 2 && data[1] == 0 && data[0] != 0) {
            var chars = new StringBuilder(length / 2);
            for (int i = 0; i + 1 < length; i += 2) {
                if (data[i + 1] != 0) break;
                chars.append((char) (data[i] & 0xFF));
            }
            return chars.toString();
        }
        // Plain single-byte text, for a save written by an engine build that uses UTF-8.
        var chars = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            var value = data[i] & 0xFF;
            if (value == 0 || value > 0x7E) break;
            chars.append((char) value);
        }
        return chars.toString();
    }
}
