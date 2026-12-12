package com.questwave.player.model.libQP;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class QspEngineTest {

    @Test
    public void defaultIsTheCurrentEngine() {
        assertEquals(QspEngine.QSP_5_9_5, QspEngine.DEFAULT);
    }

    @Test
    public void idsRoundTrip() {
        for (var engine : QspEngine.values()) {
            assertEquals(engine, QspEngine.fromId(engine.id()));
        }
    }

    @Test
    public void missingOrUnknownIdGivesTheDefault() {
        assertEquals(QspEngine.DEFAULT, QspEngine.fromId(null));
        assertEquals(QspEngine.DEFAULT, QspEngine.fromId(""));
        assertEquals(QspEngine.DEFAULT, QspEngine.fromId("qsp-9.9.9"));
    }

    @Test
    public void idIgnoresCaseAndSpaces() {
        assertEquals(QspEngine.QSP_5_7_0, QspEngine.fromId(" QSP-5.7.0 "));
    }

    @Test
    public void versionsMapToEngines() {
        assertEquals(QspEngine.QSP_5_9_5, QspEngine.fromVersion("5.9.5"));
        assertEquals(QspEngine.QSP_5_7_0, QspEngine.fromVersion(" 5.7.0"));
        assertNull(QspEngine.fromVersion("5.8.0"));
        assertNull(QspEngine.fromVersion(null));
    }
}
