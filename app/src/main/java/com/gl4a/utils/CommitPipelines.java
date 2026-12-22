package com.gl4a.utils;

import android.net.Uri;

import androidx.annotation.Nullable;

import com.gl4a.gitlab.model.GitLabCommit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Scheduler;
import io.reactivex.Single;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.schedulers.Schedulers;

/**
 * THE way commit rows get their pipeline status (#398), as GitLab web's commit lists show each
 * commit's newest pipeline: one per list, kept by its screen. The list is shown at once, as
 * before; the statuses are asked for next to it, and only the rows they're for are bound again
 * when the answer comes ({@link Listener}), so nothing waits for them and nothing moves. Asked
 * only for a role that may see the project's pipelines and where CI/CD is on (ProjectAccess,
 * from the project the screen already looked up, ProjectLookup), once per list until it's
 * refreshed. A project's commits come with one query per page (Pipelines.loadCommitStatuses);
 * a merge request's from its own pipelines: from the merge request's store where its Pipelines
 * tab already loaded them (MergeRequestPipelinesStore, #390), else in one request without
 * stages (Pipelines.loadMergeRequestPipelines). Best effort: without an answer, the rows stay
 * as they are, with no error.
 */
public final class CommitPipelines {
    /** Told, on the main thread, which rows now have their pipeline's status. */
    public interface Listener {
        void onPipelinesFound(List<GitLabCommit> commits);
    }

    /** Whether the user's role may see a project's pipelines, by its full path. */
    interface Access {
        Single<Boolean> canSeePipelines(String projectPath);
    }

    /** Commits' newest pipelines in a project, by their SHAs (Pipelines.loadCommitStatuses). */
    interface CommitStatuses {
        Single<Map<String, Pipelines.Summary>> load(String projectPath, List<String> shas);
    }

    /** Whether the user's role may see the project's pipelines; asked once per list. */
    private volatile Boolean mCanSeePipelines;
    private final CompositeDisposable mRequests = new CompositeDisposable();
    private final Access mAccess;
    private final Scheduler mBackground;
    private final Scheduler mMain;
    private final CommitStatuses mCommitStatuses;
    private final CommitStatusCache mFirstPages;

    public CommitPipelines() {
        // As the merge request list asks it (#351), from the project's kept answer
        this(projectPath -> ProjectLookup.byPath(Uri.encode(projectPath), false)
                        .map(r -> ProjectAccess.canSeePipelines(
                                r.isSuccessful() ? r.body() : null)),
                Schedulers.io(), AndroidSchedulers.mainThread());
    }

    /** With its project rule and threads given, for tests. */
    CommitPipelines(Access access, Scheduler background, Scheduler main) {
        this(access, background, main, Pipelines::loadCommitStatuses);
    }

    /** With GitLab's answers given too, for tests. */
    CommitPipelines(Access access, Scheduler background, Scheduler main,
            CommitStatuses commitStatuses) {
        this(access, background, main, commitStatuses, null);
    }

    /** With the branches' first pages' kept answers given too, for tests. */
    CommitPipelines(Access access, Scheduler background, Scheduler main,
            CommitStatuses commitStatuses, @Nullable CommitStatusCache firstPages) {
        mAccess = access;
        mBackground = background;
        mMain = main;
        mCommitStatuses = commitStatuses;
        mFirstPages = firstPages;
    }

    /** A page's statuses and tags (CommitPages.load), given for tests. */
    interface PageLoader {
        Single<CommitPages.Answer> load(String projectPath, List<String> shas,
                @Nullable String ref, @Nullable String file, @Nullable String afterSha,
                boolean statuses);
    }

    private PageLoader mPages = CommitPages::load;

    /** For tests: GitLab's answers for a page with its tags. */
    @androidx.annotation.VisibleForTesting
    void setPageLoader(PageLoader pages) {
        mPages = pages;
    }

