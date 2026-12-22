package com.gl4a.utils;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;

import com.gl4a.BuildConfig;
import com.gl4a.db.BookmarksProvider;
import com.gl4a.db.BookmarksProvider.Author;
import com.gl4a.db.BookmarksProvider.Columns;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Old bookmarks' authors (#379): asked for once per bookmark, many in one query by aliases,
 * projects' and groups' apart and within GitLab's complexity limit, on the bookmark's own
 * account and server; what GitLab answers is stored, "none" too (not found, no access), so
 * nothing is asked twice; a request that got no answer is asked again only in a later run.
 */
@RunWith(RobolectricTestRunner.class)
public class BookmarkAuthorsTest {

    private static final String SERVER = "https://gitlab.example.com";
    private static final String ACCOUNT = "alice@example";

    private Context mContext;

    /** GitLab, as far as these bookmarks go: answers with what's in {@link #mAnswers}. */
    private final class FakeGitLab implements BookmarkAuthors.Seams {
        final List<Map<String, Object>> bodies = new ArrayList<>();
        final List<String> accounts = new ArrayList<>();
        boolean fail;

        @Override
        public String serverOf(String account) {
            return "bob@other".equals(account) ? "https://other.example.org" : SERVER;
        }

        @Override
        public Response<Map<String, Object>> query(String account, Map<String, Object> body)
                throws Exception {
            bodies.add(body);
            accounts.add(account);
            if (fail) throw new java.io.IOException("no network");
            return Response.success(answer(body));
        }
    }

    /** Authors by "container path|iid" (a commit's: "project path|SHA"); absent: not found. */
    private final Map<String, String> mAnswers = new HashMap<>();
    /** Commits GitLab links to no account: "name|email" by "project path|SHA". */
    private final Map<String, String> mGitAnswers = new HashMap<>();

