package com.gl4a.utils;

import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;
import com.gl4a.db.BookmarksProvider;
import com.gl4a.db.BookmarksProvider.Columns;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabGraphQLService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import retrofit2.Response;

import static com.gl4a.utils.GraphQLMaps.child;
import static com.gl4a.utils.GraphQLMaps.string;

/**
 * The authors of issues, merge requests, epics and commits bookmarked before their author was
 * saved with them (#379), asked for once each, when the bookmark list is shown, and stored in
 * the bookmark: the author (for a commit GitLab links to no account, its git author by name
 * and email, as CommitAuthors' lists show it), or {@link BookmarksProvider.Author#NONE} when
 * GitLab gives none (not found, no access, a server without the field), so no bookmark is
 * asked about again.
 * <p>
 * The fewest requests: one GraphQL query for up to {@link #MAX_ITEMS} bookmarks, by aliases,
 * the projects' issues and merge requests in one kind of query, the groups' epics (their
 * work items, as GitLab deprecates {@code group.epic}) in another and the projects' commits
 * (up to {@link #MAX_COMMITS}) in a third, so a server without one of these fields still
 * answers the rest. Each bookmark's account, on its own server (AccountScope,
 * ServiceFactory); a failed request (no network, GitLab busy) is asked again the next time
 * the app is started and the list shown, never in the same run. A query GitLab refuses as too
 * complex (a server that costs more per field) is asked again at once in two halves, each
 * half split again if it's refused too, down to one bookmark, which is stored as NONE if it's
 * still refused, so no batch is refused at every start.
 * <p>
 * Milestones have no author in GitLab (neither the REST API nor GraphQL's Milestone has
 * one), so their bookmarks keep their type's icon and are never asked about.
 */
public final class BookmarkAuthors {
    private BookmarkAuthors() {
    }

    /**
     * Bookmarks a query asks about at most. GitLab's queryComplexity for it, gitlab.com, 21 Dec
     * 2026: 7 for an issue's or merge request's author with this selection (8 with webUrl),
     * 1 for each project or group; 20 issues of one project scored 144 without webUrl. So 18,
     * each in a project of its own, are 162 at most (165 measured again 21 Dec 2026), under
     * the limits of 200 signed out and 250 signed in.
     */
    static final int MAX_ITEMS = 18;

    /**
     * Commits a query asks about at most. GitLab's queryComplexity, gitlab.com, 21 Dec 2026,
     * with {@link #COMMIT_FIELDS}: 15 for one commit, 25 for two of one project, 185 for 18 of
     * one project (10 a commit), 27 for two in projects of their own (12 a commit, 3 for the
     * query); 16, each in a project of its own, 195 (17 were refused at 207). 12 such are
     * 147, leaving room under the limits of 200 signed out and 250 signed in for a
     * self-managed GitLab that costs more per field, so it doesn't refuse the same batch at
     * every start.
     */
    static final int MAX_COMMITS = 12;

    private static final String AUTHOR = "author { id username name avatarUrl webUrl }";

    /**
     * A commit's author: the account GitLab links it to, else its git name and email, for
     * the picture every git author gets (AvatarHandler.assignGitAuthorAvatar).
     */
    private static final String COMMIT_FIELDS = AUTHOR + " authorName authorEmail";

    /** The GraphQL field asking for a commit, by its SHA, in a project's repository. */
    static final String COMMIT = "commit";

    /** A bookmark whose author isn't known yet. */
    static final class Pending {
        final long id;
        final int type;
        final String url;

        Pending(long id, int type, String url) {
            this.id = id;
            this.type = type;
            this.url = url;
        }
    }

    /**
     * Where a bookmarked item is: its project's or group's path, and its number (a commit's:
     * its SHA).
     */
    static final class Item {
        final long bookmarkId;
        final boolean group;
        final String container;
        /** The GraphQL field asking for it: issue, mergeRequest, workItem or commit. */
        final String field;
        final String iid;

