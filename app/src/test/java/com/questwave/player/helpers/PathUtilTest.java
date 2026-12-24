package com.questwave.player.helpers;

import static com.questwave.player.helpers.utils.PathUtil.childDocumentId;
import static com.questwave.player.helpers.utils.PathUtil.isInsideRoot;
import static com.questwave.player.helpers.utils.PathUtil.keepPlayerAutosave;
import static com.questwave.player.helpers.utils.PathUtil.normalizeFolderName;
import static com.questwave.player.helpers.utils.PathUtil.normalizeInsideRoot;
import static com.questwave.player.helpers.utils.PathUtil.segmentsInsideRoot;
import static com.questwave.player.helpers.utils.PathUtil.stripRootPrefix;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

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
    public void makesFullPathInsideRootRelative() {
        var root = "/storage/emulated/0/Games/demo";
        assertEquals("img/a.png", stripRootPrefix(
                "storage/emulated/0/Games/demo/img/a.png", root));
        assertEquals("img/a.png", stripRootPrefix("img/a.png", root));
        // A sibling with the same prefix is not inside the folder.
        assertEquals("storage/emulated/0/Games/demo2/a.png", stripRootPrefix(
                "storage/emulated/0/Games/demo2/a.png", root));
    }

    @Test
    public void rejectsEmptyAndMalformedPaths() {
        assertNull(normalizeInsideRoot(null));
        assertNull(normalizeInsideRoot(""));
        assertNull(normalizeInsideRoot("/"));
        assertNull(normalizeInsideRoot("img/.."));
        assertNull(normalizeInsideRoot("a\0.png"));
    }

    @Test
    public void gameFilesMustStayUnderTheGameFolder() {
        var root = "/storage/emulated/0/Games/demo";
        assertTrue(isInsideRoot(root + "/img/a.png", root));
        assertTrue(isInsideRoot(root + "/sub/../a.qsp", root));
        assertTrue(isInsideRoot(root + "/a.qsp", root + "/"));
        assertFalse(isInsideRoot(root + "/../other/a.png", root));
        assertFalse(isInsideRoot(root + "/sub/../../demo2/a.png", root));
        assertFalse(isInsideRoot("/storage/emulated/0/Games/demo2/a.png", root));
        assertFalse(isInsideRoot(root, root));
        assertFalse(isInsideRoot("img/a.png", root));
        assertFalse(isInsideRoot(root + "/a.png", null));
        assertFalse(isInsideRoot(root + "/a.png", ""));
        assertFalse(isInsideRoot(null, root));
    }

    @Test
    public void folderNameKeepsOrdinaryTitles() {
        assertEquals("Project_2.5", normalizeFolderName("Project 2.5"));
        assertEquals("Тень_и_Свет", normalizeFolderName("Тень и Свет"));
        assertEquals("Game", normalizeFolderName("Game..."));
    }

    @Test
    public void folderNameIsOnePathComponent() {
        assertEquals("a_b", normalizeFolderName("a/b"));
        assertEquals("a_b", normalizeFolderName("a\\b"));
        assertEquals("a_b", normalizeFolderName("a\nb"));
        assertEquals("_", normalizeFolderName(""));
        assertEquals("_", normalizeFolderName("."));
        assertEquals("_", normalizeFolderName(".."));
        assertEquals("_", normalizeFolderName("..."));
        assertFalse(normalizeFolderName("../x").contains("/"));
    }

    @Test
    public void savePathKeepsItsSubfolders() {
        assertArrayEquals(new String[]{"slots", "one.sav"},
                segmentsInsideRoot("/sdcard/game/slots/one.sav", "/sdcard/game"));
        assertArrayEquals(new String[]{"one.sav"},
                segmentsInsideRoot("/sdcard/game/sub/../one.sav", "/sdcard/game/"));
        assertNull(segmentsInsideRoot("/sdcard/game/../one.sav", "/sdcard/game"));
        assertNull(segmentsInsideRoot("/sdcard/game2/one.sav", "/sdcard/game"));
    }

    @Test
    public void scriptDoesNotTakeThePlayerAutosave() {
        assertEquals("/sdcard/game/saves/game-autosave.sav",
                keepPlayerAutosave("/sdcard/game/saves/autosave.sav", "/sdcard/game"));
        assertEquals("/sdcard/game/Saves/game-autosave.sav",
                keepPlayerAutosave("/sdcard/game/Saves/AutoSave.sav", "/sdcard/game"));
        assertEquals("/sdcard/game/autosave.sav",
                keepPlayerAutosave("/sdcard/game/autosave.sav", "/sdcard/game"));
        assertEquals("/sdcard/game/sub/saves/autosave.sav",
                keepPlayerAutosave("/sdcard/game/sub/saves/autosave.sav", "/sdcard/game"));
    }

    @Test
    public void namesTheDocumentOfAFileByItsPath() {
        assertEquals("primary:Download/QSP/games/Game/pic/мой дом.jpg",
                childDocumentId("primary:Download/QSP/games/Game", "pic/мой дом.jpg"));
        assertEquals("1A2B-3C4D:pic/a.png", childDocumentId("1A2B-3C4D:", "pic/a.png"));
    }
}
