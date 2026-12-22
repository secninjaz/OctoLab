package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * THE one place a merge request's pipelines are kept for both of its tabs that show them (#390):
 * its Pipelines tab (PipelineListFragment) and its Commits tab's statuses (CommitPipelines).
 * Whichever tab loads first fills it, and the other asks GitLab only for what it can't answer:
 * <ul>
 * <li>Each page the Pipelines tab loads is put in, in GitLab's order (merge_request_event_first:
 * the merge request's own pipelines first, then its branch's, each newest first), page after
 * page. The Commits tab takes its rows' statuses from it, with no request, when it holds the
 * merge request's whole list (the tab's last page) or every row's commit in it: a commit's
 * first pipeline in that order, the same one the Commits tab's own answer gives it (its first
 * 100 in the same order). Else it asks as before (Pipelines.loadMergeRequestPipelines).</li>
 * <li>The Commits tab's answer (its first 100, without stages) is put in too, so the Pipelines
 * tab shows its first page's rows from it at once, without stages, while it asks for its
 * page as before.</li>
 * </ul>
 * In memory only, per account and server ({@link Scope}, the same key as every kept answer:
 * nothing is shared between accounts), project and merge request; each part a minute from
 * when it was asked, as the Commits tab's kept answer; at most the newest few merge requests.
 * Pull to refresh on either tab clears the merge request's ({@link #clear}); an answer to a
 * request made before that is never put in afterwards ({@link Ticket}). The Pipelines tab's
 * refresh also forgets the Commits tab's kept answer (Pipelines.forgetMergeRequestPipelines),
 * whose own refresh asks again as before, so either tab's refresh asks both again.
 */
public final class MergeRequestPipelinesStore {
    interface Clock {
        long now();
    }

    interface Scope {
        String key();
    }

    static final long KEEP_MS = 60_000;
    static final int KEEP_MERGE_REQUESTS = 10;
    // How many refreshes are remembered, so an answer asked before one is never put in after it
    private static final int KEEP_CLEARED = 50;

    /**
     * Where a request's answer goes, taken when the request is made: the account's merge
     * request, and when it was asked, so an answer to a request made before a refresh is left
     * out.
     */
    public static final class Ticket {
        final String key;
        final long seq;

        Ticket(String key, long seq) {
            this.key = key;
            this.seq = seq;
        }
    }

    /** A list in GitLab's order from the merge request's first pipeline, as one tab asked it. */
    private static final class Part {
        final long at;
        long seq;
        final List<Pipelines.ListItem> items = new ArrayList<>();
        // The whole list: GitLab has no more
        boolean complete;
        // The Pipelines tab's next page's cursor, which the next page must start at
        @Nullable String nextCursor;

        Part(long at, long seq) {
            this.at = at;
            this.seq = seq;
        }
    }

    private static final class Entry {
        // The Pipelines tab's pages, with their stages
        @Nullable Part pages;
        // The Commits tab's answer, without stages
        @Nullable Part commits;
    }

    private static MergeRequestPipelinesStore sShared;

    /** The app's one store, per signed-in account and its server. */
    public static synchronized MergeRequestPipelinesStore shared() {
        if (sShared == null) {
            sShared = new MergeRequestPipelinesStore(android.os.SystemClock::elapsedRealtime,
                    com.gl4a.ServiceFactory::scopeKey);
        }
        return sShared;
    }

    private final Clock mClock;
    private final Scope mScope;
    // Oldest first
    private final Map<String, Entry> mEntries = new LinkedHashMap<>();
    // Each merge request's last refresh, by its ticket number
    private final Map<String, Long> mCleared = new LinkedHashMap<>();
    private long mSeq;

    MergeRequestPipelinesStore(Clock clock, Scope scope) {
        mClock = clock;
        mScope = scope;
    }

    private String keyOf(String projectPath, int iid) {
        return mScope.key() + "|" + projectPath.toLowerCase(Locale.ROOT) + "|" + iid;
    }

    /** Taken when a request for the merge request's pipelines is made, for its answer. */
    public synchronized Ticket ticket(String projectPath, int iid) {
        return new Ticket(keyOf(projectPath, iid), ++mSeq);
    }

    /** Whether an answer to a request made then may still be put in: no refresh since. */
    private boolean current(Ticket ticket) {
        Long cleared = mCleared.get(ticket.key);
        return cleared == null || ticket.seq > cleared;
    }

    @Nullable
    private Part live(@Nullable Part part) {
        return part != null && mClock.now() - part.at < KEEP_MS ? part : null;
    }

    private Entry entryFor(String key) {
        Entry entry = mEntries.remove(key);
        if (entry == null) entry = new Entry();
        // The newest at the end
        mEntries.put(key, entry);
        return entry;
    }

    /**
     * A page the Pipelines tab loaded, from {@code after} (GitLab's cursor, null for the
     * first): the first starts the merge request's list again; a later one is added only right
     * after the page before it, so the list is always GitLab's from its start.
     */
    public synchronized void putPage(Ticket ticket, @Nullable String after,
            Pipelines.ProjectPipelinesPage page) {
        if (!current(ticket)) return;
        if (after == null) {
            Entry entry = entryFor(ticket.key);
            if (entry.pages != null && entry.pages.seq > ticket.seq) return;
            Part part = new Part(mClock.now(), ticket.seq);
            part.items.addAll(page.items);
            part.complete = !page.hasNextPage;
            part.nextCursor = page.hasNextPage ? page.endCursor : null;
            entry.pages = part;
        } else {
            Entry entry = mEntries.get(ticket.key);
            Part part = entry != null ? live(entry.pages) : null;
            if (part == null || part.complete || !after.equals(part.nextCursor)) return;
            part.items.addAll(page.items);
            part.complete = !page.hasNextPage;
            part.nextCursor = page.hasNextPage ? page.endCursor : null;
        }
        prune();
    }

