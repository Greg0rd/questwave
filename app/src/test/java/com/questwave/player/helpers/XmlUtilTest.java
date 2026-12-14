package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.questwave.player.dto.stock.InnerGameData;
import com.questwave.player.helpers.utils.XmlUtil;

import org.junit.Test;

public class XmlUtilTest {

    private static final String XXE = "<?xml version=\"1.0\"?>"
            + "<!DOCTYPE game [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
            + "<game><id>a</id><title>&x;</title></game>";

    private static void assertRefused(String xml) {
        try {
            XmlUtil.xmlToGameInfo(xml);
            fail("Must be refused");
        } catch (Exception expected) {
            // refused
        }
    }

    @Test
    public void refusesADocumentWithADoctype() {
        assertRefused(XXE);
    }

    @Test
    public void refusesAnEntityDeclarationInAnyCase() {
        assertRefused("<game><id>a</id></game><!entity y \"z\">");
    }

    @Test
    public void readsAnOrdinaryInfoFileWithTheEngine() throws Exception {
        var data = XmlUtil.xmlToGameInfo("<game><id>g1</id><title>Test &amp; game</title>"
                + "<questwave_engine>qsp-5.7.0</questwave_engine></game>");
        assertEquals("g1" , data.id);
        assertEquals("Test & game" , data.title);
        assertEquals("qsp-5.7.0" , data.engine);
    }

    @Test
    public void readsAFileWrittenByTheOlderVersions() throws Exception {
        // Earlier versions wrote every value as CDATA and put a declaration first.
        var data = XmlUtil.xmlToGameInfo("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<game>\n<id><![CDATA[g7]]></id>\n<author><![CDATA[Автор <1>]]></author>\n"
                + "<file_size><![CDATA[12 MB]]></file_size>\n<title><![CDATA[Игра & ]]></title>\n</game>");
        assertEquals("g7" , data.id);
        assertEquals("Автор <1>" , data.author);
        assertEquals("12 MB" , data.fileSize);
        assertEquals("Игра & " , data.title);
    }

    @Test
    public void aMissingEngineStaysEmpty() throws Exception {
        var data = XmlUtil.xmlToGameInfo("<game><id>g2</id></game>");
        assertEquals("" , data.engine);
        assertNull(data.fileSize);
    }

    @Test
    public void unknownAndNestedElementsAreSkipped() throws Exception {
        var data = XmlUtil.xmlToGameInfo("<game><extra><id>wrong</id><title>no</title></extra>"
                + "<id>g4</id><unknown/><title>Right</title></game>");
        assertEquals("g4" , data.id);
        assertEquals("Right" , data.title);
    }

    @Test
    public void refusesAFileWithoutAnId() {
        assertRefused("<game><title>No id</title></game>");
    }

    @Test
    public void theNameOfTheRootElementDoesNotMatter() throws Exception {
        // The earlier library did not check it, and info files with other names exist.
        var data = XmlUtil.xmlToGameInfo("<GameInfo><id>g8</id><title>Other root</title></GameInfo>");
        assertEquals("g8" , data.id);
        assertEquals("Other root" , data.title);
    }

    @Test
    public void refusesBrokenXml() {
        assertRefused("<game><id>a</game>");
        assertRefused("");
    }

    @Test
    public void theFieldsSurviveWritingAndReading() throws Exception {
        var data = new InnerGameData();
        data.id = "g3";
        data.title = "Round <trip> & \"more\"";
        data.author = "Иван";
        data.fileSize = "5 MB";
        data.engine = "qsp-5.7.0";
        var xml = XmlUtil.gameInfoToXml(data);
        assertTrue(xml.contains("questwave_engine"));
        assertFalse(xml.contains("DOCTYPE"));
        var back = XmlUtil.xmlToGameInfo(xml);
        assertEquals(data.id , back.id);
        assertEquals(data.title , back.title);
        assertEquals(data.author , back.author);
        assertEquals("5 MB" , back.fileSize);
        assertEquals("qsp-5.7.0" , back.engine);
    }

    @Test
    public void aNullFileSizeIsNotWritten() throws Exception {
        var data = new InnerGameData();
        data.id = "g5";
        var xml = XmlUtil.gameInfoToXml(data);
        assertFalse(xml.contains("file_size"));
        assertNull(XmlUtil.xmlToGameInfo(xml).fileSize);
    }
}
