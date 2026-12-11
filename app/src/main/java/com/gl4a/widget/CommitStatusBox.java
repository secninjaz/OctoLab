package com.gl4a.widget;

import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.fragment.app.FragmentActivity;

import com.gl4a.R;
import com.gl4a.activities.PipelineActivity;
import com.gl4a.gitlab.model.GitLabMergeRequest;
import com.gl4a.resolver.CiLinks;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.InlineLoading;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.Pipelines;
import com.gl4a.utils.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * A merge request's pipeline box (#351), as GitLab's merge request widget shows its head
 * pipeline: GitLab's status icon, "Merge request pipeline #12 passed", "for abc123 on branch ·
 * 2 hours ago" and the test coverage, from the merge request's own answer (head_pipeline);
 * below, from one query (Pipelines.loadMergeRequestPipeline), its stages' statuses and its
 * failed jobs, failed ones first, opened with a tap. The header opens the pipeline's page, a
 * failed job its job's page, wherever GitLab says they are (a fork's pipeline in the fork).
 * Read-only: nothing here runs, retries or merges.
 */
public class CommitStatusBox extends LinearLayoutCompat implements View.OnClickListener {
    private final ImageView mStatusIcon;
    private final TextView mStatusLabel;
    private final TextView mSummaryTextView;
    private final TextView mCoverage;
    private final ViewGroup mDetails;
    private final View mStageScroll;
    private final ViewGroup mStageIcons;
    private final View mFailedHeader;
    private final TextView mFailedSummary;
    private final ImageView mDropDownIcon;
    private final ViewGroup mStatusContainer;
    private final View mHeader;
    private final LayoutInflater mInflater;

    @Nullable private GitLabMergeRequest.HeadPipeline mPipeline;
    @Nullable private Pipelines.Summary mSummary;
    @Nullable private View mSpinner;
    private boolean mFailedExpanded;

    public CommitStatusBox(Context context) {
        this(context, null);
    }

