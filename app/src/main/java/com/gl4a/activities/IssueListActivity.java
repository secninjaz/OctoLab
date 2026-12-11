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

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.coordinatorlayout.widget.CoordinatorLayout;

import com.gl4a.utils.IntentUtils;
import com.gl4a.widget.SearchView;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import com.gl4a.BaseFragmentPagerActivity;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.fragment.GitLabPickerDialogFragment;
import com.gl4a.fragment.IssueListFragment;
import com.gl4a.fragment.LoadingListFragmentBase;
import com.gl4a.fragment.SingleChoiceDialogFragment;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.resolver.ListLinkParams;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.SingleFactory;
import com.gl4a.utils.UiUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import io.reactivex.Single;

public class IssueListActivity extends BaseFragmentPagerActivity implements
        View.OnClickListener, LoadingListFragmentBase.OnRecyclerViewCreatedListener,
        SearchView.OnCloseListener, SearchView.OnQueryTextListener,
        MenuItem.OnActionExpandListener, SingleChoiceDialogFragment.Callback,
        GitLabPickerDialogFragment.Callback {
    public static Intent makeIntent(Context context, String repoOwner, String repoName) {
        return makeIntent(context, repoOwner, repoName, -1L, false);
    }

    public static Intent makeIntent(Context context, String repoOwner, String repoName,
            long projectId) {
        return makeIntent(context, repoOwner, repoName, projectId, false);
    }

    public static Intent makeIntent(Context context, String repoOwner, String repoName,
            boolean isPullRequest) {
        return makeIntent(context, repoOwner, repoName, -1L, isPullRequest);
    }

    public static Intent makeIntent(Context context, String repoOwner, String repoName,
            long projectId, boolean isPullRequest) {
        return new Intent(context, IssueListActivity.class)
                .putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("project_id", projectId)
                .putExtra("is_pull_request", isPullRequest);
    }

    private static final int REQUEST_ISSUE_CREATE = 1001;
    private static final int REQUEST_ISSUE_AFTER_CREATE = 1002;

    private static final int ID_LOADER_COLLABORATOR_STATUS = 0;

    private String mRepoOwner;
    private String mRepoName;
    private String mUserLogin;
    private boolean mIsPullRequest;

    private String mSelectedLabel;
    private String mSelectedMilestone;
    private String mSelectedAssignee;
    // The picked label, milestone and assignee, shown checked at the top of their picker
    // even when beyond its loaded pages (#354)
    private GitLabPickerDialogFragment.Item mSelectedLabelItem;
    private GitLabPickerDialogFragment.Item mSelectedMilestoneItem;
    private GitLabPickerDialogFragment.Item mSelectedAssigneeItem;
    private String mSearchQuery;
    private boolean mSearchMode;
    private boolean mSearchIsExpanded;
    private int mSelectedParticipatingStatus = 0;

    private FloatingActionButton mCreateFab;
    private MenuItem mRemoveFilterButton;
    private IssueListFragment mOpenFragment;
    private Boolean mIsCollaborator;
    private long mProjectId = -1L;

    private final IssueListFragment.SortDrawerHelper mSortHelper =
            new IssueListFragment.SortDrawerHelper();

    private static final String STATE_KEY_SEARCH_QUERY = "search_query";
    private static final String STATE_KEY_SEARCH_MODE = "search_mode";
    private static final String STATE_KEY_SEARCH_IS_EXPANDED = "search_is_expanded";
    private static final String STATE_KEY_SELECTED_MILESTONE = "selected_milestone";
    private static final String STATE_KEY_SELECTED_LABEL = "selected_label";
    private static final String STATE_KEY_SELECTED_ASSIGNEE = "selected_assignee";
    private static final String STATE_KEY_SELECTED_LABEL_ITEM = "selected_label_item";
    private static final String STATE_KEY_SELECTED_MILESTONE_ITEM = "selected_milestone_item";
    private static final String STATE_KEY_SELECTED_ASSIGNEE_ITEM = "selected_assignee_item";
    private static final String STATE_KEY_PARTICIPATING_STATUS = "participating_status";

    private static final String LIST_QUERY = "is:%s %s repo:%s/%s %s %s %s %s %s";

    private static final int[] TITLES = new int[] {
        R.string.open, R.string.closed
    };

    private static final int[] PULL_REQUEST_TITLES = new int[] {
        R.string.open, R.string.closed, R.string.merged
    };

    // Issue tabs: Open(green) | Closed(blue)
    private static final int[][] ISSUE_HEADER_COLOR_ATTRS = new int[][] {
        { R.attr.colorIssueOpen, R.attr.colorIssueOpenDark },
        { R.attr.colorIssueClosed, R.attr.colorIssueClosedDark }
    };
    // MR tabs: Open(green) | Closed-unmerged(red) | Merged(purple)
    private static final int[][] MR_HEADER_COLOR_ATTRS = new int[][] {
        { R.attr.colorIssueOpen, R.attr.colorIssueOpenDark },
        { R.attr.colorMergeRequestClosed, R.attr.colorMergeRequestClosedDark },
        { R.attr.colorPullRequestMerged, R.attr.colorPullRequestMergedDark }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        // We're restoring instance state before calling super.onCreate() because some of the fields
        // are used to populate the right navigation drawer, which is done in BaseActivity.onCreate()
        if (savedInstanceState != null) {
            mSortHelper.restoreState(savedInstanceState);
            mSearchQuery = savedInstanceState.getString(STATE_KEY_SEARCH_QUERY);
            mSearchMode = savedInstanceState.getBoolean(STATE_KEY_SEARCH_MODE);
            mSearchIsExpanded = savedInstanceState.getBoolean(STATE_KEY_SEARCH_IS_EXPANDED);
            mSelectedMilestone = savedInstanceState.getString(STATE_KEY_SELECTED_MILESTONE);
            mSelectedLabel = savedInstanceState.getString(STATE_KEY_SELECTED_LABEL);
            mSelectedAssignee = savedInstanceState.getString(STATE_KEY_SELECTED_ASSIGNEE);
            mSelectedLabelItem = savedInstanceState.getParcelable(STATE_KEY_SELECTED_LABEL_ITEM);
            mSelectedMilestoneItem =
                    savedInstanceState.getParcelable(STATE_KEY_SELECTED_MILESTONE_ITEM);
            mSelectedAssigneeItem =
                    savedInstanceState.getParcelable(STATE_KEY_SELECTED_ASSIGNEE_ITEM);
            mSelectedParticipatingStatus = savedInstanceState.getInt(STATE_KEY_PARTICIPATING_STATUS);
        }
        // Opened from a GitLab link with its list's parameters (…/-/merge_requests?state=merged
        // &sort=created_date): shown with them, as if chosen here; turning the phone keeps
        // what's shown then instead
        ListLinkParams linkParams = savedInstanceState == null ? linkParams() : null;
        if (linkParams != null) {
            applyLinkParams(linkParams);
        }

        super.onCreate(savedInstanceState);
        mUserLogin = com.gl4a.utils.Accounts.myUsername();

        if (!mIsPullRequest && Gl4Application.get().isAuthorized()) {
            CoordinatorLayout rootLayout = getRootLayout();
            mCreateFab = (FloatingActionButton) getLayoutInflater().inflate(
                    R.layout.add_fab, rootLayout, false);
            mCreateFab.setOnClickListener(this);
            rootLayout.addView(mCreateFab);
            // No + while searching, as when the search is made here
            if (mSearchMode) {
                mCreateFab.setVisibility(View.GONE);
            }
        }

        if (linkParams != null) {
            int tab = mIsPullRequest
                    ? linkParams.tabIndex(ListLinkParams.STATE_OPENED,
                            ListLinkParams.STATE_CLOSED, ListLinkParams.STATE_MERGED)
                    : linkParams.tabIndex(ListLinkParams.STATE_OPENED,
                            ListLinkParams.STATE_CLOSED);
            if (tab > 0) {
                selectInitialPage(tab);
            }
        }

        loadCollaboratorStatus(false);
    }

    /** The GitLab link's list parameters the list was opened with, or null. */
    @Nullable
    private ListLinkParams linkParams() {
        String query = getIntent().getStringExtra(ListLinkParams.EXTRA_QUERY);
        return query != null ? ListLinkParams.parse(query) : null;
    }

    /** The link's sort, filters and search, set as the side panel and search set them. */
    private void applyLinkParams(ListLinkParams params) {
        if (params.sortMode != null) {
            mSortHelper.setSortMode(params.sortMode, params.sortOrder);
        }
        mSelectedLabel = params.label;
        mSelectedMilestone = params.milestone;
        mSelectedAssignee = params.assignee;
        if (params.search != null) {
            mSearchQuery = params.search;
            mSearchMode = true;
            mSearchIsExpanded = true;
        }
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(mIsPullRequest ? R.string.pull_requests : R.string.issues);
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
        mProjectId = extras.getLong("project_id", -1L);
        mIsPullRequest = extras.getBoolean("is_pull_request");
    }

    @Override
    public void onRefresh() {
        GitLabPickerDialogFragment.forget(this, "assigneeselect");
        GitLabPickerDialogFragment.forget(this, "milestoneselect");
        GitLabPickerDialogFragment.forget(this, "labelselect");
        mIsCollaborator = null;
        updateRightNavigationDrawer();
        loadCollaboratorStatus(true);
        super.onRefresh();
    }

    @Override
    public void onItemSelected(String tag, int position, String entry) {
        if ("participatingselect".equals(tag)) {
            mSelectedParticipatingStatus = position;
        }
        onFilterUpdated();
    }

    /** As before (#354): "Any …" (0) = null, "No …" (1) = "", else the name or username. */
    @Override
    public void onPickerItemSelected(String tag, int fixedIndex,
            @Nullable GitLabPickerDialogFragment.Item item) {
        String fixedValue = fixedIndex == 1 ? "" : null;
        switch (tag) {
            case "labelselect":
                mSelectedLabel = item != null ? item.name : fixedValue;
                mSelectedLabelItem = item;
                break;
            case "milestoneselect":
                mSelectedMilestone = item != null ? item.name : fixedValue;
                mSelectedMilestoneItem = item;
                break;
            case "assigneeselect":
                mSelectedAssignee = item != null ? item.username : fixedValue;
                mSelectedAssigneeItem = item;
                break;
        }
        onFilterUpdated();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        mSortHelper.saveState(outState);
        outState.putString(STATE_KEY_SEARCH_QUERY, mSearchQuery);
        outState.putBoolean(STATE_KEY_SEARCH_MODE, mSearchMode);
        outState.putBoolean(STATE_KEY_SEARCH_IS_EXPANDED, mSearchIsExpanded);
        outState.putString(STATE_KEY_SELECTED_MILESTONE, mSelectedMilestone);
        outState.putString(STATE_KEY_SELECTED_LABEL, mSelectedLabel);
        outState.putString(STATE_KEY_SELECTED_ASSIGNEE, mSelectedAssignee);
        outState.putParcelable(STATE_KEY_SELECTED_LABEL_ITEM, mSelectedLabelItem);
        outState.putParcelable(STATE_KEY_SELECTED_MILESTONE_ITEM, mSelectedMilestoneItem);
        outState.putParcelable(STATE_KEY_SELECTED_ASSIGNEE_ITEM, mSelectedAssigneeItem);
        outState.putInt(STATE_KEY_PARTICIPATING_STATUS, mSelectedParticipatingStatus);
    }

    @Override
    protected int[] getTabTitleResIds() {
        return mIsPullRequest ? PULL_REQUEST_TITLES : TITLES;
    }

    @Override
    public void onRecyclerViewCreated(Fragment fragment, RecyclerView recyclerView) {
        if (fragment == mOpenFragment) {
            recyclerView.setTag(R.id.FloatingActionButtonScrollEnabled, new Object());
        }
    }

    @Override
    protected void onPageMoved(int position, float fraction) {
        super.onPageMoved(position, fraction);
        if (!mSearchMode && mCreateFab != null) {
            float openFraction = 1 - position - fraction;
            mCreateFab.setScaleX(openFraction);
            mCreateFab.setScaleY(openFraction);
            mCreateFab.setVisibility(openFraction == 0 ? View.INVISIBLE : View.VISIBLE);
        }
    }

    @Override
    protected int[][] getTabHeaderColorAttrs() {
        return mIsPullRequest ? MR_HEADER_COLOR_ATTRS : ISSUE_HEADER_COLOR_ATTRS;
    }

    @Override
    protected Fragment makeFragment(int position) {
        @StringRes int emptyTextResId;
        if (mSearchMode || isFiltering()) {
            emptyTextResId = mIsPullRequest
                    ? R.string.no_search_pull_requests_found : R.string.no_search_issues_found;
        } else {
            emptyTextResId = mIsPullRequest
                    ? R.string.no_pull_requests_found : R.string.no_issues_found;
        }

        // Project-level context: use projectId-based API (not personal feed scope).
        // mScope = null signals IssueListFragment to use listIssues(projectId, state, ...)
        // IssueListActivity always has repoOwner/repoName set for project context.
        return IssueListFragment.newInstanceForProject(
                mProjectId, mRepoOwner, mRepoName,
                mSortHelper.getSortMode(), mSortHelper.getSortOrder(),
                getIssueState(position), emptyTextResId, mIsPullRequest,
                mSelectedLabel, mSelectedMilestone, mSelectedAssignee, mSearchQuery);
    }

    @Override
    protected void onFragmentInstantiated(Fragment f, int position) {
        if (position == 0) {
            mOpenFragment = (IssueListFragment) f;
        }
    }

    @Override
    protected void onFragmentDestroyed(Fragment f) {
        if (f == mOpenFragment) {
            mOpenFragment = null;
        }
    }

    @Override
    protected boolean fragmentNeedsRefresh(Fragment object) {
        return true;
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_ISSUE_CREATE) {
            if (resultCode == Activity.RESULT_OK && data.hasExtra("issue_iid")) {
                int issueIid = data.getIntExtra("issue_iid", 0);
                // Use project_id from the creation result if our local mProjectId is unknown (-1).
                // IssueEditActivity now returns project_id alongside issue_iid.
                long projectId = data.getLongExtra("project_id", mProjectId);
                if (projectId <= 0) projectId = mProjectId;
                Intent intent = IssueActivity.makeIntent(this, mRepoOwner, mRepoName,
                        projectId, issueIid, null);
                startActivityForResult(intent, REQUEST_ISSUE_AFTER_CREATE);
            }
        } else if (requestCode == REQUEST_ISSUE_AFTER_CREATE) {
            // Refresh all fragments (instead of just open issues fragment) when coming back from
            // newly created issue as there is a chance that it could be immediately closed
            super.onRefresh();
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override
    protected int[] getRightNavigationDrawerMenuResources() {
        int[] menuResIds = new int[2];
        menuResIds[0] = IssueListFragment.SortDrawerHelper.getMenuResId();
        menuResIds[1] = mIsCollaborator != null && mIsCollaborator
                ? R.menu.issue_list_filter_collab : R.menu.issue_list_filter;
        return menuResIds;
    }

    @Override
    protected int getInitialRightDrawerSelection() {
        // The sort in use, also when the panel is built again (a filter, a link's sort)
        return mSortHelper.getMenuItemId();
    }

    @Override
    protected void onPrepareRightNavigationDrawerMenu(Menu menu) {
        super.onPrepareRightNavigationDrawerMenu(menu);
        MenuItem milestoneFilterItem = menu.findItem(R.id.filter_by_milestone);
        if (milestoneFilterItem != null) {
            final String subtitle =
                    mSelectedMilestone == null ? getString(R.string.issue_filter_by_any_milestone) :
                    mSelectedMilestone.isEmpty() ? getString(R.string.issue_filter_by_no_milestone) :
                    mSelectedMilestone;
            UiUtils.setMenuItemText(this, milestoneFilterItem,
                    getString(R.string.issue_filter_by_milestone), subtitle);
        }
        MenuItem labelFilterItem = menu.findItem(R.id.filter_by_label);
        if (labelFilterItem != null) {
            final String subtitle =
                    mSelectedLabel == null ? getString(R.string.issue_filter_by_any_label) :
                    mSelectedLabel.isEmpty() ? getString(R.string.issue_filter_by_no_label) :
                    mSelectedLabel;
            UiUtils.setMenuItemText(this, labelFilterItem,
                    getString(R.string.issue_filter_by_label), subtitle);
        }
        MenuItem assigneeFilterItem = menu.findItem(R.id.filter_by_assignee);
        if (assigneeFilterItem != null) {
            final String subtitle =
                    mSelectedAssignee == null ? getString(R.string.issue_filter_by_any_assignee) :
                    mSelectedAssignee.isEmpty() ? getString(R.string.issue_filter_by_no_assignee) :
                    mSelectedAssignee;
            UiUtils.setMenuItemText(this, assigneeFilterItem,
                    getString(R.string.issue_filter_by_assignee), subtitle);
        }
        MenuItem participatingFilterItem = menu.findItem(R.id.filter_by_participating);
        if (participatingFilterItem != null) {
            String[] valueStrings = getResources().getStringArray(R.array.filter_participating);
            UiUtils.setMenuItemText(this, participatingFilterItem,
                    getString(R.string.issue_filter_by_participating),
                    valueStrings[mSelectedParticipatingStatus]);
        }
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        super.onNavigationItemSelected(item);

        if (mSortHelper.handleItemSelection(item)) {
            invalidateFragments();
            return true;
        }

        switch (item.getItemId()) {
            case R.id.filter_by_assignee:
                filterAssignee();
                return true;
            case R.id.filter_by_label:
                filterLabel();
                return true;
            case R.id.filter_by_milestone:
                filterMilestone();
                return true;
            case R.id.filter_by_participating:
                filterParticipating();
                return true;
            case R.id.manage_labels:
                startActivity(IssueLabelListActivity.makeIntent(this,
                        mRepoOwner, mRepoName, mIsPullRequest));
                return true;
            case R.id.manage_milestones:
                startActivity(IssueMilestoneListActivity.makeIntent(this,
                        mRepoOwner, mRepoName, mIsPullRequest));
                return true;
        }

        return false;
    }

    private SearchView mSearch;

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.issue_list_menu, menu);
        mRemoveFilterButton = menu.findItem(R.id.remove_filter);

        MenuItem searchItem = menu.findItem(R.id.search);
        searchItem.setOnActionExpandListener(this);

        mSearch = (SearchView) searchItem.getActionView();
        com.gl4a.utils.UiUtils.tintSearchViewIcons(mSearch);
        if (mSearchIsExpanded) {
            searchItem.expandActionView();
            mSearch.setQuery(mSearchQuery, false);
        }
        mSearch.setOnCloseListener(this);
        mSearch.setOnQueryTextListener(this);

        updateRemoveFilterButtonVisibility();
        return super.onCreateOptionsMenu(menu);
    }

    private void updateRemoveFilterButtonVisibility() {
        if (mRemoveFilterButton != null) {
            mRemoveFilterButton.setVisible(isFiltering());
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.overflow) {
            toggleRightSideDrawer();
            return true;
        }
        if (item.getItemId() == R.id.remove_filter) {
            removeFilter();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private boolean isFiltering() {
        return mSelectedMilestone != null || mSelectedAssignee != null
                || mSelectedLabel != null || mSelectedParticipatingStatus != 0;
    }

    private void removeFilter() {
        mSelectedMilestone = null;
        mSelectedAssignee = null;
        mSelectedLabel = null;
        mSelectedMilestoneItem = null;
        mSelectedAssigneeItem = null;
        mSelectedLabelItem = null;
        mSelectedParticipatingStatus = 0;
        onFilterUpdated();
    }

    @Override
    public boolean onMenuItemActionExpand(MenuItem item) {
        mSearchIsExpanded = true;
        return true;
    }

    @Override
    public boolean onMenuItemActionCollapse(MenuItem item) {
        mSearchIsExpanded = false;
        mSearchQuery = null;
        setSearchMode(false);
        return true;
    }

    @Override
    public boolean onClose() {
        mSearchIsExpanded = false;
        mSearchQuery = null;
        setSearchMode(false);
        return true;
    }

    @Override
    public boolean onQueryTextSubmit(String query) {
        mSearchQuery = query;
        setSearchMode(true);
        return true;
    }

    @Override
    public boolean onQueryTextChange(String newText) {
        if (mSearch.isExpanded()) {
            mSearchQuery = newText;
        }
        return false;
    }

    @Override
    public void onClick(View view) {
        Intent intent = IssueEditActivity.makeCreateIntent(this, mRepoOwner, mRepoName, mProjectId);
        startActivityForResult(intent, REQUEST_ISSUE_CREATE);
    }

    @Override
    protected Intent navigateUp() {
        return RepositoryActivity.makeIntent(this, mRepoOwner, mRepoName);
    }

    private void setSearchMode(boolean enabled) {
        mSearchMode = enabled;
        if (mCreateFab != null) {
            mCreateFab.setVisibility(enabled ? View.GONE : View.VISIBLE);
        }
        invalidateFragments();
    }

    private String getIssueState(int position) {
        switch (position) {
            case 1:
                return ApiHelpers.IssueState.CLOSED;
            case 2:
                // "merged" is only valid for MRs; for issues use "all"
                return mIsPullRequest ? ApiHelpers.IssueState.MERGED : "all";
            default:
                return ApiHelpers.IssueState.OPEN;
        }
    }

    private String getIssueType(int position) {
        String type = "is:" + getIssueState(position);
        if (position == 1 && mIsPullRequest) {
            type += " is:" + ApiHelpers.IssueState.UNMERGED;
        }
        return type;
    }

    private String buildParticipatingFilterItem() {
        if (mSelectedParticipatingStatus == 1) {
            return "involves:" + mUserLogin;
        } else if (mSelectedParticipatingStatus == 2) {
            return "-involves:" + mUserLogin;
        } else {
            return "";
        }
    }

    private String buildFilterItem(String type, String value) {
        if (!TextUtils.isEmpty(value)) {
            return type + ":\"" + value + "\"";
        } else if (value == null) {
            // null means 'any value'
            return "";
        } else {
            // empty string means 'no value set
            return "no:" + type;
        }
    }

    private void onFilterUpdated() {
        invalidateFragments();
        updateRemoveFilterButtonVisibility();
        updateRightNavigationDrawer();
    }

    private void filterAssignee() {
        showFilterPicker("assigneeselect", GitLabPickerDialogFragment.KIND_MEMBER,
                R.string.issue_filter_by_assignee, R.string.issue_filter_by_any_assignee,
                R.string.issue_filter_by_no_assignee, mSelectedAssignee, mSelectedAssigneeItem);
    }

    private void filterMilestone() {
        showFilterPicker("milestoneselect", GitLabPickerDialogFragment.KIND_MILESTONE,
                R.string.issue_filter_by_milestone, R.string.issue_filter_by_any_milestone,
                R.string.issue_filter_by_no_milestone, mSelectedMilestone,
                mSelectedMilestoneItem);
    }

    private void filterLabel() {
        showFilterPicker("labelselect", GitLabPickerDialogFragment.KIND_LABEL,
                R.string.issue_filter_by_label, R.string.issue_filter_by_any_label,
                R.string.issue_filter_by_no_label, mSelectedLabel, mSelectedLabelItem);
    }

    /**
     * The shared picker (#354), "Any …" and "No …" first and the current filter checked: the
     * project's whole list a page at a time and GitLab's search, not just its first 100.
     */
    private void showFilterPicker(String tag, int kind, @StringRes int titleResId,
            @StringRes int anyResId, @StringRes int noneResId, String selected,
            GitLabPickerDialogFragment.Item selectedItem) {
        int selectedFixed = selected == null ? 0 : selected.isEmpty() ? 1 : -1;
        GitLabPickerDialogFragment.Item picked = selectedFixed < 0
                ? pickedItem(kind, selected, selectedItem) : null;
        List<String> fixed = Arrays.asList(getString(anyResId), getString(noneResId));
        Single<Long> projectId = projectId().compose(RxUtils::doInBackground);
        if (mProjectId <= 0) {
            // Found on GitLab first (#330): shown as loading meanwhile, as before (#354)
            projectId = projectId.compose(RxUtils.wrapWithProgressDialog(this, R.string.loading_msg));
        }
        registerTemporarySubscription(projectId
                .subscribe(id -> GitLabPickerDialogFragment.showSingle(this, tag, kind, id,
                        titleResId, fixed, selectedFixed, picked, 0),
                        this::handleLoadFailure));
    }

    /** The filter's value as the picker's item; from the value alone if the item wasn't kept. */
    private static GitLabPickerDialogFragment.Item pickedItem(int kind, String value,
            @Nullable GitLabPickerDialogFragment.Item item) {
        if (item != null) return item;
        if (kind == GitLabPickerDialogFragment.KIND_MEMBER) {
            return GitLabPickerDialogFragment.Item.of(GitLabUser.create(value, 0));
        }
        if (kind == GitLabPickerDialogFragment.KIND_MILESTONE) {
            return GitLabPickerDialogFragment.Item.of(
                    GitLabMilestone.builder().title(value).build());
        }
        return GitLabPickerDialogFragment.Item.of(GitLabLabel.builder().name(value).build());
    }

    /**
     * The project's id, worked out from its path when the list was opened without it (from a
     * merge request, a link…), as the list itself does: the label, milestone and assignee
     * pickers asked GitLab for project -1 and said it doesn't exist (#330).
     */
    private Single<Long> projectId() {
        return mProjectId > 0 ? Single.just(mProjectId)
                : SingleFactory.getProjectId(mRepoOwner, mRepoName).doOnSuccess(id -> mProjectId = id);
    }

    private void filterParticipating() {
        final List<String> options = Arrays.asList(getResources().getStringArray(R.array.filter_participating));
        SingleChoiceDialogFragment.show(this, options, R.string.issue_filter_by_participating,
                mSelectedParticipatingStatus, "participatingselect");
    }

    private void loadCollaboratorStatus(boolean force) {
        SingleFactory.isAppUserRepoCollaborator(mRepoOwner, mRepoName, force)
                .compose(makeLoaderSingle(ID_LOADER_COLLABORATOR_STATUS, force))
                .subscribe(result -> {
                    if (mIsCollaborator == null) {
                        mIsCollaborator = result;
                        if (mIsCollaborator) {
                            updateRightNavigationDrawer();
                        }
                    }
                }, this::handleLoadFailure);
    }

    @Nullable
    @Override
    protected Uri getActivityUri() {
        return IntentUtils.createBaseUriForRepo(mRepoOwner, mRepoName)
                .appendPath("issues")
                .build();
    }
}