    /**
     * The Commits tab's answer (Pipelines.loadMergeRequestPipelines), asked at {@code at}
     * (its kept answer's time, so it's kept as long as that).
     */
    public synchronized void putCommitsAnswer(Ticket ticket,
            Pipelines.MergeRequestPipelines answer, long at) {
        if (!current(ticket)) return;
        Entry entry = entryFor(ticket.key);
        if (entry.commits != null && entry.commits.seq > ticket.seq) return;
        Part part = new Part(at, ticket.seq);
        part.items.addAll(answer.items);
        // GitLab's count says it's all; a full answer without a count may not be
        part.complete = answer.items.size() >= answer.count
                && answer.items.size() < Pipelines.MERGE_REQUEST_PIPELINES;
        entry.commits = part;
        prune();
    }

    /**
     * Each of these commits' pipeline among the merge request's, as the Commits tab's own
     * answer gives it (its first in GitLab's order), from what's kept, with no request: those
     * without one have none. Null where what's kept can't answer every one
     * (neither tab has the whole list, and a commit isn't in it), so the Commits tab asks
     * GitLab as before.
     */
    @Nullable
    public synchronized Map<String, Pipelines.Summary> statuses(String projectPath, int iid,
            Collection<String> shas) {
        Entry entry = mEntries.get(keyOf(projectPath, iid));
        if (entry == null) return null;
        Part pages = live(entry.pages);
        Part commits = live(entry.commits);
        if (pages == null && commits == null) return null;
        Map<String, Pipelines.Summary> fromPages = pages != null
                ? Pipelines.statusesBySha(pages.items) : new HashMap<>();
        Map<String, Pipelines.Summary> fromCommits = commits != null
                ? Pipelines.statusesBySha(commits.items) : new HashMap<>();
        boolean whole = (pages != null && pages.complete)
                || (commits != null && commits.complete);
        Map<String, Pipelines.Summary> out = new HashMap<>();
        for (String sha : shas) {
            if (sha == null) continue;
            Pipelines.Summary found = fromPages.get(sha);
            if (found == null) found = fromCommits.get(sha);
            if (found != null) {
                out.put(sha, found);
            } else if (!whole) {
                return null;
            }
        }
        return out;
    }

    /**
     * The Pipelines tab's first page's rows from what's kept, to show at once while it asks
     * for its page: its own first page with the stages, else the Commits tab's first ones
     * without stages (their row keeps the stages' place, {@link Pipelines.ListItem#stagesPending},
     * so nothing moves when they come). Copies, so the rows never change what's kept. Empty
     * where nothing is kept. {@code stagesComing} false (a server known to be asked the page
     * without its stages, Pipelines.asksWithoutOptional): the rows keep no place for them.
     */
    public synchronized List<Pipelines.ListItem> firstPage(String projectPath, int iid,
            boolean stagesComing) {
        List<Pipelines.ListItem> out = new ArrayList<>();
        Entry entry = mEntries.get(keyOf(projectPath, iid));
        if (entry == null) return out;
        Part pages = live(entry.pages);
        Part part = pages != null ? pages : live(entry.commits);
        if (part == null) return out;
        boolean withStages = part == pages;
        int n = Math.min(part.items.size(), Pipelines.PROJECT_PIPELINES_PAGE);
        for (int i = 0; i < n; i++) {
            out.add(copy(part.items.get(i), withStages, stagesComing));
        }
        return out;
    }

    private static Pipelines.ListItem copy(Pipelines.ListItem item, boolean withStages,
            boolean stagesComing) {
        Pipelines.ListItem c = new Pipelines.ListItem();
        c.id = item.id;
        c.iid = item.iid;
        c.path = item.path;
        c.ref = item.ref;
        c.sha = item.sha;
        c.source = item.source;
        c.createdAt = item.createdAt;
        c.finishedAt = item.finishedAt;
        c.duration = item.duration;
        c.name = item.name;
        c.detailedStatus = item.detailedStatus;
        c.user = item.user;
        c.commitShortId = item.commitShortId;
        c.commitTitle = item.commitTitle;
        if (withStages) {
            c.stages.addAll(item.stages);
        } else {
            c.stagesPending = stagesComing;
        }
        return c;
    }

    /** Pull to refresh on either tab: the merge request's kept pipelines are forgotten. */
    public synchronized void clear(String projectPath, int iid) {
        String key = keyOf(projectPath, iid);
        mEntries.remove(key);
        mCleared.remove(key);
        mCleared.put(key, ++mSeq);
        Iterator<Long> it = mCleared.values().iterator();
        int extra = mCleared.size() - KEEP_CLEARED;
        while (extra-- > 0 && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    private void prune() {
        Iterator<Entry> it = mEntries.values().iterator();
        while (it.hasNext()) {
            Entry entry = it.next();
            if (live(entry.pages) == null) entry.pages = null;
            if (live(entry.commits) == null) entry.commits = null;
            if (entry.pages == null && entry.commits == null) it.remove();
        }
        it = mEntries.values().iterator();
        int extra = mEntries.size() - KEEP_MERGE_REQUESTS;
        while (extra-- > 0 && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    /** How many merge requests are kept, for tests. */
    synchronized int size() {
        return mEntries.size();
    }
}
