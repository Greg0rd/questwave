package com.questwave.player.helpers.utils;

import android.content.Context;
import android.database.Cursor;
import android.provider.DocumentsContract;

import androidx.annotation.NonNull;
import androidx.documentfile.provider.DocumentFile;

import java.util.Collection;
import java.util.HashMap;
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

    @NonNull
    @Override
    public Map<String, DocumentFile> find(@NonNull DocumentFile folder ,
                                          @NonNull Collection<String> names) {
        var children = folder.listFiles();
        var namesById = queryNames(folder);
        var found = new HashMap<String, DocumentFile>();
        for (var child : children) {
            var id = documentIdOf(child);
            var name = id == null ? null : namesById.get(id);
            if (name == null) name = child.getName(); // the slow way, if the query gave nothing
            if (name != null && names.contains(name)) found.put(name , child);
        }
        return found;
    }

    private Map<String, String> queryNames(DocumentFile folder) {
        var result = new HashMap<String, String>();
        try {
            var uri = folder.getUri();
            var childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    uri , DocumentsContract.getDocumentId(uri));
            var columns = new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID ,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME};
            try (Cursor cursor = context.getContentResolver()
                    .query(childrenUri , columns , null , null , null)) {
                while (cursor != null && cursor.moveToNext()) {
                    result.put(cursor.getString(0) , cursor.getString(1));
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
