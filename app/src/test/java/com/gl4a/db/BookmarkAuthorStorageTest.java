package com.gl4a.db;

import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.gl4a.BuildConfig;
import com.gl4a.Gl4Application;
import com.gl4a.db.BookmarksProvider.Author;
import com.gl4a.db.BookmarksProvider.Columns;
import com.gl4a.gitlab.model.GitLabUser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * A bookmark's author (#379): saved with it and read back, a bookmark without one still saved
 * and read as before, "none" kept as such, and bookmarks saved by an older version (database
 * version 7, without the author's columns) still load after the upgrade, without an author.
 */
@RunWith(RobolectricTestRunner.class)
public class BookmarkAuthorStorageTest {

    private Context mContext;

    @Before
    public void setUp() throws Exception {
        mContext = RuntimeEnvironment.getApplication();
        Gl4Application app = new Gl4Application() {
            @Override
            public String getAuthLogin() {
                return "alice@example";
            }
        };
        java.lang.reflect.Method attach =
                ContextWrapper.class.getDeclaredMethod("attachBaseContext", Context.class);
        attach.setAccessible(true);
        attach.invoke(app, mContext);
        setAppInstance(app);
    }

    @After
    public void tearDown() throws Exception {
        setAppInstance(null);
    }

    private static void setAppInstance(Gl4Application app) throws Exception {
        java.lang.reflect.Field instance = Gl4Application.class.getDeclaredField("sInstance");
        instance.setAccessible(true);
        instance.set(null, app);
    }

    private void provider() {
        Robolectric.setupContentProvider(BookmarksProvider.class, BuildConfig.APPLICATION_ID);
    }

    private Cursor row(String url) {
        Cursor cursor = mContext.getContentResolver().query(Columns.CONTENT_URI, null,
                Columns.URI + " = ?", new String[] { url }, null);
        assertNotNull(cursor);
        assertTrue(cursor.moveToFirst());
        return cursor;
    }

    @Test
    public void withAuthor_roundTrips() {
        provider();
        GitLabUser user = GitLabUser.create("alice", 42);
        user.name = "Alice";
        user.avatarUrl = "https://gitlab.example.com/uploads/alice.png";
        String url = "https://gitlab.example.com/group/project/-/issues/12";
        BookmarksProvider.saveBookmark(mContext, "Fix it", Columns.TYPE_ISSUE, url,
                "group/project#12", 0, null, Author.of(user), false);

        Cursor cursor = row(url);
        Author author = Author.from(cursor);
        assertNotNull(author);
        assertTrue(author.isKnown());
        assertEquals(42, author.id);
        assertEquals("alice", author.username);
        assertEquals("Alice", author.name);
        assertEquals("https://gitlab.example.com/uploads/alice.png", author.avatarUrl);
        // The rest as before
        assertEquals("Fix it", cursor.getString(cursor.getColumnIndexOrThrow(Columns.NAME)));
        assertEquals("group/project#12",
                cursor.getString(cursor.getColumnIndexOrThrow(Columns.EXTRA)));
        assertEquals("alice@example",
                cursor.getString(cursor.getColumnIndexOrThrow(Columns.ACCOUNT)));
        cursor.close();
    }

    @Test
    public void withoutAuthor_roundTrips_asNotKnownYet() {
        provider();
        String url = "https://gitlab.example.com/group/project/-/merge_requests/3";
        // As every screen saved bookmarks before (#263)
        BookmarksProvider.saveBookmark(mContext, "An MR", Columns.TYPE_MERGE_REQUEST, url,
                "group/project!3", false);
        Cursor cursor = row(url);
        assertNull(Author.from(cursor));
        assertEquals(0, cursor.getLong(cursor.getColumnIndexOrThrow(Columns.AUTHOR_ID)));
        assertEquals("An MR", cursor.getString(cursor.getColumnIndexOrThrow(Columns.NAME)));
        cursor.close();

        // A user without an ID is no author either
        assertNull(Author.of(GitLabUser.create("nobody", 0)));
        assertNull(Author.of(null));
    }

    /** A commit bookmarked on its page keeps the account GitLab links it to (#379). */
    @Test
    public void commit_savedWithItsLinkedAccount_fromThePage() {
        provider();
        com.gl4a.gitlab.model.GitLabCommit commit = new com.gl4a.gitlab.model.GitLabCommit();
        commit.authorName = "Alice A.";
        commit.authorEmail = "alice@example.com";
        commit.authorUser = GitLabUser.create("alice", 42);
        commit.authorUser.name = "Alice";
        String url = "https://gitlab.example.com/group/project/-/commit/0123456789abcdef";
        com.gl4a.utils.BookmarkActions.toggle(mContext, com.gl4a.utils.BookmarkActions.Target
                .commit(url, "Fix it", "group/project", "0123456789abcdef")
                .withCommitAuthor(commit));

        Cursor cursor = row(url);
        Author author = Author.from(cursor);
        assertNotNull(author);
        assertEquals(42, author.id);
        assertEquals("alice", author.username);
        assertEquals("Alice", author.name);
        assertTrue(author.isKnown());
        assertTrue(!author.isGit());
        assertEquals(Columns.TYPE_COMMIT,
                cursor.getInt(cursor.getColumnIndexOrThrow(Columns.TYPE)));
        cursor.close();
    }

    /**
     * A commit GitLab links to no account keeps its git author by name and email, shown as
     * every git author (#379); a commit with neither is not known yet, asked once later.
     */
    @Test
    public void commit_withoutAccount_savedAsItsGitAuthor() {
        provider();
        com.gl4a.gitlab.model.GitLabCommit commit = new com.gl4a.gitlab.model.GitLabCommit();
        commit.authorName = "Dev Eloper";
        commit.authorEmail = "dev@example.com";
        String url = "https://gitlab.example.com/group/project/-/commit/abcdef0123456789";
        com.gl4a.utils.BookmarkActions.toggle(mContext, com.gl4a.utils.BookmarkActions.Target
                .commit(url, "Fix it", "group/project", "abcdef0123456789")
                .withCommitAuthor(commit));

        Cursor cursor = row(url);
        Author author = Author.from(cursor);
        assertNotNull(author);
        assertTrue(author.isGit());
        assertTrue(author.isKnown());
        assertEquals(Columns.AUTHOR_GIT, author.id);
        assertEquals("dev@example.com", author.username);
        assertEquals("Dev Eloper", author.name);
        assertNull(author.avatarUrl);
        cursor.close();

        assertNull(Author.ofCommit(new com.gl4a.gitlab.model.GitLabCommit()));
        assertNull(Author.ofCommit(null));
        assertNull(Author.git(" ", null));
        assertEquals("only an email", "x@example.com", Author.git(null, "x@example.com").username);
        assertEquals("the name trimmed", "Dev Eloper", Author.git(" Dev Eloper \n", null).name);
    }

    @Test
    public void none_isStored_andReadAsNone() {
        provider();
        String url = "https://gitlab.example.com/group/project/-/issues/99";
        BookmarksProvider.saveBookmark(mContext, "Gone", Columns.TYPE_ISSUE, url, null, false);
        Cursor cursor = row(url);
        long id = cursor.getLong(cursor.getColumnIndexOrThrow(Columns._ID));
        cursor.close();

        BookmarksProvider.setAuthor(mContext, id, Author.NONE);
        cursor = row(url);
        assertSame(Author.NONE, Author.from(cursor));
        assertEquals(Columns.AUTHOR_NONE,
                cursor.getLong(cursor.getColumnIndexOrThrow(Columns.AUTHOR_ID)));
        cursor.close();
    }

    /**
     * A database a newer build made (version 9, with a column this build doesn't know),
     * opened by this build, as when an older build is installed over a newer one: no crash,
     * its bookmarks load and new ones are saved; the newer build's upgrade can run again.
     */
    @Test
    public void newerDatabase_isKept_andWorks() {
        File file = mContext.getDatabasePath("gl4adb.db");
        file.getParentFile().mkdirs();
        SQLiteDatabase newer = SQLiteDatabase.openOrCreateDatabase(file, null);
        new DbHelper(mContext).onCreate(newer);
        newer.execSQL("ALTER TABLE bookmarks ADD COLUMN something_newer text;");
        ContentValues cv = new ContentValues();
        cv.put("name", "Newer issue");
        cv.put("type", Columns.TYPE_ISSUE);
        cv.put("uri", "https://gitlab.example.com/group/project/-/issues/8");
        cv.put("order_id", 0);
        cv.put("account", "alice@example");
        cv.put("author_id", 9);
        cv.put("author_username", "carol");
        cv.put("something_newer", "kept");
        newer.insert("bookmarks", null, cv);
        newer.setVersion(9);
        newer.close();

        provider();
        Cursor cursor = row("https://gitlab.example.com/group/project/-/issues/8");
        assertEquals("Newer issue", cursor.getString(cursor.getColumnIndexOrThrow(Columns.NAME)));
        assertEquals("carol", Author.from(cursor).username);
        assertEquals("kept", cursor.getString(cursor.getColumnIndexOrThrow("something_newer")));
        cursor.close();
        String url = "https://gitlab.example.com/group/project/-/merge_requests/2";
        BookmarksProvider.saveBookmark(mContext, "Saved", Columns.TYPE_MERGE_REQUEST, url,
                null, false);
        cursor = row(url);
        assertNull(Author.from(cursor));
        cursor.close();

        // The newer build back: its upgrade steps from here run again without failing
        SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READWRITE);
        new DbHelper(mContext).onUpgrade(db, 7, 8);
        db.close();
    }

    /**
     * A database from before the order and account columns (version 3): the order step
     * rebuilds the table with the account column already, and the account step no longer
     * adds it twice.
     */
    @Test
    public void version3Database_upgrades() {
        File file = mContext.getDatabasePath("gl4adb.db");
        file.getParentFile().mkdirs();
        SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(file, null);
        old.execSQL("create table bookmarks (_id integer primary key autoincrement, "
                + "name text not null, type integer not null, uri text not null, "
                + "extra_data text);");
        old.execSQL("create table suggestions (_id integer primary key autoincrement, "
                + "type integer not null, suggestion text, date long, "
                + "unique (type, suggestion) on conflict replace);");
        ContentValues cv = new ContentValues();
        cv.put("name", "Very old project");
        cv.put("type", Columns.TYPE_REPO);
        cv.put("uri", "https://gitlab.example.com/group/project");
        old.insert("bookmarks", null, cv);
        old.setVersion(3);
        old.close();

        provider();
        Cursor cursor = mContext.getContentResolver().query(Columns.CONTENT_URI, null, null,
                null, null);
        assertNotNull(cursor);
        assertTrue(cursor.moveToFirst());
        assertEquals("Very old project",
                cursor.getString(cursor.getColumnIndexOrThrow(Columns.NAME)));
        assertNull(Author.from(cursor));
        cursor.close();
    }

    /** A database an older version made, version 7, with a bookmark in it. */
    @Test
    public void oldBookmarks_loadAfterTheUpgrade_withoutAnAuthor() {
        File file = mContext.getDatabasePath("gl4adb.db");
        file.getParentFile().mkdirs();
        SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(file, null);
        old.execSQL("create table bookmarks (_id integer primary key autoincrement, "
                + "name text not null, type integer not null, uri text not null, "
                + "extra_data text, order_id integer not null, "
                + "account text not null default '', object_id integer not null default 0, "
                + "avatar_url text);");
        old.execSQL("create table suggestions (_id integer primary key autoincrement, "
                + "type integer not null, suggestion text, date long, "
                + "account text not null default '', "
                + "unique (account, type, suggestion) on conflict replace);");
        ContentValues cv = new ContentValues();
        cv.put("name", "Old issue");
        cv.put("type", Columns.TYPE_ISSUE);
        cv.put("uri", "https://gitlab.example.com/group/project/-/issues/5");
        cv.put("extra_data", "group/project#5");
        cv.put("order_id", 0);
        cv.put("account", "alice@example");
        old.insert("bookmarks", null, cv);
        old.setVersion(7);
        old.close();

        provider();
        Cursor cursor = row("https://gitlab.example.com/group/project/-/issues/5");
        assertEquals("Old issue", cursor.getString(cursor.getColumnIndexOrThrow(Columns.NAME)));
        assertEquals("group/project#5",
                cursor.getString(cursor.getColumnIndexOrThrow(Columns.EXTRA)));
        assertNull("no author yet: asked for once", Author.from(cursor));
        assertNull(cursor.getString(cursor.getColumnIndexOrThrow(Columns.AUTHOR_USERNAME)));
        long id = cursor.getLong(cursor.getColumnIndexOrThrow(Columns._ID));
        cursor.close();

        // And takes one once found
        BookmarksProvider.setAuthor(mContext, id, new Author(7, "bob", "Bob", null));
        cursor = row("https://gitlab.example.com/group/project/-/issues/5");
        assertEquals(7, Author.from(cursor).id);
        cursor.close();
    }
}
