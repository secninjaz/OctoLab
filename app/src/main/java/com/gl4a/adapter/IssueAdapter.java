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
package com.gl4a.adapter;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.R;
import com.gl4a.activities.UserActivity;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.StringUtils;
import com.gl4a.widget.CenteredIconSpan;
import com.gl4a.widget.LabelBadgeView;

public class IssueAdapter extends RootAdapter<GitLabIssue, IssueAdapter.ViewHolder> {
    public IssueAdapter(Context context) {
        super(context);
    }

    @Override
    public ViewHolder onCreateViewHolder(LayoutInflater inflater, ViewGroup parent, int viewType) {
        View v = inflater.inflate(R.layout.row_issue, parent, false);
        ViewHolder holder = new ViewHolder(v);
        holder.ivGravatar.setOnClickListener(this);
        return holder;
    }

    @Override
    protected void onBindViewHolder(ViewHolder holder, GitLabIssue issue) {
        AvatarHandler.assignAvatar(holder.ivGravatar, issue.user());
        holder.ivGravatar.setTag(issue);

        holder.lvLabels.setLabels(issue.labels());
        bindNumberLine(holder, issue, fromOf(issue));
        holder.tvDesc.setText(issue.title());
        holder.tvCreator.setText(ApiHelpers.getUserNameWithType(mContext, issue.user()));
        holder.tvTimestamp.setText(StringUtils.formatRelativeTime(mContext,
                issue.createdAt(), true));

        if (issue.comments() > 0) {
            holder.tvComments.setVisibility(View.VISIBLE);
            holder.tvComments.setText(String.valueOf(issue.comments()));
        } else {
            holder.tvComments.setVisibility(View.GONE);
        }

        bindPipelineStatus(holder, issue);
    }

    /**
     * GitLab's pipeline status, in a project's merge request list (#351), a milestone's (#382)
     * and the lists that span projects (#372): the icon where GitLab gave one; in a list that
     * spans projects, its place kept while it's asked (GitLabIssue.pipelinePending), so the
     * row doesn't move when it comes, and kept after it with no icon when the answer has no
     * pipeline, was refused or failed (GitLabIssue.pipelinePlaceKept); else none.
     */
    static void bindPipelineStatus(ViewHolder holder, GitLabIssue issue) {
        if (issue.pipelineStatus != null) {
            holder.ivPipelineStatus.setVisibility(View.VISIBLE);
            CiStatus.bindIcon(holder.ivPipelineStatus, issue.pipelineStatus);
        } else if (issue.pipelinePending || issue.pipelinePlaceKept) {
            // Its place only: nothing of another row's status left in the reused view
            holder.ivPipelineStatus.setImageDrawable(null);
            holder.ivPipelineStatus.setContentDescription(null);
            holder.ivPipelineStatus.setVisibility(View.INVISIBLE);
        } else {
            holder.ivPipelineStatus.setVisibility(View.GONE);
        }
    }

    /** Asks a row to bind only its pipeline's status again (#372). */
    static final Object PAYLOAD_PIPELINE = new Object();

