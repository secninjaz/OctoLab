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

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.view.MenuProvider;
import androidx.recyclerview.widget.RecyclerView;

import android.view.ContextMenu;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.CommitActivity;
import com.gl4a.adapter.CommitAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.service.GitLabCommitService;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.SingleFactory;
import com.gl4a.utils.StringUtils;
import com.gl4a.widget.ContextMenuAwareRecyclerView;

import java.net.HttpURLConnection;
import java.util.List;

import io.reactivex.Single;
import retrofit2.Response;

public class CommitListFragment extends PagedDataBaseFragment<GitLabCommit> implements MenuProvider {
    public interface ContextSelectionCallback {
        boolean baseSelectionAllowed();
        void onCommitSelectedAsBase(GitLabCommit commit);
    }

    private String mRepoOwner;
    private String mRepoName;
    private long mProjectId;
    private String mRef;
    private String mFilePath;
    private boolean mFollowRenames;
    private String mOverviewPath;

    private CommitAdapter mAdapter;
    private ContextSelectionCallback mCallback;
    // Each row's pipeline status, one query per page (#398)
    private final com.gl4a.utils.CommitPipelines mPipelines =
            new com.gl4a.utils.CommitPipelines();

    private final ActivityResultLauncher<Intent> mCommitLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(() -> onRefresh())
    );

    public static CommitListFragment newInstance(GitLabProject repo, String ref) {
        // Use path (URL-safe) not name() (display name) — path is what the API expects.
        // pathWithNamespace handles nested groups (e.g. "group/sub/project" → owner="group/sub").
        String ownerPath = repo.pathWithNamespace != null
                ? repo.pathWithNamespace.substring(0, Math.max(0, repo.pathWithNamespace.lastIndexOf('/')))
                : (repo.namespace != null ? repo.namespace.path : repo.owner().login());
        CommitListFragment f = newInstance(ownerPath, repo.path, repo.id(),
                StringUtils.isBlank(ref) ? repo.defaultBranch() : ref, null);
        // The project's Commits tab: its first page can come with the overview (#350)
        f.getArguments().putString("overview_path", repo.pathWithNamespace);
        return f;
    }

    public static CommitListFragment newInstance(String repoOwner, String repoName,
            long projectId, String ref, String filePath) {
        CommitListFragment f = new CommitListFragment();

        Bundle args = new Bundle();
        args.putString("owner", repoOwner);
        args.putString("repo", repoName);
        args.putLong("project_id", projectId);
        args.putString("ref", ref);
        args.putString("path", filePath);
        f.setArguments(args);

        return f;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mRepoOwner = getArguments().getString("owner");
        mRepoName = getArguments().getString("repo");
        mProjectId = getArguments().getLong("project_id");
        mRef = getArguments().getString("ref");
        mFilePath = getArguments().getString("path");
        mOverviewPath = getArguments().getString("overview_path");
        if (savedInstanceState != null) {
            mFollowRenames = savedInstanceState.getBoolean("follow_renames");
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("follow_renames", mFollowRenames);
    }

    @Override
    public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        if (mFilePath != null) {
            inflater.inflate(R.menu.commit_history_menu, menu);
        }
    }

    @Override
    public void onPrepareMenu(Menu menu) {
        MenuItem followItem = menu.findItem(R.id.follow_renames);
        if (followItem != null) {
            followItem.setChecked(mFollowRenames);
        }
    }

    @Override
    public boolean onMenuItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.follow_renames) {
            mFollowRenames = !mFollowRenames;
            item.setChecked(mFollowRenames);
            onRefresh();
            return true;
        }

        return false;
    }

    @Override
    public void onAttach(Context context) {
        super.onAttach(context);
        mCallback = context instanceof ContextSelectionCallback
                ? (ContextSelectionCallback) context : null;
        requireActivity().addMenuProvider(this);
    }

    @Override
    protected RootAdapter<GitLabCommit, ? extends RecyclerView.ViewHolder> onCreateAdapter() {
        mAdapter = new CommitAdapter(getActivity());
        // Every row has GitLab web's row actions (#398); choosing it as base only where it was
        mAdapter.setContextMenuSupported(true);
        return mAdapter;
    }

    @Override
    protected void onRecyclerViewInflated(RecyclerView view, LayoutInflater inflater) {
        super.onRecyclerViewInflated(view, inflater);
        registerForContextMenu(view);
    }

    @Override
    protected int getEmptyTextResId() {
        return R.string.no_commits_found;
    }

    @Override
    public void onItemClick(GitLabCommit commit) {
        // Pass mProjectId so CommitActivity can skip the project-path API lookup.
        Intent intent = CommitActivity.makeIntent(getActivity(),
                mRepoOwner, mRepoName, mProjectId, commit.sha());
        mCommitLauncher.launch(intent);
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {
        super.onCreateContextMenu(menu, v, menuInfo);
        if (mCallback != null && mCallback.baseSelectionAllowed()) {
            menu.add(Menu.NONE, R.id.select_as_branch_ref, Menu.NONE,
                    R.string.commit_use_as_ref);
        }
        // Copy commit SHA, Browse files at this commit (#398)
        com.gl4a.utils.CommitIds.addRowActions(menu);
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        ContextMenuAwareRecyclerView.RecyclerContextMenuInfo info =
                (ContextMenuAwareRecyclerView.RecyclerContextMenuInfo) item.getMenuInfo();
        if (info.position >= mAdapter.getItemCount()) {
            return false;
        }

        if (item.getItemId() == R.id.select_as_branch_ref) {
            GitLabCommit commit = mAdapter.getItemFromAdapterPosition(info.position);
            mCallback.onCommitSelectedAsBase(commit);
            return true;
        }
        if (com.gl4a.utils.CommitIds.onRowAction(item, getView(),
                mAdapter.getItemFromAdapterPosition(info.position), mRepoOwner, mRepoName)) {
            return true;
        }

        return super.onContextItemSelected(item);
    }

    private Single<Long> resolveProjectId() {
        if (mProjectId > 0) {
            return Single.just(mProjectId);
        }
        return SingleFactory.getProjectId(mRepoOwner, mRepoName)
                .doOnSuccess(id -> mProjectId = id);
    }

    @Override
    public void onRefresh() {
        // The role may have changed
        mPipelines.reset();
        super.onRefresh();
    }

    @Override
    public void onDestroyView() {
        mPipelines.cancel();
        super.onDestroyView();
    }

    /**
     * The page's rows are shown at once, as before; GitLab's newest pipeline's status for each
     * (#398), one query for the page, appears in its row when it comes (CommitPipelines).
     */
    @Override
    protected void onAddData(RootAdapter<GitLabCommit, ? extends RecyclerView.ViewHolder> adapter,
            java.util.Collection<GitLabCommit> data) {
        super.onAddData(adapter, data);
        String fallback = mOverviewPath != null ? mOverviewPath
                : mRepoOwner != null && mRepoName != null ? mRepoOwner + "/" + mRepoName
                : null;
        String project = com.gl4a.utils.CommitPipelines.projectOf(data, fallback);
        com.gl4a.utils.CommitPipelines.Listener listener = found -> {
            if (mAdapter != null && isAdded()) mAdapter.pipelinesFound(found);
        };
        boolean firstPage = adapter.getCount() == data.size();
        if (firstPage && mOverviewPath != null && mFilePath == null) {
            // The branch's first page, the About tab's last commit's too: one status request
            // for both, kept a minute; kept ones are on the rows before they're bound (#398)
            mPipelines.fillFirstPage(project, mRef, data, mForceNext, listener);
        } else {
            // Later pages and a file's history: their statuses and tags in one request, the
            // tags picked up after the previous page's last commit (#398)
            String afterSha = firstPage ? null
                    : adapter.getItem(adapter.getCount() - data.size() - 1).sha();
            mPipelines.fillPage(project, mRef, mFilePath, afterSha, data, listener);
        }
        mForceNext = false;
    }

    /**
     * Commits a page, as REST's per_page: one page is one status query (with its tags,
     * Pipelines.COMMIT_STATUS_BATCH, #398) and the overview's first page (ProjectOverview).
     */
    public static final int PER_PAGE = 25;

    // A refresh asks the first page's statuses again (unless the About tab just did)
    private boolean mForceNext;

    @Override
    protected Single<Response<GitLabPage<GitLabCommit>>> loadPage(int page, boolean bypassCache) {
        if (page == 1) mForceNext = bypassCache;
        final GitLabCommitService service =
                ServiceFactory.get(GitLabCommitService.class, bypassCache);

        if (page == 1 && mOverviewPath != null && mFilePath == null) {
            // The first page from the project's overview, shared with About and Files, when
            // it has it (#350); the next pages are asked for as before
            return com.gl4a.utils.ProjectOverview.get(mOverviewPath, mProjectId, mRef,
                            bypassCache)
                    .<Response<GitLabPage<GitLabCommit>>>flatMap(overview ->
                            overview.commits != null
                                    ? Single.just(Response.success(firstPage(overview)))
                                    : loadRestPage(service, page));
        }
        return loadRestPage(service, page);
    }

    private static GitLabPage<GitLabCommit> firstPage(
            com.gl4a.utils.ProjectOverview.Data overview) {
        List<GitLabCommit> commits = overview.commitsCopy();
        // As GitLab's page headers say it: page 2 follows when there are more
        return new GitLabPage<>(commits, 1, overview.moreCommits ? 2 : 0,
                overview.moreCommits ? 2 : 1, commits.size());
    }

    private Single<Response<GitLabPage<GitLabCommit>>> loadRestPage(GitLabCommitService service,
            int page) {
        return resolveProjectId()
                .flatMap(projectId -> service.listCommits(projectId, mRef, mFilePath, page,
                        PER_PAGE, null, null))
                .map(response -> {
                    // 409 is returned for empty repositories
                    if (response.code() == HttpURLConnection.HTTP_CONFLICT) {
                        return Response.success(new ApiHelpers.DummyPage<>());
                    }
                    if (response.isSuccessful()) {
                        // The accounts GitLab links these commits to, as for issue authors
                        com.gl4a.utils.CommitAuthors.attach(response.body());
                        GitLabPage<GitLabCommit> glPage = ApiHelpers.toPage(response);
                        return Response.success(glPage);
                    }
                    return Response.<GitLabPage<GitLabCommit>>error(
                            response.errorBody(), response.raw());
                });
    }
}
