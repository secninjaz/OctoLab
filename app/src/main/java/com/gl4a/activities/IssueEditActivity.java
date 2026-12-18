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

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.gl4a.adapter.ItemsWithDescriptionAdapter;
import com.gl4a.utils.ActivityResultHelpers;
import com.google.android.material.appbar.AppBarLayout;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.textfield.TextInputLayout;
import androidx.fragment.app.DialogFragment;
import androidx.core.util.ObjectsCompat;
import androidx.viewpager.widget.PagerAdapter;
import androidx.appcompat.app.AlertDialog;

import android.os.Parcel;
import android.os.Parcelable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.text.TextUtils;
import android.util.Log;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.BasePagerActivity;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.fragment.DatePickerDialogFragment;
import com.gl4a.fragment.GitLabPickerDialogFragment;
import com.gl4a.fragment.SingleChoiceDialogFragment;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.model.GitLabTreeItem;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabIssueService;
import com.gl4a.gitlab.service.GitLabProjectService;
import com.gl4a.gitlab.service.GitLabRepositoryService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.SingleFactory;
import com.gl4a.utils.UiUtils;
import com.gl4a.utils.WorkItemWidgets;
import com.gl4a.widget.MarkdownButtonsBar;
import com.gl4a.widget.MarkdownPreviewWebView;

import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.reactivex.Flowable;
import io.reactivex.Single;
import retrofit2.Response;

import static java.util.stream.Collectors.toList;

