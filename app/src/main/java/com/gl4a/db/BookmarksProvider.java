package com.gl4a.db;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteQueryBuilder;
import android.net.Uri;
import android.provider.BaseColumns;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import android.util.Log;
import android.widget.Toast;

import com.gl4a.R;
import com.gl4a.BuildConfig;

import java.util.Locale;

public class BookmarksProvider extends ContentProvider {
    private static final String TAG = "BookmarksProvider";

    public interface Columns extends BaseColumns {
        Uri CONTENT_URI = Uri.parse(String.format(Locale.US,
                "content://%s/bookmarks", BuildConfig.APPLICATION_ID));

        String NAME = "name";
        String TYPE = "type";
        String URI = "uri";
        String EXTRA = "extra_data";
        String ORDER_ID = "order_id";
        String ACCOUNT = "account";
        // The user's, group's or project's ID and avatar address, for its picture (#265)
        String OBJECT_ID = "object_id";
        String AVATAR_URL = "avatar_url";
        // An issue's, merge request's, epic's or commit's author, for their picture (#379):
        // the ID is 0 until known, AUTHOR_NONE once GitLab had none to give (BookmarkAuthors),
        // AUTHOR_GIT for a commit's git author GitLab links to no account
        String AUTHOR_ID = "author_id";
        String AUTHOR_USERNAME = "author_username";
        String AUTHOR_NAME = "author_name";
        String AUTHOR_AVATAR_URL = "author_avatar_url";

        /** Asked once, and GitLab gave no author (not found, no access): not asked again. */
        long AUTHOR_NONE = -1;
        /**
         * A commit's git author, GitLab linking the commit to no account (#379): the username
         * column holds git's email and the name column git's name, as a commit's user() does.
         * A build before it reads it as AUTHOR_NONE.
         */
        long AUTHOR_GIT = -2;

        int TYPE_USER = 0;
        int TYPE_REPO = 1;
        // More kinds (#263); see BookmarkActions
        int TYPE_GROUP = 2;
        int TYPE_ISSUE = 3;
        int TYPE_MERGE_REQUEST = 4;
        int TYPE_COMMIT = 5;
        int TYPE_SNIPPET = 6;
        int TYPE_EPIC = 7;
        // A project's or group's milestone (#157); kinds are numbers, so no schema change
        int TYPE_MILESTONE = 8;
        // A pipeline and a job (#171)
        int TYPE_PIPELINE = 9;
        int TYPE_JOB = 10;
    }

    /**
     * A bookmarked issue's, merge request's, epic's or commit's author as stored with it
     * (#379): whose picture its row shows, a commit's git author ({@link #git}), or
     * {@link #NONE}, GitLab having none to give.
     */
    public static final class Author {
        /** Asked for, and GitLab gave none: the row keeps its type's icon, never asked again. */
        public static final Author NONE = new Author(Columns.AUTHOR_NONE, null, null, null);

        public final long id;
        @Nullable public final String username;
        @Nullable public final String name;
        @Nullable public final String avatarUrl;

        public Author(long id, @Nullable String username, @Nullable String name,
                @Nullable String avatarUrl) {
            this.id = id;
            this.username = username;
            this.name = name;
            this.avatarUrl = avatarUrl;
        }

        /** {@code user} as an author; null for no user, or one without an ID (not known). */
        @Nullable
        public static Author of(@Nullable com.gl4a.gitlab.model.GitLabUser user) {
            if (user == null || user.id() <= 0) return null;
            return new Author(user.id(), user.login(), user.name(), user.avatarUrl());
        }

        /**
         * A commit's author, from the commit as its page has it: the account GitLab links it
         * to, else its git author by name and email; null with neither.
         */
        @Nullable
        public static Author ofCommit(@Nullable com.gl4a.gitlab.model.GitLabCommit commit) {
            if (commit == null) return null;
            Author linked = of(commit.authorUser);
            return linked != null ? linked : git(commit.authorName, commit.authorEmail);
        }

