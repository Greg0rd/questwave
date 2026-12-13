package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.questwave.player.dto.stock.InnerGameData;
import com.questwave.player.helpers.utils.XmlUtil;

import org.junit.Test;

public class XmlUtilTest {

    private static final String XXE = "<?xml version=\"1.0\"?>"
            + "<!DOCTYPE game [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
            + "<game><id>a</id><title>&x;</title></game>";

    @Test
    public void refusesADocumentWithADoctype() {
        try {
            XmlUtil.xmlToObject(XXE , InnerGameData.class);
            fail("A DOCTYPE must be refused");
        } catch (Exception expected) {
            // refused before the parser sees it
        }
    }

    @Test
    public void refusesAnEntityDeclarationInAnyCase() {
        try {
            XmlUtil.xmlToObject("<game><id>a</id></game><!entity y \"z\">" , InnerGameData.class);
            fail("An ENTITY declaration must be refused");
        } catch (Exception expected) {
            // refused
        }
    }

    @Test
    public void readsAnOrdinaryInfoFileWithTheEngine() throws Exception {
        var data = XmlUtil.xmlToObject("<game><id>g1</id><title>Test &amp; game</title>"
                + "<questwave_engine>qsp-5.7.0</questwave_engine></game>" , InnerGameData.class);
        assertEquals("g1" , data.id);
        assertEquals("Test & game" , data.title);
        assertEquals("qsp-5.7.0" , data.engine);
    }

    @Test
    public void aMissingEngineStaysEmpty() throws Exception {
        var data = XmlUtil.xmlToObject("<game><id>g2</id></game>" , InnerGameData.class);
        assertEquals("" , data.engine);
    }

    @Test
    public void theEngineSurvivesWritingAndReading() throws Exception {
        var data = new InnerGameData();
        data.id = "g3";
        data.title = "Round trip";
        data.engine = "qsp-5.7.0";
        var xml = XmlUtil.objectToXml(data);
        assertTrue(xml.contains("questwave_engine"));
        assertFalse(xml.contains("DOCTYPE"));
        assertEquals("qsp-5.7.0" , XmlUtil.xmlToObject(xml , InnerGameData.class).engine);
    }
}
