/*
 * Copyright 2011 Azwan Adli Abdullah
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.gl4a.fragment;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.recyclerview.widget.RecyclerView;

import android.text.TextUtils;
import android.util.SparseArray;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.IssueActivity;
import com.gl4a.adapter.IssueAdapter;
import com.gl4a.adapter.RepositoryIssueAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.service.GitLabIssueService;
import com.gl4a.gitlab.service.GitLabMergeRequestService;
import com.gl4a.gitlab.service.GitLabSearchService;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.SingleFactory;

import io.reactivex.Single;
import retrofit2.Response;

public class IssueListFragment extends PagedDataBaseFragment<GitLabIssue> {
    private String mQuery;
    private String mSortMode;
    private String mOrder;
    private int mEmptyTextResId;
    private boolean mShowRepository;
    private String mIssueState;
    private String mScope;  // "assigned_to_me" | "created_by_me" | "all" | null for project-level
    private boolean mIsMR; // true for Merge Requests tab
    // Project-level mode fields
    private long mProjectId = -1L;
    private String mRepoOwner;
    private String mRepoName;
    private boolean mProjectMode; // true = use listIssues(projectId, ...) instead of personal feed
    private String mFilterLabel;
    private String mFilterMilestone;
    private String mFilterAssignee;
    // Cross-page dedup for Mentioned/Participating: tracks issue IDs already loaded on
    // previous pages so duplicates from overlapping parallel todo calls don't reappear.
    private final java.util.Set<Long> mSeenMentionedIds =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    private final ActivityResultLauncher<Intent> mIssueLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(() -> {
                // A new load of the list: the Mentioned tab's too, else the rows already seen
                // were dropped from it and its REST page went wrong (#377)
                resetMentionedLoad();
                // The rows' pipeline statuses asked again too (#372)
                this.mRowPipelines.reset();
                super.onRefresh();
            })
    );

    public static IssueListFragment newInstance(String query, String sortMode, String order,
            String state, int emptyTextResId, boolean showRepository) {
        return newInstance(query, sortMode, order, state, emptyTextResId, showRepository, "assigned_to_me", false);
    }

    public static IssueListFragment newInstance(String query, String sortMode, String order,
            String state, int emptyTextResId, boolean showRepository, String scope, boolean isMR) {
        IssueListFragment f = new IssueListFragment();

        Bundle args = new Bundle();
        args.putString("query", query);
        args.putString("sortmode", sortMode);
        args.putString("order", order);
        args.putInt("emptytext", emptyTextResId);
        args.putString("state", state);
        args.putBoolean("withrepo", showRepository);
        args.putString("scope", scope);
        args.putBoolean("isMR", isMR);
        args.putBoolean("project_mode", false);

        f.setArguments(args);
        return f;
    }

    /**
     * Creates a fragment that loads project-level issues via
     * GET /projects/:id/issues?state=...
     */
    public static IssueListFragment newInstanceForProject(
            long projectId, String repoOwner, String repoName,
            String sortMode, String order, String state, int emptyTextResId,
            boolean isMR, String filterLabel, String filterMilestone, String filterAssignee,
            String searchQuery) {
        IssueListFragment f = new IssueListFragment();
        Bundle args = new Bundle();
        args.putLong("project_id", projectId);
        args.putString("owner", repoOwner);
        args.putString("repo", repoName);
        args.putString("sortmode", sortMode);
        args.putString("order", order);
        args.putString("state", state);
        args.putInt("emptytext", emptyTextResId);
        args.putBoolean("isMR", isMR);
        args.putBoolean("project_mode", true);
        args.putString("filter_label", filterLabel);
        args.putString("filter_milestone", filterMilestone);
        args.putString("filter_assignee", filterAssignee);
        args.putString("query", searchQuery);
        f.setArguments(args);
        return f;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle args = getArguments();
        mQuery = args.getString("query");
        mSortMode = args.getString("sortmode");
        mOrder = args.getString("order");
        mEmptyTextResId = args.getInt("emptytext");
        mIssueState = args.getString("state");
        mShowRepository = args.getBoolean("withrepo");
        mScope = args.getString("scope", "assigned_to_me");
        mIsMR = args.getBoolean("isMR", false);
        mProjectMode = args.getBoolean("project_mode", false);
        if (mProjectMode) {
            mProjectId = args.getLong("project_id", -1L);
            mRepoOwner = args.getString("owner");
            mRepoName = args.getString("repo");
            mFilterLabel = args.getString("filter_label");
            mFilterMilestone = args.getString("filter_milestone");
            mFilterAssignee = args.getString("filter_assignee");
        }
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        switch (mIssueState != null ? mIssueState : "") {
            case ApiHelpers.IssueState.CLOSED:
                if (mIsMR) {
                    setHighlightColors(R.attr.colorMergeRequestClosed, R.attr.colorMergeRequestClosedDark);
                } else {
                    setHighlightColors(R.attr.colorIssueClosed, R.attr.colorIssueClosedDark);
                }
                break;
            case ApiHelpers.IssueState.MERGED:
                setHighlightColors(R.attr.colorPullRequestMerged,
                        R.attr.colorPullRequestMergedDark);
                break;
            default:
                setHighlightColors(R.attr.colorIssueOpen, R.attr.colorIssueOpenDark);
                break;
        }
    }

    private static java.util.List<GitLabIssue> mrStubs(
            java.util.List<com.gl4a.gitlab.model.GitLabMergeRequest> mrs) {
        java.util.List<GitLabIssue> stubs = new java.util.ArrayList<>();
        if (mrs == null) return stubs;
        for (com.gl4a.gitlab.model.GitLabMergeRequest mr : mrs) {
            GitLabIssue stub = new GitLabIssue();
            stub.iid = mr.iid; stub.title = mr.title; stub.state = mr.state;
            stub.author = mr.author; stub.createdAt = mr.createdAt; stub.updatedAt = mr.updatedAt;
            stub.webUrl = mr.webUrl; stub.commentsCount = mr.commentsCount; stub.projectId = mr.projectId;
            stub.labelNames = mr.labelNames; // carry colour data from with_labels_details
            // For the row's number line, as GitLab web's list (#382)
            stub.milestone = mr.milestone;
            stubs.add(stub);
        }
        return stubs;
    }

    @Override
    public void onItemClick(GitLabIssue issue) {
        if (mIsMR && issue.webUrl != null && issue.webUrl.contains("/-/merge_requests/")) {
            // Parse webUrl: https://host/[ns.../]project/-/merge_requests/iid
            try {
                java.util.List<String> segs =
                        android.net.Uri.parse(issue.webUrl).getPathSegments();
                int dashIdx = segs.indexOf("-");
                if (dashIdx >= 2) {
                    // Everything before the last segment before "-" is the namespace
                    String owner = android.text.TextUtils.join("/", segs.subList(0, dashIdx - 1));
                    String repo  = segs.get(dashIdx - 1);
                    startActivity(com.gl4a.activities.PullRequestActivity.makeIntent(
                            getActivity(), owner, repo, issue.iid));
                    return;
                }
            } catch (Exception ignored) {}
            // Fallback: open in custom tab
            com.gl4a.utils.IntentUtils.openLinkInternallyOrExternally(
                    getActivity(), android.net.Uri.parse(issue.webUrl));
        } else {
            mIssueLauncher.launch(IssueActivity.makeIntent(getActivity(), issue, issue.projectId));
        }
    }

    /**
     * A project's merge request list's rows with their head pipelines' statuses, as GitLab's
     * list (#351): one GraphQL query per page, next to the page's request. Best effort: if
     * it fails, the rows are shown without them. Not asked for a role that may not see the
     * project's pipelines (ProjectAccess), from the project the list already looked up.
     */
    private Single<Response<GitLabPage<GitLabIssue>>> withPipelineStatuses(
            Response<GitLabPage<GitLabIssue>> response) {
        GitLabPage<GitLabIssue> page = response.isSuccessful() ? response.body() : null;
        java.util.List<GitLabIssue> items = page != null ? page.items() : null;
        if (items == null || items.isEmpty()) return Single.just(response);
        // The project's path as GitLab gives it now (its rows' web addresses)
        String path = com.gl4a.utils.Pipelines.projectOf(items.get(0).webUrl);
        if (path == null) return Single.just(response);
        java.util.List<Integer> iids = new java.util.ArrayList<>();
        for (GitLabIssue item : items) {
            iids.add(item.iid);
        }
        return canSeePipelines(path)
                .flatMap(allowed -> allowed
                        ? com.gl4a.utils.Pipelines.loadMergeRequestStatuses(path, iids)
                        : Single.<java.util.Map<Integer, com.gl4a.utils.Pipelines.Summary>>just(
                                new java.util.HashMap<>()))
                .map(statuses -> {
                    for (GitLabIssue item : items) {
                        com.gl4a.utils.Pipelines.Summary summary = statuses.get(item.iid);
                        item.pipelineStatus = summary != null ? summary.detailedStatus : null;
                    }
                    return response;
                })
                .onErrorReturnItem(response);
    }

    /** Whether the user's role may see the project's pipelines; asked once per list. */
    private volatile Boolean mCanSeePipelines;

    private Single<Boolean> canSeePipelines(String projectPath) {
        Boolean known = mCanSeePipelines;
        if (known != null) return Single.just(known);
        return com.gl4a.utils.ProjectLookup.byPath(android.net.Uri.encode(projectPath), false)
                .map(r -> com.gl4a.utils.ProjectAccess.canSeePipelines(
                        r.isSuccessful() ? r.body() : null))
                // Without the project's answer, as the other rules: GitLab decides
                .onErrorReturnItem(true)
                .doOnSuccess(allowed -> mCanSeePipelines = allowed);
    }

    /** Home's merge request tabs' pipeline statuses (#372): one request per page. */
    private final com.gl4a.utils.MergeRequestListPipelines mRowPipelines =
            new com.gl4a.utils.MergeRequestListPipelines();

    /** Home's merge request tabs, whose rows are from many projects (#372). */
    private boolean spansProjects() {
        return mIsMR && !mProjectMode;
    }

    /**
     * Home's merge request tabs: the page's rows are shown at once, as before; their head
     * pipelines' statuses, one query for the page across its projects, appear in their rows
     * when they come (MergeRequestListPipelines, #372). A project's list waits for its own
     * (withPipelineStatuses, #351), unchanged.
     */
    @Override
    protected void onAddData(RootAdapter<GitLabIssue, ? extends RecyclerView.ViewHolder> adapter,
            java.util.Collection<GitLabIssue> data) {
        super.onAddData(adapter, data);
        if (!spansProjects()) return;
        mRowPipelines.fill(data, rows -> {
            if (isAdded()) IssueAdapter.pipelineStatusesFound(adapter, rows);
        });
    }

    @Override
    public void onDestroyView() {
        mRowPipelines.cancel();
        super.onDestroyView();
    }

    @Override
    public void onRefresh() {
        resetMentionedLoad();
        // Asked again for every row (#372)
        mRowPipelines.reset();
        // The role may have changed
        mCanSeePipelines = null;
        // Pull to refresh reads the activity feed again for the Participating tab (#267)
        mRebuildParticipation = true;
        super.onRefresh();
    }

    /**
     * A new load of the Mentioned tab: no rows seen yet, GraphQL asked again (#377). Pull to
     * refresh and coming back from an issue that changed.
     */
    private void resetMentionedLoad() {
        mSeenMentionedIds.clear();
        mMentionedRestThisLoad = false;
        mMentionedRestFromPage = 1;
        mMentionedRequests.reset();
        mMentionedFromGraphQL = false;
    }

    // The Participating tab (#267): the shared definition's list, built on its first page and
    // served from it for the next ones
    private java.util.List<GitLabIssue> mParticipating;
    private boolean mRebuildParticipation;
    private static final int PARTICIPATING_PAGE_SIZE = 25;

    private Single<Response<GitLabPage<GitLabIssue>>> loadParticipating(int page,
            boolean bypassCache) {
        Single<java.util.List<GitLabIssue>> all;
        if (page == 1 || mParticipating == null) {
            final boolean rebuild = mRebuildParticipation;
            mRebuildParticipation = false;
            final android.content.Context context = requireContext().getApplicationContext();
            final boolean mergeRequests = mIsMR;
            // The account is the one active now, even if it changes during the load (#282)
            final com.gl4a.utils.Participation participation =
                    com.gl4a.utils.Participation.forActiveAccount(context, bypassCache);
            all = Single.fromCallable(() -> participation.items(mergeRequests, null, rebuild))
                    .subscribeOn(io.reactivex.schedulers.Schedulers.io())
                    .doOnSuccess(items -> mParticipating = items);
        } else {
            all = Single.just(mParticipating);
        }
        // Open, or closed (merged MRs count as closed), as the tab's state toggle shows
        final String state = mIssueState != null ? mIssueState : "opened";
        return all.map(items -> {
            java.util.List<GitLabIssue> shown = new java.util.ArrayList<>();
            for (GitLabIssue item : items) {
                String itemState = "merged".equals(item.state) ? "closed"
                        : "locked".equals(item.state) ? "opened" : item.state;
                if (itemState == null || state.equals(itemState)) shown.add(item);
            }
            int from = (page - 1) * PARTICIPATING_PAGE_SIZE;
            int to = Math.min(shown.size(), from + PARTICIPATING_PAGE_SIZE);
            java.util.List<GitLabIssue> slice = from < to
                    ? new java.util.ArrayList<>(shown.subList(from, to))
                    : new java.util.ArrayList<>();
            boolean more = to < shown.size();
            int pages = (shown.size() + PARTICIPATING_PAGE_SIZE - 1) / PARTICIPATING_PAGE_SIZE;
            return Response.success(new GitLabPage<>(slice, page, more ? page + 1 : 0,
                    Math.max(1, pages), shown.size()));
        });
    }

    @Override
    protected RootAdapter<GitLabIssue, ? extends RecyclerView.ViewHolder> onCreateAdapter() {
        return mShowRepository
                ? new RepositoryIssueAdapter(getActivity())
                : new IssueAdapter(getActivity());
    }

    @Override
    protected int getEmptyTextResId() {
        return mEmptyTextResId;
    }

    /**
     * A filter as GitLab takes it: "No label" / "No milestone" (empty here) is "None", which
     * GitLab reads as without one; an empty value it ignored, listing everything (#330).
     */
    private static String none(String filter) {
        return filter != null && filter.isEmpty() ? "None" : filter;
    }

    /** "No assignee" is assignee_id=None; a person, their username. Issues and MRs (#331). */
    private String assigneeUsername() {
        return mFilterAssignee != null && mFilterAssignee.isEmpty() ? null : mFilterAssignee;
    }

    private String assigneeId() {
        return mFilterAssignee != null && mFilterAssignee.isEmpty() ? "None" : null;
    }

    @Override
    protected Single<Response<GitLabPage<GitLabIssue>>> loadPage(int page, boolean bypassCache) {
        if (mProjectMode && mIsMR) {
            // Project-level MRs: GET /projects/:id/merge_requests?state=...
            // Valid states: "opened" | "closed" | "merged" | "all"
            final com.gl4a.gitlab.service.GitLabMergeRequestService mrService =
                    ServiceFactory.get(com.gl4a.gitlab.service.GitLabMergeRequestService.class, bypassCache);
            final String mrState = mIssueState != null ? mIssueState : "opened";
            io.reactivex.Single<Long> projectIdSingle = mProjectId > 0
                    ? io.reactivex.Single.just(mProjectId)
                    : SingleFactory.getProjectId(mRepoOwner, mRepoName)
                            .doOnSuccess(id -> mProjectId = id);
            return projectIdSingle.flatMap(id ->
                    mrService.listMergeRequests(id, mrState,
                            none(mFilterLabel), none(mFilterMilestone), assigneeUsername(), assigneeId(),
                            page, 25, mSortMode, mOrder, mQuery, true)
                    .map(response -> {
                        if (!response.isSuccessful())
                            return Response.<GitLabPage<GitLabIssue>>error(response.errorBody(), response.raw());
                        return Response.success(ApiHelpers.toPage(
                                retrofit2.Response.success(mrStubs(response.body()), response.headers())));
                    }))
                    // GitLab's pipeline status for each row (#351)
                    .flatMap(this::withPipelineStatuses);
        } else if (mProjectMode) {
            // Project-level Issues: GET /projects/:id/issues?state=...
            final GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, bypassCache);
            String state = mIssueState != null ? mIssueState : "opened";
            if (mProjectId > 0) {
                return service.listIssues(mProjectId, state,
                        none(mFilterLabel), none(mFilterMilestone), assigneeUsername(), assigneeId(), page, 25,
                        mSortMode, mOrder, mQuery, true)
                        .map(response -> {
                            if (response.isSuccessful())
                                return Response.success(ApiHelpers.toPage(response));
                            return Response.<GitLabPage<GitLabIssue>>error(response.errorBody(), response.raw());
                        });
            } else {
                // Resolve projectId then load
                return SingleFactory.getProjectId(mRepoOwner, mRepoName)
                        .doOnSuccess(id -> mProjectId = id)
                        .flatMap(id -> service.listIssues(id, state,
                                none(mFilterLabel), none(mFilterMilestone), assigneeUsername(), assigneeId(), page, 25,
                                mSortMode, mOrder, mQuery, true))
                        .map(response -> {
                            if (response.isSuccessful())
                                return Response.success(ApiHelpers.toPage(response));
                            return Response.<GitLabPage<GitLabIssue>>error(response.errorBody(), response.raw());
                        });
            }
        } else if ("participating".equals(mScope)) {
            return loadParticipating(page, bypassCache);
        } else if (mIsMR && !"mentioned".equals(mScope) && !"participating".equals(mScope)) {
            // Merge Requests REST tabs: created_by_me / assigned_to_me / reviews_for_me
            // For the "closed" view, GitLab uses separate state=closed (rejected) and state=merged.
            // Combine both so users see all done MRs when they tap "Show Closed".
            final GitLabMergeRequestService mrService =
                    ServiceFactory.get(GitLabMergeRequestService.class, bypassCache);
            final String scope = mScope != null ? mScope : "assigned_to_me";
            final boolean showingClosed = "closed".equals(mIssueState);

            if (!showingClosed) {
                // Open MRs: straightforward single call
                return mrService.listMyMergeRequests(mIssueState, scope, page, 25, true)
                        .map(response -> {
                            if (!response.isSuccessful())
                                return Response.<GitLabPage<GitLabIssue>>error(response.errorBody(), response.raw());
                            return Response.success(ApiHelpers.toPage(
                                    retrofit2.Response.success(mrStubs(response.body()), response.headers())));
                        });
            } else {
                // Closed view: combine state=closed (rejected) and state=merged
                Single<Response<java.util.List<com.gl4a.gitlab.model.GitLabMergeRequest>>> closedCall =
                        mrService.listMyMergeRequests("closed", scope, page, 25, true)
                                .onErrorReturn(e -> retrofit2.Response.success(new java.util.ArrayList<>()));
                Single<Response<java.util.List<com.gl4a.gitlab.model.GitLabMergeRequest>>> mergedCall =
                        mrService.listMyMergeRequests("merged", scope, page, 25, true)
                                .onErrorReturn(e -> retrofit2.Response.success(new java.util.ArrayList<>()));
                return Single.zip(closedCall, mergedCall,
                        (Response<java.util.List<com.gl4a.gitlab.model.GitLabMergeRequest>> c,
                         Response<java.util.List<com.gl4a.gitlab.model.GitLabMergeRequest>> m) -> {
                    java.util.List<com.gl4a.gitlab.model.GitLabMergeRequest> combined = new java.util.ArrayList<>();
                    if (c.isSuccessful() && c.body() != null) combined.addAll(c.body());
                    if (m.isSuccessful() && m.body() != null) combined.addAll(m.body());
                    combined.sort((a, b) -> {
                        String da = a.updatedAt != null ? a.updatedAt : "";
                        String db = b.updatedAt != null ? b.updatedAt : "";
                        return db.compareTo(da);
                    });
                    boolean hasMore = (c.isSuccessful() && c.body() != null && c.body().size() >= 25)
                            || (m.isSuccessful() && m.body() != null && m.body().size() >= 25);
                    return Response.success(new GitLabPage<>(
                            mrStubs(combined), page, hasMore ? page + 1 : 0,
                            hasMore ? page + 2 : page, combined.size()));
                });
            }
        } else if ("mentioned".equals(mScope) || "participating".equals(mScope)) {
            // Mentioned / Participating via GitLab Todos API.
            // Strategy confirmed by Grok: standard offset pagination (page + per_page).
            // Mentioned  = action=mentioned + action=directly_addressed (both pending and done)
            // Participating = all action types (no action filter), both pending and done
            com.gl4a.gitlab.service.GitLabTodoService todoService =
                    ServiceFactory.get(com.gl4a.gitlab.service.GitLabTodoService.class, bypassCache);
            final String todoType = mIsMR ? "MergeRequest" : "Issue";
            final boolean isMentionedTab = "mentioned".equals(mScope);
            final String filterState = mIssueState != null ? mIssueState : "opened";
            // Use a generous per-page to cover all mentions in one shot. Pagination across
            // these parallel calls causes cross-page duplicates because each page is
            // deduplicated independently before being appended to the accumulated list.
            final int PER_PAGE = 50;

            // Issues' Mentioned tab: one GraphQL query a page, with what the rows show, labels'
            // colours too; REST as in 1.6.6 where the server's schema can't answer it
            // (remembered), or for the rest of a load after any other error (#377)
            if (isMentionedTab && !mIsMR && !mMentionedRestThisLoad
                    && !com.gl4a.utils.ServerCapabilities.is(
                            com.gl4a.ServiceFactory.currentServer(),
                            com.gl4a.utils.MentionedTodos.CAPABILITY,
                            com.gl4a.utils.MentionedTodos.REST)) {
                return loadMentionedIssues(page, bypassCache, filterState,
                        com.gl4a.utils.MentionedTodos.PAGE_SIZE);
            }
            // With REST, Issue to-dos, four requests a page, as 1.6.6.
            // REST after GraphQL failed mid-load starts from its own first page (what was
            // already shown is skipped below), so nothing is missed between the two (#377)
            final int restPage = isMentionedTab && !mIsMR && mMentionedRestThisLoad
                    ? Math.max(1, page - mMentionedRestFromPage + 1) : page;
            if (isMentionedTab && !mIsMR) mMentionedFromGraphQL = false;

            // onePage: fetch one (action, state) slice for the current page number.
            // Returns the response so we can inspect X-Next-Page for pagination.
            java.util.function.BiFunction<String, String,
                    Single<Response<java.util.List<com.gl4a.gitlab.model.GitLabTodo>>>>
                    onePage = (action, state) ->
                        todoService.listTodos(todoType, action, state, restPage, PER_PAGE)
                                .onErrorReturn(e -> retrofit2.Response.success(new java.util.ArrayList<>()));

            // Build the parallel call set:
            //   Mentioned    → 4 calls: (mentioned|directly_addressed) × (pending|done)
            //   Participating → 2 calls: (all actions) × (pending|done)
            final java.util.List<Single<Response<java.util.List<com.gl4a.gitlab.model.GitLabTodo>>>>
                    calls = new java.util.ArrayList<>();
            if (isMentionedTab) {
                calls.add(onePage.apply("mentioned",           "pending"));
                calls.add(onePage.apply("mentioned",           "done"));
                calls.add(onePage.apply("directly_addressed",  "pending"));
                calls.add(onePage.apply("directly_addressed",  "done"));
            } else {
                calls.add(onePage.apply(null, "pending"));
                calls.add(onePage.apply(null, "done"));
            }

            return Single.zip(calls, results -> {
                // Collect all todos from every sub-call, in the order of the calls
                java.util.List<com.gl4a.gitlab.model.GitLabTodo> allTodos = new java.util.ArrayList<>();
                int maxPageSize = 0; // track largest sub-response for next-page detection
                for (Object result : results) {
                    @SuppressWarnings("unchecked")
                    Response<java.util.List<com.gl4a.gitlab.model.GitLabTodo>> r =
                            (Response<java.util.List<com.gl4a.gitlab.model.GitLabTodo>>) result;
                    if (r.isSuccessful() && r.body() != null) {
                        allTodos.addAll(r.body());
                        maxPageSize = Math.max(maxPageSize, r.body().size());
                    }
                }
                java.util.List<GitLabIssue> issues = issuesOf(allTodos, filterState);
                // Enrich label colours: Todos API returns labels as plain strings.
                // Group issues by projectId and fetch label details in one call per project.
                java.util.Map<Long, java.util.List<Integer>> iidsByProject = new java.util.LinkedHashMap<>();
                for (GitLabIssue issue : issues) {
                    if (issue.projectId > 0 && issue.labelNames != null && !issue.labelNames.isEmpty()) {
                        iidsByProject.computeIfAbsent(issue.projectId,
                                k -> new java.util.ArrayList<>()).add(issue.iid);
                    }
                }
                if (!iidsByProject.isEmpty()) {
                    GitLabIssueService labelService =
                            ServiceFactory.get(GitLabIssueService.class, false);
                    com.gl4a.gitlab.service.GitLabMergeRequestService mrService =
                            ServiceFactory.get(
                                    com.gl4a.gitlab.service.GitLabMergeRequestService.class,
                                    false);
                    // Issues and MRs alike: iids[] with with_labels_details=true, one
                    // request per project, GitLab's own colours for exactly these labels.
                    // MRs matched names against the project's first 100 labels, so the rest
                    // were grey on big projects (#354).
                    java.util.Map<Long, java.util.Map<Integer, java.util.List<com.gl4a.gitlab.model.GitLabLabel>>>
                            labelMap = new java.util.HashMap<>();
                    for (java.util.Map.Entry<Long, java.util.List<Integer>> entry
                            : iidsByProject.entrySet()) {
                        try {
                            retrofit2.Response<java.util.List<GitLabIssue>> resp =
                                    (mIsMR
                                            ? mrService.getMergeRequestsByIidsAsIssues(
                                                    entry.getKey(), entry.getValue(), true, 100)
                                            : labelService.getIssuesByIids(
                                                    entry.getKey(), entry.getValue(), true, 100))
                                            .blockingGet();
                            if (resp.isSuccessful() && resp.body() != null) {
                                java.util.Map<Integer, java.util.List<com.gl4a.gitlab.model.GitLabLabel>> m =
                                        new java.util.HashMap<>();
                                for (GitLabIssue ei : resp.body()) {
                                    if (ei.labelNames != null) m.put(ei.iid, ei.labelNames);
                                }
                                labelMap.put(entry.getKey(), m);
                            }
                        } catch (Exception ignored) {}
                    }
                    for (GitLabIssue issue : issues) {
                        java.util.Map<Integer, java.util.List<com.gl4a.gitlab.model.GitLabLabel>> m =
                                labelMap.get(issue.projectId);
                        if (m != null && m.containsKey(issue.iid)) {
                            issue.labelNames = m.get(issue.iid);
                        }
                    }
                }
                // Cross-page dedup: filter out IDs already delivered on previous pages.
                // mSeenMentionedIds is cleared on onRefresh() so it resets with each fresh load.
                issues.removeIf(issue -> !mSeenMentionedIds.add(issue.id));
                // Pagination: if any sub-call returned a full page there may be more todos.
                boolean hasMore = maxPageSize >= PER_PAGE;
                return Response.success(new GitLabPage<>(
                        issues, page, hasMore ? page + 1 : 0,
                        hasMore ? page + 2 : page, issues.size()));
            });
        } else if (mScope != null && !mScope.isEmpty()) {
            // Personal issues: GET /issues?scope=assigned_to_me&state=opened
            final GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, bypassCache);
            String state = mIssueState != null ? mIssueState : "opened";
            return service.listMyIssues(state, mScope, page, 25, true)
                    .map(response -> {
                        if (response.isSuccessful())
                            return Response.success(ApiHelpers.toPage(response));
                        return Response.<GitLabPage<GitLabIssue>>error(response.errorBody(), response.raw());
                    });
        } else {
            // Search: GET /search?scope=issues&search=query
            final GitLabSearchService service = ServiceFactory.get(GitLabSearchService.class, bypassCache);
            return service.searchIssues("issues", mQuery, page, 25)
                    .map(response -> {
                        if (response.isSuccessful()) {
                            // Labels as names only: their colours in one query (#354)
                            com.gl4a.utils.LabelColors.attach(response.body());
                            return Response.success(ApiHelpers.toPage(response));
                        }
                        return Response.<GitLabPage<GitLabIssue>>error(response.errorBody(), response.raw());
                    });
        }
    }

    /**
     * The rows of to-dos: one per item, most recently notified first, in the chosen state;
     * for issues, not an epic or a group's own work item (#377).
     */
    private java.util.List<GitLabIssue> issuesOf(
            java.util.List<com.gl4a.gitlab.model.GitLabTodo> todos, String filterState) {
        // Deduplicate by issue.id; track most recent todo.createdAt for sort key
        java.util.Map<Long, String> latestDate = new java.util.HashMap<>();
        java.util.Map<Long, GitLabIssue> byId = new java.util.LinkedHashMap<>();
        for (com.gl4a.gitlab.model.GitLabTodo todo : todos) {
            GitLabIssue issue = todo.targetIssue();
            if (issue == null) continue;
            // A work item that is an epic or a group's own is no project issue (#377)
            if (!mIsMR && (todo.isEpic() || issue.projectId <= 0)) continue;
            // For MRs: treat "merged" as "closed" so merged MRs appear in the closed view
            String issueState = issue.state;
            if (com.gl4a.utils.ItemStates.isMerged(issueState)) {
                issueState = com.gl4a.utils.ItemStates.CLOSED;
            }
            if (issueState != null && !filterState.equals(issueState)) continue;
            String d = todo.createdAt != null ? todo.createdAt : "";
            String prev = latestDate.get(issue.id);
            if (prev == null || d.compareTo(prev) > 0) latestDate.put(issue.id, d);
            byId.putIfAbsent(issue.id, issue);
        }
        java.util.List<GitLabIssue> issues = new java.util.ArrayList<>(byId.values());
        // Sort most recently notified first
        issues.sort((a, b) ->
                latestDate.getOrDefault(b.id, "").compareTo(latestDate.getOrDefault(a.id, "")));
        return issues;
    }

    // The Mentioned tab's GraphQL cursors: the page each one starts (#377)
    private final java.util.Map<Integer, String> mMentionedCursors =
            new java.util.concurrent.ConcurrentHashMap<>();
    // This load of the Mentioned tab (#377): REST after a GraphQL error that isn't the schema's
    // (not remembered), from this page on; GraphQL requests sent; whether its last page came
    // from GraphQL
    private volatile boolean mMentionedRestThisLoad;
    private volatile int mMentionedRestFromPage = 1;
    // Its requests while nothing shows, through the shared limit (#377)
    private final com.gl4a.utils.EmptyPageAutoLoads mMentionedRequests =
            new com.gl4a.utils.EmptyPageAutoLoads(
                    com.gl4a.utils.MentionedTodos.MAX_CHAINED_REQUESTS);
    private volatile boolean mMentionedFromGraphQL;

    /**
     * Issues' Mentioned tab with GraphQL: a page whose to-dos are all in the other state (or
     * not project issues) shows nothing but isn't the end, so the list stays and loads the next
     * by itself, up to MentionedTodos.MAX_CHAINED_REQUESTS requests in all (1.6.6's first page
     * was 4); then, still with nothing, "No issues" as 1.6.6 (#377). Pull to refresh starts
     * again. With REST, as 1.6.6.
     */
    @Override
    protected boolean hasMoreToLoad() {
        return "mentioned".equals(mScope) && !mIsMR && !mProjectMode && mMentionedFromGraphQL
                && mMentionedRequests.canLoadMore()
                && hasNextPage();
    }

    /**
     * Issues' Mentioned tab, one GraphQL query a page (MentionedTodos, #377): the to-dos where
     * you were mentioned or addressed, pending and done, about issues GitLab sends either way,
     * with their labels' colours, so no more requests. 1.6.6: four REST requests a page and one
     * per project for the colours. Where the server's schema can't answer it, REST from then
     * on, as 1.6.6 (remembered for the server); after any other error, REST for the rest of
     * this load only; where it hasn't GitLab's features (or, one day, its widgets), once more
     * the other way, remembered too.
     */
    private Single<Response<GitLabPage<GitLabIssue>>> loadMentionedIssues(int page,
            boolean bypassCache, String filterState, int perPage) {
        if (page == 1) {
            mMentionedCursors.clear();
            mMentionedRequests.reset();
        }
        final String after = page == 1 ? null : mMentionedCursors.get(page);
        if (page > 1 && after == null) {
            // Nothing to continue from: the end
            return Single.just(Response.success(
                    new GitLabPage<GitLabIssue>(new java.util.ArrayList<>(), page, 0, page, 0)));
        }
        final String server = com.gl4a.ServiceFactory.currentServer();
        final boolean features = com.gl4a.utils.WorkItemWidgets.usesFeatures();
        return mentionedQuery(features, perPage, after)
                .<java.util.Map<String, Object>>flatMap(answer -> {
                    switch (com.gl4a.utils.MentionedTodos.outcomeOf(answer, features)) {
                        case OTHER_WIDGETS_WAY:
                            com.gl4a.utils.WorkItemWidgets.switchIfMissing(
                                    answer.get("errors"), features);
                            return mentionedQuery(!features, perPage, after)
                                    .flatMap(again -> {
                                        switch (com.gl4a.utils.MentionedTodos.outcomeOf(
                                                again, !features)) {
                                            case ANSWERED:
                                                return Single.just(again);
                                            case USE_REST:
                                                return useRest(server, again);
                                            default:
                                                return useRestThisLoad(page, again);
                                        }
                                    });
                        case USE_REST:
                            return useRest(server, answer);
                        case REST_THIS_TIME:
                            return useRestThisLoad(page, answer);
                        default:
                            return Single.just(answer);
                    }
                })
                .<Response<GitLabPage<GitLabIssue>>>flatMap(answer -> {
                    if (answer.isEmpty()) {
                        // REST, as 1.6.6: from now on for this server, or for this load
                        return loadPage(page, bypassCache);
                    }
                    com.gl4a.utils.MentionedTodos.Page todos =
                            com.gl4a.utils.MentionedTodos.parse(answer);
                    java.util.List<GitLabIssue> issues = issuesOf(todos.todos, filterState);
                    // Cross-page dedup, as REST's
                    issues.removeIf(issue -> !mSeenMentionedIds.add(issue.id));
                    boolean hasMore = todos.hasNextPage && todos.endCursor != null;
                    if (hasMore) mMentionedCursors.put(page + 1, todos.endCursor);
                    mMentionedFromGraphQL = true;
                    return Single.just(Response.success(new GitLabPage<>(issues, page,
                            hasMore ? page + 1 : 0, hasMore ? page + 2 : page, issues.size())));
                });
    }

    /**
     * The Mentioned query sent, counted for the load; failing (no answer, a timeout, an HTTP
     * error), an answer without data, so REST is asked for this load, as 1.6.6 (#377).
     */
    private Single<java.util.Map<String, Object>> mentionedQuery(boolean features,
            int perPage, String after) {
        mMentionedRequests.count();
        return ServiceFactory.getGraphQL(com.gl4a.gitlab.service.GitLabGraphQLService.class)
                .rawQuery(com.gl4a.utils.MentionedTodos.body(features, perPage, after))
                .map(response -> {
                    java.util.Map<String, Object> answer = ApiHelpers.throwOnFailure(response);
                    if (answer == null) throw new com.gl4a.ApiRequestException("No data");
                    return answer;
                })
                .onErrorReturn(error -> {
                    java.util.Map<String, Object> failed = new java.util.HashMap<>();
                    failed.put("errors", java.util.Collections.singletonList(
                            String.valueOf(error.getMessage())));
                    return failed;
                });
    }

    /** Remembers that the server can't answer the Mentioned query; an empty answer: REST. */
    private static Single<java.util.Map<String, Object>> useRest(String server,
            java.util.Map<String, Object> answer) {
        com.gl4a.utils.DebugLogger.get().log("API", "Mentioned: GitLab can't answer its"
                + " GraphQL query (" + answer.get("errors") + "); REST from now on");
        com.gl4a.utils.ServerCapabilities.put(server, com.gl4a.utils.MentionedTodos.CAPABILITY,
                com.gl4a.utils.MentionedTodos.REST);
        return Single.just(new java.util.HashMap<>());
    }

    /**
     * GraphQL failed for another reason than the server's schema (a timeout, GitLab's own
     * error, complexity): REST for the rest of this load, from this page on, not remembered;
     * the next load (pull to refresh, the tab opened again) asks GraphQL again (#377).
     */
    private Single<java.util.Map<String, Object>> useRestThisLoad(int page,
            java.util.Map<String, Object> answer) {
        com.gl4a.utils.DebugLogger.get().log("API", "Mentioned: GraphQL failed ("
                + answer.get("errors") + "); REST for this load");
        mMentionedRestFromPage = page;
        mMentionedRestThisLoad = true;
        return Single.just(new java.util.HashMap<>());
    }

    public static class SortDrawerHelper {
        private String mSortMode = "created_at";
        private boolean mSortAscending = false;

        private static final SparseArray<String[]> SORT_LOOKUP = new SparseArray<>();
        static {
            SORT_LOOKUP.put(R.id.sort_created_asc, new String[] { "created_at", "asc" });
            SORT_LOOKUP.put(R.id.sort_created_desc, new String[] { "created_at", "desc" });
            SORT_LOOKUP.put(R.id.sort_updated_asc, new String[] { "updated_at", "asc" });
            SORT_LOOKUP.put(R.id.sort_updated_desc, new String[] { "updated_at", "desc" });
            SORT_LOOKUP.put(R.id.sort_comments_asc, new String[] { "popularity", "asc" });
            SORT_LOOKUP.put(R.id.sort_comments_desc, new String[] { "popularity", "desc" });
        }

        public static int getMenuResId() {
            return R.menu.issue_list_sort;
        }

        public String getSortMode() {
            return mSortMode;
        }

        public String getSortOrder() {
            return mSortAscending ? "asc" : "desc";
        }

        public void setSortMode(String mode, String order) {
            if (findEntryIndex(mode, order) >= 0) {
                updateSortMode(mode, TextUtils.equals(order, "asc"));
            }
        }

        private static final String STATE_KEY_SORT_MODE = "issue_sort_mode";
        private static final String STATE_KEY_SORT_ORDER = "issue_sort_order";

        /**
         * Kept when the phone is turned: the lists come back as they were, sorted as chosen,
         * so the sort shown has to stay with them (#366).
         */
        public void saveState(Bundle outState) {
            outState.putString(STATE_KEY_SORT_MODE, getSortMode());
            outState.putString(STATE_KEY_SORT_ORDER, getSortOrder());
        }

        public void restoreState(Bundle savedInstanceState) {
            if (savedInstanceState != null) {
                setSortMode(savedInstanceState.getString(STATE_KEY_SORT_MODE),
                        savedInstanceState.getString(STATE_KEY_SORT_ORDER));
            }
        }

        public void updateMenuCheckState(Menu menu) {
            int index = findEntryIndex(getSortMode(), getSortOrder());
            if (index >= 0) {
                menu.findItem(SORT_LOOKUP.keyAt(index)).setChecked(true);
            }
        }

        /**
         * The side panel's item for the current sort, to show it checked whenever the panel
         * is built again (a filter changed, the phone turned, a link's sort applied); Newest
         * if none matches.
         */
        public int getMenuItemId() {
            int index = findEntryIndex(getSortMode(), getSortOrder());
            return index >= 0 ? SORT_LOOKUP.keyAt(index) : R.id.sort_created_desc;
        }

        public boolean handleItemSelection(MenuItem item) {
            String[] value = SORT_LOOKUP.get(item.getItemId());
            if (value == null) {
                return false;
            }

            updateSortMode(value[0], TextUtils.equals(value[1], "asc"));
            return true;
        }

        protected void updateSortMode(String sortMode, boolean ascending) {
            mSortAscending = ascending;
            mSortMode = sortMode;
        }

        private int findEntryIndex(String mode, String order) {
            for (int i = 0; i < SORT_LOOKUP.size(); i++) {
                String[] value = SORT_LOOKUP.valueAt(i);
                if (TextUtils.equals(mode, value[0]) && TextUtils.equals(order, value[1])) {
                    return i;
                }
            }
            return -1;
        }
    }
}
