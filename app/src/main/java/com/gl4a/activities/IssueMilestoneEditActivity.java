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
import java.util.HashMap;
import java.util.Map;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.service.GitLabMilestoneService;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcelable;
import androidx.annotation.IdRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import com.google.android.material.appbar.AppBarLayout;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import com.google.android.material.textfield.TextInputLayout;
import androidx.viewpager.widget.PagerAdapter;
import androidx.appcompat.app.ActionBar;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.gl4a.BasePagerActivity;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.fragment.ConfirmationDialogFragment;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.Milestones;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.MarkdownButtonsBar;
import com.gl4a.widget.MarkdownPreviewWebView;

import io.reactivex.Single;
import retrofit2.Response;

/**
 * New / Edit milestone (#360), as 1.6.4 had it: the title in the header, Body / Preview /
 * Settings tabs, the save button shown once there's a title. Settings has the start date and
 * the due date (the shared date picker; Unset clears the date on GitLab too, #157). Project
 * and group milestones alike (#327). Finishes with RESULT_OK once GitLab has saved it; a new
 * milestone's page opens next.
 */
public class IssueMilestoneEditActivity extends BasePagerActivity implements
        View.OnClickListener, View.OnFocusChangeListener,
        AppBarLayout.OnOffsetChangedListener, ConfirmationDialogFragment.Callback,
        com.gl4a.fragment.DatePickerDialogFragment.Callback {
    public static Intent makeEditIntent(Context context, String repoOwner, String repoName,
            GitLabMilestone milestone, boolean fromPullRequest) {
        return makeCreateIntent(context, repoOwner, repoName, fromPullRequest)
                .putExtra("milestone", milestone);
    }

    public static Intent makeEditIntent(Context context, String repoOwner, String repoName,
            long projectId, GitLabMilestone milestone, boolean fromPullRequest) {
        return makeCreateIntent(context, repoOwner, repoName, projectId, fromPullRequest)
                .putExtra("milestone", milestone);
    }

    public static Intent makeCreateIntent(Context context, String repoOwner, String repoName,
            boolean fromPullRequest) {
        return new Intent(context, IssueMilestoneEditActivity.class)
                .putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("from_pr", fromPullRequest);
    }

    public static Intent makeCreateIntent(Context context, String repoOwner, String repoName,
            long projectId, boolean fromPullRequest) {
        return new Intent(context, IssueMilestoneEditActivity.class)
                .putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("project_id", projectId)
                .putExtra("from_pr", fromPullRequest);
    }

    /** A new milestone of the project ({@code group} false) or group at {@code path} (#327). */
    public static Intent makeCreateIntent(Context context, boolean group, String path) {
        return new Intent(context, IssueMilestoneEditActivity.class)
                .putExtra("group", group)
                .putExtra("path", path);
    }

    /** Editing {@code milestone} of the project or group at {@code path} (#327). */
    public static Intent makeEditIntent(Context context, boolean group, String path,
            GitLabMilestone milestone) {
        return makeCreateIntent(context, group, path).putExtra("milestone", milestone);
    }

    private static final int[] TITLES = {
        R.string.issue_body, R.string.preview, R.string.settings
    };

    private static final String TAG_START = "startDatePicker";
    private static final String TAG_DUE = "datePicker";
    private static final String STATE_KEY_START = "start_date";
    private static final String STATE_KEY_DUE = "due_date";

    // Where the milestone lives: a project (from owner/repo or its path) or a group (#327)
    private Milestones.Ref mRef;
    private boolean mFromPullRequest;

    private GitLabMilestone mMilestone;
    // The dates as GitLab takes and gives them ("yyyy-MM-dd"), null when not set: read from
    // GitLab's start_date / due_date, not a locally kept date (#360)
    private String mStartDate;
    private String mDueDate;

    private View mRootView;
    private com.google.android.material.floatingactionbutton.FloatingActionButton mSaveFab;
    private TextInputLayout mTitleWrapper;
    private EditText mTitleView;
    private MarkdownButtonsBar mMarkdownButtons;
    private EditText mDescriptionView;
    private TextView mStartView;
    private TextView mDueView;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!Gl4Application.get().isAuthorized()) {
            Intent intent = new Intent(this, GitLabLoginActivity.class);
            startActivity(intent);
            finish();
            return;
        }

        LayoutInflater headerInflater =
                LayoutInflater.from(new ContextThemeWrapper(this, R.style.HeaderTheme));
        View header = headerInflater.inflate(R.layout.issue_create_header, null);
        addHeaderView(header, false);

        mTitleWrapper = header.findViewById(R.id.title_wrapper);
        mTitleView = header.findViewById(R.id.et_title);
        mTitleView.setOnFocusChangeListener(this);

        mDescriptionView = findViewById(R.id.editor);
        mStartView = findViewById(R.id.tv_start);
        mDueView = findViewById(R.id.tv_due);

        mMarkdownButtons = findViewById(R.id.markdown_buttons);
        mMarkdownButtons.setEditText(mDescriptionView);

        MarkdownPreviewWebView preview = findViewById(R.id.preview);
        preview.setEditText(mDescriptionView);
        // Formatted against the milestone's project; a group's has none (#378)
        preview.setProjectPath(mRef != null && !mRef.group ? mRef.path : null);

        CoordinatorLayout rootLayout = getRootLayout();
        // accept_fab is an IssueStateTrackingFloatingActionButton; cast to the unrelated
        // StringTrackingFloatingActionButton, the screen crashed on opening (#360)
        mSaveFab = (com.google.android.material.floatingactionbutton.FloatingActionButton)
                getLayoutInflater().inflate(R.layout.accept_fab, rootLayout, false);
        mSaveFab.setOnClickListener(this);
        rootLayout.addView(mSaveFab);

        findViewById(R.id.start_container).setOnClickListener(this);
        findViewById(R.id.due_container).setOnClickListener(this);

        ActionBar actionBar = getSupportActionBar();
        actionBar.setDisplayShowTitleEnabled(true);

        if (mMilestone == null) {
            mMilestone = GitLabMilestone.builder().state("active").build();
        }
        if (savedInstanceState != null) {
            mStartDate = savedInstanceState.getString(STATE_KEY_START);
            mDueDate = savedInstanceState.getString(STATE_KEY_DUE);
        } else {
            mStartDate = dateOnly(mMilestone.startDate);
            mDueDate = dateOnly(mMilestone.dueDate);
        }

        mTitleView.addTextChangedListener(new UiUtils.EmptinessWatchingTextWatcher(mTitleView) {
            @Override
            public void onIsEmpty(boolean isEmpty) {
                if (isEmpty) {
                    mTitleWrapper.setError(getString(R.string.issue_error_milestone_title));
                } else {
                    mTitleWrapper.setErrorEnabled(false);
                }
                // Hidden while there's no title, as on the issue edit screen: shown greyed
                // out, it sat under the tabs, the error line making the header taller (#360)
                mSaveFab.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
            }
        });

        if (savedInstanceState == null) {
            mTitleView.setText(mMilestone.title());
            mDescriptionView.setText(mMilestone.description());
        }
        updateHighlightColor();
        updateLabels();
        // The save button at the header's edge with the tabs moved aside for it, as on the
        // issue edit screen: it sat over the tabs (#360)
        adjustTabsForHeaderAlignedFab(true);
        setToolbarScrollable(false);
        adjustTabsForHeaderAlignedFab(true);
    }

    @Nullable
    private static String dateOnly(@Nullable String date) {
        return date != null && date.length() >= 10 ? date.substring(0, 10) : null;
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(isInEditMode()
                ? R.string.issue_milestone_edit
                : R.string.issue_milestone_new);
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
    protected PagerAdapter createAdapter(ViewGroup root) {
        mRootView = root;
        getLayoutInflater().inflate(R.layout.issue_create_milestone, root);
        return new MilestonePagerAdapter();
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        String path = extras.getString("path");
        if (path == null) {
            path = extras.getString("owner") + "/" + extras.getString("repo");
        }
        mRef = new Milestones.Ref(extras.getBoolean("group", false), path);
        mFromPullRequest = extras.getBoolean("from_pr", false);
        mMilestone = extras.getParcelable("milestone");
    }

    private boolean isInEditMode() {
        return getIntent().hasExtra("milestone");
    }

    @Override
    protected boolean canSwipeToRefresh() {
        // swipe-to-refresh doesn't make much sense in the
        // interaction model of this activity
        return false;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_KEY_START, mStartDate);
        outState.putString(STATE_KEY_DUE, mDueDate);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (isInEditMode()) {
            MenuInflater inflater = getMenuInflater();
            inflater.inflate(R.menu.edit_milestone_menu, menu);

            if ("active".equals(mMilestone.state())) {
                menu.removeItem(R.id.milestone_reopen);
            } else {
                menu.removeItem(R.id.milestone_close);
            }
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    protected Intent navigateUp() {
        if (mRef.group) {
            return IssueMilestoneListActivity.makeGroupIntent(this, mRef.path);
        }
        String[] ownerAndRepo = mRef.ownerAndRepo();
        return ownerAndRepo != null ? IssueMilestoneListActivity.makeIntent(this,
                ownerAndRepo[0], ownerAndRepo[1], mFromPullRequest) : null;
    }

    @Override
    public void onClick(View view) {
        if (view.getId() == R.id.start_container) {
            // The shared date picker (#348), as the due date (#157)
            com.gl4a.fragment.DatePickerDialogFragment.show(this, TAG_START, mStartDate);
        } else if (view.getId() == R.id.due_container) {
            // The shared date picker (#348)
            com.gl4a.fragment.DatePickerDialogFragment.show(this, TAG_DUE, mDueDate);
        } else if (view == mSaveFab) {
            String title = mTitleView.getText().toString();
            String desc = mDescriptionView.getText() != null ?
                    mDescriptionView.getText().toString() : null;

            saveMilestone(title, desc);
        }
    }

    @Override
    public void onFocusChange(View view, boolean hasFocus) {
        if (view == mTitleView) {
            mMarkdownButtons.setVisibility(hasFocus ? View.GONE : View.VISIBLE);
        }
    }

    @Override
    public void onOffsetChanged(AppBarLayout appBarLayout, int verticalOffset) {
        // Set the bottom padding to make the bottom appear as not moving while the
        // AppBarLayout pushes it down or up.
        mRootView.setPadding(mRootView.getPaddingLeft(), mRootView.getPaddingTop(),
                mRootView.getPaddingRight(), appBarLayout.getTotalScrollRange() + verticalOffset);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case R.id.milestone_close:
            case R.id.milestone_reopen:
                showOpenCloseConfirmDialog(item.getItemId() == R.id.milestone_reopen);
                return true;
            case R.id.delete: {
                final String message =
                        getString(R.string.issue_dialog_delete_message, mMilestone.title());
                ConfirmationDialogFragment.show(this, message, R.string.delete, null, "deleteconfirm");
                return true;
            }
        }

        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onConfirmed(String tag, Parcelable data) {
        switch (tag) {
            case "deleteconfirm":
                deleteMilestone();
                break;
            case "opencloseconfirm": {
                boolean reopen = ((Bundle) data).getBoolean("reopen");
                setMilestoneState(reopen);
                break;
            }
        }
    }

    private void showOpenCloseConfirmDialog(final boolean reopen) {
        @StringRes int messageResId = reopen
                ? R.string.issue_milestone_reopen_message : R.string.issue_milestone_close_message;
        @StringRes int buttonResId = reopen
                ? R.string.pull_request_reopen : R.string.pull_request_close;
        Bundle data = new Bundle();
        data.putBoolean("reopen", reopen);
        ConfirmationDialogFragment.show(this, messageResId, buttonResId, data, "opencloseconfirm");
    }

    private void updateHighlightColor() {
        boolean closed = "closed".equals(mMilestone.state());
        transitionHeaderToColor(closed ? R.attr.colorIssueClosed : R.attr.colorIssueOpen,
                closed ? R.attr.colorIssueClosedDark : R.attr.colorIssueOpenDark);
    }

    private void updateLabels() {
        // The dates as GitLab web shows them, e.g. "Nov 29, 2026"
        String start = Milestones.formatFormDate(mStartDate);
        String due = Milestones.formatFormDate(mDueDate);
        mStartView.setText(start != null ? start : getString(R.string.issue_milestone_due_unset));
        mDueView.setText(due != null ? due : getString(R.string.issue_milestone_due_unset));
    }

    private GitLabMilestoneService service() {
        return ServiceFactory.get(GitLabMilestoneService.class, false);
    }

    private Single<Response<GitLabMilestone>> createMilestone(String title, String desc) {
        Map<String, Object> body = new HashMap<>();
        body.put("title", title);
        body.put("description", desc);
        if (mStartDate != null) body.put("start_date", mStartDate);
        if (mDueDate != null) body.put("due_date", mDueDate);
        return service().create(mRef.restScope(), body);
    }

    private Single<Response<GitLabMilestone>> editMilestone(String title, String desc) {
        Map<String, Object> body = new HashMap<>();
        body.put("title", title);
        body.put("description", desc);
        // No state_event: GitLab takes "activate" or "close" there, not the state ("active"),
        // so every save of an edited milestone was refused; Close / Reopen sends it (#360)
        // An unset date is cleared on GitLab with "": a null would be dropped by the JSON
        // converter, keeping the old date (#157)
        body.put("start_date", mStartDate != null ? mStartDate : "");
        body.put("due_date", mDueDate != null ? mDueDate : "");
        return service().edit(mRef.restScope(), mMilestone.id(), body);
    }

    private void saveMilestone(String title, String desc) {
        @StringRes int errorMessageResId = isInEditMode()
                ? R.string.issue_error_edit_milestone : R.string.issue_error_create_milestone;
        String errorMessage = getString(errorMessageResId, title);
        final boolean editing = isInEditMode();

        (editing ? editMilestone(title, desc) : createMilestone(title, desc))
                .map(ApiHelpers::throwOnFailure)
                // Refused: GitLab's reason shows, and the screen stays as typed (#156)
                .compose(RxUtils.wrapForBackgroundTask(this, R.string.saving_msg, errorMessage))
                .subscribe(result -> {
                    mMilestone = result;
                    setResult(RESULT_OK);
                    if (!editing && result != null && result.iid > 0) {
                        // As GitLab, the new milestone's page next (#157)
                        startActivity(MilestoneActivity.makeIntent(this, mRef.group,
                                mRef.path, result.iid));
                    }
                    finish();
                }, error -> handleActionFailure("Saving milestone failed", error));
    }

    private void deleteMilestone() {
        // GitLab: DELETE {projects|groups}/:id/milestones/:milestone_id; 204 without a body
        service().delete(mRef.restScope(), mMilestone.id())
                .map(ApiHelpers::mapToTrueOnSuccess)
                .compose(RxUtils.<Boolean>wrapForBackgroundTask(this, R.string.deleting_msg, R.string.issue_error_delete_milestone))
                .subscribe(result -> {
                    setResult(RESULT_OK);
                    finish();
                }, error -> handleActionFailure("Deleting milestone failed", error));
    }

    private void setMilestoneState(boolean open) {
        @StringRes int dialogMessageResId = open ? R.string.opening_msg : R.string.closing_msg;
        String errorMessage = getString(
                open ? R.string.issue_milestone_reopen_error : R.string.issue_milestone_close_error,
                mMilestone.title());
        Map<String, Object> body = new HashMap<>();
        body.put("state_event", open ? "activate" : "close");

        service().edit(mRef.restScope(), mMilestone.id(), body)
                .map(ApiHelpers::throwOnFailure)
                .compose(RxUtils.wrapForBackgroundTask(this, dialogMessageResId, errorMessage))
                .subscribe(result -> {
                    mMilestone = result;
                    updateHighlightColor();
                    supportInvalidateOptionsMenu();
                    setResult(RESULT_OK);
                }, error -> handleActionFailure("Updating milestone failed", error));
    }

    @Override
    public void onDatePicked(String tag, @Nullable String date) {
        // A date, or null for Unset: cleared on GitLab when saved
        if (TAG_START.equals(tag)) {
            mStartDate = date;
        } else {
            mDueDate = date;
        }
        updateLabels();
    }

    private class MilestonePagerAdapter extends PagerAdapter {
        @Override
        public Object instantiateItem(ViewGroup container, int position) {
            @IdRes int resId = 0;
            switch (position) {
                case 0: resId = R.id.editor_container; break;
                case 1: resId = R.id.preview; break;
                case 2: resId = R.id.options; break;
            }
            return container.findViewById(resId);
        }

        @Override
        public boolean isViewFromObject(View view, Object object) {
            return view == object;
        }

        @Override
        public CharSequence getPageTitle(int position) {
            return getString(TITLES[position]);
        }

        @Override
        public int getCount() {
            return TITLES.length;
        }
    }
}
