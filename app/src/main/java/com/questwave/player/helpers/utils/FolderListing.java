package com.questwave.player.helpers.utils;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import androidx.annotation.NonNull;
import androidx.documentfile.provider.DocumentFile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds files of a folder chosen by the user. {@link DocumentFile#findFile} asks the provider
 * for the name of every file one by one, on each call; here the names come in one query.
 */
public final class FolderListing implements SafeFileWriter.DocumentLookup {
    private final Context context;

    public FolderListing(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    /** A file or folder of a listed folder. */
    public static final class Entry {
        @NonNull
        public final DocumentFile file;
        @NonNull
        public final String name;
        public final boolean isDirectory;

        private Entry(@NonNull DocumentFile file , @NonNull String name , boolean isDirectory) {
            this.file = file;
            this.name = name;
            this.isDirectory = isDirectory;
        }
    }

    /** What a folder holds, with the names; an entry without a name is left out. */
    @NonNull
    public List<Entry> list(@NonNull DocumentFile folder) {
        var children = folder.listFiles();
        var known = queryChildren(folder);
        var entries = new ArrayList<Entry>(children.length);
        for (var child : children) {
            var id = documentIdOf(child);
            var row = id == null ? null : known.get(id);
            // the slow way, a query for each file, if the one query gave nothing
            var name = row == null ? child.getName() : row.name;
            if (name == null) continue;
            var directory = row == null ? child.isDirectory() : row.isDirectory;
            entries.add(new Entry(child , name , directory));
        }
        return entries;
    }

    @NonNull
    @Override
    public Map<String, DocumentFile> find(@NonNull DocumentFile folder ,
                                          @NonNull Collection<String> names) {
        var found = new HashMap<String, DocumentFile>();
        for (var entry : list(folder)) {
            if (names.contains(entry.name)) found.put(entry.name , entry.file);
        }
        return found;
    }

    /**
     * The files of a folder of a chosen tree, by name, read in one query. Empty for a folder
     * that is not a document of a tree or cannot be read.
     */
    @NonNull
    public Map<String, Uri> fileUris(@NonNull DocumentFile folder) {
        var found = new HashMap<String, Uri>();
        var folderUri = folder.getUri();
        for (var child : queryChildren(folder).entrySet()) {
            var row = child.getValue();
            if (row.isDirectory) continue;
            found.put(row.name ,
                    DocumentsContract.buildDocumentUriUsingTree(folderUri , child.getKey()));
        }
        return found;
    }

    private static final class Row {
        final String name;
        final boolean isDirectory;

        Row(String name , boolean isDirectory) {
            this.name = name;
            this.isDirectory = isDirectory;
        }
    }

    /** By document id. */
    private Map<String, Row> queryChildren(DocumentFile folder) {
        var result = new HashMap<String, Row>();
        try {
            var uri = folder.getUri();
            var childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    uri , DocumentsContract.getDocumentId(uri));
            var columns = new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID ,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME ,
                    DocumentsContract.Document.COLUMN_MIME_TYPE};
            try (Cursor cursor = context.getContentResolver()
                    .query(childrenUri , columns , null , null , null)) {
                while (cursor != null && cursor.moveToNext()) {
                    var name = cursor.getString(1);
                    if (name == null) continue;
                    result.put(cursor.getString(0) , new Row(name ,
                            DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))));
                }
            }
        } catch (RuntimeException ignored) {
            // not a document of a tree: the names are then asked one by one
        }
        return result;
    }

    private static String documentIdOf(DocumentFile file) {
        try {
            return DocumentsContract.getDocumentId(file.getUri());
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