        /**
         * A commit's git author GitLab links to no account (#379), shown as every git author
         * is (AvatarHandler.assignGitAuthorAvatar: the account linked to the email once known,
         * else Gravatar, else initials); null with neither a name nor an email.
         * <p>
         * The email is kept for the Gravatar, as commit rows show it, in the bookmarks
         * database, which is part of the device backup. It is never logged: no code that
         * stores, fills or shows a bookmark's author writes it to the log or the debug log.
         */
        @Nullable
        public static Author git(@Nullable String name, @Nullable String email) {
            boolean noName = name == null || name.trim().isEmpty();
            boolean noEmail = email == null || email.trim().isEmpty();
            if (noName && noEmail) return null;
            return new Author(Columns.AUTHOR_GIT, noEmail ? null : email.trim(),
                    noName ? null : name.trim(), null);
        }

        /** The author stored in the cursor's row; null while not known yet. */
        @Nullable
        public static Author from(Cursor cursor) {
            return from(cursor, columns(cursor));
        }

        /** The cursor's author columns, for {@link #from(Cursor, int[])}: look them up once. */
        public static int[] columns(Cursor cursor) {
            return new int[] {
                    cursor.getColumnIndexOrThrow(Columns.AUTHOR_ID),
                    cursor.getColumnIndexOrThrow(Columns.AUTHOR_USERNAME),
                    cursor.getColumnIndexOrThrow(Columns.AUTHOR_NAME),
                    cursor.getColumnIndexOrThrow(Columns.AUTHOR_AVATAR_URL) };
        }

        /** The author in the cursor's row, by the columns from {@link #columns}. */
        @Nullable
        public static Author from(Cursor cursor, int[] columns) {
            long id = cursor.getLong(columns[0]);
            if (id == 0) return null;
            if (id == Columns.AUTHOR_GIT) {
                return new Author(id, cursor.getString(columns[1]),
                        cursor.getString(columns[2]), null);
            }
            if (id < 0) return NONE;
            return new Author(id, cursor.getString(columns[1]), cursor.getString(columns[2]),
                    cursor.getString(columns[3]));
        }

        /** Whether there's someone to show: a known author or git author, not {@link #NONE}. */
        public boolean isKnown() {
            return id > 0 || isGit();
        }

        /** A commit's git author GitLab links to no account: {@link #username} is the email. */
        public boolean isGit() {
            return id == Columns.AUTHOR_GIT;
        }

        void putInto(ContentValues cv) {
            cv.put(Columns.AUTHOR_ID, id);
            cv.put(Columns.AUTHOR_USERNAME, username);
            cv.put(Columns.AUTHOR_NAME, name);
            cv.put(Columns.AUTHOR_AVATAR_URL, avatarUrl);
        }
    }

    /** Stores a bookmark's author once found, or {@link Author#NONE} (#379). */
    public static void setAuthor(Context context, long bookmarkId, Author author) {
        ContentValues cv = new ContentValues();
        author.putInto(cv);
        context.getContentResolver().update(
                ContentUris.withAppendedId(Columns.CONTENT_URI, bookmarkId), cv, null, null);
    }

    /**
     * {@link #setAuthor} for each of {@code authors} (bookmark ID to author), the bookmark
     * list told once for them all rather than once a bookmark (#379).
     */
    public static void setAuthors(Context context, java.util.Map<Long, Author> authors) {
        if (authors.isEmpty()) return;
        android.content.ContentResolver resolver = context.getContentResolver();
        boolean changed = false;
        for (java.util.Map.Entry<Long, Author> e : authors.entrySet()) {
            ContentValues cv = new ContentValues();
            e.getValue().putInto(cv);
            Uri uri = ContentUris.withAppendedId(Columns.CONTENT_URI, e.getKey()).buildUpon()
                    .appendQueryParameter(QUIET, "1").build();
            if (resolver.update(uri, cv, null, null) > 0) changed = true;
        }
        if (changed) resolver.notifyChange(Columns.CONTENT_URI, null);
    }

