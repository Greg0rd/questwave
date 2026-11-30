package com.questwave.player.helpers;

import static com.questwave.player.helpers.utils.PathUtil.normalizeInsideRoot;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PathUtilTest {

    @Test
    public void keepsOrdinaryResourcePaths() {
        assertEquals("img/a.png", normalizeInsideRoot("/img/a.png"));
        assertEquals("img/a.png", normalizeInsideRoot("./img//a.png"));
        assertEquals("img/a.png", normalizeInsideRoot("img\\a.png"));
        assertEquals("Картинки/мой дом.jpg", normalizeInsideRoot("/Картинки/мой дом.jpg"));
        assertEquals("..a/b..", normalizeInsideRoot("..a/b.."));
    }

    @Test
    public void resolvesParentSegmentsWhichStayInside() {
        assertEquals("img/a.png", normalizeInsideRoot("/sound/../img/a.png"));
    }

    @Test
    public void rejectsEscapeFromRoot() {
        assertNull(normalizeInsideRoot("../secret.txt"));
        assertNull(normalizeInsideRoot("/../../secret.txt"));
        assertNull(normalizeInsideRoot("img/../../secret.txt"));
        assertNull(normalizeInsideRoot("..\\secret.txt"));
        assertNull(normalizeInsideRoot("img\\..\\..\\secret.txt"));
    }

    @Test
    public void rejectsEmptyAndMalformedPaths() {
        assertNull(normalizeInsideRoot(null));
        assertNull(normalizeInsideRoot(""));
        assertNull(normalizeInsideRoot("/"));
        assertNull(normalizeInsideRoot("img/.."));
        assertNull(normalizeInsideRoot("a\0.png"));
    }
}
