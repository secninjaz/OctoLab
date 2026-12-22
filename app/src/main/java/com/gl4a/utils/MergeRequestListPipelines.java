package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.gitlab.model.GitLabIssue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Observable;
import io.reactivex.Scheduler;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.observers.DisposableObserver;
import io.reactivex.schedulers.Schedulers;

/**
 * THE way rows of a merge request list that spans projects get their head pipeline's status
 * icon (#372): Home's merge request tabs (Assigned, Created, Reviews, Mentioned, Participating)
 * and Search (Merge requests, and All's merge requests). One per list, kept by its screen.
 * Each page's rows are shown at once, as before, and keep the icon's place while asked
 * (GitLabIssue.pipelinePending); the page's statuses are asked in one query beside the page's
 * own requests (Pipelines.loadMergeRequestStatuses, the fewest that fit GitLab's limit), and
 * only the rows they're for are bound again when the answer comes ({@link Listener}). The icon
 * is the project merge request list's (#351): IssueAdapter's, from GitLabIssue.pipelineStatus.
 * Best effort: without an answer the rows show no icon, with no error. A merge request row of
 * such a list keeps the icon's place (GitLabIssue.pipelinePlaceKept), also without a pipeline,
 * a refusal, a failure or a server not asked, so its title never wraps again and the column
 * stays steady.
 */
public final class MergeRequestListPipelines {
    /** Told, on the main thread, which rows' statuses came (with or without a pipeline). */
    public interface Listener {
        void onStatusesFound(List<GitLabIssue> rows);
    }

    /** GitLab's answers (Pipelines.loadMergeRequestStatuses); given for tests. */
    interface Loader {
        /** Whether the account's server is asked at all (Pipelines.asksMergeRequestStatuses). */
        boolean asks();

        Observable<Map<String, Pipelines.Summary>> load(Map<String, List<Integer>> iids);
    }

    private final CompositeDisposable mRequests = new CompositeDisposable();
    private final Loader mLoader;
    private final Scheduler mBackground;
    private final Scheduler mMain;
    // The rows asked about since the list was last refreshed
    private final List<GitLabIssue> mAsked = new ArrayList<>();

    public MergeRequestListPipelines() {
        this(new Loader() {
            @Override
            public boolean asks() {
                return Pipelines.asksMergeRequestStatuses();
            }

            @Override
            public Observable<Map<String, Pipelines.Summary>> load(
                    Map<String, List<Integer>> iids) {
                return Pipelines.loadMergeRequestStatuses(iids);
            }
        }, Schedulers.io(), AndroidSchedulers.mainThread());
    }

    MergeRequestListPipelines(Loader loader, Scheduler background, Scheduler main) {
        mLoader = loader;
        mBackground = background;
        mMain = main;
    }

    /** The project of a merge request's row: from GitLab's web address for it (#348). */
    @Nullable
    static String projectOf(GitLabIssue row) {
        String[] project = ApiHelpers.projectFromWebUrl(row.webUrl);
        return project != null ? project[0] + "/" + project[1] : null;
    }

    /**
     * The merge requests among a page's {@code items} (others, such as Search's issues, are
     * left alone) not asked about yet, by their projects: one request for them, the page's.
     */
    public void fill(@Nullable Collection<?> items, Listener listener) {
        List<GitLabIssue> rows = new ArrayList<>();
        Map<String, List<Integer>> byProject = new LinkedHashMap<>();
        if (items != null) {
            for (Object item : items) {
                if (!(item instanceof GitLabIssue)) continue;
                GitLabIssue row = (GitLabIssue) item;
                if (row.pipelineAsked || !row.isMergeRequest() || row.iid <= 0) continue;
                String project = projectOf(row);
                if (project == null) continue;
                // Kept from now on, whatever the answer, also where the server isn't asked
                // (pipelinePlaceKept): the column is the same on every row
                row.pipelinePlaceKept = true;
                rows.add(row);
                byProject.computeIfAbsent(project, k -> new ArrayList<>()).add(row.iid);
            }
        }
        if (rows.isEmpty() || !mLoader.asks()) return;
        for (GitLabIssue row : rows) {
            row.pipelineAsked = true;
            row.pipelinePending = true;
            mAsked.add(row);
        }
        // The page's own subscription: let go of once it's over, so a long list's finished
        // pages aren't kept
        DisposableObserver<Map<String, Pipelines.Summary>> page =
                new DisposableObserver<Map<String, Pipelines.Summary>>() {
                    @Override
                    public void onNext(Map<String, Pipelines.Summary> answer) {
                        List<GitLabIssue> changed = new ArrayList<>();
                        for (GitLabIssue row : rows) {
                            String project = projectOf(row);
                            String key = project != null
                                    ? Pipelines.mergeRequestKey(project, row.iid) : null;
                            if (!row.pipelinePending || key == null
                                    || !answer.containsKey(key)) {
                                continue;
                            }
                            Pipelines.Summary summary = answer.get(key);
                            row.pipelineStatus = summary != null
                                    ? summary.detailedStatus : null;
                            row.pipelinePending = false;
                            changed.add(row);
                        }
                        if (!changed.isEmpty()) listener.onStatusesFound(changed);
                    }

                    // Not asked again until the list is refreshed: no icons, nothing else
                    @Override
                    public void onError(Throwable error) {
                        mRequests.delete(this);
                        done(rows, listener);
                    }

                    @Override
                    public void onComplete() {
                        mRequests.delete(this);
                        done(rows, listener);
                    }
                };
        mRequests.add(page);
        mLoader.load(byProject)
                .subscribeOn(mBackground)
                .observeOn(mMain)
                // Not answered (the list went away or was refreshed): asked when shown again
                .doOnDispose(() -> {
                    for (GitLabIssue row : rows) {
                        if (row.pipelinePending) {
                            row.pipelinePending = false;
                            row.pipelineAsked = false;
                        }
                    }
                })
                .subscribe(page);
    }

    /** The pages still being asked, for tests. */
    int requestsInFlight() {
        return mRequests.size();
    }

    /** The page's requests are over: rows still waiting show no icon, in its kept place. */
    private static void done(List<GitLabIssue> rows, Listener listener) {
        List<GitLabIssue> changed = new ArrayList<>();
        for (GitLabIssue row : rows) {
            if (!row.pipelinePending) continue;
            row.pipelinePending = false;
            changed.add(row);
        }
        if (!changed.isEmpty()) listener.onStatusesFound(changed);
    }

    /**
     * Pull to refresh (or a list loaded again after an item changed): the answers on their way
     * are stale, and every row is asked again, also rows the list shows again as they were.
     */
    public void reset() {
        mRequests.clear();
        for (GitLabIssue row : mAsked) {
            row.pipelineAsked = false;
            row.pipelinePending = false;
        }
        mAsked.clear();
    }

    /** The screen's list is gone: its answers aren't wanted any more. */
    public void cancel() {
        mRequests.clear();
    }
}
