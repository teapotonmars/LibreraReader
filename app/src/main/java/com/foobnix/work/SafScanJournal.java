package com.foobnix.work;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** A completed directory is one transaction. Replaying its children restores the traversal
 * queue, books and sidecars even if the process died before publishing any of them. */
final class SafScanJournal implements SafDiscovery.DirectoryListing {
    static final class Store extends SQLiteOpenHelper {
        Store(Context context, File file) {
            super(context, file.getAbsolutePath(), null, 1);
            setWriteAheadLoggingEnabled(true);
        }

        @Override public void onConfigure(SQLiteDatabase db) {
            db.setForeignKeyConstraintsEnabled(true);
        }

        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE scan (id TEXT PRIMARY KEY NOT NULL)");
            db.execSQL("CREATE TABLE entry (scan TEXT NOT NULL REFERENCES scan(id) ON DELETE CASCADE,"
                    + " parent TEXT NOT NULL, position INTEGER NOT NULL, name TEXT, uri TEXT,"
                    + " directory INTEGER, size INTEGER, modified INTEGER, PRIMARY KEY(scan,parent,position))");
        }

        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            throw new IllegalStateException("Unexpected scan journal version " + oldVersion);
        }
    }

    private static Store store;
    private final SQLiteDatabase db;
    private final String scan;
    private final SafDiscovery.DirectoryListing live;

    static synchronized SafScanJournal open(Context context, String scan) {
        if (store == null) {
            store = new Store(context.getApplicationContext(),
                    new File(context.getNoBackupFilesDir(), "saf-scan-progress.db"));
        }
        return new SafScanJournal(store, scan, (folder, stopped) -> SafDocuments.list(context, folder, stopped));
    }

    // The caller owns the scan generation while switching to a new work request.
    SafScanJournal(Store store, String scan, SafDiscovery.DirectoryListing live) {
        this.scan = scan;
        this.live = live;
        db = store.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("scan", "id<>?", new String[]{scan});
            db.execSQL("INSERT OR IGNORE INTO scan(id) VALUES (?)", new Object[]{scan});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void finish() {
        db.delete("scan", "id=?", new String[]{scan});
    }

    @Override public List<SafDocuments.Document> list(Uri folder, BooleanSupplier stopped)
            throws IOException, InterruptedException {
        if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
        String[] key = {scan, folder.toString()};
        List<SafDocuments.Document> saved = read(key);
        if (saved != null) return saved;
        List<SafDocuments.Document> children = live.list(folder, stopped);
        db.beginTransaction();
        try {
            if (stopped.getAsBoolean() || DatabaseUtils.longForQuery(db,
                    "SELECT COUNT(*) FROM scan WHERE id=?", new String[]{scan}) == 0)
                throw new IOException("SAF scan replaced");
            // Two overlapping listings can finish together. Keep the first complete observation.
            saved = read(key);
            if (saved == null) {
                try (SQLiteStatement row = db.compileStatement(
                        "INSERT INTO entry(scan,parent,position,name,uri,directory,size,modified) VALUES(?,?,?,?,?,?,?,?)")) {
                    row.bindString(1, scan);
                    row.bindString(2, key[1]);
                    if (children.isEmpty()) {
                        // Distinguish a confirmed empty folder from one we still need to query.
                        row.bindLong(3, 0);
                        row.executeInsert();
                    }
                    for (int i = 0; i < children.size(); i++) {
                        if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
                        SafDocuments.Document child = children.get(i);
                        row.bindLong(3, i);
                        row.bindString(4, child.name);
                        row.bindString(5, child.uri.toString());
                        row.bindLong(6, child.directory ? 1 : 0);
                        if (child.size == null) row.bindNull(7); else row.bindLong(7, child.size);
                        if (child.modified == null) row.bindNull(8); else row.bindLong(8, child.modified);
                        row.executeInsert();
                    }
                }
            }
            db.setTransactionSuccessful();
            return saved == null ? children : saved;
        } finally {
            db.endTransaction();
        }
    }

    private List<SafDocuments.Document> read(String[] key) {
        try (Cursor rows = db.rawQuery("SELECT name,uri,directory,size,modified FROM entry"
                + " WHERE scan=? AND parent=? ORDER BY position", key)) {
            if (!rows.moveToFirst()) return null;
            List<SafDocuments.Document> result = new ArrayList<>();
            if (!rows.isNull(1)) {
                do {
                    result.add(new SafDocuments.Document(rows.getString(0), Uri.parse(rows.getString(1)),
                            rows.getInt(2) != 0, rows.isNull(3) ? null : rows.getLong(3),
                            rows.isNull(4) ? null : rows.getLong(4)));
                } while (rows.moveToNext());
            }
            return result;
        }
    }
}