    /**
     * A page of rows with their tags too (#398): the Commits tab's later pages and a file's
     * history, whose rows come from REST without them. Their statuses and tags in one request
     * (CommitPages: the page's status query with the branch's commits after the previous
     * page's last one, {@code afterSha}, null for the first page), the tags alone where the
     * role may not see pipelines; told to {@code listener} when it comes, as the statuses.
     */
    public void fillPage(@Nullable String projectPath, @Nullable String ref,
            @Nullable String file, @Nullable String afterSha,
            @Nullable Collection<GitLabCommit> commits, Listener listener) {
        List<GitLabCommit> rows = notAsked(commits);
        if (projectPath == null || rows.isEmpty()) return;
        List<String> shas = new ArrayList<>();
        for (GitLabCommit commit : rows) shas.add(commit.sha());
        for (GitLabCommit commit : rows) commit.pipelineAsked = true;
        mRequests.add(canSeePipelines(projectPath)
                .flatMap(allowed -> mPages.load(projectPath, shas, ref, file, afterSha,
                        allowed))
                .subscribeOn(mBackground)
                .observeOn(mMain)
                .doOnDispose(() -> {
                    for (GitLabCommit commit : rows) {
                        if (commit.pipeline == null && commit.tags == null) {
                            commit.pipelineAsked = false;
                        }
                    }
                })
                .subscribe(answer -> {
                    List<GitLabCommit> changed = new ArrayList<>();
                    for (GitLabCommit commit : rows) {
                        boolean found = false;
                        Pipelines.Summary pipeline = answer.statuses.get(commit.sha());
                        if (pipeline != null) {
                            commit.pipeline = pipeline;
                            found = true;
                        }
                        List<String> tags = answer.tags != null
                                ? answer.tags.get(commit.sha()) : null;
                        if (tags != null && !tags.isEmpty()) {
                            commit.tags = tags;
                            found = true;
                        }
                        // The signature's status, for the row's badge (#398)
                        String signature = answer.signatures != null
                                ? answer.signatures.get(commit.sha()) : null;
                        if (signature != null) {
                            commit.signatureStatus = signature;
                            found = true;
                        }
                        if (found) changed.add(commit);
                    }
                    if (!changed.isEmpty()) listener.onPipelinesFound(changed);
                }, error -> {
                    for (GitLabCommit commit : rows) {
                        commit.pipelineAsked = false;
                    }
                }));
    }

    private CommitStatusCache firstPages() {
        return mFirstPages != null ? mFirstPages : CommitStatusCache.shared();
    }

    /** Pull to refresh: the role may have changed, and the answers on their way are stale. */
    public void reset() {
        mCanSeePipelines = null;
        mRequests.clear();
    }

    /** The screen's list is gone: its answers aren't wanted any more. */
    public void cancel() {
        mRequests.clear();
    }

    /**
     * Asks for the newest pipelines of these commits of the project at {@code projectPath}
     * (GitLab's full path), those not asked for yet, and tells {@code listener} of those found.
     */
    public void fill(@Nullable String projectPath, @Nullable Collection<GitLabCommit> commits,
            Listener listener) {
        List<GitLabCommit> rows = notAsked(commits);
        if (projectPath == null || rows.isEmpty()) return;
        List<String> shas = new ArrayList<>();
        for (GitLabCommit commit : rows) {
            shas.add(commit.sha());
        }
        fill(projectPath, rows, () -> mCommitStatuses.load(projectPath, shas), listener);
    }

