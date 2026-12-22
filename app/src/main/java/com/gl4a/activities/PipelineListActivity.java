package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;

import com.gl4a.BaseFragmentPagerActivity;
import com.gl4a.R;
import com.gl4a.fragment.GitLabPickerDialogFragment;
import com.gl4a.fragment.PipelineListFragment;
import com.gl4a.fragment.SingleChoiceDialogFragment;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.resolver.ListLinkParams;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.PathResolver;
import com.gl4a.utils.PipelineSources;
import com.gl4a.utils.Pipelines;
import com.gl4a.utils.ProjectAccess;
import com.gl4a.utils.ProjectLookup;
import com.gl4a.utils.ProjectTitles;
import com.gl4a.utils.UiUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A project's pipelines (#372), as GitLab web's Build > Pipelines list, looking and working as
 * the app's work items list: GitLab's tabs All, Finished, Branches and Tags; its filters (Trigger
 * author, Branch name, Tag name, Status, Source) in the right side panel behind ⋯, with the
 * "remove filter" icon while one is set; each tab newest first, a page at a time as it's
 * scrolled. Shown only where the user's role may see the project's pipelines (ProjectAccess,
 * from the project's kept answer, ProjectLookup); otherwise it closes with the app's message,
 * as a link the user can't open. Read-only, as GitLab's other pipeline screens in the app: no
 * "New pipeline".
 */
public class PipelineListActivity extends BaseFragmentPagerActivity implements
        SingleChoiceDialogFragment.Callback, GitLabPickerDialogFragment.Callback {
    /** A project's pipelines, by its full path. */
    public static Intent makeIntent(Context context, String projectPath) {
        return new Intent(context, PipelineListActivity.class).putExtra("path", projectPath);
    }

    private static final int[] TITLES = {
        R.string.all, R.string.pipelines_tab_finished, R.string.pipelines_tab_branches,
        R.string.pipelines_tab_tags
    };

    private static final int ID_LOADER_PROJECT = 0;
    private static final String TAG_AUTHOR = "pipeline_author";
    private static final String TAG_BRANCH = "pipeline_branch";
    private static final String TAG_TAG = "pipeline_tag";
    private static final String TAG_STATUS = "pipeline_status";
    private static final String TAG_SOURCE = "pipeline_source";

    private static final String STATE_STATUS = "status";
    private static final String STATE_REF = "ref";
    private static final String STATE_REF_IS_TAG = "ref_is_tag";
    private static final String STATE_SOURCE = "source";
    private static final String STATE_USERNAME = "username";
    private static final String STATE_AUTHOR_ITEM = "author_item";

    private String mPath;
    // Known once the project's answer says the role may see its pipelines: then the tabs show
    private boolean mCanSee;
    private long mProjectId;

    // The ⋯ panel's filters; the tab is each tab's scope
    private String mStatus;
    private String mRef;
    private boolean mRefIsTag;
    private String mSource;
    private String mUsername;
    // The trigger author as picked, shown checked at the top of the picker
    private GitLabPickerDialogFragment.Item mAuthorItem;
    private MenuItem mRemoveFilterButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        int initialTab = -1;
        if (savedInstanceState != null) {
            mStatus = savedInstanceState.getString(STATE_STATUS);
            mRef = savedInstanceState.getString(STATE_REF);
            mRefIsTag = savedInstanceState.getBoolean(STATE_REF_IS_TAG);
            mSource = savedInstanceState.getString(STATE_SOURCE);
            mUsername = savedInstanceState.getString(STATE_USERNAME);
            mAuthorItem = savedInstanceState.getParcelable(STATE_AUTHOR_ITEM);
        } else {
            // Opened from GitLab's list address with its tab and filters: shown with them
            String query = getIntent().getStringExtra(ListLinkParams.EXTRA_QUERY);
            if (query != null) {
                Pipelines.Filter link = Pipelines.Filter.fromQuery(query);
                mStatus = link.status;
                mRef = link.ref;
                mRefIsTag = "TAGS".equals(link.scope);
                mSource = link.source;
                mUsername = link.username;
                initialTab = Arrays.asList(Pipelines.PROJECT_SCOPES).indexOf(link.scope);
            }
        }
        super.onCreate(savedInstanceState);
        setContentShown(false);
        loadProject(false, initialTab);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mPath = extras.getString("path");
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(R.string.pipelines_title);
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's name for the project, as on its own screens (#157)
        return ProjectTitles.project(this, mPath);
    }

    @Override
    protected int[] getTabTitleResIds() {
        return mCanSee ? TITLES : null;
    }

    private Pipelines.Filter filterFor(int position) {
        return new Pipelines.Filter(Pipelines.PROJECT_SCOPES[position], mStatus, mRef, mSource,
                mUsername);
    }

    @Override
    protected Fragment makeFragment(int position) {
        return PipelineListFragment.newInstance(mPath, filterFor(position));
    }

    @Override
    protected boolean fragmentNeedsRefresh(Fragment object) {
        if (!(object instanceof PipelineListFragment)) return true;
        PipelineListFragment f = (PipelineListFragment) object;
        for (int i = 0; i < TITLES.length; i++) {
            if (f.shows(filterFor(i))) return false;
        }
        return true;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_STATUS, mStatus);
        outState.putString(STATE_REF, mRef);
        outState.putBoolean(STATE_REF_IS_TAG, mRefIsTag);
        outState.putString(STATE_SOURCE, mSource);
        outState.putString(STATE_USERNAME, mUsername);
        outState.putParcelable(STATE_AUTHOR_ITEM, mAuthorItem);
    }

    @Override
    public void onRefresh() {
        GitLabPickerDialogFragment.forget(this, TAG_AUTHOR);
        GitLabPickerDialogFragment.forget(this, TAG_BRANCH);
        GitLabPickerDialogFragment.forget(this, TAG_TAG);
        // The project's kept answer, as when opened: a refresh asks only for the tabs' lists
        loadProject(false, -1);
        super.onRefresh();
    }

    /**
     * The project, from its kept answer (no request when the project's screen just loaded it):
     * whether the role may see its pipelines, and its ID for the pickers. GitLab says only an
     * empty list to a role that may not, so the list is never shown then.
     */
    private void loadProject(boolean force, int initialTab) {
        ProjectLookup.byPath(Uri.encode(mPath), force)
                .map(response -> {
                    GitLabProject project = ApiHelpers.throwOnFailure(response);
                    if (project == null || !ProjectAccess.canSeePipelines(project)) {
                        throw new PathResolver.NotFoundException(mPath + "/-/pipelines");
                    }
                    return project;
                })
                .compose(makeLoaderSingle(ID_LOADER_PROJECT, force))
                .subscribe(project -> {
                    mProjectId = project.id();
                    if (!mCanSee) {
                        mCanSee = true;
                        invalidateTabs();
                        if (initialTab > 0) selectInitialPage(initialTab);
                        updateRightNavigationDrawer();
                        supportInvalidateOptionsMenu();
                    }
                    setContentShown(true);
                }, this::handleLoadFailure);
    }

    // The filters in the right side panel, as the work items list's

    @Override
    protected int[] getRightNavigationDrawerMenuResources() {
        return new int[] { R.menu.pipeline_list_filter };
    }

    @Override
    protected void onPrepareRightNavigationDrawerMenu(Menu menu) {
        super.onPrepareRightNavigationDrawerMenu(menu);
        setFilterText(menu, R.id.pipeline_filter_trigger_author,
                R.string.pipelines_filter_trigger_author,
                R.string.pipelines_filter_any_trigger_author,
                mUsername != null ? ApiHelpers.formatUsername(mUsername).toString() : null);
        setFilterText(menu, R.id.pipeline_filter_branch, R.string.pipelines_filter_branch,
                R.string.pipelines_filter_any_branch, mRefIsTag ? null : mRef);
        setFilterText(menu, R.id.pipeline_filter_tag, R.string.pipelines_filter_tag,
                R.string.pipelines_filter_any_tag, mRefIsTag ? mRef : null);
        int status = Arrays.asList(Pipelines.FILTER_STATUSES).indexOf(mStatus);
        setFilterText(menu, R.id.pipeline_filter_status, R.string.pipelines_filter_status,
                R.string.pipelines_filter_any_status,
                status >= 0 ? Pipelines.FILTER_STATUS_NAMES[status] : null);
        setFilterText(menu, R.id.pipeline_filter_source, R.string.pipelines_filter_source,
                R.string.pipelines_filter_any_source,
                mSource != null ? PipelineSources.name(mSource) : null);
    }

    private void setFilterText(Menu menu, int id, @StringRes int title, @StringRes int any,
            @Nullable String value) {
        MenuItem item = menu.findItem(id);
        if (item != null) {
            UiUtils.setMenuItemText(this, item, getString(title),
                    value != null ? value : getString(any));
        }
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        super.onNavigationItemSelected(item);
        int id = item.getItemId();
        if (id == R.id.pipeline_filter_trigger_author) {
            showPicker(TAG_AUTHOR, GitLabPickerDialogFragment.KIND_MEMBER,
                    R.string.pipelines_filter_trigger_author,
                    R.string.pipelines_filter_any_trigger_author, mUsername, mAuthorItem);
            return true;
        } else if (id == R.id.pipeline_filter_branch) {
            showPicker(TAG_BRANCH, GitLabPickerDialogFragment.KIND_BRANCH,
                    R.string.pipelines_filter_branch, R.string.pipelines_filter_any_branch,
                    mRefIsTag ? null : mRef, null);
            return true;
        } else if (id == R.id.pipeline_filter_tag) {
            showPicker(TAG_TAG, GitLabPickerDialogFragment.KIND_TAG,
                    R.string.pipelines_filter_tag, R.string.pipelines_filter_any_tag,
                    mRefIsTag ? mRef : null, null);
            return true;
        } else if (id == R.id.pipeline_filter_status) {
            List<String> entries = new ArrayList<>();
            entries.add(getString(R.string.pipelines_filter_any_status));
            entries.addAll(Arrays.asList(Pipelines.FILTER_STATUS_NAMES));
            SingleChoiceDialogFragment.show(this, entries, R.string.pipelines_filter_status,
                    Arrays.asList(Pipelines.FILTER_STATUSES).indexOf(mStatus) + 1, TAG_STATUS);
            return true;
        } else if (id == R.id.pipeline_filter_source) {
            List<String> entries = new ArrayList<>();
            entries.add(getString(R.string.pipelines_filter_any_source));
            for (String source : Pipelines.FILTER_SOURCES) {
                entries.add(PipelineSources.name(source));
            }
            SingleChoiceDialogFragment.show(this, entries, R.string.pipelines_filter_source,
                    Arrays.asList(Pipelines.FILTER_SOURCES).indexOf(mSource) + 1, TAG_SOURCE);
            return true;
        }
        return false;
    }

    /** The shared picker (#354), "Any …" first and the current filter checked. */
    private void showPicker(String tag, int kind, @StringRes int title, @StringRes int any,
            @Nullable String selected, @Nullable GitLabPickerDialogFragment.Item selectedItem) {
        if (mProjectId <= 0) return;
        GitLabPickerDialogFragment.Item picked = null;
        if (selected != null) {
            picked = selectedItem != null ? selectedItem
                    : kind == GitLabPickerDialogFragment.KIND_MEMBER
                    ? GitLabPickerDialogFragment.Item.of(GitLabUser.create(selected, 0))
                    : GitLabPickerDialogFragment.Item.ofRef(kind, selected);
        }
        GitLabPickerDialogFragment.showSingle(this, tag, kind, mProjectId, title,
                Collections.singletonList(getString(any)), selected == null ? 0 : -1, picked,
                0);
    }

    @Override
    public void onPickerItemSelected(String tag, int fixedIndex,
            @Nullable GitLabPickerDialogFragment.Item item) {
        switch (tag) {
            case TAG_AUTHOR:
                mUsername = item != null ? item.username : null;
                mAuthorItem = item;
                break;
            case TAG_BRANCH:
            case TAG_TAG:
                // GitLab's Branch name and Tag name filters are one ref: either, not both
                boolean tagPicker = TAG_TAG.equals(tag);
                if (item != null) {
                    mRef = item.name;
                    mRefIsTag = tagPicker;
                } else if (mRefIsTag == tagPicker) {
                    mRef = null;
                    mRefIsTag = false;
                }
                break;
            default:
                return;
        }
        onFilterUpdated();
    }

    @Override
    public void onItemSelected(String tag, int position, String entry) {
        if (TAG_STATUS.equals(tag)) {
            mStatus = position > 0 ? Pipelines.FILTER_STATUSES[position - 1] : null;
        } else if (TAG_SOURCE.equals(tag)) {
            mSource = position > 0 ? Pipelines.FILTER_SOURCES[position - 1] : null;
        } else {
            return;
        }
        onFilterUpdated();
    }

    private boolean isFiltering() {
        return mStatus != null || mRef != null || mSource != null || mUsername != null;
    }

    private void removeFilter() {
        mStatus = null;
        mRef = null;
        mRefIsTag = false;
        mSource = null;
        mUsername = null;
        mAuthorItem = null;
        onFilterUpdated();
    }

    private void onFilterUpdated() {
        invalidateFragments();
        if (mRemoveFilterButton != null) mRemoveFilterButton.setVisible(isFiltering());
        updateRightNavigationDrawer();
    }

    // The toolbar as the work items list's: "remove filter" while filtering, and ⋯ for the
    // side panel. GitLab's pipelines list has no text search, so no search icon.

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.issue_list_menu, menu);
        menu.findItem(R.id.search).setVisible(false);
        mRemoveFilterButton = menu.findItem(R.id.remove_filter);
        mRemoveFilterButton.setVisible(isFiltering());
        menu.findItem(R.id.overflow).setVisible(mCanSee);
        return super.onCreateOptionsMenu(menu);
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

    @Override
    protected Intent navigateUp() {
        int slash = mPath != null ? mPath.lastIndexOf('/') : -1;
        return slash > 0 ? RepositoryActivity.makeIntent(this, mPath.substring(0, slash),
                mPath.substring(slash + 1)) : null;
    }

    @Nullable
    @Override
    protected Uri getActivityUri() {
        String url = mPath != null ? Pipelines.webUrl("/" + mPath + "/-/pipelines") : null;
        return url != null ? Uri.parse(url) : null;
    }
}
