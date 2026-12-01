package com.questwave.player.helpers.diagnostics;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;

/**
 * The system's native crash trace is a binary protobuf. Instead of decoding it, keep
 * the readable fragments which say what crashed: signal, libraries and functions.
 */
public final class TombstoneText {
    private static final Pattern PRINTABLE = Pattern.compile("[\\x20-\\x7e]{4,}");
    private static final Pattern RELEVANT = Pattern.compile(
            "\\.so\\b|\\bSIG[A-Z]{3,}|SEGV_|abort|fault|qsp|onig|Java_|OutOfMemory",
            Pattern.CASE_INSENSITIVE);

    public static String extract(byte[] trace, int maxLines) {
        var lines = new LinkedHashSet<String>();
        var matcher = PRINTABLE.matcher(new String(trace, StandardCharsets.ISO_8859_1));
        while (matcher.find() && lines.size() < maxLines) {
            var fragment = matcher.group();
            if (RELEVANT.matcher(fragment).find()) lines.add(fragment);
        }
        return String.join("\n", lines);
    }
}