    /**
     * A branch's first page of commits (the project's overview's, which the About tab's last
     * commit and the Commits tab's first page share, #398): their statuses in the same one
     * query as any page, kept a minute per account, project and branch (CommitStatusCache), so
     * whichever screen asks first asks GitLab and the other takes its answer, also while it's
     * on its way: one request either way. Rows whose status is already kept get it at once,
     * before they're bound; the rest are told to {@code listener} when it comes. Every row is
     * given its status, whoever asked, so none is left out by another screen's asking.
     * {@code force} (pull to refresh) asks again unless the other screen just did.
     */
    public void fillFirstPage(@Nullable String projectPath, @Nullable String ref,
            @Nullable Collection<GitLabCommit> commits, boolean force, Listener listener) {
        List<GitLabCommit> rows = new ArrayList<>();
        List<String> shas = new ArrayList<>();
        if (commits != null) {
            for (GitLabCommit commit : commits) {
                if (commit == null || commit.sha() == null) continue;
                rows.add(commit);
                shas.add(commit.sha());
            }
        }
        if (projectPath == null || ref == null || rows.isEmpty()) return;
        // Kept already: the rows have it before they're bound, no request
        Map<String, Pipelines.Summary> known =
                force ? null : firstPages().known(projectPath, ref, shas);
        if (known != null) {
            for (GitLabCommit commit : rows) {
                commit.pipeline = known.get(commit.sha());
                commit.pipelineAsked = true;
            }
            return;
        }
        for (GitLabCommit commit : rows) {
            commit.pipelineAsked = true;
        }
        mRequests.add(canSeePipelines(projectPath)
                .flatMap(allowed -> allowed
                        ? firstPages().load(projectPath, ref, shas, force)
                        : Single.<Map<String, Pipelines.Summary>>just(new HashMap<>()))
                .subscribeOn(mBackground)
                .observeOn(mMain)
                .doOnDispose(() -> {
                    for (GitLabCommit commit : rows) {
                        if (commit.pipeline == null) commit.pipelineAsked = false;
                    }
                })
                .subscribe(found -> {
                    List<GitLabCommit> changed = new ArrayList<>();
                    for (GitLabCommit commit : rows) {
                        Pipelines.Summary pipeline = found.get(commit.sha());
                        if (pipeline == null) continue;
                        commit.pipeline = pipeline;
                        changed.add(commit);
                    }
                    if (!changed.isEmpty()) listener.onPipelinesFound(changed);
                }, error -> {
                    for (GitLabCommit commit : rows) {
                        commit.pipelineAsked = false;
                    }
                }));
    }

    /** A merge request's pipelines for its Commits tab (Pipelines.loadMergeRequestPipelines). */
    interface MergeRequestStatuses {
        Single<Pipelines.MergeRequestPipelines> load(String projectPath, int iid, boolean force);
    }

    private MergeRequestStatuses mMergeRequestStatuses = Pipelines::loadMergeRequestPipelines;
    @Nullable private MergeRequestPipelinesStore mStore;

    /** For tests: GitLab's answers for a merge request, and its store. */
    @androidx.annotation.VisibleForTesting
    void setMergeRequest(MergeRequestStatuses statuses, MergeRequestPipelinesStore store) {
        mMergeRequestStatuses = statuses;
        mStore = store;
    }

    private MergeRequestPipelinesStore store() {
        return mStore != null ? mStore : MergeRequestPipelinesStore.shared();
    }

    /**
     * A merge request's commits: each one's first pipeline among the merge request's in
     * GitLab's order (its merge request pipelines first, then its branch's, each newest
     * first), as its Pipelines tab lists them. From the merge request's store first (#390),
     * with no request, where it can answer every row (its Pipelines tab loaded its whole list,
     * or every row's commit): the rows have it at once. Else asked as before, in one request
     * without stages (its answer also goes into the store).
     */
    public void fillMergeRequest(@Nullable String projectPath, int iid,
            @Nullable Collection<GitLabCommit> commits, boolean force, Listener listener) {
        List<GitLabCommit> rows = notAsked(commits);
        if (projectPath == null || iid <= 0 || rows.isEmpty()) return;
        List<String> shas = new ArrayList<>();
        for (GitLabCommit commit : rows) shas.add(commit.sha());
        // What GitLab already gave this account's Pipelines tab: no role check needed either
        Map<String, Pipelines.Summary> known = store().statuses(projectPath, iid, shas);
        if (known != null) {
            List<GitLabCommit> changed = new ArrayList<>();
            for (GitLabCommit commit : rows) {
                commit.pipelineAsked = true;
                Pipelines.Summary pipeline = known.get(commit.sha());
                if (pipeline == null) continue;
                commit.pipeline = pipeline;
                changed.add(commit);
            }
            // Also rows already bound get it
            if (!changed.isEmpty()) listener.onPipelinesFound(changed);
            return;
        }
        fill(projectPath, rows, () -> mMergeRequestStatuses
                .load(projectPath, iid, force)
                .map(Pipelines::statusesBySha), listener);
    }