        Item(long bookmarkId, boolean group, String container, String field, String iid) {
            this.bookmarkId = bookmarkId;
            this.group = group;
            this.container = container;
            this.field = field;
            this.iid = iid;
        }

        /** A commit, asked about in its project's repository by its SHA. */
        boolean commit() {
            return COMMIT.equals(field);
        }
    }

    /** One request: its query and variables, and the bookmarks it asks about. */
    static final class Batch {
        final boolean groups;
        /** Projects' commits, in their repositories. */
        final boolean commits;
        final Map<String, String> paths = new LinkedHashMap<>();
        final Map<String, List<Item>> items = new LinkedHashMap<>();
        int count;

        Batch(boolean groups) {
            this(groups, false);
        }

        Batch(boolean groups, boolean commits) {
            this.groups = groups;
            this.commits = commits;
        }

        /** The most items it asks about: GitLab's complexity limit for its kind. */
        int max() {
            return commits ? MAX_COMMITS : MAX_ITEMS;
        }

        /** The container's alias in this query, added if it's new. */
        String alias(String container) {
            for (Map.Entry<String, String> e : paths.entrySet()) {
                if (e.getValue().equals(container)) return e.getKey();
            }
            String alias = "c" + paths.size();
            paths.put(alias, container);
            items.put(alias, new ArrayList<>());
            return alias;
        }

        void add(Item item) {
            items.get(alias(item.container)).add(item);
            count++;
        }

        /**
         * The batch in two, its first half of the items in one and the rest in the other, as
         * asked after GitLab refused it as too complex; null for a single item.
         */
        @Nullable
        Batch[] halves() {
            if (count < 2) return null;
            Batch first = new Batch(groups, commits);
            Batch second = new Batch(groups, commits);
            int at = 0;
            for (List<Item> list : items.values()) {
                for (Item item : list) {
                    (at++ < count / 2 ? first : second).add(item);
                }
            }
            return new Batch[] { first, second };
        }

        List<Long> bookmarkIds() {
            List<Long> ids = new ArrayList<>();
            for (List<Item> list : items.values()) {
                for (Item item : list) ids.add(item.bookmarkId);
            }
            return ids;
        }

        /** The GraphQL request's body. */
        Map<String, Object> body() {
            StringBuilder q = new StringBuilder("query(");
            boolean first = true;
            for (String alias : paths.keySet()) {
                if (!first) q.append(", ");
                q.append('$').append(alias).append(": ID!");
                first = false;
            }
            q.append(") {");
            for (Map.Entry<String, List<Item>> e : items.entrySet()) {
                q.append(' ').append(e.getKey()).append(": ")
                        .append(groups ? "group" : "project")
                        .append("(fullPath: $").append(e.getKey()).append(") {");
                if (commits) q.append(" repository {");
                for (Item item : e.getValue()) {
                    q.append(" b").append(item.bookmarkId).append(": ").append(item.field)
                            .append(commits ? "(ref: \"" : "(iid: \"").append(item.iid)
                            .append("\") { ").append(commits ? COMMIT_FIELDS : AUTHOR)
                            .append(" }");
                }
                q.append(commits ? " } }" : " }");
            }
            q.append(" }");
            Map<String, Object> body = new HashMap<>();
            body.put("query", q.toString());
            body.put("variables", new HashMap<String, Object>(paths));
            return body;
        }
    }