public class IssueEditActivity extends BasePagerActivity implements
        AppBarLayout.OnOffsetChangedListener, View.OnClickListener,
        View.OnFocusChangeListener, GitLabPickerDialogFragment.Callback,
        DatePickerDialogFragment.Callback, SingleChoiceDialogFragment.Callback {
    public static Intent makeCreateIntent(Context context, String repoOwner, String repoName) {
        // Deprecated: prefer the overload that accepts projectId to avoid a redundant lookup.
        // This variant is kept for callers that do not know the projectId at call-site.
        // onInitExtras() will keep mProjectId=-1L and IssueListFragment/IssueEditActivity
        // will resolve it lazily via SingleFactory.getProjectId() on first API call.
        return new Intent(context, IssueEditActivity.class)
                .putExtra(EXTRA_KEY_OWNER, repoOwner)
                .putExtra(EXTRA_KEY_REPO, repoName);
    }

    public static Intent makeCreateIntent(Context context, String repoOwner, String repoName, String title, String body) {
        return new Intent(context, IssueEditActivity.class)
                .putExtra(EXTRA_KEY_OWNER, repoOwner)
                .putExtra(EXTRA_KEY_REPO, repoName)
                .putExtra(EXTRA_KEY_TITLE, title)
                .putExtra(EXTRA_KEY_BODY, body);
    }

    public static Intent makeCreateIntent(Context context, String repoOwner, String repoName,
            long projectId) {
        return new Intent(context, IssueEditActivity.class)
                .putExtra(EXTRA_KEY_OWNER, repoOwner)
                .putExtra(EXTRA_KEY_REPO, repoName)
                .putExtra(EXTRA_KEY_PROJECT_ID, projectId);
    }

    public static Intent makeEditIntent(Context context, String repoOwner,
            String repoName, GitLabIssue issue) {
        Intent intent = new Intent(context, IssueEditActivity.class)
                .putExtra(EXTRA_KEY_OWNER, repoOwner)
                .putExtra(EXTRA_KEY_REPO, repoName)
                .putExtra(EXTRA_KEY_PROJECT_ID, issue.projectId)
                .putExtra(EXTRA_KEY_ISSUE_IID, issue.iid)
                .putExtra(EXTRA_KEY_ISSUE_TITLE, issue.title())
                .putExtra(EXTRA_KEY_ISSUE_BODY, issue.body());
        if (issue.assignees != null) {
            intent.putParcelableArrayListExtra(EXTRA_KEY_ISSUE_ASSIGNEES,
                    new java.util.ArrayList<>(issue.assignees));
        }
        if (issue.labelNames != null) {
            intent.putParcelableArrayListExtra(EXTRA_KEY_ISSUE_LABELS,
                    new java.util.ArrayList<>(issue.labelNames));
        }
        if (issue.milestone != null) {
            intent.putExtra(EXTRA_KEY_ISSUE_MILESTONE, issue.milestone);
        }
        // What REST has of the fields the issue page shows (#348); the work item's own come
        // from GitLab when the screen opens
        intent.putExtra(EXTRA_KEY_ISSUE_DUE_DATE, issue.dueDate)
                .putExtra(EXTRA_KEY_ISSUE_CONFIDENTIAL, issue.confidential);
        GitLabIssue.TimeStats stats = issue.timeStats;
        if (stats != null) {
            intent.putExtra(EXTRA_KEY_ISSUE_TIME_ESTIMATE,
                    stats.timeEstimate > 0 ? stats.humanTimeEstimate : null)
                    .putExtra(EXTRA_KEY_ISSUE_TIME_SPENT,
                            stats.totalTimeSpent > 0 ? stats.humanTotalTimeSpent : null);
        }
        return intent;
    }

    private static final int ID_LOADER_COLLABORATOR_STATUS = 0;
    private static final int[] TITLES = { R.string.issue_body, R.string.preview, R.string.settings };

    private final ActivityResultLauncher<Intent> mLabelManagerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(
                    () -> GitLabPickerDialogFragment.forget(this, "labeledit"))
    );
    private final ActivityResultLauncher<Intent> mMilestoneManagerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(
                    () -> GitLabPickerDialogFragment.forget(this, "milestoneedit"))
    );

    private String mRepoOwner;
    private String mRepoName;
    private long mProjectId = -1L;

    private boolean mIsCollaborator;

    // Mutable edit state stored as simple fields
    private String mTitle;
    private String mBody;
    private GitLabMilestone mMilestone;
    private List<GitLabUser> mAssignees = new ArrayList<>();
    private List<GitLabLabel> mLabels = new ArrayList<>();

    // For editing: original iid and project-scoped id
    private int mIssueIid = -1;

    // Original values for diff on save
    private String mOriginalTitle;
    private String mOriginalBody;
    private GitLabMilestone mOriginalMilestone;
    private List<GitLabUser> mOriginalAssignees;
    private List<GitLabLabel> mOriginalLabels;

    // The work item's fields (#348): what GitLab offers an issue here and the user may set,
    // null until known; each row shown only then
    private WorkItemWidgets.Definitions mDefinitions;
    // Editing: the work item's fields came, so its rows show what's set
    private boolean mValuesLoaded;
    private String mWorkItemId;
    // Created, but something after it was refused: saving again changes that issue
    private int mCreatedIid = -1;
    // The edit state came back from a screen turn: not read again from the intent or GitLab
    private boolean mRestored;
    // Something was saved before a later step failed: the issue page is to refresh
    private volatile boolean mSavedSomething;
    private boolean mShowStatus;
    private boolean mShowParent;
    private boolean mShowWeight;
    private boolean mShowIteration;
    private boolean mShowDueDate;
    // The dates go together through the work item; without it, the due date through REST
    private boolean mDatesViaWidget;
    private boolean mShowHealth;
    private boolean mShowTime;
    private boolean mShowConfidential;

    private String mStatusId;
    private String mStatus;
    private String mParentId;
    private String mParentTitle;
    private Integer mWeight;
    private String mIterationId;
    private String mIteration;
    private String mStartDate;
    private String mDueDate;
    private String mHealthStatus;
    private boolean mConfidential;
    // GitLab's words for the time spent so far, e.g. "2h", for its row
    private String mTimeSpent;
    // As typed when saving: the estimate ("" none) and time spent to add (null once added)
    private String mEstimateInput = "";
    private String mSpentInput;

    private String mOriginalStatusId;
    private String mOriginalParentId;
    private Integer mOriginalWeight;
    private String mOriginalIterationId;
    private String mOriginalStartDate;
    private String mOriginalDueDate;
    private String mOriginalHealthStatus;
    private boolean mOriginalConfidential;
    private String mOriginalEstimate = "";

    private TextInputLayout mTitleWrapper;
    private EditText mTitleView;
    private EditText mDescView;
    private FloatingActionButton mFab;

    private View mRootView;
    private MarkdownButtonsBar mMarkdownButtons;
    private TextView mSelectedMilestoneView;
    private ViewGroup mSelectedAssigneeContainer;
    private TextView mLabelsView;

    private static final String EXTRA_KEY_TITLE = "title";
    private static final String EXTRA_KEY_BODY = "body";
    private static final String EXTRA_KEY_OWNER = "owner";
    private static final String EXTRA_KEY_REPO = "repo";
    private static final String EXTRA_KEY_PROJECT_ID = "project_id";
    private static final String EXTRA_KEY_ISSUE_IID = "issue_iid";
    private static final String EXTRA_KEY_ISSUE_TITLE = "issue_title";
    private static final String EXTRA_KEY_ISSUE_BODY = "issue_body";
    private static final String EXTRA_KEY_ISSUE_ASSIGNEES = "issue_assignees";
    private static final String EXTRA_KEY_ISSUE_LABELS = "issue_labels";
    private static final String EXTRA_KEY_ISSUE_MILESTONE = "issue_milestone";
    private static final String EXTRA_KEY_ISSUE_DUE_DATE = "issue_due_date";
    private static final String EXTRA_KEY_ISSUE_CONFIDENTIAL = "issue_confidential";
    private static final String EXTRA_KEY_ISSUE_TIME_ESTIMATE = "issue_time_estimate";
    private static final String EXTRA_KEY_ISSUE_TIME_SPENT = "issue_time_spent";

    private static final String STATE_KEY_TITLE = "edit_title";
    private static final String STATE_KEY_BODY = "edit_body";
    private static final String STATE_KEY_EDIT = "edit_state";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            mTitle = savedInstanceState.getString(STATE_KEY_TITLE);
            mBody = savedInstanceState.getString(STATE_KEY_BODY);
            Bundle state = savedInstanceState.getBundle(STATE_KEY_EDIT);
            if (state != null) {
                restoreEditState(state);
            }
        }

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

        mDescView = findViewById(R.id.editor);
        mSelectedMilestoneView = findViewById(R.id.tv_milestone);
        mSelectedAssigneeContainer = findViewById(R.id.assignee_list);
        mLabelsView = findViewById(R.id.tv_labels);

        mMarkdownButtons = findViewById(R.id.markdown_buttons);
        mMarkdownButtons.setEditText(mDescView);

        View topLeftShadow = findViewById(R.id.markdown_buttons_top_left_shadow);
        if (topLeftShadow != null) {
            topLeftShadow.setVisibility(View.GONE);
        }
        View topShadow = findViewById(R.id.markdown_buttons_top_shadow);
        if (topShadow != null) {
            topShadow.setVisibility(View.GONE);
        }

        MarkdownPreviewWebView preview = findViewById(R.id.preview);
        preview.setEditText(mDescView);
        // Formatted against the issue's project, never another screen's (#378)
        preview.setProjectPath(com.gl4a.utils.ApiHelpers.markdownProjectPath(null, mRepoOwner,
                mRepoName));

        findViewById(R.id.milestone_container).setOnClickListener(this);
        findViewById(R.id.assignee_container).setOnClickListener(this);
        findViewById(R.id.label_container).setOnClickListener(this);
        findViewById(R.id.status_container).setOnClickListener(this);
        findViewById(R.id.parent_container).setOnClickListener(this);
        findViewById(R.id.iteration_container).setOnClickListener(this);
        findViewById(R.id.start_date_container).setOnClickListener(this);
        findViewById(R.id.due_date_container).setOnClickListener(this);
        findViewById(R.id.health_container).setOnClickListener(this);
        CompoundButton confidential = findViewById(R.id.confidential_switch);
        confidential.setChecked(mConfidential);
        confidential.setOnCheckedChangeListener((button, checked) -> mConfidential = checked);
        ((EditText) findViewById(R.id.et_time_estimate)).setText(mOriginalEstimate);

        CoordinatorLayout rootLayout = getRootLayout();
        mFab = (FloatingActionButton)
                getLayoutInflater().inflate(R.layout.accept_fab, rootLayout, false);
        mFab.setOnClickListener(this);
        rootLayout.addView(mFab);

        loadCollaboratorStatus(false);

        if (savedInstanceState == null && !isEditingExistingIssue() && !isContentGivenViaIntent()) {
            loadIssueTemplates();
            mTitleView.setEnabled(false);
            mDescView.setEnabled(false);
            mDescView.setHint(getString(R.string.issue_loading_template_hint));
        }

        mTitleView.setText(mTitle != null ? mTitle : "");
        mDescView.setText(mBody != null ? mBody : "");

        mTitleView.addTextChangedListener(new UiUtils.EmptinessWatchingTextWatcher(mTitleView) {
            @Override
            public void onIsEmpty(boolean isEmpty) {
                if (isEmpty) {
                    mTitleWrapper.setError(getString(R.string.issue_error_title));
                } else {
                    mTitleWrapper.setErrorEnabled(false);
                }
                mFab.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
            }
        });

        adjustTabsForHeaderAlignedFab(true);
        setToolbarScrollable(false);
        updateOptionViews();

        addAppBarOffsetListener(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Here, not once in onCreate: leaving the screen while these load stops them (they're
        // the screen's temporary requests), and the rows then never showed (#348)
        if (mDefinitions == null) {
            loadWorkItemFields();
        } else if (isEditingExistingIssue() && mDefinitions.canSetMetadata
                && mDefinitions.typesKnown && !mValuesLoaded && projectPath() != null) {
            loadWorkItemValues(projectPath());
        }
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return !isEditingExistingIssue()
                ? getString(R.string.issue_create)
                : getString(R.string.issue_edit_title, mIssueIid);
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's display name for the project, as on its own screen (#157)
        return com.gl4a.utils.ProjectTitles.project(this, mRepoOwner, mRepoName);
    }

    @Override
    protected PagerAdapter createAdapter(ViewGroup root) {
        mRootView = root;
        getLayoutInflater().inflate(R.layout.issue_create, root);
        return new EditPagerAdapter();
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mRepoOwner = extras.getString(EXTRA_KEY_OWNER);
        mRepoName = extras.getString(EXTRA_KEY_REPO);
        mProjectId = extras.getLong(EXTRA_KEY_PROJECT_ID, -1L);
        // Always: after a screen turn only the fields below are restored from saved state,
        // and the issue's number stayed -1, so saving then failed (#348)
        mIssueIid = extras.getInt(EXTRA_KEY_ISSUE_IID, -1);
        // If mTitle != null here, it was restored from saved state
        if (mTitle == null) {
            if (extras.containsKey(EXTRA_KEY_ISSUE_IID)) {
                mIssueIid = extras.getInt(EXTRA_KEY_ISSUE_IID, -1);
                mTitle = extras.getString(EXTRA_KEY_ISSUE_TITLE);
                mBody = extras.getString(EXTRA_KEY_ISSUE_BODY);
                // Pre-populate settings with existing issue values
                List<com.gl4a.gitlab.model.GitLabUser> assignees =
                        extras.getParcelableArrayList(EXTRA_KEY_ISSUE_ASSIGNEES);
                if (assignees != null) mAssignees = assignees;
                List<com.gl4a.gitlab.model.GitLabLabel> labels =
                        extras.getParcelableArrayList(EXTRA_KEY_ISSUE_LABELS);
                if (labels != null) mLabels = labels;
                mMilestone = extras.getParcelable(EXTRA_KEY_ISSUE_MILESTONE);
                mOriginalTitle = mTitle;
                mOriginalBody = mBody;
                mOriginalAssignees = new ArrayList<>(mAssignees);
                mOriginalLabels = new ArrayList<>(mLabels);
                mOriginalMilestone = mMilestone;
            } else {
                mTitle = extras.getString(EXTRA_KEY_TITLE, "");
                mBody = extras.getString(EXTRA_KEY_BODY, "");
                mOriginalTitle = "";
                mOriginalBody = "";
                mOriginalAssignees = new ArrayList<>();
                mOriginalLabels = new ArrayList<>();
            }
        }
        if (mRestored) {
            return;
        }
        // What REST has of the work item's fields (#348); none when creating
        mDueDate = extras.getString(EXTRA_KEY_ISSUE_DUE_DATE);
        mOriginalDueDate = mDueDate;
        mConfidential = extras.getBoolean(EXTRA_KEY_ISSUE_CONFIDENTIAL, false);
        mOriginalConfidential = mConfidential;
        String estimate = extras.getString(EXTRA_KEY_ISSUE_TIME_ESTIMATE);
        mOriginalEstimate = estimate != null ? estimate : "";
        mTimeSpent = extras.getString(EXTRA_KEY_ISSUE_TIME_SPENT);
    }

    @Override
    protected boolean canSwipeToRefresh() {
        // swipe-to-refresh doesn't make much sense in the
        // interaction model of this activity
        return false;
    }

    @Override
    public void onRefresh() {
        GitLabPickerDialogFragment.forget(this, "assigneeedit");
        GitLabPickerDialogFragment.forget(this, "labeledit");
        GitLabPickerDialogFragment.forget(this, "milestoneedit");
        GitLabPickerDialogFragment.forget(this, "statusedit");
        GitLabPickerDialogFragment.forget(this, "parentedit");
        GitLabPickerDialogFragment.forget(this, "iterationedit");
        mIsCollaborator = false;
        loadCollaboratorStatus(true);
        super.onRefresh();
    }

    @Override
    public void onOffsetChanged(AppBarLayout appBarLayout, int verticalOffset) {
        // Set the bottom padding to make the bottom appear as not moving while the
        // AppBarLayout pushes it down or up.
        mRootView.setPadding(mRootView.getPaddingLeft(), mRootView.getPaddingTop(),
                mRootView.getPaddingRight(), appBarLayout.getTotalScrollRange() + verticalOffset);
    }

    private boolean isEditingExistingIssue() {
        return getIntent().hasExtra(EXTRA_KEY_ISSUE_IID);
    }

    private boolean isContentGivenViaIntent() {
        return getIntent().hasExtra(EXTRA_KEY_TITLE) && getIntent().hasExtra(EXTRA_KEY_BODY);
    }

    @Override
    public void onClick(View view) {
        int id = view.getId();
        if (id == R.id.milestone_container) {
            showMilestonesDialog();
        } else if (id == R.id.assignee_container) {
            showAssigneesDialog();
        } else if (id == R.id.label_container) {
            showLabelDialog();
        } else if (id == R.id.status_container) {
            showStatusDialog();
        } else if (id == R.id.parent_container) {
            showParentDialog();
        } else if (id == R.id.iteration_container) {
            showIterationDialog();
        } else if (id == R.id.start_date_container) {
            DatePickerDialogFragment.show(this, "startdate", mStartDate);
        } else if (id == R.id.due_date_container) {
            DatePickerDialogFragment.show(this, "duedate", mDueDate);
        } else if (id == R.id.health_container) {
            showHealthDialog();
        } else if (view instanceof FloatingActionButton) {
            mTitle = mTitleView.getText().toString();
            mBody = mDescView.getText().toString();
            saveIssue();
        }
    }

    @Override
    public void onFocusChange(View view, boolean hasFocus) {
        if (view == mTitleView) {
            mMarkdownButtons.setVisibility(hasFocus ? View.GONE : View.VISIBLE);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_KEY_TITLE, mTitleView != null
                ? mTitleView.getText().toString() : mTitle);
        outState.putString(STATE_KEY_BODY, mDescView != null
                ? mDescView.getText().toString() : mBody);
        outState.putBundle(STATE_KEY_EDIT, saveEditState());
    }

    /**
     * Everything being edited and what it was, kept across a screen turn (#348): only the
     * title and text were, so a save after a turn sent no assignees and no labels, and GitLab
     * removed them all; an issue created before a refusal was created again.
     */
    private Bundle saveEditState() {
        Bundle b = new Bundle();
        b.putParcelable("milestone", mMilestone);
        b.putParcelableArrayList("assignees", new ArrayList<>(mAssignees));
        b.putParcelableArrayList("labels", new ArrayList<>(mLabels));
        b.putString("original_title", mOriginalTitle);
        b.putString("original_body", mOriginalBody);
        b.putParcelable("original_milestone", mOriginalMilestone);
        if (mOriginalAssignees != null) {
            b.putParcelableArrayList("original_assignees", new ArrayList<>(mOriginalAssignees));
        }
        if (mOriginalLabels != null) {
            b.putParcelableArrayList("original_labels", new ArrayList<>(mOriginalLabels));
        }
        b.putBoolean("values_loaded", mValuesLoaded);
        b.putString("work_item_id", mWorkItemId);
        b.putInt("created_iid", mCreatedIid);
        b.putString("status_id", mStatusId);
        b.putString("status", mStatus);
        b.putString("parent_id", mParentId);
        b.putString("parent_title", mParentTitle);
        if (mWeight != null) b.putInt("weight", mWeight);
        b.putString("iteration_id", mIterationId);
        b.putString("iteration", mIteration);
        b.putString("start_date", mStartDate);
        b.putString("due_date", mDueDate);
        b.putString("health", mHealthStatus);
        b.putBoolean("confidential", mConfidential);
        b.putString("time_spent", mTimeSpent);
        b.putString("estimate_input", mEstimateInput);
        b.putString("spent_input", mSpentInput);
        b.putString("original_status_id", mOriginalStatusId);
        b.putString("original_parent_id", mOriginalParentId);
        if (mOriginalWeight != null) b.putInt("original_weight", mOriginalWeight);
        b.putString("original_iteration_id", mOriginalIterationId);
        b.putString("original_start_date", mOriginalStartDate);
        b.putString("original_due_date", mOriginalDueDate);
        b.putString("original_health", mOriginalHealthStatus);
        b.putBoolean("original_confidential", mOriginalConfidential);
        b.putString("original_estimate", mOriginalEstimate);
        return b;
    }

    private void restoreEditState(Bundle b) {
        mRestored = true;
        mMilestone = b.getParcelable("milestone");
        List<GitLabUser> assignees = b.getParcelableArrayList("assignees");
        if (assignees != null) mAssignees = assignees;
        List<GitLabLabel> labels = b.getParcelableArrayList("labels");
        if (labels != null) mLabels = labels;
        mOriginalTitle = b.getString("original_title");
        mOriginalBody = b.getString("original_body");
        mOriginalMilestone = b.getParcelable("original_milestone");
        mOriginalAssignees = b.getParcelableArrayList("original_assignees");
        mOriginalLabels = b.getParcelableArrayList("original_labels");
        mValuesLoaded = b.getBoolean("values_loaded");
        mWorkItemId = b.getString("work_item_id");
        mCreatedIid = b.getInt("created_iid", -1);
        mStatusId = b.getString("status_id");
        mStatus = b.getString("status");
        mParentId = b.getString("parent_id");
        mParentTitle = b.getString("parent_title");
        mWeight = b.containsKey("weight") ? b.getInt("weight") : null;
        mIterationId = b.getString("iteration_id");
        mIteration = b.getString("iteration");
        mStartDate = b.getString("start_date");
        mDueDate = b.getString("due_date");
        mHealthStatus = b.getString("health");
        mConfidential = b.getBoolean("confidential");
        mTimeSpent = b.getString("time_spent");
        mEstimateInput = b.getString("estimate_input", "");
        mSpentInput = b.getString("spent_input");
        mOriginalStatusId = b.getString("original_status_id");
        mOriginalParentId = b.getString("original_parent_id");
        mOriginalWeight = b.containsKey("original_weight") ? b.getInt("original_weight") : null;
        mOriginalIterationId = b.getString("original_iteration_id");
        mOriginalStartDate = b.getString("original_start_date");
        mOriginalDueDate = b.getString("original_due_date");
        mOriginalHealthStatus = b.getString("original_health");
        mOriginalConfidential = b.getBoolean("original_confidential");
        mOriginalEstimate = b.getString("original_estimate", "");
    }

    @Override
    protected Intent navigateUp() {
        if (!isEditingExistingIssue()) {
            // Use the projectId-aware overload so IssueListActivity gets mProjectId.
            return IssueListActivity.makeIntent(this, mRepoOwner, mRepoName, mProjectId);
        }
        // Pass mProjectId so IssueActivity.loadIssue() uses the correct project ID.
        // This is the path that fixes: makeCreateIntent(no-projectId) -> navigateUp -> IssueActivity
        // with mProjectId=-1L causing a 404 on getIssue().
        return IssueActivity.makeIntent(this, mRepoOwner, mRepoName, mProjectId, mIssueIid, null);
    }

    // The shared picker (#354): the project's whole list a page at a time and GitLab's search,
    // not just its first 100; the current choice checked even if beyond the loaded pages

    private void showMilestonesDialog() {
        GitLabPickerDialogFragment.Item selected =
                mMilestone != null ? GitLabPickerDialogFragment.Item.of(mMilestone) : null;
        registerTemporarySubscription(projectId()
                .compose(RxUtils::doInBackground)
                .subscribe(pid -> GitLabPickerDialogFragment.showSingle(this, "milestoneedit",
                        GitLabPickerDialogFragment.KIND_MILESTONE, pid,
                        R.string.issue_milestone_hint,
                        Collections.singletonList(getString(R.string.issue_clear_milestone)),
                        selected != null ? -1 : 0, selected, R.string.issue_manage_milestones),
                        this::handleLoadFailure));
    }

    private void showAssigneesDialog() {
        List<GitLabPickerDialogFragment.Item> selected = new ArrayList<>();
        for (GitLabUser assignee : mAssignees) {
            selected.add(GitLabPickerDialogFragment.Item.of(assignee));
        }
        registerTemporarySubscription(projectId()
                .compose(RxUtils::doInBackground)
                .subscribe(pid -> GitLabPickerDialogFragment.showMulti(this, "assigneeedit",
                        GitLabPickerDialogFragment.KIND_MEMBER, pid,
                        R.string.issue_assignee_hint, selected, 0),
                        this::handleLoadFailure));
    }

    private void showLabelDialog() {
        List<GitLabPickerDialogFragment.Item> selected = new ArrayList<>();
        for (GitLabLabel label : mLabels) {
            selected.add(GitLabPickerDialogFragment.Item.of(label));
        }
        registerTemporarySubscription(projectId()
                .compose(RxUtils::doInBackground)
                .subscribe(pid -> GitLabPickerDialogFragment.showMulti(this, "labeledit",
                        GitLabPickerDialogFragment.KIND_LABEL, pid,
                        R.string.issue_labels, selected, R.string.issue_manage),
                        this::handleLoadFailure));
    }

    @Override
    public void onPickerItemSelected(String tag, int fixedIndex,
            @Nullable GitLabPickerDialogFragment.Item item) {
        if ("milestoneedit".equals(tag)) {
            // "No milestone" is the fixed entry
            updateMilestone(item != null ? item.toMilestone() : null);
        } else if ("statusedit".equals(tag) && item != null) {
            mStatusId = item.gid;
            mStatus = item.name;
            updateOptionViews();
        } else if ("parentedit".equals(tag)) {
            // "No parent" is the fixed entry
            mParentId = item != null ? item.gid : null;
            mParentTitle = item != null ? item.name : null;
            updateOptionViews();
        } else if ("iterationedit".equals(tag)) {
            // "No iteration" is the fixed entry
            mIterationId = item != null ? item.gid : null;
            mIteration = item != null ? item.name : null;
            updateOptionViews();
        }
    }

    @Override
    public void onDatePicked(String tag, @Nullable String date) {
        if ("startdate".equals(tag)) {
            mStartDate = date;
        } else if ("duedate".equals(tag)) {
            mDueDate = date;
        }
        updateOptionViews();
    }

    // Health status as GitLab offers it, none first
    private static final String[] HEALTH_STATUSES = { null, WorkItemWidgets.HEALTH_ON_TRACK,
            WorkItemWidgets.HEALTH_NEEDS_ATTENTION, WorkItemWidgets.HEALTH_AT_RISK };

    @Override
    public void onItemSelected(String tag, int position, String entry) {
        if ("healthedit".equals(tag) && position >= 0 && position < HEALTH_STATUSES.length) {
            mHealthStatus = HEALTH_STATUSES[position];
            updateOptionViews();
        }
    }

    @Override
    public void onPickerItemsSelected(String tag, List<GitLabPickerDialogFragment.Item> items) {
        if ("assigneeedit".equals(tag)) {
            List<GitLabUser> assignees = new ArrayList<>();
            for (GitLabPickerDialogFragment.Item item : items) assignees.add(item.toUser());
            updateAssignees(assignees);
        } else if ("labeledit".equals(tag)) {
            // Every checked label, also those beyond the loaded pages: they were dropped on OK
            List<GitLabLabel> labels = new ArrayList<>();
            for (GitLabPickerDialogFragment.Item item : items) labels.add(item.toLabel());
            updateLabels(labels);
        }
    }

    @Override
    public void onPickerNeutralButton(String tag) {
        if ("milestoneedit".equals(tag)) {
            manageMilestones();
        } else if ("labeledit".equals(tag)) {
            manageLabels();
        }
    }

    @Nullable
    private String projectPath() {
        return mRepoOwner != null && mRepoName != null ? mRepoOwner + "/" + mRepoName : null;
    }

    // The work item's status, parent and iteration in the shared picker too (#348)

    private void showStatusDialog() {
        GitLabPickerDialogFragment.Item selected = mStatusId != null
                ? GitLabPickerDialogFragment.Item.ofStatus(mStatusId, mStatus, null) : null;
        registerTemporarySubscription(projectId()
                .compose(RxUtils::doInBackground)
                .subscribe(pid -> GitLabPickerDialogFragment.showSingle(this, "statusedit",
                        GitLabPickerDialogFragment.KIND_STATUS, pid, projectPath(), null,
                        R.string.issue_status, Collections.<String>emptyList(), -1, selected, 0),
                        this::handleLoadFailure));
    }

    private void showParentDialog() {
        GitLabPickerDialogFragment.Item selected = mParentId != null
                ? GitLabPickerDialogFragment.Item.ofParent(mParentId,
                        mParentTitle != null ? mParentTitle : mParentId, null) : null;
        List<String> types = mDefinitions != null ? mDefinitions.parentTypes : null;
        registerTemporarySubscription(projectId()
                .compose(RxUtils::doInBackground)
                .subscribe(pid -> GitLabPickerDialogFragment.showSingle(this, "parentedit",
                        GitLabPickerDialogFragment.KIND_PARENT, pid, projectPath(), types,
                        R.string.epic_parent,
                        Collections.singletonList(getString(R.string.issue_edit_no_parent)),
                        selected != null ? -1 : 0, selected, 0),
                        this::handleLoadFailure));
    }

    private void showIterationDialog() {
        GitLabPickerDialogFragment.Item selected = mIterationId != null
                ? GitLabPickerDialogFragment.Item.ofIteration(mIterationId,
                        mIteration != null ? mIteration : mIterationId, null) : null;
        registerTemporarySubscription(projectId()
                .compose(RxUtils::doInBackground)
                .subscribe(pid -> GitLabPickerDialogFragment.showSingle(this, "iterationedit",
                        GitLabPickerDialogFragment.KIND_ITERATION, pid, projectPath(), null,
                        R.string.issue_iteration,
                        Collections.singletonList(getString(R.string.issue_edit_no_iteration)),
                        selected != null ? -1 : 0, selected, 0),
                        this::handleLoadFailure));
    }

    private void showHealthDialog() {
        List<String> entries = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < HEALTH_STATUSES.length; i++) {
            int name = WorkItemWidgets.healthStatusName(HEALTH_STATUSES[i]);
            entries.add(getString(name != 0 ? name : R.string.issue_edit_none));
            if (Objects.equals(HEALTH_STATUSES[i], mHealthStatus)) selected = i;
        }
        SingleChoiceDialogFragment.show(this, entries, R.string.issue_health_status, selected,
                "healthedit");
    }

    /**
     * What GitLab offers an issue here and the user may set (#348), then, when editing, the
     * work item's current fields; a row shows once what it needs is known. Best effort: if
     * GitLab can't answer, the screen is as it was.
     */
    private void loadWorkItemFields() {
        String path = projectPath();
        if (path == null) {
            return;
        }
        registerTemporarySubscription(WorkItemWidgets.loadDefinitions(path)
                .compose(RxUtils::doInBackground)
                .subscribe(definitions -> {
                    mDefinitions = definitions;
                    updateOptionViews();
                    if (isEditingExistingIssue() && definitions.canSetMetadata
                            && definitions.typesKnown && !mValuesLoaded) {
                        loadWorkItemValues(path);
                    }
                }, error -> Log.d(Gl4Application.LOG_TAG, "Work item fields unavailable",
                        error)));
    }

    private void loadWorkItemValues(String path) {
        registerTemporarySubscription(WorkItemWidgets.load("project", path, mIssueIid)
                .compose(RxUtils::doInBackground)
                .subscribe(fields -> {
                    if (fields.workItemId == null) return;
                    mWorkItemId = fields.workItemId;
                    mStatusId = mOriginalStatusId = fields.statusId;
                    mStatus = fields.status;
                    mParentId = mOriginalParentId = fields.parentId;
                    mParentTitle = fields.parentTitle;
                    mWeight = mOriginalWeight = fields.weight;
                    ((EditText) findViewById(R.id.et_weight)).setText(
                            fields.weight != null ? String.valueOf(fields.weight) : "");
                    mIterationId = mOriginalIterationId = fields.iterationId;
                    mIteration = fields.iteration;
                    mStartDate = mOriginalStartDate = fields.startDate;
                    // Unless the due date was already changed here, from REST's
                    if (Objects.equals(mDueDate, mOriginalDueDate)) {
                        mDueDate = mOriginalDueDate = fields.dueDate;
                    }
                    mHealthStatus = mOriginalHealthStatus = fields.healthStatus;
                    mValuesLoaded = true;
                    updateOptionViews();
                }, error -> Log.d(Gl4Application.LOG_TAG, "Work item values unavailable",
                        error)));
    }

    /** Which of the work item's rows show (#348): where GitLab offers them and may be set. */
    private void updateFieldVisibility() {
        WorkItemWidgets.Definitions d = mDefinitions;
        boolean can = d != null && d.canSetMetadata;
        // The work item's own fields, once known when editing
        boolean ready = can && (!isEditingExistingIssue() || mValuesLoaded);
        mShowStatus = ready && d.types.contains(WorkItemWidgets.STATUS);
        mShowParent = ready && d.types.contains(WorkItemWidgets.HIERARCHY)
                && !d.parentTypes.isEmpty();
        mShowWeight = ready && d.types.contains(WorkItemWidgets.WEIGHT);
        mShowIteration = ready && d.types.contains(WorkItemWidgets.ITERATION);
        mDatesViaWidget = ready && d.types.contains(WorkItemWidgets.START_AND_DUE_DATE);
        mShowDueDate = can;
        mShowHealth = ready && d.types.contains(WorkItemWidgets.HEALTH_STATUS);
        mShowTime = can && (!d.typesKnown || d.types.contains(WorkItemWidgets.TIME_TRACKING));
        mShowConfidential = can;

        findViewById(R.id.status_container).setVisibility(mShowStatus ? View.VISIBLE : View.GONE);
        findViewById(R.id.parent_container).setVisibility(mShowParent ? View.VISIBLE : View.GONE);
        findViewById(R.id.weight_container).setVisibility(mShowWeight ? View.VISIBLE : View.GONE);
        findViewById(R.id.iteration_container).setVisibility(
                mShowIteration ? View.VISIBLE : View.GONE);
        findViewById(R.id.start_date_container).setVisibility(
                mDatesViaWidget ? View.VISIBLE : View.GONE);
        findViewById(R.id.due_date_container).setVisibility(
                mShowDueDate ? View.VISIBLE : View.GONE);
        findViewById(R.id.health_container).setVisibility(mShowHealth ? View.VISIBLE : View.GONE);
        findViewById(R.id.time_container).setVisibility(mShowTime ? View.VISIBLE : View.GONE);
        findViewById(R.id.confidential_container).setVisibility(
                mShowConfidential ? View.VISIBLE : View.GONE);
    }

    private void updateMilestone(GitLabMilestone newMilestone) {
        mMilestone = newMilestone;
        updateOptionViews();
    }

    private void updateAssignees(List<GitLabUser> newAssignees) {
        mAssignees = newAssignees;
        updateOptionViews();
    }

    private void updateLabels(List<GitLabLabel> newLabels) {
        mLabels = newLabels;
        updateOptionViews();
    }

    private void manageMilestones() {
        Intent intent = IssueMilestoneListActivity.makeIntent(this, mRepoOwner, mRepoName, false);
        mMilestoneManagerLauncher.launch(intent);
    }

    private void manageLabels() {
        Intent intent = IssueLabelListActivity.makeIntent(this, mRepoOwner, mRepoName, false);
        mLabelManagerLauncher.launch(intent);
    }

    private void updateOptionViews() {
        if (mMilestone != null) {
            mSelectedMilestoneView.setText(mMilestone.title());
        } else {
            mSelectedMilestoneView.setText(R.string.issue_clear_milestone);
        }

        LayoutInflater inflater = getLayoutInflater();

        mSelectedAssigneeContainer.removeAllViews();
        if (mAssignees != null && !mAssignees.isEmpty()) {
            for (GitLabUser assignee : mAssignees) {
                View row = inflater.inflate(R.layout.row_assignee, mSelectedAssigneeContainer, false);
                TextView tvAssignee = row.findViewById(R.id.tv_assignee);
                tvAssignee.setText(ApiHelpers.getUserDisplayName(this, assignee));

                ImageView ivAssignee = row.findViewById(R.id.iv_assignee);
                AvatarHandler.assignAvatar(ivAssignee, assignee);

                mSelectedAssigneeContainer.addView(row);
            }
        } else {
            View row = inflater.inflate(R.layout.row_assignee, mSelectedAssigneeContainer, false);
            TextView tvAssignee = row.findViewById(R.id.tv_assignee);
            tvAssignee.setText(R.string.issue_clear_assignee);
            row.findViewById(R.id.iv_assignee).setVisibility(View.GONE);
            mSelectedAssigneeContainer.addView(row);
        }

        if (mLabels == null || mLabels.isEmpty()) {
            mLabelsView.setText(R.string.issue_no_labels);
        } else {
            mLabelsView.setText(UiUtils.formatLabelList(this, mLabels));
        }

        // The work item's fields, empty ones too, so they can be set (#348)
        updateFieldVisibility();
        setText(R.id.tv_status, mStatus, R.string.issue_edit_none);
        setText(R.id.tv_parent, mParentTitle, R.string.issue_edit_no_parent);
        setText(R.id.tv_iteration, mIteration, R.string.issue_edit_no_iteration);
        setText(R.id.tv_start_date, mStartDate != null
                ? WorkItemWidgets.formatDate(this, mStartDate) : null, R.string.issue_edit_none);
        setText(R.id.tv_due_date, mDueDate != null
                ? WorkItemWidgets.formatDate(this, mDueDate) : null, R.string.issue_edit_none);
        int health = WorkItemWidgets.healthStatusName(mHealthStatus);
        setText(R.id.tv_health, health != 0 ? getString(health) : null,
                R.string.issue_edit_none);
        setText(R.id.tv_time, mTimeSpent != null
                ? getString(R.string.issue_time_spent, mTimeSpent) : null,
                R.string.issue_edit_no_time);
    }

    private void setText(int viewId, @Nullable CharSequence text, int noneResId) {
        TextView view = findViewById(viewId);
        if (!TextUtils.isEmpty(text)) {
            view.setText(text);
        } else {
            view.setText(noneResId);
        }
    }

    private void saveIssue() {
        // Always read the latest text from the views so that the TextWatcher's cached
        // value is never stale (fixes the case where FAB is tapped before TextWatcher fires).
        if (mTitleView != null) mTitle = mTitleView.getText().toString();
        if (mDescView != null) mBody = mDescView.getText().toString();
        if (!readTypedFields()) {
            return;
        }

        String errorMessage = isEditingExistingIssue()
                ? getString(R.string.issue_error_edit, mIssueIid)
                : getString(R.string.issue_error_create);

        // One save, only what changed (#348): REST's fields, then the work item's in one
        // workItemUpdate, then time tracking. Each step's work is worked out when it runs and
        // remembered once done, so a retry or a second save after a refusal sends only what's
        // left: a created issue isn't created again, time spent isn't added twice.
        projectId()
                .flatMap(pid -> saveRestFields(pid)
                        .doOnSuccess(issue -> mSavedSomething = true)
                        .flatMap(this::saveWorkItemFields)
                        .flatMap(issue -> saveTimeTracking(pid, issue)))
                .compose(RxUtils.<GitLabIssue>wrapForBackgroundTask(this, R.string.saving_msg, errorMessage))
                .subscribe(result -> {
                    setResult(RESULT_OK, resultData(result));
                    finish();
                }, error -> {
                    // Refused: the screen stays as typed. An issue already created is the
                    // list's to show, and time spent already added isn't to be added again.
                    if (mCreatedIid > 0) {
                        GitLabIssue created = new GitLabIssue();
                        created.iid = mCreatedIid;
                        setResult(RESULT_OK, resultData(created));
                    } else if (mSavedSomething && isEditingExistingIssue()) {
                        // Part of an edit was saved: the issue page shows it on return
                        GitLabIssue edited = new GitLabIssue();
                        edited.iid = mIssueIid;
                        setResult(RESULT_OK, resultData(edited));
                    }
                    if (mSpentInput == null) {
                        ((EditText) findViewById(R.id.et_time_spent)).setText("");
                    }
                    handleActionFailure("Saving issue failed", error);
                });
    }

    private Intent resultData(GitLabIssue result) {
        Intent data = new Intent();
        data.putExtra("issue_iid", result.iid);
        // Include project_id so IssueListActivity can open the issue without a 404
        // when mProjectId was not set at list-launch time.
        data.putExtra("project_id", result.projectId > 0 ? result.projectId : mProjectId);
        return data;
    }

    /** The weight and times as typed (#348); false, with the field marked, if unreadable. */
    private boolean readTypedFields() {
        if (mShowWeight) {
            EditText weightView = findViewById(R.id.et_weight);
            String weight = weightView.getText().toString().trim();
            try {
                mWeight = weight.isEmpty() ? null : Integer.valueOf(weight);
            } catch (NumberFormatException e) {
                weightView.setError(getString(R.string.issue_edit_weight_invalid));
                return false;
            }
        }
        if (mShowTime) {
            mEstimateInput = ((EditText) findViewById(R.id.et_time_estimate))
                    .getText().toString().trim();
            String spent = ((EditText) findViewById(R.id.et_time_spent))
                    .getText().toString().trim();
            mSpentInput = spent.isEmpty() ? null : spent;
        }
        return true;
    }

    /** REST's part of the save: the issue created, or its changed fields. */
    private Single<GitLabIssue> saveRestFields(long pid) {
        final boolean isEdit = isEditingExistingIssue() || mCreatedIid > 0;
        final int issueIid = isEditingExistingIssue() ? mIssueIid : mCreatedIid;
        Map<String, Object> body = new HashMap<>();

        if (!ObjectsCompat.equals(mTitle, mOriginalTitle)) {
            body.put("title", mTitle);
        }
        if (!ObjectsCompat.equals(mBody, mOriginalBody)) {
            body.put("description", mBody);
        }
        if (!ObjectsCompat.equals(mMilestone, mOriginalMilestone)) {
            // 0 removes it, as GitLab documents: a null was dropped from the request, so
            // removing a milestone did nothing (#348)
            body.put("milestone_id", mMilestone != null ? mMilestone.id : 0);
        }
        if (!ObjectsCompat.equals(mAssignees, mOriginalAssignees)) {
            List<Long> assigneeIds = new ArrayList<>();
            for (GitLabUser assignee : mAssignees) {
                assigneeIds.add(assignee.id);
            }
            body.put("assignee_ids", assigneeIds);
        }
        if (!ObjectsCompat.equals(mLabels, mOriginalLabels)) {
            List<String> labelNames = new ArrayList<>();
            for (GitLabLabel label : mLabels) {
                labelNames.add(label.name());
            }
            body.put("labels", String.join(",", labelNames));
        }
        if (mShowConfidential && mConfidential != mOriginalConfidential) {
            body.put("confidential", mConfidential);
        }
        // Without the work item's dates, the due date as REST has it; "" clears it
        if (mShowDueDate && !mDatesViaWidget && !Objects.equals(mDueDate, mOriginalDueDate)) {
            body.put("due_date", mDueDate != null ? mDueDate : "");
        }

        // Always include title for new issues
        if (!isEdit) {
            body.put("title", mTitle);
            body.put("description", mBody);
        }

        if (isEdit && body.isEmpty()) {
            // Nothing for REST (only the work item's fields or times changed, or nothing):
            // no request; an empty one was refused by GitLab
            GitLabIssue issue = new GitLabIssue();
            issue.iid = issueIid;
            issue.projectId = pid;
            return Single.just(issue);
        }
        GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
        Single<Response<GitLabIssue>> single = isEdit
                ? service.editIssue(pid, issueIid, body)
                : service.createIssue(pid, body);
        return single.map(ApiHelpers::throwOnFailure)
                .map(issue -> {
                    if (!isEdit) {
                        mCreatedIid = issue.iid;
                        mWorkItemId = WorkItemWidgets.workItemId(issue.id);
                    }
                    // Sent: not again on a retry
                    mOriginalTitle = mTitle;
                    mOriginalBody = mBody;
                    mOriginalMilestone = mMilestone;
                    mOriginalAssignees = new ArrayList<>(mAssignees);
                    mOriginalLabels = new ArrayList<>(mLabels);
                    mOriginalConfidential = mConfidential;
                    if (!mDatesViaWidget) {
                        mOriginalDueDate = mDueDate;
                    }
                    return issue;
                });
    }

    /**
     * The work item's changed fields as GitLab's workItemUpdate input (#348), "" if none: a
     * cleared one as null, which clears it.
     */
    private String workItemInput() {
        List<String> parts = new ArrayList<>();
        if (mShowStatus && mStatusId != null && !mStatusId.equals(mOriginalStatusId)) {
            parts.add("statusWidget: { status: " + WorkItemWidgets.literal(mStatusId) + " }");
        }
        if (mShowParent && !Objects.equals(mParentId, mOriginalParentId)) {
            parts.add("hierarchyWidget: { parentId: " + WorkItemWidgets.literal(mParentId)
                    + " }");
        }
        if (mShowWeight && !Objects.equals(mWeight, mOriginalWeight)) {
            parts.add("weightWidget: { weight: "
                    + (mWeight != null ? String.valueOf(mWeight) : "null") + " }");
        }
        if (mShowIteration && !Objects.equals(mIterationId, mOriginalIterationId)) {
            parts.add("iterationWidget: { iterationId: "
                    + WorkItemWidgets.literal(mIterationId) + " }");
        }
        if (mDatesViaWidget && (!Objects.equals(mStartDate, mOriginalStartDate)
                || !Objects.equals(mDueDate, mOriginalDueDate))) {
            parts.add("startAndDueDateWidget: { isFixed: true, startDate: "
                    + WorkItemWidgets.literal(mStartDate) + ", dueDate: "
                    + WorkItemWidgets.literal(mDueDate) + " }");
        }
        if (mShowHealth && !Objects.equals(mHealthStatus, mOriginalHealthStatus)) {
            // An enum: as it is, not quoted
            parts.add("healthStatusWidget: { healthStatus: "
                    + (mHealthStatus != null ? mHealthStatus : "null") + " }");
        }
        return TextUtils.join(", ", parts);
    }

    /** The work item's part of the save (#348): one workItemUpdate, if anything changed. */
    private Single<GitLabIssue> saveWorkItemFields(GitLabIssue issue) {
        String input = workItemInput();
        String workItemId = mWorkItemId != null ? mWorkItemId
                : issue.id > 0 ? WorkItemWidgets.workItemId(issue.id) : null;
        if (input.isEmpty() || workItemId == null) {
            return Single.just(issue);
        }
        return WorkItemWidgets.update(workItemId, input)
                .map(done -> {
                    // Sent: not again on a retry
                    mOriginalStatusId = mStatusId;
                    mOriginalParentId = mParentId;
                    mOriginalWeight = mWeight;
                    mOriginalIterationId = mIterationId;
                    mOriginalStartDate = mStartDate;
                    if (mDatesViaWidget) {
                        mOriginalDueDate = mDueDate;
                    }
                    mOriginalHealthStatus = mHealthStatus;
                    return issue;
                });
    }

    private boolean hasTimeTrackingChanges() {
        return mShowTime && (!mEstimateInput.equals(mOriginalEstimate) || mSpentInput != null);
    }

    /**
     * Time tracking's part of the save (#348): the estimate set or removed, then time spent
     * added, each in GitLab's words ("2h 30m"), which GitLab reads.
     */
    private Single<GitLabIssue> saveTimeTracking(long pid, GitLabIssue issue) {
        Single<GitLabIssue> result = Single.just(issue);
        if (!mShowTime) {
            return result;
        }
        GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
        final int issueIid = issue.iid;
        final String estimate = mEstimateInput;
        final String spent = mSpentInput;
        if (!estimate.equals(mOriginalEstimate)) {
            result = result.flatMap(item -> (estimate.isEmpty()
                    ? service.resetTimeEstimate(pid, issueIid)
                    : service.setTimeEstimate(pid, issueIid, duration(estimate)))
                    .map(response -> {
                        ApiHelpers.throwOnFailure(response);
                        mOriginalEstimate = estimate;
                        return item;
                    }));
        }
        if (spent != null) {
            result = result.flatMap(item -> service.addSpentTime(pid, issueIid, duration(spent))
                    .map(response -> {
                        ApiHelpers.throwOnFailure(response);
                        // Added: not again
                        mSpentInput = null;
                        return item;
                    }));
        }
        return result;
    }

    private static Map<String, Object> duration(String duration) {
        Map<String, Object> body = new HashMap<>();
        body.put("duration", duration);
        return body;
    }

    private void loadCollaboratorStatus(boolean force) {
        if (mRepoOwner == null || mRepoName == null) {
            // No owner/repo available (projectId-only path); skip remote check.
            mIsCollaborator = false;
            invalidatePages();
            return;
        }
        SingleFactory.isAppUserRepoCollaborator(mRepoOwner, mRepoName, force)
                .compose(makeLoaderSingle(ID_LOADER_COLLABORATOR_STATUS, force))
                .subscribe(result -> {
                    mIsCollaborator = result;
                    invalidatePages();
                }, this::handleLoadFailure);
    }

    private Single<Long> projectId() {
        return mProjectId > 0
                ? Single.just(mProjectId)
                : SingleFactory.getProjectId(mRepoOwner, mRepoName).doOnSuccess(id -> mProjectId = id);
    }

    private void loadIssueTemplates() {
        // GitLab stores issue templates in .gitlab/issue_templates/ (not .github)
        registerTemporarySubscription(getIssueTemplatesSingle(".gitlab/issue_templates")
                .compose(RxUtils.wrapWithProgressDialog(this, R.string.loading_msg))
                .subscribe(result -> {
                    if (result.isPresent() && !result.get().isEmpty()) {
                        List<IssueTemplate> templates = result.get();
                        if (templates.size() == 1) {
                            handleIssueTemplateSelected(templates.get(0));
                        } else {
                            List<IssueTemplate> namedTemplates = templates.stream()
                                    .filter(template -> template.name != null)
                                    .sorted(Comparator.comparing(template -> template.name))
                                    .collect(toList());
                            IssueTemplateSelectionDialogFragment f =
                                    IssueTemplateSelectionDialogFragment.newInstance(namedTemplates);
                            f.show(getSupportFragmentManager(), "template-selection");
                        }
                    } else {
                        handleIssueTemplateSelected(null);
                    }
                }, this::handleLoadFailure));
    }

    private void handleIssueTemplateSelected(IssueTemplate template) {
        mTitleView.setEnabled(true);
        mDescView.setHint(null);
        mDescView.setEnabled(true);
        if (template == null) {
            return;
        }

        if (template.title != null) mTitleView.setText(template.title);
        if (template.content != null) mDescView.setText(template.content);
        // The template's assignees and labels each looked up by GitLab's search, the exact
        // username or name kept: matched against the first 100 only, the rest were lost (#354).
        // A request per default, a few per template.
        if (!template.defaultAssignees.isEmpty()) {
            GitLabProjectService service = ServiceFactory.get(GitLabProjectService.class, false);
            registerTemporarySubscription(projectId()
                    .flatMap(pid -> Flowable.fromIterable(template.defaultAssignees)
                            .concatMap(login -> service.getAllMembers(pid, login, 1, 100)
                                    .<List<GitLabUser>>map(ApiHelpers::throwOnFailure)
                                    .toFlowable()
                                    .flatMapIterable(members -> {
                                        for (GitLabUser member : members) {
                                            if (login.equalsIgnoreCase(member.login())) {
                                                return Collections.singletonList(member);
                                            }
                                        }
                                        return Collections.<GitLabUser>emptyList();
                                    }))
                            .toList())
                    .compose(RxUtils::doInBackground)
                    .compose(RxUtils.<List<GitLabUser>>wrapWithProgressDialog(this, R.string.loading_msg))
                    .subscribe(validAssignees -> {
                        if (!validAssignees.isEmpty()) {
                            mAssignees = validAssignees;
                            updateOptionViews();
                        }
                    }, this::handleLoadFailure));
        }
        if (!template.defaultLabels.isEmpty()) {
            GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
            registerTemporarySubscription(projectId()
                    .flatMap(pid -> Flowable.fromIterable(template.defaultLabels)
                            .concatMap(name -> service.getLabels(pid, name, 1, 100)
                                    .<List<GitLabLabel>>map(ApiHelpers::throwOnFailure)
                                    .toFlowable()
                                    .flatMapIterable(labels -> {
                                        for (GitLabLabel label : labels) {
                                            if (name.equals(label.name())) {
                                                return Collections.singletonList(label);
                                            }
                                        }
                                        return Collections.<GitLabLabel>emptyList();
                                    }))
                            .toList())
                    .compose(RxUtils::doInBackground)
                    .compose(RxUtils.<List<GitLabLabel>>wrapWithProgressDialog(this, R.string.loading_msg))
                    .subscribe(validLabels -> {
                        if (!validLabels.isEmpty()) {
                            mLabels = validLabels;
                            updateOptionViews();
                        }
                    }, this::handleLoadFailure));
        }
    }

    private Single<Optional<List<IssueTemplate>>> getIssueTemplatesSingle(String path) {
        // GitLab: Use repository tree API to find issue templates
        GitLabRepositoryService service = ServiceFactory.get(GitLabRepositoryService.class, false);
        return service.getTree(mProjectId, path, "HEAD", false, 1, 100)
                .<List<GitLabTreeItem>>map(ApiHelpers::throwOnFailure)
                .map(items -> {
                    for (GitLabTreeItem c : items) {
                        if (c.name != null && c.name.toLowerCase(Locale.US).startsWith("issue_template")) {
                            return Optional.of(c);
                        }
                    }
                    return Optional.<GitLabTreeItem>empty();
                })
                .flatMap(contentOpt -> RxUtils.mapToSingle(contentOpt, content -> {
                    if ("tree".equals(content.type)) {
                        return service.getTree(mProjectId, content.path, "HEAD", false, 1, 100)
                                .<List<GitLabTreeItem>>map(ApiHelpers::throwOnFailure);
                    } else {
                        return Single.just(Collections.singletonList(content));
                    }
                }))
                .map(contentsOpt -> contentsOpt.map(contents -> {
                    List<GitLabTreeItem> files = new ArrayList<>();
                    for (GitLabTreeItem c : contents) {
                        if ("blob".equals(c.type) && c.name != null && c.name.endsWith(".md")) {
                            files.add(c);
                        }
                    }
                    return files;
                }))
                .flatMap(contentsOpt -> RxUtils.mapToSingle(contentsOpt, contents -> {
                    List<Single<IssueTemplate>> result = new ArrayList<>();
                    for (GitLabTreeItem c : contents) {
                        result.add(parseTemplate(service, c));
                    }
                    return Flowable.fromIterable(result)
                            .flatMap(flowable -> flowable.toFlowable())
                            .toList();
                }))
                .compose(upstream -> RxUtils.doInBackground(upstream))
                .compose(RxUtils.<Optional<List<IssueTemplate>>>mapFailureToValue(HttpURLConnection.HTTP_NOT_FOUND, Optional.empty()));
    }

    private Single<IssueTemplate> parseTemplate(GitLabRepositoryService service, GitLabTreeItem content) {
        return service.getRawFile(mProjectId, content.path, "HEAD")
            .map(ApiHelpers::throwOnFailure)
            .map(responseBody -> responseBody.string())
            .map(IssueTemplate::new)
            .compose(RxUtils::doInBackground);
    }

    private static class IssueTemplate implements Parcelable {
        private static final Pattern FRONT_MATTER_PATTERN =
                Pattern.compile("(---\n)(.*?\n)((---)|(\\.\\.\\.))\n?(.*)", Pattern.DOTALL);

        String content;
        String name;
        String description;
        String title;
        final List<String> defaultLabels = new ArrayList<>();
        final List<String> defaultAssignees = new ArrayList<>();

        IssueTemplate(String contentString) {
            Matcher matcher = FRONT_MATTER_PATTERN.matcher(contentString);
            if (matcher.matches()) {
                content = matcher.group(6);
                for (String line : matcher.group(2).split("\n")) {
                    int colonPos = line.indexOf(": ");
                    if (colonPos > 0) {
                        String key = line.substring(0, colonPos);
                        boolean isQuoted = line.charAt(colonPos + 2) == '"'
                                || line.charAt(colonPos + 2) == '\'';
                        String value = isQuoted
                                ? line.substring(colonPos + 3, line.length() - 1)
                                : line.substring(colonPos + 2);
                        switch (key) {
                            case "name": name = value; break;
                            case "about": description = value; break;
                            case "title": title = value; break;
                            case "labels": splitAndFillList(value, defaultLabels); break;
                            case "assignees": splitAndFillList(value, defaultAssignees); break;
                        }
                    }
                }
            } else {
                content = contentString;
            }
        }

        private IssueTemplate(Parcel parcel) {
            content = parcel.readString();
            name = parcel.readString();
            description = parcel.readString();
            title = parcel.readString();
            parcel.readStringList(defaultLabels);
            parcel.readStringList(defaultAssignees);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(Parcel parcel, int flags) {
            parcel.writeString(content);
            parcel.writeString(name);
            parcel.writeString(description);
            parcel.writeString(title);
            parcel.writeStringList(defaultLabels);
            parcel.writeStringList(defaultAssignees);
        }

        public static Parcelable.Creator CREATOR = new Parcelable.Creator<IssueTemplate>() {
            @Override
            public IssueTemplate createFromParcel(Parcel parcel) {
                return new IssueTemplate(parcel);
            }

            @Override
            public IssueTemplate[] newArray(int count) {
                return new IssueTemplate[count];
            }
        };

        private static void splitAndFillList(String input, List<String> list) {
            for (String part : input.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    list.add(trimmed);
                }
            }
        }
    }

    public static class IssueTemplateSelectionDialogFragment extends DialogFragment {
        private List<IssueTemplate> mTemplates;

        public static IssueTemplateSelectionDialogFragment newInstance(List<IssueTemplate> templates) {
            IssueTemplateSelectionDialogFragment f = new IssueTemplateSelectionDialogFragment();
            Bundle args = new Bundle();
            args.putParcelableArrayList("templates", new ArrayList<>(templates));
            f.setArguments(args);
            return f;
        }

        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            mTemplates = requireArguments().getParcelableArrayList("templates");
            var templateItems = mTemplates.stream()
                    .map(template -> new ItemsWithDescriptionAdapter.Item(template.name, template.description))
                    .collect(toList());

            var activity = (IssueEditActivity) requireActivity();
            return new AlertDialog.Builder(activity)
                    .setTitle(R.string.issue_template_dialog_title)
                    .setAdapter(
                        new ItemsWithDescriptionAdapter(activity, templateItems),
                        (dialog, itemIndex) -> activity.handleIssueTemplateSelected(mTemplates.get(itemIndex))
                    )
                    .setNegativeButton(R.string.cancel, (dialog, _btn) -> dialog.cancel())
                    .create();
        }

        @Override
        public void onCancel(@NonNull DialogInterface dialog) {
            super.onCancel(dialog);
            ((IssueEditActivity) requireActivity()).handleIssueTemplateSelected(null);
        }
    }

    private class EditPagerAdapter extends PagerAdapter {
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
            // Always show all 3 tabs (Write / Preview / Settings).
            // On GitLab any authenticated user who can create an issue can set
            // assignees/labels/milestone, so the Settings tab must always be visible.
            // The collaborator flag can still be used to gate individual fields if needed.
            return TITLES.length;
        }
    }
}
