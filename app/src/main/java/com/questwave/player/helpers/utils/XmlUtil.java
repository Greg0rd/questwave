package com.questwave.player.helpers.utils;

import androidx.annotation.NonNull;

import com.questwave.player.dto.stock.InnerGameData;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Reads and writes the "gameStockInfo" file of a game folder with the XML pull parser that
 * the platform provides, so no XML library has to be shipped with the app.
 *
 * <p>The file is a flat {@code <game>} element with one text child per field.
 */
public final class XmlUtil {
    private static final String ROOT = "game";

    private XmlUtil() {
    }

    /** One field of the info file: the element name and how to reach the value. */
    private record Field(String name , Function<InnerGameData, String> get ,
                         BiConsumer<InnerGameData, String> set) {
    }

    // The order is the order of the elements in the written file.
    private static final Field[] FIELDS = {
            new Field("id" , d -> d.id , (d , v) -> d.id = v) ,
            new Field("author" , d -> d.author , (d , v) -> d.author = v) ,
            new Field("ported_by" , d -> d.portedBy , (d , v) -> d.portedBy = v) ,
            new Field("version" , d -> d.version , (d , v) -> d.version = v) ,
            new Field("title" , d -> d.title , (d , v) -> d.title = v) ,
            new Field("lang" , d -> d.lang , (d , v) -> d.lang = v) ,
            new Field("player" , d -> d.player , (d , v) -> d.player = v) ,
            new Field("icon" , d -> d.icon , (d , v) -> d.icon = v) ,
            new Field("file_url" , d -> d.fileUrl , (d , v) -> d.fileUrl = v) ,
            new Field("file_size" , d -> d.fileSize , (d , v) -> d.fileSize = v) ,
            new Field("file_ext" , d -> d.fileExt , (d , v) -> d.fileExt = v) ,
            new Field("desc_url" , d -> d.descUrl , (d , v) -> d.descUrl = v) ,
            new Field("pub_date" , d -> d.pubDate , (d , v) -> d.pubDate = v) ,
            new Field("mod_date" , d -> d.modDate , (d , v) -> d.modDate = v) ,
            new Field("questwave_engine" , d -> d.engine , (d , v) -> d.engine = v) ,
    };

    @NonNull
    public static String gameInfoToXml(@NonNull InnerGameData data) throws Exception {
        var serializer = XmlPullParserFactory.newInstance().newSerializer();
        var writer = new StringWriter();
        serializer.setOutput(writer);
        serializer.startDocument("UTF-8" , null);
        serializer.startTag(null , ROOT);
        for (var field : FIELDS) {
            var value = field.get().apply(data);
            if (value == null) continue;
            serializer.startTag(null , field.name());
            serializer.text(value);
            serializer.endTag(null , field.name());
        }
        serializer.endTag(null , ROOT);
        serializer.endDocument();
        return writer.toString();
    }

    /**
     * Reads the info file.
     *
     * <p>The file lies in the game folder and may come with a game from anywhere, so it is
     * not trusted. The info file never needs a document type declaration, and one is the
     * way an XML document makes a parser read local files or fetch addresses (XXE), so a
     * document that has a DOCTYPE or an ENTITY declaration is refused before it reaches the
     * parser, whatever parser the platform provides. The name of the root element does not matter. Unknown elements are skipped.
     *
     * @throws Exception if the text is not an XML document with an {@code <id>} element
     */
    @NonNull
    public static InnerGameData xmlToGameInfo(String xml) throws Exception {
        if (hasDeclarations(xml)) {
            throw new IllegalArgumentException("XML with a DOCTYPE or ENTITY declaration is not accepted");
        }
        var factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(false);
        var parser = factory.newPullParser();
        parser.setInput(new StringReader(xml));

        var data = new InnerGameData();
        var hasId = false;
        var event = parser.getEventType();
        while (event != XmlPullParser.START_TAG) {
            if (event == XmlPullParser.END_DOCUMENT) {
                throw new IllegalArgumentException("No XML element");
            }
            event = parser.next();
        }
        // The name of the root element is not checked: the files that came with games from
        // other catalogues use other names, and the earlier library did not look at it either.
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.getEventType() == XmlPullParser.END_TAG && parser.getDepth() == 1) break;
            if (parser.getEventType() != XmlPullParser.START_TAG) continue;
            var field = fieldNamed(parser.getName());
            if (field == null || parser.getDepth() != 2) {
                skipElement(parser);
                continue;
            }
            field.set().accept(data , readText(parser));
            if ("id".equals(field.name())) hasId = true;
        }
        if (!hasId) {
            throw new IllegalArgumentException("The info file has no <id>");
        }
        return data;
    }

    private static Field fieldNamed(String name) {
        for (var field : FIELDS) {
            if (field.name().equals(name)) return field;
        }
        return null;
    }

    /** Text of the current element; nested elements are skipped, their text is not taken. */
    private static String readText(XmlPullParser parser) throws Exception {
        var text = new StringBuilder();
        var depth = parser.getDepth();
        while (true) {
            var event = parser.next();
            if (event == XmlPullParser.END_DOCUMENT) break;
            if (event == XmlPullParser.END_TAG && parser.getDepth() == depth) break;
            if ((event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT)
                    && parser.getDepth() == depth) {
                text.append(parser.getText());
            }
        }
        return text.toString();
    }

    private static void skipElement(XmlPullParser parser) throws Exception {
        var depth = parser.getDepth();
        while (true) {
            var event = parser.next();
            if (event == XmlPullParser.END_DOCUMENT) break;
            if (event == XmlPullParser.END_TAG && parser.getDepth() == depth) break;
        }
    }

    static boolean hasDeclarations(String xml) {
        if (xml == null) return false;
        var upper = xml.toUpperCase(Locale.ROOT);
        return upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY");
    }
}
