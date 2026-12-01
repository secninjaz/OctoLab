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
package com.gl4a.activities;
import com.gl4a.gitlab.service.GitLabIssueService;
import com.gl4a.gitlab.model.GitLabLabel;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.text.Editable;
import android.text.TextWatcher;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.gl4a.BaseActivity;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.adapter.IssueLabelAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.fragment.ConfirmationDialogFragment;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.InlineLoading;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.SingleFactory;
import com.gl4a.widget.DividerItemDecoration;

import java.util.List;

import io.reactivex.disposables.Disposable;

/**
 * The project's labels, as GitLab's Labels page (#359): each label with its description, a
 * search box that asks GitLab, Edit / Delete per label, and + for a new one. Creating and
 * editing a label is {@link LabelEditActivity}.
 */
public class IssueLabelListActivity extends BaseActivity implements
        RootAdapter.OnItemClickListener<GitLabLabel>, IssueLabelAdapter.OnLabelActionListener,
        ConfirmationDialogFragment.Callback, View.OnClickListener,
        RootAdapter.OnScrolledToFooterListener {
    public static Intent makeIntent(Context context, String repoOwner, String repoName,
            boolean fromPullRequest) {
        return new Intent(context, IssueLabelListActivity.class)
                .putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("from_pr", fromPullRequest);
    }

    private static final int ID_LOADER_LABELS = 0;
    // A short pause in typing before asking GitLab, as the picker's search (#354)
    private static final long SEARCH_DELAY_MS = 400;
    private static final String STATE_KEY_QUERY = "query";

    // A label created, changed or deleted: the list again from page 1, and the caller told
    private final ActivityResultLauncher<Intent> mEditLabelLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(() -> {
                loadLabels(true);
                setResult(RESULT_OK);
            })
    );

    private String mRepoOwner;
    private String mRepoName;
    private boolean mParentIsPullRequest;
    // Fix: cache the resolved projectId so that mutation methods (deleteLabel) and the edit
    // screen reuse the same ID that was used to load labels, avoiding inconsistent state on retry.
    private long mResolvedProjectId = -1L;

    private FloatingActionButton mFab;
    private IssueLabelAdapter mAdapter;
    // The project's labels a page of 100 at a time, the next as the list is scrolled to its
    // end: the first 100 were all it showed (#354). The page to ask for next, or null.
    private Integer mNextPage;
    private View mLoadingView;
    private Disposable mMoreSubscription;

    // What the search box asks GitLab for; empty for the plain list (#359)
    private String mQuery = "";
    private EditText mSearchView;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mSearchRunnable = this::applySearch;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            mQuery = savedInstanceState.getString(STATE_KEY_QUERY, "");
        }

        setContentView(R.layout.generic_list);
        setContentShown(false);

        mAdapter = new IssueLabelAdapter(this, this);
        mAdapter.setOnItemClickListener(this);

        RecyclerView recyclerView = findViewById(R.id.list);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.addItemDecoration(new DividerItemDecoration(this));
        recyclerView.setTag(R.id.FloatingActionButtonScrollEnabled, new Object());
        // The shared spinner while the next page loads, as other paged lists (#321)
        mLoadingView = InlineLoading.create(recyclerView);
        mLoadingView.setVisibility(View.GONE);
        mAdapter.setFooterView(mLoadingView, this);
        recyclerView.setAdapter(mAdapter);

        // The search box at the top, as on GitLab's Labels page (#359)
        View searchHeader = LayoutInflater.from(new ContextThemeWrapper(this, R.style.HeaderTheme))
                .inflate(R.layout.label_list_search, null);
        addHeaderView(searchHeader, false);
        mSearchView = searchHeader.findViewById(R.id.search);
        mSearchView.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                mHandler.removeCallbacks(mSearchRunnable);
                mHandler.postDelayed(mSearchRunnable, SEARCH_DELAY_MS);
            }
        });
        ((TextView) findViewById(android.R.id.empty)).setText(R.string.picker_nothing_found);

        CoordinatorLayout rootLayout = getRootLayout();
        mFab = (FloatingActionButton) getLayoutInflater().inflate(
                R.layout.add_fab, rootLayout, false);
        mFab.setOnClickListener(this);
        rootLayout.addView(mFab);
        updateFabVisibility();

        loadLabels(false);
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(R.string.issue_labels);
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's display name for the project, as on its own screen (#157)
        return com.gl4a.utils.ProjectTitles.project(this, mRepoOwner, mRepoName);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mRepoOwner = extras.getString("owner");
        mRepoName = extras.getString("repo");
        mParentIsPullRequest = extras.getBoolean("from_pr", false);
    }

    @Override
    protected boolean canSwipeToRefresh() {
        // swipe-to-refresh doesn't make much sense in the
        // interaction model of this activity
        return false;
    }

    @Override
    public void onRefresh() {
        setContentShown(false);
        mAdapter.clear();
        loadLabels(true);
        super.onRefresh();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_KEY_QUERY, mQuery);
    }

    @Override
    public void onItemClick(GitLabLabel item) {
        if (item.isEditableInProject()) onEditLabel(item);
    }

    @Override
    public void onEditLabel(GitLabLabel label) {
        mEditLabelLauncher.launch(LabelEditActivity.makeEditIntent(this,
                mRepoOwner, mRepoName, mResolvedProjectId, label));
    }

    @Override
    public void onDeleteLabel(GitLabLabel label) {
        LabelEditActivity.confirmDelete(this, label);
    }

    @Override
    protected Intent navigateUp() {
        return IssueListActivity.makeIntent(this, mRepoOwner, mRepoName, mParentIsPullRequest);
    }

    @Override
    public void onClick(View view) {
        // A new label on its own screen, as on GitLab (#359)
        mEditLabelLauncher.launch(LabelEditActivity.makeCreateIntent(this,
                mRepoOwner, mRepoName, mResolvedProjectId));
    }

    @Override
    protected void onDestroy() {
        mHandler.removeCallbacks(mSearchRunnable);
        cancelLoadingMore();
        super.onDestroy();
    }

    /** The search box's text, asked for after a pause in typing; the plain list when empty. */
    private void applySearch() {
        if (mSearchView == null || isFinishing()) return;
        String query = mSearchView.getText().toString().trim();
        if (query.equals(mQuery)) return;
        mQuery = query;
        ((RecyclerView) findViewById(R.id.list)).scrollToPosition(0);
        loadLabels(true);
    }

    @Override
    public void onScrolledToFooter() {
        if (mNextPage == null || mMoreSubscription != null) {
            return;
        }
        final int page = mNextPage;
        final String search = mQuery.isEmpty() ? null : mQuery;
        GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
        mMoreSubscription = getProjectIdSingle()
                .flatMap(projectId -> service.getLabels(projectId, search, page, 100))
                .map(this::toLabelPage)
                .compose(RxUtils::doInBackground)
                .subscribe(result -> {
                    mMoreSubscription = null;
                    mAdapter.addAll(result.first);
                    setNextPage(result.second);
                }, error -> {
                    mMoreSubscription = null;
                    setNextPage(null);
                    // The labels loaded so far stay; only the message says it failed
                    handleActionFailure("Loading more labels failed", error);
                });
    }

    private void cancelLoadingMore() {
        if (mMoreSubscription != null) {
            mMoreSubscription.dispose();
            mMoreSubscription = null;
        }
    }

    private void setNextPage(Integer nextPage) {
        mNextPage = nextPage;
        mLoadingView.setVisibility(nextPage != null ? View.VISIBLE : View.GONE);
    }

    /** A page of labels for the list, and the page after it (null if none). */
    private android.util.Pair<List<GitLabLabel>, Integer> toLabelPage(
            retrofit2.Response<List<GitLabLabel>> response) throws Exception {
        ApiHelpers.throwOnFailure(response);
        com.gl4a.gitlab.model.GitLabPage<GitLabLabel> page = ApiHelpers.toPage(response);
        return android.util.Pair.create(page.items(), page.next());
    }

    @Override
    public void onConfirmed(String tag, Parcelable data) {
        deleteLabel((GitLabLabel) data);
    }

    private void updateFabVisibility() {
        boolean visible = Gl4Application.get().isAuthorized();
        mFab.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private io.reactivex.Single<Long> getProjectIdSingle() {
        // Fix: reuse the resolved projectId from loadLabels() rather than issuing a fresh
        // lookup for every mutation, avoiding potential inconsistency if the lookup result
        // differs across retries.
        if (mResolvedProjectId > 0) {
            return io.reactivex.Single.just(mResolvedProjectId);
        }
        return SingleFactory.getProjectId(mRepoOwner, mRepoName)
                .doOnSuccess(id -> mResolvedProjectId = id);
    }

    private void deleteLabel(GitLabLabel label) {
        // As Edit Label deletes (#359)
        LabelEditActivity.deleteLabel(this, getProjectIdSingle(), label)
                .subscribe(result -> {
                    loadLabels(true);
                    setResult(RESULT_OK);
                }, error -> handleActionFailure("Deleting label failed", error));
    }

    /** The first page again, of the search if any; later pages as the list is scrolled (#354). */
    private void loadLabels(boolean force) {
        cancelLoadingMore();
        final String search = mQuery.isEmpty() ? null : mQuery;
        GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
        // Fix: cache the resolved projectId for reuse in mutation methods.
        SingleFactory.getProjectId(mRepoOwner, mRepoName)
                .doOnSuccess(id -> mResolvedProjectId = id)
                .flatMap(projectId -> service.getLabels(projectId, search, 1, 100))
                .map(this::toLabelPage)
                .compose(makeLoaderSingle(ID_LOADER_LABELS, force))
                .subscribe(result -> {
                    // A page of the list it replaces may have been on its way
                    cancelLoadingMore();
                    mAdapter.clear();
                    mAdapter.addAll(result.first);
                    setNextPage(result.second);
                    // "Nothing found" for a search without results; the plain list as before
                    setContentEmpty(search != null && result.first.isEmpty());
                    // A search after a failed load: the list again, not the old error
                    setErrorViewVisibility(false, null);
                    setContentShown(true);
                }, this::handleLoadFailure);
    }
}
