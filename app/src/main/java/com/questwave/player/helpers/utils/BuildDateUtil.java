package com.questwave.player.helpers.utils;

import java.text.DateFormat;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns the compile stamp of the native engine ("Dec  7 2026, 09:17:17") into a local date. */
public final class BuildDateUtil {

    private static final Pattern STAMP = Pattern.compile(
            "([A-Za-z]{3})\\s+(\\d{1,2})\\s+(\\d{4})\\D+(\\d{1,2}):(\\d{2})(?::\\d{2})?");

    private BuildDateUtil() {
    }

    /** The stamp in the medium date and short time style of the locale, or the text as is. */
    public static String localize(String stamp , Locale locale) {
        if (stamp == null) return null;
        Matcher matcher = STAMP.matcher(stamp.trim());
        if (!matcher.find()) return stamp;
        var parser = new SimpleDateFormat("MMM d yyyy H:mm" , Locale.US);
        parser.setLenient(false);
        String normalized = matcher.group(1) + " " + matcher.group(2) + " " + matcher.group(3)
                + " " + matcher.group(4) + ":" + matcher.group(5);
        Date date = parser.parse(normalized , new ParsePosition(0));
        if (date == null) return stamp;
        var out = DateFormat.getDateTimeInstance(DateFormat.MEDIUM , DateFormat.SHORT , locale);
        out.setTimeZone(parser.getTimeZone());
        return out.format(date);
    }
}
