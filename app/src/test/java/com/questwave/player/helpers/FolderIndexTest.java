package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.questwave.player.helpers.utils.FolderIndex;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class FolderIndexTest {
    private final Map<String, String> disk = new HashMap<>();
    private final AtomicInteger reads = new AtomicInteger();
    private final FolderIndex<String> sut = new FolderIndex<>(folder -> {
        reads.incrementAndGet();
        var files = new HashMap<String, String>();
        disk.forEach((path, value) -> {
            if (path.startsWith(folder + "/")) {
                files.put(path.substring(folder.length() + 1), value);
            }
        });
        return files;
    });

    @Test
    public void folderIsReadOnceForAllItsFiles() {
        disk.put("pic/a.jpg", "A");
        disk.put("pic/b.jpg", "B");

        assertEquals("A", sut.find("pic", "a.jpg"));
        assertEquals("B", sut.find("pic", "b.jpg"));
        assertEquals("A", sut.find("pic", "a.jpg"));
        assertEquals(1, reads.get());
    }

    @Test
    public void caseOfTheNameDoesNotMatter() {
        disk.put("pic/Face.JPG", "face");

        assertEquals("face", sut.find("pic", "face.jpg"));
    }

    @Test
    public void absentFileDoesNotMakeTheFolderReadAgain() {
        disk.put("pic/a.jpg", "A");
        sut.find("pic", "a.jpg");

        assertNull(sut.find("pic", "none.jpg"));
        assertNull(sut.find("pic", "none.jpg"));
        assertEquals(1, reads.get());
    }

    @Test
    public void forgottenFolderIsReadAgain() {
        disk.put("pic/a.jpg", "old");
        sut.find("pic", "a.jpg");
        disk.put("pic/a.jpg", "new");

        sut.forget("pic");

        assertEquals("new", sut.find("pic", "a.jpg"));
    }

    @Test
    public void missingFileAndUnreadableFolderGiveNothing() {
        disk.put("pic/a.jpg", "A");

        assertNull(sut.find("pic", "none.jpg"));
        assertNull(sut.find("closed", "a.jpg"));
    }

    @Test(timeout = 10000)
    public void requestsAtTheSameTimeReadTheFolderOnce() throws InterruptedException {
        var slowReads = new AtomicInteger();
        var release = new CountDownLatch(1);
        var index = new FolderIndex<String>(folder -> {
            slowReads.incrementAndGet();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return Map.of("a.jpg", "A");
        });
        var results = new HashMap<Integer, String>();
        var threads = new Thread[4];
        for (var i = 0; i < threads.length; i++) {
            var number = i;
            threads[i] = new Thread(() -> {
                var found = index.find("pic", "a.jpg");
                synchronized (results) {
                    results.put(number, found);
                }
            });
            threads[i].start();
        }
        Thread.sleep(200);
        release.countDown();
        for (var thread : threads) thread.join();

        assertEquals(1, slowReads.get());
        assertEquals(Map.of(0, "A", 1, "A", 2, "A", 3, "A"), results);
    }
}
