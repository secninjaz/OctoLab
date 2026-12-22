package com.gl4a.db;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.net.URISyntaxException;

public class DbHelper extends SQLiteOpenHelper {
    private static final String DATABASE_NAME = "gl4adb.db";
    // Pre-GitLab-port name, still the live file on upgrading installs.
    private static final String LEGACY_DATABASE_NAME = "gh4adb.db";
    private static final int DATABASE_VERSION = 8;

    static final String BOOKMARKS_TABLE = "bookmarks";
    static final String SUGGESTIONS_TABLE = "suggestions";

    public DbHelper(Context context) {
        super(context, migrateLegacyDatabaseIfNeeded(context), null, DATABASE_VERSION);
    }

    /**
     * One-time migration for installs upgrading from a version that used the old
     * "gh4adb.db" file name — renames the file (and its WAL/SHM/journal sidecars,
     * if present) in place rather than opening it under a new name, so bookmarks
     * and suggestion history survive the rename.
     */
    private static String migrateLegacyDatabaseIfNeeded(Context context) {
        java.io.File newDb = context.getDatabasePath(DATABASE_NAME);
        if (!newDb.exists()) {
            java.io.File oldDb = context.getDatabasePath(LEGACY_DATABASE_NAME);
            if (oldDb.exists()) {
                oldDb.renameTo(newDb);
                for (String suffix : new String[] { "-wal", "-shm", "-journal" }) {
                    java.io.File oldSidecar = new java.io.File(oldDb.getPath() + suffix);
                    if (oldSidecar.exists()) {
                        oldSidecar.renameTo(new java.io.File(newDb.getPath() + suffix));
                    }
                }
            }
        }
        return DATABASE_NAME;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        createBookmarksTable(db, BOOKMARKS_TABLE);
        createSuggestionsTable(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            createSuggestionsTable(db);
        }
        if (oldVersion < 3) {
            updateBookmarkUris(db);
        }
        if (oldVersion < 4) {
            addBookmarksOrderIdColumn(db);
        }
        if (oldVersion < 5) {
            addBookmarksAccountColumn(db);
        }
        if (oldVersion >= 2 && oldVersion < 6) {
            addSuggestionsAccountColumn(db);
        }
        if (oldVersion < 7) {
            addBookmarksAvatarColumns(db);
        }
        if (oldVersion < 8) {
            addBookmarksAuthorColumns(db);
        }
    }

