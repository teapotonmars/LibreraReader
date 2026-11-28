package com.foobnix.dao2;

import android.content.Context;
import android.util.Log;

import com.foobnix.ext.PageEstimate;

import org.greenrobot.greendao.database.Database;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class DatabaseUpgradeHelper extends DaoMaster.OpenHelper {

    public DatabaseUpgradeHelper(Context context, String name) {
        super(context, name);
    }

    @Override
    public void onUpgrade(Database db, int oldVersion, int newVersion) {
        Log.d("greenDAO", "Upgrading schema from version " + oldVersion + " to " + newVersion);
        // Earlier SAF builds used versions 11 and 12 for scan state, before adopting
        // upstream's page estimates. Only those databases still need the page migration.
        if ((oldVersion == 11 || oldVersion == 12) && newVersion >= 13) {
            try (android.database.Cursor tables = db.rawQuery(
                    "SELECT 1 FROM sqlite_master WHERE type='table' AND name='SCAN_MEMBERSHIP'", null)) {
                if (tables.moveToFirst()) new MigrationV11().runMigration(db);
            }
        }
        List<Migration> migrations = getMigrations();

        for (Migration migration : migrations) {
            if (oldVersion < migration.getVersion() && migration.getVersion() <= newVersion) {
                migration.runMigration(db);
                Log.d("greenDAO", "Upgrading schema run " + migration.getVersion());
            }
        }
    }



    private List<Migration> getMigrations() {
        List<Migration> migrations = new ArrayList<Migration>();
        migrations.add(new MigrationV3());
        migrations.add(new MigrationV4());
        migrations.add(new MigrationV5());
        migrations.add(new MigrationV6());
        migrations.add(new MigrationV7());
        migrations.add(new MigrationV8());
        migrations.add(new MigrationV9());
        migrations.add(new MigrationV10());
        migrations.add(new MigrationV11());
        migrations.add(new MigrationV13());
        migrations.add(new MigrationV14());

        Comparator<Migration> migrationComparator = new Comparator<Migration>() {
            @Override
            public int compare(Migration m1, Migration m2) {
                return m1.getVersion().compareTo(m2.getVersion());
            }
        };
        Collections.sort(migrations, migrationComparator);

        return migrations;
    }


    private static class MigrationV3 implements Migration {

        @Override
        public Integer getVersion() {
            return 3;
        }

        @Override
        public void runMigration(Database db) {
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.Lang.columnName + " TEXT");

        }
    }

    private static class MigrationV4 implements Migration {

        @Override
        public Integer getVersion() {
            return 4;
        }

        @Override
        public void runMigration(Database db) {
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.Tag.columnName + " TEXT");
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.Pages.columnName + " INTEGER");
        }
    }

    private static class MigrationV5 implements Migration {

        @Override
        public Integer getVersion() {
            return 5;
        }

        @Override
        public void runMigration(Database db) {
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.Keyword.columnName + " TEXT");
        }
    }

    private static class MigrationV6 implements Migration {

        @Override
        public Integer getVersion() {
            return 6;
        }

        @Override
        public void runMigration(Database db) {
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.Year.columnName + " INTEGER");
        }
    }

    private static class MigrationV7 implements Migration {

        @Override
        public Integer getVersion() {
            return 7;
        }

        @Override
        public void runMigration(Database db) {
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.State.columnName + " INTEGER");
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.Publisher.columnName + " TEXT");
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.Isbn.columnName + " TEXT");
        }
    }

    private static class MigrationV8 implements Migration {

        @Override
        public Integer getVersion() {
            return 8;
        }

        @Override
        public void runMigration(Database db) {
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.ParentPath.columnName + " TEXT");
        }
    }

        private static class MigrationV9 implements Migration {

        @Override
        public Integer getVersion() {
            return 9;
        }

        @Override
        public void runMigration(Database db) {
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.FilesCount.columnName + " INTEGER");
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.ReadCount.columnName + " INTEGER");
        }
    }

    private static class MigrationV10 implements Migration {

        @Override
        public Integer getVersion() {
            return 10;
        }

        @Override
        public void runMigration(Database db) {
            db.execSQL("ALTER TABLE " + FileMetaDao.TABLENAME + " ADD COLUMN " + FileMetaDao.Properties.PubDate.columnName + " TEXT");
            // Books already read keep their year, padded to four figures so it sorts as text.
            db.execSQL("UPDATE " + FileMetaDao.TABLENAME + " SET " + FileMetaDao.Properties.PubDate.columnName +
                       " = substr('0000' || " + FileMetaDao.Properties.Year.columnName + ", -4, 4) WHERE " +
                       FileMetaDao.Properties.Year.columnName + " IS NOT NULL");
        }
    }

    private static class MigrationV11 implements Migration {

        @Override
        public Integer getVersion() {
            return 11;
        }

        /**
         * A reflowable book kept the pages of its layout when it was opened - as many as its font
         * made it - where the others have none. They are let go, and the books are given the
         * standard pages of their text instead (FileMetaCore.estimateMissingPages), so that the
         * books are sorted by one measure.
         */
        @Override
        public void runMigration(Database db) {
            String path = "lower(" + FileMetaDao.Properties.Path.columnName + ")";
            StringBuilder where = new StringBuilder();
            StringBuilder children = new StringBuilder();
            for (String format : PageEstimate.FORMATS) {
                if (where.length() > 0) {
                    where.append(" OR ");
                    children.append(",");
                }
                where.append(path).append(" LIKE '%.").append(format).append("' OR ")
                     .append(path).append(" LIKE '%.").append(format).append(".zip'");
                children.append("'").append(format).append("'");
            }
            // A zip of another name, with such a book inside
            where.append(" OR (").append(path).append(" LIKE '%.zip' AND lower(").append(FileMetaDao.Properties.Child.columnName)
                 .append(") IN (").append(children).append("))");
            db.execSQL("UPDATE " + FileMetaDao.TABLENAME + " SET " + FileMetaDao.Properties.Pages.columnName + " = NULL WHERE " + where);
        }
    }

    private static class MigrationV13 implements Migration {
        @Override public Integer getVersion() { return 13; }
        @Override public void runMigration(Database db) { ScanTables.create(db); }
    }

    private static class MigrationV14 implements Migration {
        @Override public Integer getVersion() { return 14; }
        @Override public void runMigration(Database db) {
            try (android.database.Cursor columns = db.rawQuery("PRAGMA table_info(FILE_META)", null)) {
                while (columns.moveToNext()) {
                    if ("SAF_SIDECAR_REVISION".equals(columns.getString(1))) return;
                }
            }
            db.execSQL("ALTER TABLE FILE_META ADD COLUMN SAF_SIDECAR_REVISION TEXT");
        }
    }

    private interface Migration {
        Integer getVersion();

        void runMigration(Database db);
    }
}