    /**
     * {@code url}'s path under {@code server}, without its leading "/"; null when it isn't on
     * that server. The scheme and host are compared without case, the port as given and the
     * server's own path (a GitLab under /gitlab) as it is, by the app's one rule for it
     * (ApiHelpers.serverRootSegments); "http" and "https", or "www." and none, are different
     * servers here.
     */
    @Nullable
    static String pathOnServer(@Nullable String url, @Nullable String server) {
        if (url == null || server == null) return null;
        java.net.URI u;
        java.net.URI s;
        try {
            u = new java.net.URI(url.trim());
            s = new java.net.URI(server.trim());
        } catch (java.net.URISyntaxException e) {
            return null;
        }
        if (u.getScheme() == null || s.getScheme() == null || u.getHost() == null
                || s.getHost() == null
                || !u.getScheme().equalsIgnoreCase(s.getScheme())
                || !u.getHost().equalsIgnoreCase(s.getHost())
                || u.getPort() != s.getPort()) {
            return null;
        }
        android.net.Uri uri = android.net.Uri.parse(url.trim());
        List<String> segments = uri.getPathSegments();
        int root = android.net.Uri.parse(server.trim()).getPathSegments().size();
        // Not under the server's own path
        if (ApiHelpers.serverRootSegments(uri, segments, server.trim()) != root) return null;
        return android.text.TextUtils.join("/", segments.subList(root, segments.size()));
    }

    /**
     * Where the bookmarked item at {@code url} is, on {@code server}; null when it can't be
     * asked about (another server, see {@link #pathOnServer}, or an address that isn't an
     * issue's, merge request's, epic's or commit's).
     */
    @Nullable
    static Item locate(long bookmarkId, int type, @Nullable String url, String server) {
        String path = pathOnServer(url, server);
        if (path == null) return null;
        int end = path.length();
        for (char c : new char[] { '?', '#' }) {
            int at = path.indexOf(c);
            if (at >= 0 && at < end) end = at;
        }
        path = path.substring(0, end);
        // The project's (or "groups/" and the group's) path as the app reads it everywhere
        String[] project = ApiHelpers.projectFromWebUrl(url.trim(), server.trim());
        if (project == null) return null;
        String container = project[0] + "/" + project[1];
        if (!path.startsWith(container + "/-/")) return null;
        String[] rest = path.substring(container.length() + 3).split("/");
        if (type == Columns.TYPE_COMMIT) {
            // "/-/commit/<sha>": the SHA only, as it's written into the query
            if (rest.length < 2 || !rest[0].equals("commit")
                    || !rest[1].matches("[0-9a-fA-F]{7,64}")) {
                return null;
            }
            return new Item(bookmarkId, false, container, COMMIT, rest[1]);
        }
        String iid = null;
        for (int i = 1; i < rest.length; i++) {
            if (rest[i].matches("[0-9]+")) {
                iid = rest[i];
                break;
            }
        }
        if (iid == null) return null;
        String kind = rest[0];
        switch (type) {
            case Columns.TYPE_ISSUE:
                if (!kind.equals("issues") && !kind.equals("work_items")) return null;
                return new Item(bookmarkId, false, container, "issue", iid);
            case Columns.TYPE_MERGE_REQUEST:
                if (!kind.equals("merge_requests")) return null;
                return new Item(bookmarkId, false, container, "mergeRequest", iid);
            case Columns.TYPE_EPIC:
                if (!kind.equals("epics") && !kind.equals("work_items")) return null;
                if (container.startsWith("groups/")) container = container.substring(7);
                return new Item(bookmarkId, true, container, "workItem", iid);
            default:
                return null;
        }
    }

    /**
     * The requests for {@code items}: projects', groups' and commits apart, {@link #MAX_ITEMS}
     * each ({@link #MAX_COMMITS} for commits).
     */
    static List<Batch> plan(List<Item> items) {
        List<Batch> batches = new ArrayList<>();
        // Projects' items, groups' items, projects' commits
        for (int kind = 0; kind < 3; kind++) {
            boolean groups = kind == 1;
            boolean commits = kind == 2;
            // Each container's items together, so a project is asked once where it fits
            Map<String, List<Item>> byContainer = new LinkedHashMap<>();
            for (Item item : items) {
                if (item.group != groups || item.commit() != commits) continue;
                List<Item> list = byContainer.get(item.container);
                if (list == null) {
                    list = new ArrayList<>();
                    byContainer.put(item.container, list);
                }
                list.add(item);
            }
            Batch batch = null;
            for (List<Item> list : byContainer.values()) {
                for (Item item : list) {
                    if (batch == null || batch.count >= batch.max()) {
                        batch = new Batch(groups, commits);
                        batches.add(batch);
                    }
                    batch.add(item);
                }
            }
        }
        return batches;
    }