    public CommitStatusBox(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CommitStatusBox(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        setOrientation(VERTICAL);

        mInflater = LayoutInflater.from(getContext());
        mInflater.inflate(R.layout.commit_status_box, this, true);

        mStatusIcon = findViewById(R.id.iv_merge_status_icon);
        mStatusLabel = findViewById(R.id.merge_status_label);
        mSummaryTextView = findViewById(R.id.merge_commit_summary);
        mCoverage = findViewById(R.id.tv_coverage);
        mDetails = findViewById(R.id.pipeline_details);
        mStageScroll = findViewById(R.id.stage_scroll);
        mStageIcons = findViewById(R.id.stage_icons);
        mFailedHeader = findViewById(R.id.failed_jobs_header);
        mFailedSummary = findViewById(R.id.merge_failed_summary);
        mDropDownIcon = findViewById(R.id.drop_down_icon);
        mStatusContainer = findViewById(R.id.merge_commit_status_container);
        mHeader = findViewById(R.id.commit_status_header);

        mHeader.setOnClickListener(this);
        mStageScroll.setOnClickListener(this);
        mStageIcons.setOnClickListener(this);
        mFailedHeader.setOnClickListener(this);
    }

    /**
     * The header, from the merge request's head_pipeline, and a spinner where its stages and
     * failed jobs will be, as tall as they will likely be: the failed jobs' line too when
     * GitLab's status says some failed (failed, or passed with warnings).
     */
    public void bindHeader(GitLabMergeRequest.HeadPipeline pipeline) {
        mPipeline = pipeline;
        mSummary = null;
        bindTitle();

        Context context = getContext();
        CiStatus.bindIcon(mStatusIcon, status(pipeline.detailedStatus));

        // GitLab's line: "for <short sha>", "on <branch>" for a branch's pipeline, and when
        // it finished
        List<String> parts = new ArrayList<>();
        if (!TextUtils.isEmpty(pipeline.sha)) {
            String shortSha = pipeline.sha.length() > 8 ? pipeline.sha.substring(0, 8)
                    : pipeline.sha;
            parts.add(context.getString(R.string.mr_pipeline_for, shortSha));
        }
        if (!isMergeRequestPipeline() && !TextUtils.isEmpty(pipeline.ref)
                && !pipeline.ref.startsWith("refs/")) {
            parts.add(context.getString(R.string.mr_pipeline_on, pipeline.ref));
        }
        String line = TextUtils.join(" ", parts);
        CharSequence finished = pipeline.finishedAt != null
                ? StringUtils.formatRelativeTime(context, pipeline.finishedAt, true) : null;
        if (!TextUtils.isEmpty(finished)) {
            line = line.isEmpty() ? finished.toString() : line + " · " + finished;
        }
        mSummaryTextView.setText(line);
        mSummaryTextView.setVisibility(line.isEmpty() ? GONE : VISIBLE);

        if (!TextUtils.isEmpty(pipeline.coverage)) {
            mCoverage.setText(context.getString(R.string.mr_pipeline_coverage,
                    pipeline.coverage));
            mCoverage.setVisibility(VISIBLE);
        } else {
            mCoverage.setVisibility(GONE);
        }

        // The spinner, until the stages and failed jobs come
        mStageScroll.setVisibility(GONE);
        mFailedHeader.setVisibility(GONE);
        mStatusContainer.removeAllViews();
        mStatusContainer.setVisibility(GONE);
        InlineLoading.remove(mSpinner);
        mSpinner = InlineLoading.insertInText(mDetails, 0);
        int height = getResources().getDimensionPixelSize(R.dimen.pipeline_stage_row_height);
        if (mayHaveFailedJobs(pipeline)) {
            height += getResources().getDimensionPixelSize(R.dimen.pipeline_failed_row_height);
        }
        mDetails.setMinimumHeight(height);
        mDetails.setVisibility(VISIBLE);
    }

    /**
     * The stages and failed jobs, from GitLab's answer; nothing more (and no room kept for
     * it) when there's none, e.g. the query failed or the server doesn't have it.
     */
    public void bindDetails(@Nullable Pipelines.Summary summary) {
        InlineLoading.remove(mSpinner);
        mSpinner = null;
        mDetails.setMinimumHeight(0);
        mSummary = summary != null && summary.id != 0 ? summary : null;
        bindTitle();
        mStageIcons.removeAllViews();
        mStatusContainer.removeAllViews();
        if (mSummary == null) {
            mStageScroll.setVisibility(GONE);
            mFailedHeader.setVisibility(GONE);
            mStatusContainer.setVisibility(GONE);
            mDetails.setVisibility(GONE);
            return;
        }
        Context context = getContext();

        // GitLab's mini graph: a status icon per stage
        int size = getResources().getDimensionPixelSize(R.dimen.pipeline_stage_icon_size);
        int gap = Math.round(4 * getResources().getDisplayMetrics().density);
        for (Pipelines.Stage stage : mSummary.stages) {
            ImageView icon = new ImageView(context);
            android.widget.LinearLayout.LayoutParams params =
                    new android.widget.LinearLayout.LayoutParams(size, size);
            params.rightMargin = gap;
            icon.setLayoutParams(params);
            CiStatus.bindIcon(icon, stage.detailedStatus);
            icon.setContentDescription(context.getString(R.string.mr_pipeline_stage_description,
                    stage.name != null ? stage.name : "",
                    stage.detailedStatus != null ? stage.detailedStatus.displayText() : ""));
            mStageIcons.addView(icon);
        }
        mStageScroll.setVisibility(mSummary.stages.isEmpty() ? GONE : VISIBLE);

        // The failed jobs: those that fail the pipeline first, then the allowed to fail
        List<Pipelines.Job> failed = new ArrayList<>();
        for (Pipelines.Job job : mSummary.failedJobs) {
            if (!job.allowFailure) failed.add(job);
        }
        for (Pipelines.Job job : mSummary.failedJobs) {
            if (job.allowFailure) failed.add(job);
        }
        int count = Math.max(mSummary.failedCount, failed.size());
        if (count == 0) {
            mFailedHeader.setVisibility(GONE);
            mStatusContainer.setVisibility(GONE);
        } else {
            mFailedSummary.setText(getResources().getQuantityString(
                    R.plurals.mr_pipeline_failed_jobs, count, count));
            mFailedHeader.setVisibility(VISIBLE);
            for (Pipelines.Job job : failed) {
                mStatusContainer.addView(makeJobRow(job));
            }
            if (count > failed.size()) {
                TextView more = (TextView) mInflater.inflate(R.layout.row_ci_note,
                        mStatusContainer, false);
                more.setText(context.getString(R.string.mr_pipeline_failed_shown,
                        failed.size(), count));
                more.setBackgroundResource(resolveSelectableBackground());
                more.setOnClickListener(v -> openPipeline(CiLinks.TAB_FAILED));
                mStatusContainer.addView(more);
            }
            setFailedExpanded(mFailedExpanded);
        }
        mDetails.setVisibility(mStageScroll.getVisibility() == VISIBLE
                || mFailedHeader.getVisibility() == VISIBLE ? VISIBLE : GONE);
    }

    /** Whether the failed jobs are shown, kept when the phone is turned. */
    public boolean isFailedExpanded() {
        return mFailedExpanded;
    }

    public void setFailedExpanded(boolean expanded) {
        mFailedExpanded = expanded;
        boolean shown = expanded && mFailedHeader.getVisibility() == VISIBLE
                && mStatusContainer.getChildCount() > 0;
        mStatusContainer.setVisibility(shown ? VISIBLE : GONE);
        mDropDownIcon.setImageResource(expanded ? R.drawable.collapse : R.drawable.expand);
    }

    @Override
    public void onClick(View v) {
        if (v == mFailedHeader) {
            setFailedExpanded(!mFailedExpanded);
        } else {
            // The header and the stages: the pipeline's page
            openPipeline(CiLinks.TAB_PIPELINE);
        }
    }

    /** GitLab's title: "Merge request pipeline #12 passed". */
    private void bindTitle() {
        if (mPipeline == null) return;
        Context context = getContext();
        GitLabMergeRequest.DetailedStatus s = mPipeline.detailedStatus;
        String label = s != null && !TextUtils.isEmpty(s.label) ? s.label
                : mPipeline.status != null ? mPipeline.status : "";
        mStatusLabel.setText(context.getString(R.string.mr_pipeline_title,
                context.getString(kind()), mPipeline.id, label).trim());
    }

    /**
     * GitLab's name for the pipeline's kind: GitLab's own (mergeRequestEventType) once the
     * query answers; before that, or on a server without it, what its source and ref say:
     * GitLab runs merged results on refs/merge-requests/N/merge and merge trains on …/train.
     */
    private int kind() {
        String type = mSummary != null ? mSummary.mergeRequestEventType : null;
        if (type != null) {
            switch (type) {
                case "MERGED_RESULT": return R.string.mr_pipeline_kind_merged_results;
                case "MERGE_TRAIN": return R.string.mr_pipeline_kind_merge_train;
                case "DETACHED": return R.string.mr_pipeline_kind_merge_request;
                default: break;
            }
        }
        if (!isMergeRequestPipeline()) return R.string.mr_pipeline_kind_pipeline;
        String ref = mPipeline != null && mPipeline.ref != null ? mPipeline.ref : "";
        if (ref.startsWith("refs/merge-requests/") && ref.endsWith("/merge")) {
            return R.string.mr_pipeline_kind_merged_results;
        }
        if (ref.startsWith("refs/merge-requests/") && ref.endsWith("/train")) {
            return R.string.mr_pipeline_kind_merge_train;
        }
        return R.string.mr_pipeline_kind_merge_request;
    }

    private boolean isMergeRequestPipeline() {
        return mPipeline != null && "merge_request_event".equals(mPipeline.source);
    }

    /** GitLab's status says some job failed: the failed jobs' line will likely be there. */
    private static boolean mayHaveFailedJobs(GitLabMergeRequest.HeadPipeline pipeline) {
        GitLabMergeRequest.DetailedStatus s = pipeline.detailedStatus;
        return "failed".equals(pipeline.status)
                || (s != null && ("status_warning".equals(s.icon)
                        || "success-with-warnings".equals(s.group)));
    }

    /** A failed job in the pipeline page's job row: name, "stage · GitLab's label". */
    private View makeJobRow(Pipelines.Job job) {
        View row = mInflater.inflate(R.layout.row_ci_job, mStatusContainer, false);
        CiStatus.bindIcon(row.findViewById(R.id.iv_status), job.detailedStatus);
        ((TextView) row.findViewById(R.id.tv_name)).setText(job.name);
        TextView extra = row.findViewById(R.id.tv_extra);
        String label = job.detailedStatus != null ? job.detailedStatus.label : null;
        if (TextUtils.isEmpty(label)) label = job.status != null ? job.status : "";
        extra.setText(!TextUtils.isEmpty(job.stage)
                ? getContext().getString(R.string.mr_pipeline_failed_job_extra, job.stage, label)
                : label);
        if (job.allowFailure) {
            // Allowed to fail, in GitLab's warning colour
            extra.setTextColor(CiStatus.textColor(getContext(), "status_warning"));
        }
        row.findViewById(R.id.tv_duration).setVisibility(GONE);
        row.findViewById(R.id.iv_expand).setVisibility(GONE);
        row.setOnClickListener(v -> {
            if (!TextUtils.isEmpty(job.webPath)) {
                openPath(job.webPath);
            } else {
                // A trigger job has no page of its own: its pipeline's failed jobs
                openPipeline(CiLinks.TAB_FAILED);
            }
        });
        return row;
    }

    private void openPipeline(int tab) {
        String path = mSummary != null && mSummary.path != null ? mSummary.path
                : mPipeline != null ? mPipeline.path() : null;
        if (tab == CiLinks.TAB_PIPELINE) {
            openPath(path);
            return;
        }
        String project = Pipelines.projectOf(path);
        long id = mSummary != null && mSummary.id != 0 ? mSummary.id
                : mPipeline != null ? mPipeline.id : 0;
        if (project == null || id <= 0) {
            openPath(path);
            return;
        }
        getContext().startActivity(PipelineActivity.makeIntent(getContext(), project, id, tab));
    }

    /** Through the app's link handling, as the pipeline page opens its jobs. */
    private void openPath(@Nullable String path) {
        String url = Pipelines.webUrl(path);
        FragmentActivity activity = activity();
        if (url == null || activity == null) return;
        IntentUtils.openLinkInternallyOrExternally(activity, Uri.parse(url));
    }

    @Nullable
    private FragmentActivity activity() {
        Context context = getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof FragmentActivity) return (FragmentActivity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private int resolveSelectableBackground() {
        android.util.TypedValue value = new android.util.TypedValue();
        getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground,
                value, true);
        return value.resourceId;
    }

    @Nullable
    private static CiStatus.Status status(@Nullable GitLabMergeRequest.DetailedStatus s) {
        return s != null ? new CiStatus.Status(s.icon, s.text, s.label, s.group) : null;
    }
}
