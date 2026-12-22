package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

import io.reactivex.Single;

/**
 * A branch's first page of commits' pipeline statuses, kept a minute per account, project and
 * branch (#398), so the About tab's last commit and the Commits tab's first page (the same
 * commits, from the project's overview) share ONE status request: whichever asks first asks
 * GitLab, the other takes its answer, also while it's on its way. As the merge request
 * pipelines' answers (Pipelines.loadMergeRequestPipelines): a refresh asks again unless the
 * answer is a few seconds old; only an answer is kept; at most the newest few branches.
 */
final class CommitStatusCache {
    interface Clock {
        long now();
    }

    interface Scope {
        String key();
    }

    static final long KEEP_MS = 60_000;
    // A refresh takes an answer only this new: asked for by the same refresh, by the other tab
    static final long FRESH_MS = 5_000;
    static final int KEEP_BRANCHES = 10;

    private static final class Entry {
        final long at;
        final Set<String> shas;
        final Single<Map<String, Pipelines.Summary>> answer;
        volatile Map<String, Pipelines.Summary> done;

        Entry(long at, Set<String> shas, Single<Map<String, Pipelines.Summary>> answer) {
            this.at = at;
            this.shas = shas;
            this.answer = answer;
        }
    }

    private static CommitStatusCache sShared;

    /** The app's one cache: GitLab's answers, per signed-in account. */
    static synchronized CommitStatusCache shared() {
        if (sShared == null) {
            sShared = new CommitStatusCache(android.os.SystemClock::elapsedRealtime,
                    com.gl4a.ServiceFactory::scopeKey, Pipelines::loadCommitStatuses);
        }
        return sShared;
    }

    private final Clock mClock;
    private final Scope mScope;
    private final CommitPipelines.CommitStatuses mLoader;
    // Oldest first
    private final Map<String, Entry> mEntries = new LinkedHashMap<>();

    CommitStatusCache(Clock clock, Scope scope, CommitPipelines.CommitStatuses loader) {
        mClock = clock;
        mScope = scope;
        mLoader = loader;
    }

    private String keyOf(String projectPath, String ref) {
        return mScope.key() + "|" + projectPath.toLowerCase(Locale.ROOT) + "|" + ref;
    }

    @Nullable
    private Entry usable(String key, List<String> shas, long maxAge) {
        Entry entry = mEntries.get(key);
        if (entry == null || mClock.now() - entry.at >= maxAge) return null;
        return entry.shas.containsAll(shas) ? entry : null;
    }

    /**
     * The statuses of these commits of the branch: the kept answer when it covers them (and,
     * {@code force}, is a few seconds old at most), else one new request, kept for the next.
     */
    synchronized Single<Map<String, Pipelines.Summary>> load(String projectPath, String ref,
            List<String> shas, boolean force) {
        String key = keyOf(projectPath, ref);
        Entry kept = usable(key, shas, force ? FRESH_MS : KEEP_MS);
        if (kept != null) return kept.answer;
        long now = mClock.now();
        Entry[] mine = new Entry[1];
        Single<Map<String, Pipelines.Summary>> answer = mLoader.load(projectPath, shas)
                .doOnSuccess(found -> mine[0].done = found)
                // Only an answer is kept: a failure is asked again next time
                .doOnError(error -> forget(key, mine[0]))
                .cache();
        mine[0] = new Entry(now, new HashSet<>(shas), answer);
        mEntries.remove(key);
        mEntries.put(key, mine[0]);
        prune(now);
        return answer;
    }

    /** The kept answer for these commits, if it has come and covers them; else null. */
    @Nullable
    synchronized Map<String, Pipelines.Summary> known(String projectPath, String ref,
            List<String> shas) {
        Entry kept = usable(keyOf(projectPath, ref), shas, KEEP_MS);
        return kept != null ? kept.done : null;
    }

    private synchronized void forget(String key, Entry entry) {
        if (mEntries.get(key) == entry) mEntries.remove(key);
    }

    private void prune(long now) {
        Iterator<Entry> it = mEntries.values().iterator();
        while (it.hasNext()) {
            if (now - it.next().at >= KEEP_MS) it.remove();
        }
        it = mEntries.values().iterator();
        int extra = mEntries.size() - KEEP_BRANCHES;
        while (extra-- > 0 && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    /** How many branches' answers are kept, for tests. */
    synchronized int size() {
        return mEntries.size();
    }
}