    /**
     * What GitLab answered for {@code batch}: each bookmark's author, or NONE where it gave
     * none; null when the answer says nothing about them (no answer, an error), so they're
     * asked again another time. A query refused whole for the server's schema (one without a
     * group's work items, or a commit's author email) is NONE for all: asking again would
     * get the same. A commit GitLab links to no account is its git author by name and email.
     */
    @Nullable
    static Map<Long, BookmarksProvider.Author> read(Batch batch,
            @Nullable Response<Map<String, Object>> response) {
        if (response == null || !response.isSuccessful() || response.body() == null) {
            return null;
        }
        Map<String, Object> answer = response.body();
        Map<Long, BookmarksProvider.Author> found = new HashMap<>();
        if (CommitAuthors.refusedForSchema(answer)) {
            for (Long id : batch.bookmarkIds()) found.put(id, BookmarksProvider.Author.NONE);
            return found;
        }
        Map<String, Object> data = child(answer, "data");
        if (data == null) return null;
        for (Map.Entry<String, List<Item>> e : batch.items.entrySet()) {
            Map<String, Object> container = child(data, e.getKey());
            if (batch.commits) container = child(container, "repository");
            for (Item item : e.getValue()) {
                Map<String, Object> node = child(container, "b" + item.bookmarkId);
                Map<String, Object> author = child(node, "author");
                BookmarksProvider.Author stored = null;
                if (author != null) {
                    GitLabUser user = CommitAuthors.toUser(author);
                    stored = BookmarksProvider.Author.of(user);
                }
                if (stored == null && batch.commits && node != null) {
                    stored = BookmarksProvider.Author.git(string(node, "authorName"),
                            string(node, "authorEmail"));
                }
                found.put(item.bookmarkId, stored != null ? stored
                        : BookmarksProvider.Author.NONE);
            }
        }
        return found;
    }

    /**
     * Whether GitLab refused the whole query as too complex for it ("Query has complexity of
     * N, which exceeds max complexity of M"), so it got no data.
     */
    static boolean tooComplex(@Nullable Response<Map<String, Object>> response) {
        if (response == null || !response.isSuccessful() || response.body() == null
                || response.body().get("data") != null) {
            return false;
        }
        Object errors = response.body().get("errors");
        if (!(errors instanceof List)) return false;
        for (Object error : (List<?>) errors) {
            Object message = error instanceof Map ? ((Map<?, ?>) error).get("message") : error;
            if (message instanceof String && GraphQLLimits.isTooComplex((String) message)) {
                return true;
            }
        }
        return false;
    }

    /** What the fill needs of the app, so it can be tested without GitLab. */
    interface Seams {
        /** {@code account}'s server: where its bookmarks are asked about. */
        @Nullable
        String serverOf(String account);

        /** GitLab's answer to {@code body}, asked as {@code account}, on its server. */
        Response<Map<String, Object>> query(String account, Map<String, Object> body)
                throws Exception;
    }

    private static final Seams APP = new Seams() {
        @Override
        public String serverOf(String account) {
            return ServiceFactory.serverOf(account);
        }

        @Override
        public Response<Map<String, Object>> query(String account, Map<String, Object> body) {
            Object[] service = new Object[1];
            AccountScope.run(account, () -> service[0] =
                    ServiceFactory.getGraphQL(GitLabGraphQLService.class));
            return ((GitLabGraphQLService) service[0]).rawQuery(body).blockingGet();
        }
    };

    /** Bookmarks asked about in this run of the app, answered or not: never asked twice. */
    private static final Set<Long> sAsked = Collections.synchronizedSet(new HashSet<>());

