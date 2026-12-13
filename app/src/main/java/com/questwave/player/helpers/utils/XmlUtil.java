package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;

import org.simpleframework.xml.core.Persister;

import java.io.ByteArrayOutputStream;

public final class XmlUtil {
    private static final Persister PERSISTER = new Persister();

    @NonNull
    public static String objectToXml(Object o) throws Exception {
        try (var byteArrayOutputStream = new ByteArrayOutputStream()) {
            PERSISTER.write(o, byteArrayOutputStream);
            return byteArrayOutputStream.toString();
        }
    }

    /**
     * Reads an object from XML.
     *
     * <p>The "gameStockInfo" file lies in the game folder and may come with a game from
     * anywhere, so it is not trusted. Simple XML is no longer maintained, and a general
     * XML parser can be made to read local files or fetch addresses through a document type
     * declaration (XXE). The info file never needs one, so a document that has a DOCTYPE or
     * an ENTITY declaration is refused before it reaches the parser, whatever parser the
     * platform provides.
     */
    public static <T> T xmlToObject(String xml, Class<T> clazz) throws Exception {
        if (hasDeclarations(xml)) {
            throw new IllegalArgumentException("XML with a DOCTYPE or ENTITY declaration is not accepted");
        }
        return PERSISTER.read(clazz, xml);
    }

    static boolean hasDeclarations(String xml) {
        if (xml == null) return false;
        var upper = xml.toUpperCase(java.util.Locale.ROOT);
        return upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY");
    }
}