    /**
     * The batches of {@link Pipelines#COMMIT_STATUS_BATCH} rows (counted from the list's start)
     * that hold the rows {@code first} to {@code last} in view, and the next one when the last
     * row in view is within {@link #NEAR} of it, so its icons are there as it scrolls in. Each
     * batch is one request, asked once (rows asked about are left out by {@link #fill}).
     */
    public static <T> List<List<T>> batchesInView(List<T> rows, int first, int last) {
        List<List<T>> out = new ArrayList<>();
        if (rows.isEmpty() || first < 0) return out;
        int size = Pipelines.COMMIT_STATUS_BATCH;
        int lastRow = Math.min(rows.size() - 1, Math.max(first, last) + NEAR);
        for (int batch = first / size; batch * size <= lastRow; batch++) {
            out.add(new ArrayList<>(rows.subList(batch * size,
                    Math.min(rows.size(), (batch + 1) * size))));
        }
        return out;
    }

    /** How near (in rows) the next batch is asked for before it comes into view. */
    static final int NEAR = 5;

    interface Statuses {
        Single<Map<String, Pipelines.Summary>> load();
    }

    /** Rows not asked about yet: a list shown again (e.g. turned) isn't asked again. */
    private static List<GitLabCommit> notAsked(@Nullable Collection<GitLabCommit> commits) {
        List<GitLabCommit> rows = new ArrayList<>();
        if (commits == null) return rows;
        for (GitLabCommit commit : commits) {
            if (commit != null && commit.sha() != null && !commit.pipelineAsked) {
                rows.add(commit);
            }
        }
        return rows;
    }

    /** Asks {@code statuses} about these rows, those not asked about yet. */
    void fill(String projectPath, Collection<GitLabCommit> commits, Statuses statuses,
            Listener listener) {
        List<GitLabCommit> rows = notAsked(commits);
        if (rows.isEmpty()) return;
        for (GitLabCommit commit : rows) {
            commit.pipelineAsked = true;
        }
        mRequests.add(canSeePipelines(projectPath)
                .flatMap(allowed -> allowed ? statuses.load()
                        : Single.<Map<String, Pipelines.Summary>>just(new HashMap<>()))
                .subscribeOn(mBackground)
                .observeOn(mMain)
                // Not answered (the list went away or was refreshed): asked when shown again
                .doOnDispose(() -> {
                    for (GitLabCommit commit : rows) {
                        if (commit.pipeline == null) commit.pipelineAsked = false;
                    }
                })
                .subscribe(found -> {
                    List<GitLabCommit> changed = new ArrayList<>();
                    for (GitLabCommit commit : rows) {
                        Pipelines.Summary pipeline = found.get(commit.sha());
                        if (pipeline == null) continue;
                        commit.pipeline = pipeline;
                        changed.add(commit);
                    }
                    if (!changed.isEmpty()) listener.onPipelinesFound(changed);
                }, error -> {
                    // Rows as they are; asked again when the list is loaded again
                    for (GitLabCommit commit : rows) {
                        commit.pipelineAsked = false;
                    }
                }));
    }

    /** Once per list, until it's refreshed. */
    private Single<Boolean> canSeePipelines(String projectPath) {
        Boolean known = mCanSeePipelines;
        if (known != null) return Single.just(known);
        return mAccess.canSeePipelines(projectPath)
                // Without the project's answer, as the other rules: GitLab decides
                .onErrorReturnItem(true)
                .doOnSuccess(allowed -> mCanSeePipelines = allowed);
    }

    /**
     * The project of a list's commits, as GitLab gives it now (their web addresses), else the
     * path the screen was opened with.
     */
    @Nullable
    public static String projectOf(@Nullable Collection<GitLabCommit> commits,
            @Nullable String fallback) {
        if (commits != null) {
            for (GitLabCommit commit : commits) {
                // THE one place a project's path comes from a web address (#348)
                String[] project = commit != null
                        ? ApiHelpers.projectFromWebUrl(commit.webUrl) : null;
                if (project != null) return project[0] + "/" + project[1];
            }
        }
        return fallback;
    }
}