    /** GitLab's answer to the query: every alias asked, its author or null. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> answer(Map<String, Object> body) {
        String query = (String) body.get("query");
        Map<String, Object> variables = (Map<String, Object>) body.get("variables");
        Map<String, Object> data = new HashMap<>();
        java.util.regex.Matcher container = java.util.regex.Pattern
                .compile("(c\\d+): (project|group)\\(fullPath: \\$c\\d+\\) \\{(.*?) \\} \\}"
                        + "(?= c\\d+:| \\}$)")
                .matcher(query);
        while (container.find()) {
            String path = (String) variables.get(container.group(1));
            if (path.startsWith("secret/")) {
                // No access: GitLab answers null for the project
                data.put(container.group(1), null);
                continue;
            }
            Map<String, Object> items = new HashMap<>();
            // A project's commits are in its repository, by their SHA
            boolean commits = container.group(3).startsWith(" repository {");
            java.util.regex.Matcher item = java.util.regex.Pattern
                    .compile("(b\\d+): \\w+\\((?:iid|ref): \"(\\w+)\"\\)")
                    .matcher(container.group(3));
            while (item.find()) {
                String username = mAnswers.get(path + "|" + item.group(2));
                String git = mGitAnswers.get(path + "|" + item.group(2));
                if (git != null) {
                    // A commit GitLab links to no account: its git name and email
                    Map<String, Object> node = new HashMap<>();
                    node.put("author", null);
                    node.put("authorName", git.split("\\|")[0]);
                    node.put("authorEmail", git.split("\\|")[1]);
                    items.put(item.group(1), node);
                    continue;
                }
                if (username == null) {
                    items.put(item.group(1), null);
                    continue;
                }
                Map<String, Object> author = new HashMap<>();
                author.put("id", "gid://gitlab/User/" + (100 + username.length()));
                author.put("username", username);
                author.put("name", username.toUpperCase());
                author.put("avatarUrl", "/uploads/-/system/user/avatar/1/a.png");
                author.put("webUrl", SERVER + "/" + username);
                Map<String, Object> node = new HashMap<>();
                node.put("author", author);
                items.put(item.group(1), node);
            }
            if (commits) {
                Map<String, Object> project = new HashMap<>();
                project.put("repository", items);
                data.put(container.group(1), project);
            } else {
                data.put(container.group(1), items);
            }
        }
        Map<String, Object> answer = new HashMap<>();
        answer.put("data", data);
        return answer;
    }

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        Robolectric.setupContentProvider(BookmarksProvider.class, BuildConfig.APPLICATION_ID);
        BookmarkAuthors.forgetRun();
    }

    @After
    public void tearDown() {
        BookmarkAuthors.forgetRun();
    }

    private long bookmark(String account, int type, String url, long authorId) {
        ContentValues cv = new ContentValues();
        cv.put(Columns.NAME, url);
        cv.put(Columns.TYPE, type);
        cv.put(Columns.URI, url);
        cv.put(Columns.ORDER_ID, 0);
        cv.put(Columns.ACCOUNT, account);
        cv.put(Columns.AUTHOR_ID, authorId);
        return android.content.ContentUris.parseId(
                mContext.getContentResolver().insert(Columns.CONTENT_URI, cv));
    }

    private long bookmark(int type, String url) {
        return bookmark(ACCOUNT, type, url, 0);
    }

    private Author author(long id) {
        Cursor cursor = mContext.getContentResolver().query(
                android.content.ContentUris.withAppendedId(Columns.CONTENT_URI, id), null,
                null, null, null);
        assertNotNull(cursor);
        assertTrue(cursor.moveToFirst());
        Author author = Author.from(cursor);
        cursor.close();
        return author;
    }

    @Test
    public void locate_readsTheItemFromItsAddress_onTheAccountsServerOnly() {
        BookmarkAuthors.Item issue = BookmarkAuthors.locate(1, Columns.TYPE_ISSUE,
                SERVER + "/group/sub/project/-/issues/12#note_1", SERVER);
        assertEquals("group/sub/project", issue.container);
        assertEquals("issue", issue.field);
        assertEquals("12", issue.iid);
        assertEquals("work item address",
                "7", BookmarkAuthors.locate(1, Columns.TYPE_ISSUE,
                        SERVER + "/g/p/-/work_items/7", SERVER).iid);
        BookmarkAuthors.Item mr = BookmarkAuthors.locate(2, Columns.TYPE_MERGE_REQUEST,
                SERVER + "/g/p/-/merge_requests/3?tab=diffs", SERVER);
        assertEquals("mergeRequest", mr.field);
        assertEquals("3", mr.iid);
        BookmarkAuthors.Item epic = BookmarkAuthors.locate(3, Columns.TYPE_EPIC,
                SERVER + "/groups/g/sub/-/epics/5", SERVER);
        assertTrue(epic.group);
        assertEquals("g/sub", epic.container);
        assertEquals("workItem", epic.field);
        // Under a path on the server
        assertEquals("g/p", BookmarkAuthors.locate(4, Columns.TYPE_ISSUE,
                "https://h.example/gl/g/p/-/issues/1", "https://h.example/gl").container);
        // Another server, or nothing to ask about
        assertNull(BookmarkAuthors.locate(5, Columns.TYPE_ISSUE,
                "https://other.example.org/g/p/-/issues/1", SERVER));
        assertNull(BookmarkAuthors.locate(6, Columns.TYPE_ISSUE, SERVER + "/g/p", SERVER));
        assertNull(BookmarkAuthors.locate(7, Columns.TYPE_PIPELINE,
                SERVER + "/g/p/-/pipelines/1", SERVER));
    }

    @Test
    public void plan_batchesByAliases_projectsAndGroupsApart_withinTheLimit() {
        List<BookmarkAuthors.Item> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(new BookmarkAuthors.Item(i + 1, false, i < 15 ? "g/a" : "g/b", "issue",
                    String.valueOf(i + 1)));
        }
        items.add(new BookmarkAuthors.Item(50, true, "g", "workItem", "5"));
        List<BookmarkAuthors.Batch> batches = BookmarkAuthors.plan(items);
        assertEquals(3, batches.size());
        assertEquals(BookmarkAuthors.MAX_ITEMS, batches.get(0).count);
        assertEquals(2, batches.get(1).count);
        assertTrue(batches.get(2).groups);
        String query = (String) batches.get(0).body().get("query");
        assertTrue(query, query.startsWith("query($c0: ID!, $c1: ID!) { c0: project(fullPath: $c0)"
                + " { b1: issue(iid: \"1\") { author { id username name avatarUrl webUrl } }"));
        assertTrue(query, query.contains("c1: project(fullPath: $c1) { b16: issue(iid: \"16\")"));
        assertTrue((String) batches.get(2).body().get("query"),
                ((String) batches.get(2).body().get("query"))
                        .contains("c0: group(fullPath: $c0) { b50: workItem(iid: \"5\")"));
        // Worst case for GitLab's complexity (measured on gitlab.com): every item in a project
        // of its own, 9 each, under the limit of 200 even signed out
        assertTrue(BookmarkAuthors.MAX_ITEMS * 9 <= 200);
    }

    @Test
    public void fill_asksOncePerBookmark_batched_andStoresTheAnswers() {
        long issue1 = bookmark(Columns.TYPE_ISSUE, SERVER + "/g/a/-/issues/1");
        long issue2 = bookmark(Columns.TYPE_ISSUE, SERVER + "/g/a/-/issues/2");
        long mr = bookmark(Columns.TYPE_MERGE_REQUEST, SERVER + "/g/b/-/merge_requests/3");
        long epic = bookmark(Columns.TYPE_EPIC, SERVER + "/groups/g/-/epics/4");
        long notFound = bookmark(Columns.TYPE_ISSUE, SERVER + "/g/a/-/issues/404");
        long forbidden = bookmark(Columns.TYPE_ISSUE, SERVER + "/secret/p/-/issues/1");
        long elsewhere = bookmark(Columns.TYPE_ISSUE, "https://other.example.org/g/a/-/issues/1");
        long project = bookmark(Columns.TYPE_REPO, SERVER + "/g/a");
        long known = bookmark(ACCOUNT, Columns.TYPE_ISSUE, SERVER + "/g/a/-/issues/9", 77);
        long otherAccount = bookmark("bob@other", Columns.TYPE_ISSUE,
                "https://other.example.org/g/a/-/issues/1", 0);
        mAnswers.put("g/a|1", "ann");
        mAnswers.put("g/a|2", "bea");
        mAnswers.put("g/b|3", "cy");
        mAnswers.put("g|4", "dee");

        FakeGitLab gitlab = new FakeGitLab();
        int requests = BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab);

        // One query for the projects' four, one for the group's epic
        assertEquals(2, requests);
        assertEquals(2, gitlab.bodies.size());
        assertEquals(ACCOUNT, gitlab.accounts.get(0));
        assertEquals(ACCOUNT, gitlab.accounts.get(1));
        String projects = (String) gitlab.bodies.get(0).get("query");
        assertTrue(projects, projects.contains("b" + issue1 + ": issue(iid: \"1\")"));
        assertTrue(projects, projects.contains("b" + mr + ": mergeRequest(iid: \"3\")"));
        assertTrue(projects, !projects.contains("b" + known + ":"));
        assertTrue(projects, !projects.contains("b" + elsewhere + ":"));
        assertTrue((String) gitlab.bodies.get(1).get("query"),
                ((String) gitlab.bodies.get(1).get("query")).contains("b" + epic + ": workItem"));

        Author ann = author(issue1);
        assertEquals("ann", ann.username);
        assertEquals("ANN", ann.name);
        assertEquals(103, ann.id);
        assertEquals("GitLab's path made an address",
                SERVER + "/uploads/-/system/user/avatar/1/a.png", ann.avatarUrl);
        assertEquals("bea", author(issue2).username);
        assertEquals("cy", author(mr).username);
        assertEquals("dee", author(epic).username);
        assertSame("not found", Author.NONE, author(notFound));
        assertSame("no access", Author.NONE, author(forbidden));
        assertNull("another server: not asked, nothing stored", author(elsewhere));
        assertNull("not a kind with an author", author(project));
        assertEquals(77, author(known).id);
        assertNull("another account's: not this list's", author(otherAccount));

        // Shown again, in this run or the next: nothing is asked again
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        BookmarkAuthors.forgetRun();
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertEquals(2, gitlab.bodies.size());
    }

    @Test
    public void pathOnServer_comparesSchemeAndHostWithoutCase() {
        assertEquals("g/p/-/issues/1", BookmarkAuthors.pathOnServer(
                "HTTPS://GitLab.Example.com/g/p/-/issues/1", SERVER));
        assertEquals("g/p/-/issues/1", BookmarkAuthors.pathOnServer(
                SERVER + "/g/p/-/issues/1", "https://GITLAB.example.com/"));
        assertEquals("g/p/-/issues/1", BookmarkAuthors.pathOnServer(
                "https://h.example/gl/g/p/-/issues/1", "https://h.example/gl/"));
        // Another scheme, host, port or path: not this server
        assertNull(BookmarkAuthors.pathOnServer("http://gitlab.example.com/g/p/-/issues/1",
                SERVER));
        assertNull(BookmarkAuthors.pathOnServer(
                "https://www.gitlab.example.com/g/p/-/issues/1", SERVER));
        assertNull(BookmarkAuthors.pathOnServer(
                "https://gitlab.example.com:8443/g/p/-/issues/1", SERVER));
        assertNull(BookmarkAuthors.pathOnServer("https://h.example/other/g/p/-/issues/1",
                "https://h.example/gl"));
        assertNull(BookmarkAuthors.pathOnServer("not a url", SERVER));
        assertNull(BookmarkAuthors.pathOnServer(null, SERVER));
    }

    /**
     * Not on the account's server (another scheme or host): skipped, nothing stored, so a
     * later run asks once it's on the server; on the server but no issue's address: NONE.
     */
    @Test
    public void otherHost_isSkippedWithoutStoring_unaskablePathOnTheServer_isNone() {
        long http = bookmark(Columns.TYPE_ISSUE, "http://gitlab.example.com/g/a/-/issues/1");
        long www = bookmark(Columns.TYPE_ISSUE, "https://www.gitlab.example.com/g/a/-/issues/2");
        long upper = bookmark(Columns.TYPE_ISSUE, "https://GITLAB.example.com/g/a/-/issues/3");
        long notAnIssue = bookmark(Columns.TYPE_ISSUE, SERVER + "/g/a/-/pipelines/4");
        mAnswers.put("g/a|3", "ann");
        FakeGitLab gitlab = new FakeGitLab();

        assertEquals(1, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        String query = (String) gitlab.bodies.get(0).get("query");
        assertTrue(query, query.contains("b" + upper + ":"));
        assertTrue(query, !query.contains("b" + http + ":"));
        assertTrue(query, !query.contains("b" + www + ":"));
        assertEquals("ann", author(upper).username);
        assertNull("other scheme: nothing stored", author(http));
        assertNull("other host: nothing stored", author(www));
        assertSame("on the server, not askable", Author.NONE, author(notAnIssue));

        // Not again in this run; a later run looks at them again, and still asks nothing
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        BookmarkAuthors.forgetRun();
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertNull(author(http));
        assertEquals(1, gitlab.bodies.size());
    }

    @Test
    public void notFound_isNotAskedAgain() {
        long gone = bookmark(Columns.TYPE_ISSUE, SERVER + "/g/a/-/issues/404");
        FakeGitLab gitlab = new FakeGitLab();
        assertEquals(1, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertSame(Author.NONE, author(gone));
        BookmarkAuthors.forgetRun();
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertEquals(1, gitlab.bodies.size());
    }

    @Test
    public void noAnswer_isAskedAgainOnlyInALaterRun() {
        long issue = bookmark(Columns.TYPE_ISSUE, SERVER + "/g/a/-/issues/1");
        mAnswers.put("g/a|1", "ann");
        FakeGitLab gitlab = new FakeGitLab();
        gitlab.fail = true;
        assertEquals(1, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertNull("not stored: no answer", author(issue));
        assertEquals("not again in the same run", 0,
                BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));

        BookmarkAuthors.forgetRun();
        gitlab.fail = false;
        assertEquals(1, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertEquals("ann", author(issue).username);
    }

    @Test
    public void manyBookmarks_takeOneRequestPerEighteen() {
        for (int i = 1; i <= 40; i++) {
            bookmark(Columns.TYPE_ISSUE, SERVER + "/g/p" + (i % 4) + "/-/issues/" + i);
        }
        FakeGitLab gitlab = new FakeGitLab();
        assertEquals(3, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
    }

    @Test
    public void refusedForTheServersSchema_isNone() {
        long epic = bookmark(Columns.TYPE_EPIC, SERVER + "/groups/g/-/epics/4");
        BookmarkAuthors.Seams old = new BookmarkAuthors.Seams() {
            @Override
            public String serverOf(String account) {
                return SERVER;
            }

            @Override
            public Response<Map<String, Object>> query(String account,
                    Map<String, Object> body) {
                Map<String, Object> error = new HashMap<>();
                error.put("message", "Field 'workItem' doesn't exist on type 'Group'");
                Map<String, Object> extensions = new HashMap<>();
                extensions.put("code", "undefinedField");
                extensions.put("typeName", "Group");
                extensions.put("fieldName", "workItem");
                error.put("extensions", extensions);
                Map<String, Object> answer = new HashMap<>();
                answer.put("errors", java.util.Collections.singletonList(error));
                return Response.success(answer);
            }
        };
        assertEquals(1, BookmarkAuthors.fillNow(mContext, ACCOUNT, old));
        assertSame(Author.NONE, author(epic));
    }

    private static final String SHA1 = "0123456789abcdef0123456789abcdef01234567";
    private static final String SHA2 = "89abcdef0123456789abcdef0123456789abcdef";
    private static final String SHA3 = "fedcba9876543210fedcba9876543210fedcba98";

    @Test
    public void locate_readsACommitsProjectAndSha() {
        BookmarkAuthors.Item commit = BookmarkAuthors.locate(1, Columns.TYPE_COMMIT,
                SERVER + "/g/sub/p/-/commit/" + SHA1 + "?view=parallel#note_2", SERVER);
        assertEquals("g/sub/p", commit.container);
        assertEquals("commit", commit.field);
        assertEquals(SHA1, commit.iid);
        assertTrue(commit.commit());
        assertTrue(!commit.group);
        assertEquals("a short SHA", "0123456", BookmarkAuthors.locate(2, Columns.TYPE_COMMIT,
                SERVER + "/g/p/-/commit/0123456", SERVER).iid);
        // Not a commit's address, or not a SHA (never written into the query)
        assertNull(BookmarkAuthors.locate(3, Columns.TYPE_COMMIT,
                SERVER + "/g/p/-/commits/main", SERVER));
        assertNull(BookmarkAuthors.locate(4, Columns.TYPE_COMMIT,
                SERVER + "/g/p/-/commit/main\") { x }", SERVER));
        assertNull(BookmarkAuthors.locate(5, Columns.TYPE_COMMIT, SERVER + "/g/p", SERVER));
        assertNull(BookmarkAuthors.locate(6, Columns.TYPE_COMMIT,
                "https://other.example.org/g/p/-/commit/" + SHA1, SERVER));
    }

    @Test
    public void plan_commitsApart_inTheirRepositories_withinTheLimit() {
        List<BookmarkAuthors.Item> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(new BookmarkAuthors.Item(i + 1, false, "g/p" + i, "commit",
                    String.format(java.util.Locale.ROOT, "%07x", i + 0xabc0000)));
        }
        items.add(new BookmarkAuthors.Item(50, false, "g/p0", "issue", "5"));
        List<BookmarkAuthors.Batch> batches = BookmarkAuthors.plan(items);
        assertEquals(3, batches.size());
        assertEquals("the issue in the projects' query", 1, batches.get(0).count);
        assertTrue(!batches.get(0).commits);
        assertTrue(batches.get(1).commits);
        assertEquals(BookmarkAuthors.MAX_COMMITS, batches.get(1).count);
        assertEquals(8, batches.get(2).count);
        String query = (String) batches.get(1).body().get("query");
        assertTrue(query, query.contains("c0: project(fullPath: $c0) { repository { b1:"
                + " commit(ref: \"abc0000\") { author { id username name avatarUrl webUrl }"
                + " authorName authorEmail } } }"));
        assertTrue(query, query.endsWith("authorName authorEmail } } } }"));
        // Worst case for GitLab's complexity (measured on gitlab.com): every commit in a
        // project of its own, 12 each and 3 for the query: 147, leaving room under 200
        assertEquals(12, BookmarkAuthors.MAX_COMMITS);
        assertTrue(BookmarkAuthors.MAX_COMMITS * 12 + 3 <= 150);
    }

    /**
     * Older commit bookmarks get their author once, batched: the linked account, else the git
     * author by name and email; not found and no access are NONE, never asked again (#379).
     */
    @Test
    public void fill_commits_onceEach_batched() {
        long linked = bookmark(Columns.TYPE_COMMIT, SERVER + "/g/a/-/commit/" + SHA1);
        long git = bookmark(Columns.TYPE_COMMIT, SERVER + "/g/a/-/commit/" + SHA2);
        long gone = bookmark(Columns.TYPE_COMMIT, SERVER + "/g/b/-/commit/" + SHA3);
        long forbidden = bookmark(Columns.TYPE_COMMIT, SERVER + "/secret/p/-/commit/" + SHA1);
        long notACommit = bookmark(Columns.TYPE_COMMIT, SERVER + "/g/a/-/commits/main");
        long issue = bookmark(Columns.TYPE_ISSUE, SERVER + "/g/a/-/issues/1");
        long milestone = bookmark(Columns.TYPE_MILESTONE, SERVER + "/g/a/-/milestones/1");
        mAnswers.put("g/a|" + SHA1, "ann");
        mGitAnswers.put("g/a|" + SHA2, "Dev Eloper|dev@example.com");
        mAnswers.put("g/a|1", "bea");

        FakeGitLab gitlab = new FakeGitLab();
        // One query for the issue, one for the four commits
        assertEquals(2, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        String commits = (String) gitlab.bodies.get(1).get("query");
        assertTrue(commits, commits.contains("b" + linked + ": commit(ref: \"" + SHA1 + "\")"));
        assertTrue(commits, commits.contains("b" + git + ": commit(ref: \"" + SHA2 + "\")"));
        assertTrue(commits, !commits.contains("b" + issue + ":"));
        assertTrue(commits, !commits.contains("b" + notACommit + ":"));
        assertTrue(commits, !commits.contains("b" + milestone + ":"));

        Author ann = author(linked);
        assertEquals("ann", ann.username);
        assertEquals(103, ann.id);
        assertTrue(!ann.isGit());
        Author dev = author(git);
        assertTrue(dev.isGit());
        assertTrue(dev.isKnown());
        assertEquals("dev@example.com", dev.username);
        assertEquals("Dev Eloper", dev.name);
        assertSame("not found", Author.NONE, author(gone));
        assertSame("no access", Author.NONE, author(forbidden));
        assertSame("not a commit's address", Author.NONE, author(notACommit));
        assertEquals("bea", author(issue).username);
        assertNull("milestones have no author: never asked", author(milestone));

        // Never asked again, in this run or the next
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        BookmarkAuthors.forgetRun();
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertEquals(2, gitlab.bodies.size());
    }

    @Test
    public void manyCommits_takeOneRequestPerTwelve() {
        long first = 0;
        for (int i = 1; i <= 40; i++) {
            long id = bookmark(Columns.TYPE_COMMIT, SERVER + "/g/p" + i + "/-/commit/"
                    + String.format(java.util.Locale.ROOT, "%040x", i));
            if (first == 0) first = id;
        }
        FakeGitLab gitlab = new FakeGitLab();
        assertEquals("12, 12, 12 and 4", 4, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertSame(Author.NONE, author(first));
    }

    @Test
    public void commits_refusedForTheServersSchema_areNone() {
        long commit = bookmark(Columns.TYPE_COMMIT, SERVER + "/g/a/-/commit/" + SHA1);
        BookmarkAuthors.Seams old = new BookmarkAuthors.Seams() {
            @Override
            public String serverOf(String account) {
                return SERVER;
            }

            @Override
            public Response<Map<String, Object>> query(String account,
                    Map<String, Object> body) {
                Map<String, Object> error = new HashMap<>();
                error.put("message", "Field 'authorEmail' doesn't exist on type 'Commit'");
                Map<String, Object> extensions = new HashMap<>();
                extensions.put("code", "undefinedField");
                extensions.put("typeName", "Commit");
                extensions.put("fieldName", "authorEmail");
                error.put("extensions", extensions);
                Map<String, Object> answer = new HashMap<>();
                answer.put("errors", java.util.Collections.singletonList(error));
                return Response.success(answer);
            }
        };
        assertEquals(1, BookmarkAuthors.fillNow(mContext, ACCOUNT, old));
        assertSame(Author.NONE, author(commit));
    }

    /**
     * A server that costs more per field: refuses a query asking about more than {@code max}
     * bookmarks as too complex, as GitLab words it; and {@code refused} bookmarks always.
     */
    private final class CostlyGitLab implements BookmarkAuthors.Seams {
        final FakeGitLab gitlab = new FakeGitLab();
        final List<Integer> sizes = new ArrayList<>();
        final java.util.Set<Long> refused = new java.util.HashSet<>();
        final int max;

        CostlyGitLab(int max) {
            this.max = max;
        }

        @Override
        public String serverOf(String account) {
            return SERVER;
        }

        @Override
        public Response<Map<String, Object>> query(String account, Map<String, Object> body)
                throws Exception {
            String query = (String) body.get("query");
            java.util.regex.Matcher alias =
                    java.util.regex.Pattern.compile(" b(\\d+): ").matcher(query);
            int count = 0;
            boolean refuse = false;
            while (alias.find()) {
                count++;
                if (refused.contains(Long.parseLong(alias.group(1)))) refuse = true;
            }
            sizes.add(count);
            if (count <= max && !refuse) return gitlab.query(account, body);
            Map<String, Object> error = new HashMap<>();
            error.put("message", "Query has complexity of " + (count * 17)
                    + ", which exceeds max complexity of 200");
            Map<String, Object> answer = new HashMap<>();
            answer.put("errors", java.util.Collections.singletonList(error));
            return Response.success(answer);
        }
    }

    private List<Long> commits(int n) {
        List<Long> ids = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            String sha = String.format(java.util.Locale.ROOT, "%040x", i);
            ids.add(bookmark(Columns.TYPE_COMMIT, SERVER + "/g/p" + i + "/-/commit/" + sha));
            mAnswers.put("g/p" + i + "|" + sha, "dev" + i);
        }
        return ids;
    }

    @Test
    public void tooComplex_isAskedAgainInHalves_inTheSameRun() {
        List<Long> ids = commits(12);
        CostlyGitLab gitlab = new CostlyGitLab(6);
        // 12 refused, then 6 and 6
        assertEquals(3, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertEquals(java.util.Arrays.asList(12, 6, 6), gitlab.sizes);
        for (int i = 0; i < ids.size(); i++) {
            assertEquals("dev" + (i + 1), author(ids.get(i)).username);
        }
        // All stored: nothing asked at the next start
        BookmarkAuthors.forgetRun();
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
    }

    @Test
    public void tooComplex_halvedDownToOne_aRefusedSingleIsNone() {
        List<Long> ids = commits(4);
        CostlyGitLab gitlab = new CostlyGitLab(1);
        gitlab.refused.add(ids.get(2));
        // 4 refused; 2 refused, 1 and 1; 2 refused, 1 refused alone, 1
        assertEquals(7, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
        assertEquals(java.util.Arrays.asList(4, 2, 1, 1, 2, 1, 1), gitlab.sizes);
        assertEquals("dev1", author(ids.get(0)).username);
        assertEquals("dev2", author(ids.get(1)).username);
        assertSame("refused alone: never asked again", Author.NONE, author(ids.get(2)));
        assertEquals("dev4", author(ids.get(3)).username);
        BookmarkAuthors.forgetRun();
        assertEquals(0, BookmarkAuthors.fillNow(mContext, ACCOUNT, gitlab));
    }

    @Test
    public void tooComplex_isRecognisedOnlyByGitLabsWords() {
        Map<String, Object> error = new HashMap<>();
        error.put("message", "Query has complexity of 207, which exceeds max complexity of 200");
        Map<String, Object> refused = new HashMap<>();
        refused.put("errors", java.util.Collections.singletonList(error));
        assertTrue(BookmarkAuthors.tooComplex(Response.success(refused)));
        Map<String, Object> other = new HashMap<>();
        other.put("errors", java.util.Collections.singletonList(
                java.util.Collections.singletonMap("message", "Internal server error")));
        org.junit.Assert.assertFalse(BookmarkAuthors.tooComplex(Response.success(other)));
        org.junit.Assert.assertFalse(BookmarkAuthors.tooComplex(null));
    }

    @Test
    public void storedAuthors_tellTheListOncePerBatch() {
        for (int i = 1; i <= 20; i++) {
            bookmark(Columns.TYPE_ISSUE, SERVER + "/g/p/-/issues/" + i);
            mAnswers.put("g/p|" + i, "ann");
        }
        // Two not askable: stored together, told once
        bookmark(Columns.TYPE_ISSUE, SERVER + "/g/p/-/pipelines/1");
        bookmark(Columns.TYPE_ISSUE, SERVER + "/g/p/-/pipelines/2");
        int[] changes = new int[1];
        android.database.ContentObserver observer =
                new android.database.ContentObserver(null) {
                    @Override
                    public void onChange(boolean selfChange) {
                        changes[0]++;
                    }
                };
        mContext.getContentResolver().registerContentObserver(Columns.CONTENT_URI, true,
                observer);
        try {
            // 18 and 2
            assertEquals(2, BookmarkAuthors.fillNow(mContext, ACCOUNT, new FakeGitLab()));
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertEquals("the unaskable once, each batch once", 3, changes[0]);
        } finally {
            mContext.getContentResolver().unregisterContentObserver(observer);
        }
    }
}
