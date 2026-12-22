package androidx.documentfile.provider;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.net.Uri;

import com.questwave.player.helpers.utils.SafeFileWriter;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** In this package because {@link DocumentFile} can only be subclassed from inside it. */
public class SafeDocumentReplaceTest {

    private static final byte[] OLD = {1, 2, 3};
    private static final byte[] NEW = {4, 5, 6, 7};

    /** An in-memory folder; renames to the listed names fail. */
    private static final class Folder extends Fake {
        final List<Entry> entries = new ArrayList<>();
        final List<String> refusedNames = new ArrayList<>();

        Folder() {
            super(null);
        }

        Entry add(String name, byte[] data) {
            var entry = new Entry(this, name);
            entry.data = data;
            entries.add(entry);
            return entry;
        }

        List<String> names() {
            return entries.stream().map(e -> e.name).sorted().collect(Collectors.toList());
        }

        @Override
        public DocumentFile createFile(String mimeType, String displayName) {
            return add(displayName, new byte[0]);
        }

        @Override
        public DocumentFile[] listFiles() {
            return entries.toArray(new DocumentFile[0]);
        }
    }

    private static final class Entry extends Fake {
        final Folder folder;
        String name;
        byte[] data;

        Entry(Folder folder, String name) {
            super(folder);
            this.folder = folder;
            this.name = name;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public boolean isFile() {
            return true;
        }

        @Override
        public long length() {
            return data.length;
        }

        @Override
        public boolean delete() {
            return folder.entries.remove(this);
        }

        @Override
        public boolean renameTo(String displayName) {
            if (folder.refusedNames.contains(displayName)) return false;
            name = displayName;
            return true;
        }
    }

    private abstract static class Fake extends DocumentFile {
        Fake(DocumentFile parent) {
            super(parent);
        }

        @Override public DocumentFile createFile(String mimeType, String displayName) { return null; }
        @Override public DocumentFile createDirectory(String displayName) { return null; }
        @Override public Uri getUri() { return null; }
        @Override public String getName() { return null; }
        @Override public String getType() { return null; }
        @Override public boolean isDirectory() { return false; }
        @Override public boolean isFile() { return false; }
        @Override public boolean isVirtual() { return false; }
        @Override public long lastModified() { return 0; }
        @Override public long length() { return 0; }
        @Override public boolean canRead() { return true; }
        @Override public boolean canWrite() { return true; }
        @Override public boolean delete() { return false; }
        @Override public boolean exists() { return true; }
        @Override public DocumentFile[] listFiles() { return new DocumentFile[0]; }
        @Override public boolean renameTo(String displayName) { return false; }
    }

    private static Map<String, DocumentFile> byName(DocumentFile folder,
                                                    Collection<String> names) {
        var found = new HashMap<String, DocumentFile>();
        for (var file : folder.listFiles()) {
            if (names.contains(file.getName())) found.put(file.getName(), file);
        }
        return found;
    }

    private static OutputStream into(DocumentFile document) {
        return new ByteArrayOutputStream() {
            @Override
            public void close() {
                ((Entry) document).data = toByteArray();
            }
        };
    }

    @Test
    public void replacesTheFileAndLeavesNothingElse() throws IOException {
        var folder = new Folder();
        folder.add("1.sav", OLD);
        folder.add("1.sav.qwtmp", OLD); // left over by an interrupted save

        assertTrue(SafeFileWriter.replace(folder, "1.sav", NEW, SafeDocumentReplaceTest::byName,
                SafeDocumentReplaceTest::into));
        assertEquals(List.of("1.sav"), folder.names());
        assertArrayEquals(NEW, folder.entries.get(0).data);
    }

    @Test
    public void aMissingOrEmptyFileIsLeftToTheCaller() throws IOException {
        var folder = new Folder();
        assertFalse(SafeFileWriter.replace(folder, "1.sav", NEW, SafeDocumentReplaceTest::byName,
                SafeDocumentReplaceTest::into));
        folder.add("1.sav", new byte[0]);
        assertFalse(SafeFileWriter.replace(folder, "1.sav", NEW, SafeDocumentReplaceTest::byName,
                SafeDocumentReplaceTest::into));
        assertEquals(List.of("1.sav"), folder.names());
    }

    @Test
    public void aFailedWriteKeepsTheOldFile() {
        var folder = new Folder();
        folder.add("1.sav", OLD);

        assertThrows(IOException.class, () -> SafeFileWriter.replace(folder, "1.sav", NEW,
                SafeDocumentReplaceTest::byName,
                document -> new OutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        throw new IOException("no space");
                    }
                }));
        assertEquals(List.of("1.sav"), folder.names());
        assertArrayEquals(OLD, folder.entries.get(0).data);
    }

    @Test
    public void aRefusedRenameKeepsTheOldFile() throws IOException {
        var folder = new Folder();
        folder.add("1.sav", OLD);
        folder.refusedNames.add("1.sav.qwbak");

        assertFalse(SafeFileWriter.replace(folder, "1.sav", NEW, SafeDocumentReplaceTest::byName,
                SafeDocumentReplaceTest::into));
        assertEquals(List.of("1.sav"), folder.names());
        assertArrayEquals(OLD, folder.entries.get(0).data);
    }

    @Test
    public void ifTheOldNameCannotBeGivenBackTheBackupStays() {
        var folder = new Folder();
        folder.add("1.sav", OLD);
        folder.refusedNames.add("1.sav");

        assertThrows(IOException.class, () -> SafeFileWriter.replace(
                folder, "1.sav", NEW, SafeDocumentReplaceTest::byName,
                SafeDocumentReplaceTest::into));
        assertEquals(List.of("1.sav.qwbak"), folder.names());
        assertArrayEquals(OLD, folder.entries.get(0).data);
    }
}
