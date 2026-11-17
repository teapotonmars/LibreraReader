package com.foobnix.work;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import com.foobnix.dao2.FileMeta;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.SafDocumentIdentity;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** A completed SAF directory listing, including provider revisions. */
final class SafDocuments {
    static final class Document {
        final String name;
        final Uri uri;
        final boolean directory;
        final Long size;
        final Long modified;

        Document(String name, Uri uri, boolean directory, Long size, Long modified) {
            this.name = name;
            this.uri = uri;
            this.directory = directory;
            this.size = size;
            this.modified = modified;
        }

        FileMeta book() {
            FileMeta book = new FileMeta(SafDocumentIdentity.canonical(uri).toString());
            book.setTitle(name);
            book.setPathTxt(name);
            book.setExt(ExtUtils.getFileExtension(name));
            book.setSize(size);
            book.setDate(modified);
            return book;
        }
    }

    static List<Document> list(Context context, Uri parent, BooleanSupplier stopped)
            throws IOException, InterruptedException {
        Uri children = ExtUtils.getChildUri(context, parent);
        if (children == null) throw new IOException("Cannot list SAF folder: " + parent);
        List<Document> documents = new ArrayList<>();
        try (Cursor cursor = SafFolderQuery.query(context.getContentResolver(), children, new String[]{
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED}, stopped)) {
            while (cursor.moveToNext()) {
                if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
                String name = cursor.getString(0);
                String id = cursor.getString(1);
                if (name == null || id == null) throw new IOException("Invalid document row in " + parent);
                if (com.foobnix.model.AppState.get().isSkipFolderWithNOMEDIA && ".nomedia".equals(name))
                    return java.util.Collections.emptyList();
                if (name.isEmpty() || name.startsWith(".")) continue;
                boolean directory = DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2));
                Long size = cursor.isNull(3) ? null : cursor.getLong(3);
                if (!directory && size != null && size <= 0) continue;
                documents.add(new Document(name, DocumentsContract.buildDocumentUriUsingTree(parent, id),
                        directory, size, cursor.isNull(4) ? null : cursor.getLong(4)));
            }
        }
        java.util.Map<Uri, String> names = new java.util.LinkedHashMap<>();
        for (Document document : documents) {
            names.put(document.uri, document.name);
        }
        com.foobnix.pdf.info.SafPathLabels.rememberChildren(context, parent, names);
        return documents;
    }
}