    /** An update's query parameter: the caller tells the list itself, once (setAuthors). */
    private static final String QUIET = "quiet";

    private static final int MATCH_ALL = 0;
    private static final int MATCH_ID = 1;

    private static final UriMatcher
            sURIMatcher = new UriMatcher(UriMatcher.NO_MATCH);

    static {
        sURIMatcher.addURI(BuildConfig.APPLICATION_ID, "bookmarks", MATCH_ALL);
        sURIMatcher.addURI(BuildConfig.APPLICATION_ID, "bookmarks/#", MATCH_ID);
    }

    private DbHelper mDbHelper;

    // url must be resolvable by BrowseFilter!
    public static void saveBookmark(Context context, String name, int type, String url,
            String extraData, boolean showToast) {
        saveBookmark(context, name, type, url, extraData, 0, null, showToast);
    }

    /** @param objectId the user's, group's or project's ID for its picture; 0 if none */
    public static void saveBookmark(Context context, String name, int type, String url,
            String extraData, long objectId, String avatarUrl, boolean showToast) {
        saveBookmark(context, name, type, url, extraData, objectId, avatarUrl, null, showToast);
    }

    /**
     * @param author an issue's, merge request's, epic's or commit's author, from its page
     *               (#379); null:
     *               not known, asked for once when the list is shown
     */
    public static void saveBookmark(Context context, String name, int type, String url,
            String extraData, long objectId, String avatarUrl, @Nullable Author author,
            boolean showToast) {
        ContentResolver cr = context.getContentResolver();
        String account = com.gl4a.Gl4Application.get().getAuthLogin();

        ContentValues cv = new ContentValues();
        cv.put(BookmarksProvider.Columns.NAME, name);
        cv.put(BookmarksProvider.Columns.TYPE, type);
        cv.put(BookmarksProvider.Columns.URI, url);
        cv.put(BookmarksProvider.Columns.EXTRA, extraData);
        cv.put(BookmarksProvider.Columns.ORDER_ID, getNextOrderId(cr));
        cv.put(BookmarksProvider.Columns.ACCOUNT, account != null ? account : "");
        cv.put(BookmarksProvider.Columns.OBJECT_ID, objectId);
        cv.put(BookmarksProvider.Columns.AVATAR_URL, avatarUrl);
        if (author != null) {
            author.putInto(cv);
        }

        if (cr.insert(BookmarksProvider.Columns.CONTENT_URI, cv) != null && showToast) {
            Toast.makeText(context, R.string.bookmark_saved, Toast.LENGTH_LONG).show();
        }
    }

    private static int getNextOrderId(ContentResolver cr) {
        Cursor query = cr.query(Columns.CONTENT_URI,
                new String[] { "COUNT(*)" },
                null, null, null);

        int orderId = 0;
        if (query != null) {
            if (query.moveToFirst()) {
                orderId = query.getInt(0);
            }
            query.close();
        }
        return orderId;
    }

    public static void removeBookmark(Context context, String url) {
        String account = com.gl4a.Gl4Application.get().getAuthLogin();
        int removedRows = context.getContentResolver().delete(Columns.CONTENT_URI,
                Columns.URI + " = ? AND " + Columns.ACCOUNT + " = ?",
                new String[] { url, account != null ? account : "" });
        if (removedRows > 0) {
            Toast.makeText(context, R.string.bookmark_removed, Toast.LENGTH_SHORT).show();
        }
    }

    public static boolean hasBookmarked(Context context, String url) {
        String account = com.gl4a.Gl4Application.get().getAuthLogin();
        Cursor cursor = context.getContentResolver().query(Columns.CONTENT_URI,
                new String[] { Columns._ID },
                Columns.URI + " = ? AND " + Columns.ACCOUNT + " = ?",
                new String[] { url, account != null ? account : "" },
                null);

        boolean hasBookmarked = false;
        if (cursor != null) {
            hasBookmarked = cursor.getCount() > 0;
            cursor.close();
        }
        return hasBookmarked;
    }