    /**
     * A database a newer build made, opened by this one (a test build or an older release
     * installed over it): its data kept as it is. Every version so far only adds columns with
     * defaults (or tables), which this build's code doesn't read and its inserts leave at
     * their defaults, so the bookmarks and suggestions stay usable. Android's default throws,
     * and every screen reading bookmarks would crash (#379).
     * <p>
     * Android then marks the database as this build's version, so the newer build runs its
     * upgrade steps after this version again when it's back: each must check what's already
     * there (hasColumn), as the steps from version 7 on do. Only builds from this one on have this; an older build installed
     * over a version 8 database still has Android's default.
     */
    @Override
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Nothing to undo: the newer columns stay for when the newer build is back
    }

    private void createBookmarksTable(SQLiteDatabase db, String tableName) {
        db.execSQL("create table " + tableName + " ("
                + "_id integer primary key autoincrement, "
                + "name text not null, "
                + "type integer not null, "
                + "uri text not null, "
                + "extra_data text, "
                + "order_id integer not null, "
                + "account text not null default '', "
                + "object_id integer not null default 0, "
                + "avatar_url text, "
                + "author_id integer not null default 0, "
                + "author_username text, "
                + "author_name text, "
                + "author_avatar_url text);");
    }

    /**
     * A bookmarked issue's, merge request's or epic's author, for their picture in the list
     * (#379). Old bookmarks have none (0) until it's asked for once (BookmarkAuthors).
     */
    private void addBookmarksAuthorColumns(SQLiteDatabase db) {
        // An earlier step of the same upgrade may have rebuilt the table with them already
        if (!hasColumn(db, BOOKMARKS_TABLE, "author_id")) {
            db.execSQL("ALTER TABLE " + BOOKMARKS_TABLE
                    + " ADD COLUMN author_id integer not null default 0;");
        }
        for (String column : new String[] {
                "author_username", "author_name", "author_avatar_url" }) {
            if (!hasColumn(db, BOOKMARKS_TABLE, column)) {
                db.execSQL("ALTER TABLE " + BOOKMARKS_TABLE + " ADD COLUMN " + column
                        + " text;");
            }
        }
    }

    /** What a bookmarked user's, group's or project's picture is found by (#265). */
    private void addBookmarksAvatarColumns(SQLiteDatabase db) {
        // An earlier step of the same upgrade may have rebuilt the table with them already
        if (!hasColumn(db, BOOKMARKS_TABLE, "object_id")) {
            db.execSQL("ALTER TABLE " + BOOKMARKS_TABLE
                    + " ADD COLUMN object_id integer not null default 0;");
        }
        if (!hasColumn(db, BOOKMARKS_TABLE, "avatar_url")) {
            db.execSQL("ALTER TABLE " + BOOKMARKS_TABLE + " ADD COLUMN avatar_url text;");
        }
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        try {
            while (c.moveToNext()) {
                if (column.equals(c.getString(c.getColumnIndexOrThrow("name")))) {
                    return true;
                }
            }
            return false;
        } finally {
            c.close();
        }
    }

    private void addBookmarksAccountColumn(SQLiteDatabase db) {
        // An earlier step of the same upgrade (the order column's, from version 3) rebuilds the
        // table with it already, as for the other columns
        if (!hasColumn(db, BOOKMARKS_TABLE, "account")) {
            db.execSQL("ALTER TABLE " + BOOKMARKS_TABLE
                    + " ADD COLUMN account text not null default '';");
        }
    }

    private void createSuggestionsTable(SQLiteDatabase db) {
        db.execSQL("create table " + SUGGESTIONS_TABLE + " ("
                + "_id integer primary key autoincrement, "
                + "type integer not null, "
                + "suggestion text, "
                + "date long, "
                + "account text not null default '', "
                + "unique (account, type, suggestion) on conflict replace);");
    }

    /**
     * Suggestions per account, like bookmarks (#237). The unique key changes too, so the table
     * is rebuilt; existing history goes to the account active during the upgrade.
     */
    private void addSuggestionsAccountColumn(SQLiteDatabase db) {
        String account = com.gl4a.Gl4Application.get().getAuthLogin();
        db.execSQL("ALTER TABLE " + SUGGESTIONS_TABLE + " RENAME TO suggestions_old;");
        createSuggestionsTable(db);
        db.execSQL("INSERT INTO " + SUGGESTIONS_TABLE + " (type, suggestion, date, account) "
                + "SELECT type, suggestion, date, ? FROM suggestions_old;",
                new Object[] { account != null ? account : "" });
        db.execSQL("DROP TABLE suggestions_old;");
    }

    private void updateBookmarkUris(SQLiteDatabase db) {
        Cursor c = db.query(BOOKMARKS_TABLE, new String[] { "_id", "uri", "extra_data" },
                null, null, null, null, null);
        if (c == null) {
            return;
        }
        try {
            ContentValues cv = new ContentValues();
            final String[] userExtras = new String[] { "USER_LOGIN", "login" };
            final String[] repoOwnerExtras = new String[] { "REPO_OWNER", "owner" };
            final String[] repoNameExtras = new String[] { "REPO_NAME", "repo" };

            while (c.moveToNext()) {
                long id = c.getLong(0);
                String intentUri = c.getString(1);
                try {
                    Intent intent = Intent.parseUri(intentUri, 0);
                    String activity = intent.getComponent().getClassName();
                    String url = null;

                    if ("com.gh4a.activities.UserActivity".equals(activity)) {
                        String user = resolveExtra(intent, userExtras);
                        if (user != null) {
                            url = "https://github.com/" + user;
                        }
                    } else if ("com.gh4a.activities.RepositoryActivity".equals(activity)) {
                        String repoOwner = resolveExtra(intent, repoOwnerExtras);
                        String repoName = resolveExtra(intent, repoNameExtras);
                        if (repoOwner != null && repoName != null) {
                            url = "https://github.com/" + repoOwner + "/" + repoName;
                        }
                        String ref = c.getString(2);
                        if (ref != null) {
                            url += "/tree/" + ref;
                        }
                    }
                    if (url != null) {
                        cv.put("uri", url);
                        db.update(BOOKMARKS_TABLE, cv, "_id = ?", new String[]{Long.toString(id)});
                    }
                } catch (URISyntaxException e) {
                    // ignore
                }
            }
        } finally {
            c.close();
        }
    }

    private void addBookmarksOrderIdColumn(SQLiteDatabase db) {
        String tempName = "temp_bookmarks";
        createBookmarksTable(db, tempName);
        db.execSQL("INSERT INTO temp_bookmarks (_id, name, type, uri, extra_data, order_id) " +
                "SELECT _id, name, type, uri, extra_data, " +
                "(SELECT COUNT(*) - 1 FROM " + BOOKMARKS_TABLE + " b WHERE a._id >= b._id) " +
                "FROM " + BOOKMARKS_TABLE + " a;");
        db.execSQL("DROP TABLE " + BOOKMARKS_TABLE + ";");
        db.execSQL("ALTER TABLE " + tempName + " RENAME TO " + BOOKMARKS_TABLE + ";");
    }

    private String resolveExtra(Intent intent, String[] names) {
        for (String name : names) {
            if (intent.hasExtra(name)) {
                return intent.getStringExtra(name);
            }
        }
        return null;
    }
}
