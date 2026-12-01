package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.widget.TooltipCompat;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import com.gl4a.BaseActivity;
import com.gl4a.ColorPickerDialog;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.fragment.ConfirmationDialogFragment;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.service.GitLabIssueService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.SingleFactory;
import com.gl4a.utils.UiUtils;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.textfield.TextInputLayout;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import io.reactivex.Single;

/**
 * New Label / Edit Label, as on GitLab (#359): title, description, background colour (GitLab's
 * suggested colours, a hex field or a custom colour) and a preview of the label as it will
 * show. Laid out as Edit Milestone: the title in the header, the save button beside it,
 * Delete in the toolbar. Finishes with RESULT_OK once GitLab has saved or deleted the label;
 * when GitLab refuses, its reason shows and what was typed stays.
 */
public class LabelEditActivity extends BaseActivity implements View.OnClickListener,
        ConfirmationDialogFragment.Callback {
    /** A new label; {@code projectId} if known, else -1 and it's looked up from owner/repo. */
    public static Intent makeCreateIntent(Context context, String repoOwner, String repoName,
            long projectId) {
        return new Intent(context, LabelEditActivity.class)
                .putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("project_id", projectId);
    }

    public static Intent makeEditIntent(Context context, String repoOwner, String repoName,
            long projectId, GitLabLabel label) {
        return makeCreateIntent(context, repoOwner, repoName, projectId)
                .putExtra("label", label);
    }

    /** Asks before deleting {@code label}: the Labels page and Edit Label ask alike (#359). */
    static <C extends FragmentActivity & ConfirmationDialogFragment.Callback> void confirmDelete(
            C activity, GitLabLabel label) {
        ConfirmationDialogFragment.show(activity,
                activity.getString(R.string.issue_dialog_delete_message, label.name()),
                R.string.delete, label, "deleteconfirm");
    }

    /**
     * Deletes {@code label} with the saving dialog, GitLab's reason shown if it refuses: the
     * Labels page and Edit Label delete alike (#359).
     */
    static Single<Boolean> deleteLabel(BaseActivity activity, Single<Long> projectIdSingle,
            GitLabLabel label) {
        String errorMessage = activity.getString(R.string.issue_error_delete_label, label.name());
        GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
        // DELETE answers 204 without a body: success as true, not the (null) body
        return projectIdSingle
                .flatMap(projectId -> service.deleteLabel(projectId, label.id())
                        .map(ApiHelpers::mapToTrueOnSuccess))
                .compose(RxUtils.<Boolean>wrapForBackgroundTask(activity,
                        R.string.deleting_msg, errorMessage));
    }

    // GitLab's suggested label colours, as on its New label page
    // (app/helpers/labels_helper.rb, suggested_colors); names in label_suggested_color_names
    private static final String[] SUGGESTED_COLORS = {
        "cc338b", "dc143c", "c21e56", "cd5b45", "ed9121", "eee600", "009966",
        "8fbc8f", "6699cc", "e6e6fa", "9400d3", "330066", "36454f", "808080"
    };
    // A new label's colour, as GitLab's (BaseLabel::DEFAULT_COLOR)
    private static final String DEFAULT_COLOR = "6699cc";

    private static final String STATE_KEY_TITLE = "label_title";
    private static final String STATE_KEY_DESCRIPTION = "label_description";
    private static final String STATE_KEY_COLOR = "label_color";

    private String mRepoOwner;
    private String mRepoName;
    private long mProjectId = -1L;
    // The label being edited; null for a new one
    private GitLabLabel mLabel;

    // The colour as rrggbb, without '#'
    private String mColor = DEFAULT_COLOR;

    private FloatingActionButton mSaveFab;
    private TextInputLayout mTitleWrapper;
    private EditText mTitleView;
    private EditText mDescriptionView;
    private TextInputLayout mColorWrapper;
    private EditText mColorView;
    private TextView mCustomColorView;
    private TextView mPreviewView;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!Gl4Application.get().isAuthorized()) {
            Intent intent = new Intent(this, GitLabLoginActivity.class);
            startActivity(intent);
            finish();
            return;
        }

        setContentView(R.layout.label_edit);

        // The title in the header, as New / Edit Milestone and New issue
        LayoutInflater headerInflater =
                LayoutInflater.from(new ContextThemeWrapper(this, R.style.HeaderTheme));
        View header = headerInflater.inflate(R.layout.issue_create_header, null);
        addHeaderView(header, false);

        mTitleWrapper = header.findViewById(R.id.title_wrapper);
        mTitleView = header.findViewById(R.id.et_title);
        // Label names as typed, often lower case ("bug"), as the inline editor had them
        mTitleView.setInputType(InputType.TYPE_CLASS_TEXT);
        mDescriptionView = findViewById(R.id.et_description);
        mColorWrapper = findViewById(R.id.color_wrapper);
        mColorView = findViewById(R.id.et_color);
        mCustomColorView = findViewById(R.id.custom_color);
        mPreviewView = findViewById(R.id.tv_preview);

        mCustomColorView.setOnClickListener(this);
        String[] colorNames = getResources().getStringArray(R.array.label_suggested_color_names);
        addSuggestedColors(findViewById(R.id.suggested_colors_1), colorNames, 0, 7);
        addSuggestedColors(findViewById(R.id.suggested_colors_2), colorNames, 7,
                SUGGESTED_COLORS.length);

        CoordinatorLayout rootLayout = getRootLayout();
        mSaveFab = (FloatingActionButton)
                getLayoutInflater().inflate(R.layout.accept_fab, rootLayout, false);
        mSaveFab.setOnClickListener(this);
        CharSequence saveText = getString(isInEditMode()
                ? R.string.label_save_changes : R.string.label_create);
        mSaveFab.setContentDescription(saveText);
        TooltipCompat.setTooltipText(mSaveFab, saveText);
        rootLayout.addView(mSaveFab);

        String title;
        String description;
        if (savedInstanceState != null) {
            title = savedInstanceState.getString(STATE_KEY_TITLE);
            description = savedInstanceState.getString(STATE_KEY_DESCRIPTION);
            String color = savedInstanceState.getString(STATE_KEY_COLOR);
            if (color != null) mColor = color;
        } else if (mLabel != null) {
            title = mLabel.name();
            description = mLabel.description();
            String color = normalizeColor(mLabel.color());
            if (color != null) mColor = color;
        } else {
            title = null;
            description = null;
        }

        mTitleView.setText(title != null ? title : "");
        mDescriptionView.setText(description != null ? description : "");
        mColorView.setText("#" + mColor);

        // Create / Save only with a title, as on GitLab; the preview follows the title
        mTitleView.addTextChangedListener(new UiUtils.EmptinessWatchingTextWatcher(mTitleView) {
            @Override
            public void onIsEmpty(boolean isEmpty) {
                if (isEmpty) {
                    mTitleWrapper.setError(getString(R.string.issue_error_title));
                } else {
                    mTitleWrapper.setErrorEnabled(false);
                }
                mSaveFab.setEnabled(!isEmpty);
                updatePreview();
            }
        });
        // The colour as typed, once it's a whole colour; a swatch or the picker fill this in
        mColorView.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String color = normalizeColor(s.toString());
                if (color != null) {
                    mColor = color;
                    mColorWrapper.setErrorEnabled(false);
                    updateColorViews();
                }
            }
        });

        updateColorViews();
        setToolbarScrollable(false);
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(isInEditMode() ? R.string.issue_label_edit : R.string.issue_label_new);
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
        mLabel = extras.getParcelable("label");
    }

    private boolean isInEditMode() {
        return mLabel != null;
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
        if (mTitleView != null) {
            outState.putString(STATE_KEY_TITLE, mTitleView.getText().toString());
            outState.putString(STATE_KEY_DESCRIPTION, mDescriptionView.getText().toString());
            outState.putString(STATE_KEY_COLOR, mColor);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (isInEditMode()) {
            getMenuInflater().inflate(R.menu.label_edit_menu, menu);
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.delete && isInEditMode()) {
            confirmDelete(this, mLabel);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onConfirmed(String tag, Parcelable data) {
        deleteLabel(this, getProjectIdSingle(), mLabel)
                .subscribe(result -> {
                    setResult(RESULT_OK);
                    finish();
                }, error -> handleActionFailure("Deleting label failed", error));
    }

    @Override
    public void onClick(View view) {
        if (view == mSaveFab) {
            saveLabel();
        } else if (view == mCustomColorView) {
            new ColorPickerDialog(this, mColor, color -> setColorText(color)).show();
        }
    }

    /** GitLab's suggested colours from {@code start} to {@code end} as swatches in {@code row}. */
    private void addSuggestedColors(LinearLayout row, String[] names, int start, int end) {
        float density = getResources().getDisplayMetrics().density;
        float cornerRadius = getResources().getDimension(R.dimen.issue_label_corner_radius);
        TypedValue ripple = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        for (int i = start; i < end; i++) {
            final String color = SUGGESTED_COLORS[i];
            View swatch = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Math.round(32 * density), 1f);
            if (i < end - 1) lp.rightMargin = Math.round(6 * density);
            swatch.setLayoutParams(lp);
            GradientDrawable background = new GradientDrawable();
            background.setColor(ApiHelpers.parseGitLabColor(color));
            background.setCornerRadius(cornerRadius);
            swatch.setBackground(background);
            if (ripple.resourceId != 0) {
                swatch.setForeground(ContextCompat.getDrawable(this, ripple.resourceId));
            }
            if (i < names.length) {
                swatch.setContentDescription(names[i]);
                TooltipCompat.setTooltipText(swatch, names[i]);
            }
            swatch.setOnClickListener(v -> setColorText(color));
            row.addView(swatch);
        }
    }

    /** A colour chosen from a swatch or the picker, into the hex field (which applies it). */
    private void setColorText(String color) {
        mColorView.setText("#" + color);
        mColorView.setSelection(mColorView.length());
    }

    /**
     * A colour as rrggbb (lower case, no '#') if {@code value} is #rrggbb or #rgb, with or
     * without '#'; null otherwise.
     */
    @Nullable
    private static String normalizeColor(@Nullable String value) {
        if (value == null) return null;
        String color = value.trim().toLowerCase(Locale.US);
        if (color.startsWith("#")) color = color.substring(1);
        if (color.matches("[0-9a-f]{3}")) {
            StringBuilder expanded = new StringBuilder();
            for (int i = 0; i < 3; i++) {
                expanded.append(color.charAt(i)).append(color.charAt(i));
            }
            color = expanded.toString();
        }
        return color.matches("[0-9a-f]{6}") ? color : null;
    }

    private void updateColorViews() {
        int color = ApiHelpers.parseGitLabColor(mColor);
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(getResources().getDimension(R.dimen.issue_label_corner_radius));
        mCustomColorView.setBackground(background);
        mCustomColorView.setTextColor(UiUtils.textColorForBackground(this, color));
        updatePreview();
    }

    /** The label as it will show: the shared pill, with the title and colour so far. */
    private void updatePreview() {
        if (mPreviewView == null || mTitleView == null) return;
        String title = mTitleView.getText().toString().trim();
        GitLabLabel preview = GitLabLabel.builder()
                .name(title.isEmpty() ? getString(R.string.label_preview_placeholder) : title)
                .color("#" + mColor)
                .build();
        mPreviewView.setText(UiUtils.formatLabelList(this, Collections.singletonList(preview)));
    }

    private Single<Long> getProjectIdSingle() {
        // Resolve projectId lazily if it was not passed in the intent, as Edit Milestone
        return mProjectId > 0
                ? Single.just(mProjectId)
                : SingleFactory.getProjectId(mRepoOwner, mRepoName)
                        .doOnSuccess(id -> mProjectId = id);
    }

    private void saveLabel() {
        final String title = mTitleView.getText().toString().trim();
        if (title.isEmpty()) {
            return;
        }
        final String color = normalizeColor(mColorView.getText().toString());
        if (color == null) {
            mColorWrapper.setError(getString(R.string.label_error_color));
            return;
        }
        final String description = mDescriptionView.getText().toString().trim();
        final boolean editing = isInEditMode();

        // GitLab: POST projects/:id/labels takes name, color, description; PUT
        // projects/:id/labels/:label_id takes new_name, color, description. Colours with '#'.
        final Map<String, Object> body = new HashMap<>();
        if (editing) {
            if (!title.equals(mLabel.name())) body.put("new_name", title);
            // An emptied description is cleared on GitLab too
            body.put("description", description);
        } else {
            body.put("name", title);
            if (!description.isEmpty()) body.put("description", description);
        }
        body.put("color", "#" + color);

        String errorMessage = editing
                ? getString(R.string.issue_error_edit_label, mLabel.name())
                : getString(R.string.issue_error_create_label, title);
        GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
        getProjectIdSingle()
                .flatMap(projectId -> editing
                        ? service.editLabel(projectId, mLabel.id(), body)
                        : service.createLabel(projectId, body))
                .map(ApiHelpers::throwOnFailure)
                // Refused (e.g. the label exists): GitLab's reason shows, and the screen stays
                // as typed to change and save again (#156)
                .compose(RxUtils.wrapForBackgroundTask(this, R.string.saving_msg, errorMessage))
                .subscribe(result -> {
                    setResult(RESULT_OK);
                    finish();
                }, error -> handleActionFailure("Saving label failed", error));
    }
}
