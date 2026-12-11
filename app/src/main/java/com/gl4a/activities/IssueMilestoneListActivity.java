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

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.BaseFragmentPagerActivity;
import com.gl4a.R;
import com.gl4a.fragment.IssueMilestoneListFragment;
import com.gl4a.fragment.LoadingListFragmentBase;
import com.gl4a.resolver.ListLinkParams;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.Milestones;
import com.gl4a.widget.SearchView;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

/**
 * A project's or group's milestones (#157, #327): what GitLab's Milestones page shows (Open,
 * Closed and All, its title search and sort orders, + for a new milestone for the roles that
 * may), looking and working as the app's work items list: the search icon in the toolbar,
 * the sort in the right side panel behind ⋯. A group's list holds its subgroups' and
 * projects' milestones too, as on GitLab.
 */
public class IssueMilestoneListActivity extends BaseFragmentPagerActivity implements
        View.OnClickListener, LoadingListFragmentBase.OnRecyclerViewCreatedListener,
        SearchView.OnCloseListener, SearchView.OnQueryTextListener,
        MenuItem.OnActionExpandListener {
    /** A project's milestones; owner/repo are its path. */
    public static Intent makeIntent(Context context, String repoOwner, String repoName,
            boolean fromPullRequest) {
        return new Intent(context, IssueMilestoneListActivity.class)
                .putExtra("group", false)
                .putExtra("path", repoOwner + "/" + repoName)
                .putExtra("from_pr", fromPullRequest);
    }

    /** A group's milestones, with its subgroups' and projects' (#327). */
    public static Intent makeGroupIntent(Context context, String groupPath) {
        return new Intent(context, IssueMilestoneListActivity.class)
                .putExtra("group", true)
                .putExtra("path", groupPath);
    }

    private static final int[] TITLES = new int[] {
        R.string.open, R.string.closed, R.string.all
    };
    private static final String[] STATES = {
        IssueMilestoneListFragment.STATE_OPEN, IssueMilestoneListFragment.STATE_CLOSED, null
    };
    private static final int[][] HEADER_COLOR_ATTRS = new int[][] {
        { R.attr.colorIssueOpen, R.attr.colorIssueOpenDark },
        { R.attr.colorIssueClosed, R.attr.colorIssueClosedDark },
        { R.attr.colorIssueOpen, R.attr.colorIssueOpenDark }
    };

    // GitLab's sort orders, in its order; the side panel's items alike
    private static final String[] SORTS = {
        "due_date_asc", "due_date_desc", "start_date_asc", "start_date_desc",
        "name_asc", "name_desc"
    };
    private static final int[] SORT_ITEMS = {
        R.id.milestone_sort_due_soon, R.id.milestone_sort_due_later,
        R.id.milestone_sort_start_soon, R.id.milestone_sort_start_later,
        R.id.milestone_sort_name_asc, R.id.milestone_sort_name_desc
    };

    private static final int ID_LOADER_ACCESS = 0;
    private static final String STATE_KEY_SEARCH_QUERY = "search_query";
    private static final String STATE_KEY_SEARCH_IS_EXPANDED = "search_is_expanded";
    private static final String STATE_KEY_SORT = "milestone_sort";

    private final ActivityResultLauncher<Intent> mCreateMilestoneLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    new ActivityResultHelpers.ActivityResultSuccessCallback(() -> {
                        onRefresh();
                        setResult(RESULT_OK);
                    }));

    private Milestones.Ref mRef;
    private boolean mParentIsPullRequest;

    // The title search ("" for none), as the work items list's search: asked for on submit
    private String mSearchQuery = "";
    private boolean mSearchIsExpanded;
    private SearchView mSearch;
    // The chosen sort; null for GitLab's default per tab
    private String mSort;

    private FloatingActionButton mCreateFab;
    private boolean mCanCreate;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            String query = savedInstanceState.getString(STATE_KEY_SEARCH_QUERY);
            mSearchQuery = query != null ? query : "";
            mSearchIsExpanded = savedInstanceState.getBoolean(STATE_KEY_SEARCH_IS_EXPANDED);
            mSort = savedInstanceState.getString(STATE_KEY_SORT);
        }
        // Opened from a GitLab link with its page's parameters (…/-/milestones?state=closed&
        // sort=name_asc&search_title=1.6): shown with them, as if chosen here
        String linkQuery = savedInstanceState == null
                ? getIntent().getStringExtra(ListLinkParams.EXTRA_QUERY) : null;
        ListLinkParams linkParams = linkQuery != null ? ListLinkParams.parse(linkQuery) : null;
        if (linkParams != null && linkParams.milestoneSort != null) {
            mSort = linkParams.milestoneSort;
        }
        if (linkParams != null && linkParams.search != null) {
            mSearchQuery = linkParams.search.trim();
            mSearchIsExpanded = true;
        }
        super.onCreate(savedInstanceState);
        int tab = linkParams != null ? linkParams.tabIndex(ListLinkParams.STATE_OPENED,
                ListLinkParams.STATE_CLOSED, ListLinkParams.STATE_ALL) : -1;
        if (tab > 0) {
            selectInitialPage(tab);
        }

        // + only for the roles that may create one, as GitLab's "New milestone"
        CoordinatorLayout rootLayout = getRootLayout();
        mCreateFab = (FloatingActionButton)
                getLayoutInflater().inflate(R.layout.add_fab, rootLayout, false);
        mCreateFab.setOnClickListener(this);
        mCreateFab.setContentDescription(getString(R.string.issue_milestone_new));
        mCreateFab.setVisibility(View.GONE);
        rootLayout.addView(mCreateFab);
        loadAccessLevel(false);
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(R.string.issue_milestones);
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's name for the project or group, as on its own screens (#157)
        if (mRef == null) return null;
        return mRef.group ? com.gl4a.utils.ProjectTitles.group(this, mRef.path)
                : com.gl4a.utils.ProjectTitles.project(this, mRef.path);
    }

    @Override
    protected int[] getTabTitleResIds() {
        return TITLES;
    }

    @Override
    protected int[][] getTabHeaderColorAttrs() {
        return HEADER_COLOR_ATTRS;
    }

    /**
     * The sort for a tab: the chosen one, else GitLab's (its Closed and All tabs ask for due
     * later, its Open tab takes the default, due soon).
     */
    private String sortFor(@Nullable String state) {
        if (mSort != null) return mSort;
        return IssueMilestoneListFragment.STATE_OPEN.equals(state)
                ? "due_date_asc" : "due_date_desc";
    }

    private String currentSort() {
        int position = getPager() != null ? getPager().getCurrentItem() : 0;
        return sortFor(STATES[Math.max(0, Math.min(position, STATES.length - 1))]);
    }

    @Override
    protected Fragment makeFragment(int position) {
        String state = STATES[position];
        return IssueMilestoneListFragment.newInstance(mRef, state, mSearchQuery, sortFor(state));
    }

    @Override
    protected boolean fragmentNeedsRefresh(Fragment object) {
        if (!(object instanceof IssueMilestoneListFragment)) return true;
        IssueMilestoneListFragment f = (IssueMilestoneListFragment) object;
        return !f.shows(mSearchQuery, sortFor(f.state()));
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mRef = new Milestones.Ref(extras.getBoolean("group", false), extras.getString("path"));
        mParentIsPullRequest = extras.getBoolean("from_pr", false);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_KEY_SEARCH_QUERY, mSearchQuery);
        outState.putBoolean(STATE_KEY_SEARCH_IS_EXPANDED, mSearchIsExpanded);
        outState.putString(STATE_KEY_SORT, mSort);
    }

    @Override
    public void onRecyclerViewCreated(Fragment fragment, RecyclerView recyclerView) {
        recyclerView.setTag(R.id.FloatingActionButtonScrollEnabled, new Object());
    }

    @Override
    public void onPageSelected(int position) {
        super.onPageSelected(position);
        // The side panel checks the shown tab's sort
        updateRightNavigationDrawer();
    }

    // The sort in the right side panel, as the work items list's

    @Override
    protected int[] getRightNavigationDrawerMenuResources() {
        return new int[] { R.menu.milestone_list_sort };
    }

    @Override
    protected int getInitialRightDrawerSelection() {
        // Only the current one is checked (#336)
        String sort = currentSort();
        for (int i = 0; i < SORTS.length; i++) {
            if (SORTS[i].equals(sort)) return SORT_ITEMS[i];
        }
        return 0;
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        super.onNavigationItemSelected(item);
        for (int i = 0; i < SORT_ITEMS.length; i++) {
            if (item.getItemId() == SORT_ITEMS[i]) {
                mSort = SORTS[i];
                invalidateFragments();
                updateRightNavigationDrawer();
                return true;
            }
        }
        return false;
    }

    // The toolbar as the work items list's: search, and ⋯ for the side panel

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.issue_list_menu, menu);

        MenuItem searchItem = menu.findItem(R.id.search);
        searchItem.setOnActionExpandListener(this);
        mSearch = (SearchView) searchItem.getActionView();
        com.gl4a.utils.UiUtils.tintSearchViewIcons(mSearch);
        mSearch.setQueryHint(getString(R.string.milestone_search_hint));
        if (mSearchIsExpanded) {
            searchItem.expandActionView();
            mSearch.setQuery(mSearchQuery, false);
        }
        mSearch.setOnCloseListener(this);
        mSearch.setOnQueryTextListener(this);
        // No filters here, only the sort: nothing to remove
        menu.findItem(R.id.remove_filter).setVisible(false);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.overflow) {
            toggleRightSideDrawer();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onMenuItemActionExpand(MenuItem item) {
        mSearchIsExpanded = true;
        return true;
    }

    @Override
    public boolean onMenuItemActionCollapse(MenuItem item) {
        mSearchIsExpanded = false;
        setSearchQuery("");
        return true;
    }

    @Override
    public boolean onClose() {
        mSearchIsExpanded = false;
        setSearchQuery("");
        return true;
    }

    @Override
    public boolean onQueryTextSubmit(String query) {
        setSearchQuery(query != null ? query.trim() : "");
        return true;
    }

    @Override
    public boolean onQueryTextChange(String newText) {
        return false;
    }

    /** Every tab shows the search's milestones, GitLab's title search. */
    private void setSearchQuery(String query) {
        if (query.equals(mSearchQuery)) return;
        mSearchQuery = query;
        if (mCreateFab != null) {
            // As the work items list: no + while searching
            mCreateFab.setVisibility(mCanCreate && query.isEmpty() ? View.VISIBLE : View.GONE);
        }
        invalidateFragments();
    }

    @Override
    public void onRefresh() {
        loadAccessLevel(true);
        super.onRefresh();
    }

    @Override
    protected Intent navigateUp() {
        if (mRef.group) {
            return GroupActivity.makeIntent(this, mRef.path);
        }
        String[] ownerAndRepo = mRef.ownerAndRepo();
        return ownerAndRepo != null ? IssueListActivity.makeIntent(this, ownerAndRepo[0],
                ownerAndRepo[1], mParentIsPullRequest) : null;
    }

    @Override
    public void onClick(View view) {
        mCreateMilestoneLauncher.launch(
                IssueMilestoneEditActivity.makeCreateIntent(this, mRef.group, mRef.path));
    }

    private void loadAccessLevel(boolean force) {
        Milestones.canManage(mRef, force)
                .compose(makeLoaderSingle(ID_LOADER_ACCESS, force))
                .subscribe(canManage -> {
                    mCanCreate = canManage;
                    mCreateFab.setVisibility(mCanCreate && mSearchQuery.isEmpty()
                            ? View.VISIBLE : View.GONE);
                }, error -> mCreateFab.setVisibility(View.GONE));
    }
}