    @Override
    public void onBindViewHolder(RecyclerView.ViewHolder holder, int position,
            java.util.List<Object> payloads) {
        if (holder instanceof ViewHolder && payloads.contains(PAYLOAD_PIPELINE)) {
            bindPipelineStatus((ViewHolder) holder, getItemFromAdapterPosition(position));
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    /**
     * These rows' pipeline statuses came after they were shown (MergeRequestListPipelines,
     * #372): only their status icons are bound again, in the rows as they are, in this list
     * or a list that shows these rows with IssueAdapter's (Search's).
     */
    public static void pipelineStatusesFound(RootAdapter<?, ?> adapter,
            java.util.Collection<GitLabIssue> rows) {
        for (GitLabIssue row : rows) {
            for (int i = 0; i < adapter.getCount(); i++) {
                if (adapter.getItem(i) == row) {
                    adapter.notifyItemChanged(adapter.getAdapterPositionForIndex(i),
                            PAYLOAD_PIPELINE);
                    break;
                }
            }
        }
    }

    /**
     * Where the item is from, for its number line ("on group/project"), when the list mixes
     * them; null here (a project's own list).
     */
    @androidx.annotation.Nullable
    protected String fromOf(GitLabIssue issue) {
        return null;
    }

    /**
     * THE number line of the shared rows, as GitLab web's lists (#312, #382): the number (#
     * for issues, ! for merge requests, & for epics), where the item is from when the list
     * mixes them ("on group/project"), then a work item's milestone and due date or a merge
     * request's milestone ("#379 · ◇ 1.6.7 · ◷ 20 Dec", with the app's milestone and due
     * icons), or an epic's dates; the right-hand column keeps only the counts. An epic's line
     * is one line ending in "…", never cutting the number; others wrap as in 1.6.6, so a
     * long "on group/project" never hides the milestone or due date.
     */
    private void bindNumberLine(ViewHolder holder, GitLabIssue issue,
            @androidx.annotation.Nullable String from) {
        SpannableStringBuilder number = new SpannableStringBuilder(
                issue.referencePrefix() + issue.number()
                + (TextUtils.isEmpty(from) ? "" : " on " + from));
        boolean more;
        if (issue.isEpic()) {
            // An epic's dates (#312): the right-hand column is too narrow for a range
            more = appendIconValue(number, dueIcon(),
                    StringUtils.formatShortDateRange(mContext, issue.startDate, issue.dueDate));
        } else {
            more = appendIconValue(number, milestoneIcon(),
                    issue.milestone() != null ? issue.milestone().title() : null);
            // Merge requests have no due date
            if (!issue.isMergeRequest()) {
                more |= appendIconValue(number, dueIcon(),
                        StringUtils.formatShortDateRange(mContext, null, issue.dueDate));
            }
        }
        if (issue.isEpic()) {
            holder.tvNumber.setMaxLines(1);
            holder.tvNumber.setEllipsize(TextUtils.TruncateAt.END);
        } else {
            holder.tvNumber.setMaxLines(Integer.MAX_VALUE);
            holder.tvNumber.setEllipsize(null);
        }
        holder.tvNumber.setText(number);
    }

    // The number line's icons, read once for the list (#382)
    private Drawable mMilestoneIcon;
    private Drawable mDueIcon;
    /**
     * The milestone icon's shape fills 64% of its box (GitLab's 16 units with a margin, in
     * 20), the due icon's 83% (20 in 24): drawn this much larger, they look the same size.
     */
    private static final float MILESTONE_ICON_SCALE = CenteredIconSpan.BOXED_ICON_SCALE;

    @androidx.annotation.Nullable
    private CenteredIconSpan milestoneIcon() {
        if (mMilestoneIcon == null) {
            mMilestoneIcon = ContextCompat.getDrawable(mContext, R.drawable.milestone_small);
        }
        return mMilestoneIcon != null
                ? new CenteredIconSpan(mMilestoneIcon, MILESTONE_ICON_SCALE) : null;
    }

    @androidx.annotation.Nullable
    private CenteredIconSpan dueIcon() {
        if (mDueIcon == null) {
            mDueIcon = ContextCompat.getDrawable(mContext, R.drawable.due_small);
        }
        return mDueIcon != null ? new CenteredIconSpan(mDueIcon) : null;
    }

    /**
     * " · ", the icon centred on the text, and the value; nothing without a value. The
     * shared helper's (#393); the line always starts with the number here, so " · " comes
     * first, as before.
     */
    private static boolean appendIconValue(SpannableStringBuilder line,
            @androidx.annotation.Nullable CenteredIconSpan icon,
            @androidx.annotation.Nullable String value) {
        return CenteredIconSpan.appendIconValue(line, icon, value);
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.iv_gravatar) {
            GitLabIssue issue = (GitLabIssue) v.getTag();
            Intent intent = UserActivity.makeIntent(mContext, issue.user());
            if (intent != null) {
                mContext.startActivity(intent);
            }
        } else {
            super.onClick(v);
        }
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        private ViewHolder(View view) {
            super(view);
            ivGravatar = view.findViewById(R.id.iv_gravatar);
            tvDesc = view.findViewById(R.id.tv_desc);
            tvCreator = view.findViewById(R.id.tv_creator);
            tvTimestamp = view.findViewById(R.id.tv_timestamp);
            tvNumber = view.findViewById(R.id.tv_number);
            lvLabels = view.findViewById(R.id.labels);
            tvComments = view.findViewById(R.id.tv_comments);
            ivPipelineStatus = view.findViewById(R.id.iv_pipeline_status);
        }

        final ImageView ivGravatar;
        final TextView tvNumber;
        final TextView tvDesc;
        final TextView tvCreator;
        final TextView tvTimestamp;
        final LabelBadgeView lvLabels;
        final TextView tvComments;
        final ImageView ivPipelineStatus;
    }
}