    public static void reorderBookmark(Context context, long id, int orderId) {
        ContentValues cv = new ContentValues();
        cv.put(Columns.ORDER_ID, orderId);
        Uri uri = ContentUris.withAppendedId(Columns.CONTENT_URI, id);
        context.getContentResolver().update(uri, cv, null, null);
    }

    @Override
    public boolean onCreate() {
        mDbHelper = new DbHelper(getContext());
        return true;
    }

    @Override
    public Cursor query(@NonNull Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        SQLiteQueryBuilder qb = new SQLiteQueryBuilder();
        int match = sURIMatcher.match(uri);

        qb.setTables(DbHelper.BOOKMARKS_TABLE);

        switch (match) {
            case MATCH_ALL:
                break;
            case MATCH_ID:
                qb.appendWhere(Columns._ID + " = " + uri.getLastPathSegment());
                break;
            default:
                Log.e(TAG, "query: invalid request: " + uri);
                return null;
        }

        if (sortOrder == null) {
            sortOrder = Columns.TYPE + " asc";
        }

        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        Cursor ret = qb.query(db, projection, selection, selectionArgs, null, null, sortOrder);

        ret.setNotificationUri(getContext().getContentResolver(), uri);

        return ret;
    }

    @Override
    public String getType(@NonNull Uri uri) {
        return null;
    }

    @Override
    public Uri insert(@NonNull Uri uri, ContentValues values) {
        if (sURIMatcher.match(uri) != MATCH_ALL) {
            return null;
        }

        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        long rowID = db.insert(DbHelper.BOOKMARKS_TABLE, null, values);
        if (rowID <= 0) {
            return null;
        }

        getContext().getContentResolver().notifyChange(Columns.CONTENT_URI, null);

        return ContentUris.withAppendedId(Columns.CONTENT_URI, rowID);
    }

    @Override
    public int update(@NonNull Uri uri, ContentValues values, String selection,
            String[] selectionArgs) {
        int count;
        int match = sURIMatcher.match(uri);
        SQLiteDatabase db = mDbHelper.getWritableDatabase();

        switch (match) {
            case MATCH_ALL:
                count = db.update(DbHelper.BOOKMARKS_TABLE, values, selection, selectionArgs);
                break;
            case MATCH_ID:
                if (selection != null || selectionArgs != null) {
                    throw new UnsupportedOperationException(
                            "Cannot update URI " + uri + " with a where clause");
                }
                count = db.update(DbHelper.BOOKMARKS_TABLE, values, Columns._ID + " = ?",
                        new String[] { uri.getLastPathSegment() });
                break;
            default:
                throw new UnsupportedOperationException("Cannot update that URI: " + uri);
        }

        if (count > 0 && uri.getQueryParameter(QUIET) == null) {
            getContext().getContentResolver().notifyChange(Columns.CONTENT_URI, null);
        }

        return count;
    }

    @Override
    public int delete(@NonNull Uri uri, String selection, String[] selectionArgs) {
        int match = sURIMatcher.match(uri);
        SQLiteDatabase db = mDbHelper.getWritableDatabase();

        switch (match) {
            case MATCH_ALL:
                break;
            case MATCH_ID:
                if (selection != null || selectionArgs != null) {
                    throw new UnsupportedOperationException(
                            "Cannot delete URI " + uri + " with a where clause");
                }
                selection = Columns._ID + " = ?";
                selectionArgs = new String[] { uri.getLastPathSegment() };
                break;
            default:
                throw new UnsupportedOperationException("Cannot delete the URI " + uri);
        }

        int count = db.delete(DbHelper.BOOKMARKS_TABLE, selection, selectionArgs);

        if (count > 0) {
            getContext().getContentResolver().notifyChange(Columns.CONTENT_URI, null);
        }

        return count;
    }
}