    /**
     * Asks for the authors {@code account}'s bookmarks lack, off the main thread. Call when the
     * bookmark list is shown; nothing is asked when every author is known.
     */
    public static void fill(Context context, @Nullable String account) {
        if (account == null || account.isEmpty() || AccountScope.isNone(account)) return;
        Context app = context.getApplicationContext();
        io.reactivex.schedulers.Schedulers.io().scheduleDirect(() -> {
            try {
                fillNow(app, account, APP);
            } catch (RuntimeException e) {
                Log.d(Gl4Application.LOG_TAG, "Bookmark authors unavailable", e);
            }
        });
    }

    /** {@link #fill}, blocking; returns the number of requests made. */
    @VisibleForTesting
    static int fillNow(Context context, String account, Seams seams) {
        List<Pending> pending = pending(context, account);
        if (pending.isEmpty()) return 0;
        String server = seams.serverOf(account);
        List<Item> items = new ArrayList<>();
        // Stored together, so the bookmark list is told once (#379)
        Map<Long, BookmarksProvider.Author> unaskable = new LinkedHashMap<>();
        for (Pending p : pending) {
            if (pathOnServer(p.url, server) == null) {
                // Not on the account's server as it's known now (another scheme or host, the
                // server's address changed): nothing stored, so it's asked about in a later
                // run if it is then; not asked in this one
                continue;
            }
            Item item = locate(p.id, p.type, p.url, server);
            if (item != null) {
                items.add(item);
            } else {
                // On the server, but no issue's, merge request's, epic's or commit's address:
                // GitLab can't be asked about it, now or later
                unaskable.put(p.id, BookmarksProvider.Author.NONE);
            }
        }
        BookmarksProvider.setAuthors(context, unaskable);
        int requests = 0;
        java.util.Deque<Batch> batches = new java.util.ArrayDeque<>(plan(items));
        while (!batches.isEmpty()) {
            Batch batch = batches.removeFirst();
            Response<Map<String, Object>> response = null;
            requests++;
            try {
                response = seams.query(account, batch.body());
            } catch (Exception e) {
                Log.d(Gl4Application.LOG_TAG, "Bookmark authors: no answer", e);
            }
            Map<Long, BookmarksProvider.Author> found;
            if (tooComplex(response)) {
                Batch[] halves = batch.halves();
                if (halves != null) {
                    // Each half asked once, now, before the next batch; split again if refused
                    batches.addFirst(halves[1]);
                    batches.addFirst(halves[0]);
                    continue;
                }
                // One bookmark alone is too complex for this server: it would be every time
                found = new HashMap<>();
                for (Long id : batch.bookmarkIds()) found.put(id, BookmarksProvider.Author.NONE);
            } else {
                found = read(batch, response);
            }
            if (found == null) continue;
            BookmarksProvider.setAuthors(context, found);
        }
        return requests;
    }

    /**
     * {@code account}'s issues, merge requests, epics and commits without an author, not yet
     * asked.
     */
    private static List<Pending> pending(Context context, String account) {
        List<Pending> pending = new ArrayList<>();
        Cursor cursor = context.getContentResolver().query(Columns.CONTENT_URI,
                new String[] { Columns._ID, Columns.TYPE, Columns.URI },
                Columns.ACCOUNT + " = ? AND " + Columns.AUTHOR_ID + " = 0 AND "
                        + Columns.TYPE + " IN (" + Columns.TYPE_ISSUE + ", "
                        + Columns.TYPE_MERGE_REQUEST + ", " + Columns.TYPE_EPIC + ", "
                        + Columns.TYPE_COMMIT + ")",
                new String[] { account }, Columns.ORDER_ID + " ASC");
        if (cursor == null) return pending;
        try {
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                if (sAsked.add(id)) {
                    pending.add(new Pending(id, cursor.getInt(1), cursor.getString(2)));
                }
            }
        } finally {
            cursor.close();
        }
        return pending;
    }

    /** As after the app is started again: bookmarks may be asked about again. */
    @VisibleForTesting
    static void forgetRun() {
        sAsked.clear();
    }
}
