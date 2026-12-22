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
import com.gl4a.gitlab.service.GitLabCommitService;
import com.gl4a.gitlab.model.GitLabCommit;

import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.List;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.view.LayoutInflater;
import android.view.View;

import com.gl4a.ApiRequestException;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.CommitActivity;
import com.gl4a.adapter.CommitAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.SingleFactory;

import io.reactivex.Single;

public class CommitCompareFragment extends ListDataBaseFragment<GitLabCommit> implements
        RootAdapter.OnItemClickListener<GitLabCommit> {
    public static CommitCompareFragment newInstance(String repoOwner, String repoName,
            String baseRef, String headRef) {
        return newInstance(repoOwner, repoName, -1, null, baseRef, null, headRef);
    }

    public static CommitCompareFragment newInstance(String repoOwner, String repoName,
            int pullRequestNumber, String baseRefLabel, String baseRef,
            String headRefLabel, String headRef) {
        Bundle args = new Bundle();
        args.putString("owner", repoOwner);
        args.putString("repo", repoName);
        args.putString("base", baseRef);
        args.putString("base_label", baseRefLabel);
        args.putString("head", headRef);
        args.putString("head_label", headRefLabel);
        args.putInt("pr", pullRequestNumber);

        CommitCompareFragment f = new CommitCompareFragment();
        f.setArguments(args);
        return f;
    }

    private String mRepoOwner;
    private String mRepoName;
    private String mBase;
    private String mBaseLabel;
    private String mHead;
    private String mHeadLabel;
    private int mPullRequestNumber;
    // Each row's pipeline status (#398)
    private final com.gl4a.utils.CommitPipelines mPipelines =
            new com.gl4a.utils.CommitPipelines();
    private CommitAdapter mAdapter;
    // A refresh asks the merge request's pipelines again (unless they were just asked)
    private boolean mForceNext;
    // A comparison's rows: their statuses are asked for a batch at a time, as they come into
    // view (rule 25)
    private List<GitLabCommit> mRows;
    private RecyclerView mRecyclerView;

    private final ActivityResultLauncher<Intent> mCommitLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(() -> onRefresh())
    );

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle args = getArguments();
        mRepoOwner = args.getString("owner");
        mRepoName = args.getString("repo");
        mBase = args.getString("base");
        mBaseLabel = args.getString("base_label");
        mHead = args.getString("head");
        mHeadLabel = args.getString("head_label");
        mPullRequestNumber = args.getInt("pr", -1);
    }

    @Override
    public void onRefresh() {
        // The role may have changed
        mPipelines.reset();
        // A merge request's kept pipelines are asked again, by both its tabs (#390)
        String project = project();
        if (mPullRequestNumber > 0 && project != null) {
            com.gl4a.utils.MergeRequestPipelinesStore.shared().clear(project,
                    mPullRequestNumber);
        }
        super.onRefresh();
    }

    @Override
    public void onDestroyView() {
        mPipelines.cancel();
        mRecyclerView = null;
        super.onDestroyView();
    }

    /**
     * The rows are shown at once, as before; GitLab's newest pipeline's status for each (#398)
     * appears in its row when it comes (CommitPipelines): a merge request's from its own
     * pipelines, from what its Pipelines tab already loaded where that answers every row, else
     * in one request without stages (#390); a
     * comparison's a batch of a page's size
     * at a time, for the rows in view or near it, more as the list is scrolled, as the
     * Commits list's later pages.
     */
    @Override
    protected void onAddData(RootAdapter<GitLabCommit, ?> adapter, List<GitLabCommit> data) {
        super.onAddData(adapter, data);
        if (mPullRequestNumber > 0) {
            mRows = null;
            mPipelines.fillMergeRequest(project(), mPullRequestNumber, data, mForceNext,
                    this::onPipelinesFound);
        } else {
            mRows = new ArrayList<>(data);
            // Before the rows are laid out: the first batch, which holds the first screen
            fillRowsInView(0, 0);
            // Once laid out, those in view (a list shown again may not be at its start)
            RecyclerView view = mRecyclerView;
            if (view != null) view.post(() -> fillVisibleRows(view));
        }
        mForceNext = false;
    }

    @Override
    protected void onRecyclerViewInflated(RecyclerView view, LayoutInflater inflater) {
        super.onRecyclerViewInflated(view, inflater);
        mRecyclerView = view;
        registerForContextMenu(view);
        view.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                fillVisibleRows(recyclerView);
            }
        });
    }

    private void fillVisibleRows(RecyclerView view) {
        if (!isAdded()) return;
        RecyclerView.LayoutManager lm = view.getLayoutManager();
        if (!(lm instanceof LinearLayoutManager)) return;
        LinearLayoutManager linear = (LinearLayoutManager) lm;
        fillRowsInView(linear.findFirstVisibleItemPosition(),
                linear.findLastVisibleItemPosition());
    }

    /** The batches holding the rows from {@code first} to {@code last} and those near them. */
    private void fillRowsInView(int first, int last) {
        List<GitLabCommit> rows = mRows;
        if (rows == null || rows.isEmpty() || first < 0) return;
        String project = com.gl4a.utils.CommitPipelines.projectOf(rows, project());
        for (List<GitLabCommit> batch
                : com.gl4a.utils.CommitPipelines.batchesInView(rows, first, last)) {
            mPipelines.fill(project, batch, this::onPipelinesFound);
        }
    }

    private void onPipelinesFound(List<GitLabCommit> found) {
        if (mAdapter != null && isAdded()) mAdapter.pipelinesFound(found);
    }

    @androidx.annotation.Nullable
    private String project() {
        return mRepoOwner != null && mRepoName != null ? mRepoOwner + "/" + mRepoName : null;
    }

    @Override
    public void onCreateContextMenu(android.view.ContextMenu menu, View v,
            android.view.ContextMenu.ContextMenuInfo menuInfo) {
        super.onCreateContextMenu(menu, v, menuInfo);
        // Copy commit SHA, Browse files at this commit (#398)
        com.gl4a.utils.CommitIds.addRowActions(menu);
    }

    @Override
    public boolean onContextItemSelected(android.view.MenuItem item) {
        if (!(item.getMenuInfo()
                instanceof com.gl4a.widget.ContextMenuAwareRecyclerView.RecyclerContextMenuInfo)
                || mAdapter == null) {
            return super.onContextItemSelected(item);
        }
        int position = ((com.gl4a.widget.ContextMenuAwareRecyclerView.RecyclerContextMenuInfo)
                item.getMenuInfo()).position;
        if (position < 0 || position >= mAdapter.getItemCount()) {
            return super.onContextItemSelected(item);
        }
        if (com.gl4a.utils.CommitIds.onRowAction(item, getView(),
                mAdapter.getItemFromAdapterPosition(position), mRepoOwner, mRepoName)) {
            return true;
        }
        return super.onContextItemSelected(item);
    }

    @Override
    protected int getEmptyTextResId() {
        return R.string.no_commits_found;
    }

    @Override
    protected RootAdapter<GitLabCommit, ? extends RecyclerView.ViewHolder> onCreateAdapter() {
        CommitAdapter adapter = new CommitAdapter(getActivity());
        adapter.setOnItemClickListener(this);
        // GitLab web's row actions on a long press (#398)
        adapter.setContextMenuSupported(true);
        mAdapter = adapter;
        return adapter;
    }

    @Override
    public void onItemClick(GitLabCommit commit) {
        Intent intent = CommitActivity.makeIntent(getActivity(),
                mRepoOwner, mRepoName, mPullRequestNumber, commit.sha());
        mCommitLauncher.launch(intent);
    }

    @Override
    protected Single<List<GitLabCommit>> onCreateDataSingle(boolean bypassCache) {
        final GitLabCommitService service = ServiceFactory.get(GitLabCommitService.class, bypassCache);
        mForceNext = bypassCache;

        Single<GitLabCommitService.GitLabCompare> compareSingle =
                SingleFactory.getProjectId(mRepoOwner, mRepoName)
                .flatMap(projectId -> service.compareCommits(projectId, mBase, mHead)
                        .map(ApiHelpers::throwOnFailure)
                        .onErrorResumeNext(error -> {
                            if (error instanceof ApiRequestException) {
                                ApiRequestException are = (ApiRequestException) error;
                                if (are.getStatus() == HttpURLConnection.HTTP_NOT_FOUND
                                        && mBaseLabel != null
                                        && mHeadLabel != null) {
                                    // 404: base branch history may have been rewritten; try labels.
                                    return service.compareCommits(projectId, mBaseLabel, mHeadLabel)
                                            .map(ApiHelpers::throwOnFailure);
                                }
                            }
                            return Single.error(error);
                        }));

        return compareSingle
                .<List<GitLabCommit>>map(compare -> compare.commits != null
                        ? com.gl4a.utils.CommitAuthors.attach(compare.commits) : new ArrayList<>())
                // Bummer, at least one branch was deleted.
                // Can't do anything here, so return an empty list.
                .compose(RxUtils.<List<GitLabCommit>>mapFailureToValue(HttpURLConnection.HTTP_NOT_FOUND, new ArrayList<>()));
    }
}