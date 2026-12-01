package com.questwave.player.helpers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import com.questwave.player.helpers.utils.SafeFileWriter;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public class SafeFileWriterTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private File save(String text) throws IOException {
        var file = folder.newFile("1.sav");
        Files.write(file.toPath(), bytes(text));
        return file;
    }

    private File temp() {
        return new File(folder.getRoot(), "1.sav.qwtmp");
    }

    @Test
    public void shorterDataReplacesLongerFile() throws IOException {
        var file = save("a long previous save");

        assertTrue(SafeFileWriter.replace(file, bytes("new")));

        assertArrayEquals(bytes("new"), Files.readAllBytes(file.toPath()));
        assertFalse(temp().exists());
    }

    @Test
    public void missingTargetIsLeftToTheCaller() throws IOException {
        var file = new File(folder.getRoot(), "1.sav");

        assertFalse(SafeFileWriter.replace(file, bytes("new")));

        assertFalse(file.exists());
        assertFalse(temp().exists());
    }

    @Test
    public void oldSaveSurvivesWhenNoTemporaryFileCanBeMade() throws IOException {
        var file = save("old");
        assertTrue(temp().mkdir());

        assertFalse(SafeFileWriter.replace(file, bytes("new")));

        assertArrayEquals(bytes("old"), Files.readAllBytes(file.toPath()));
    }

    @Test
    public void oldSaveSurvivesWhenTheDiskIsFull() throws IOException {
        var full = Paths.get("/dev/full");
        assumeTrue(Files.exists(full));
        var file = save("old");
        Files.createSymbolicLink(temp().toPath(), full);

        assertThrows(IOException.class, () -> SafeFileWriter.replace(file, bytes("new")));

        assertArrayEquals(bytes("old"), Files.readAllBytes(file.toPath()));
    }
}
