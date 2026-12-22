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
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.utils.AppFonts;
import com.gl4a.utils.Milestones;

/**
 * A milestone in a list, as a row of GitLab's Milestones page (#157, #327): GitLab's milestone
 * icon and the title; in a group's list, the project or group it belongs to; the dates and the
 * status badge; the progress bar with "x% complete"; and its work item and merge request counts.
 */
public class MilestoneAdapter extends RootAdapter<GitLabMilestone, MilestoneAdapter.ViewHolder> {
    private final boolean mShowContainer;

    public MilestoneAdapter(Context context, boolean showContainer) {
        super(context);
        mShowContainer = showContainer;
    }

    @Override
    public ViewHolder onCreateViewHolder(LayoutInflater inflater, ViewGroup parent, int viewType) {
        View v = inflater.inflate(R.layout.row_milestone, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, GitLabMilestone milestone) {
        holder.tvTitle.setText(milestone.title());

        String container = milestone.containerName;
        if (container == null) {
            Milestones.Ref ref = Milestones.refFromWebUrl(milestone.webUrl);
            container = ref != null ? ref.path : null;
        }
        setTextOrHide(holder.tvContainer, mShowContainer ? container : null);

        setTextOrHide(holder.tvDates, Milestones.dateRange(mContext, milestone));
        Milestones.bindStatusBadge(holder.tvStatus, milestone);

        Integer percent = Milestones.percentComplete(milestone);
        holder.progressRow.setVisibility(percent != null ? View.VISIBLE : View.GONE);
        if (percent != null) {
            holder.progress.setProgress(percent);
            holder.tvProgress.setText(Milestones.progressText(mContext, milestone));
        }
        setTextOrHide(holder.tvCounts, Milestones.countsText(mContext, milestone));
    }

    private static void setTextOrHide(TextView view, CharSequence text) {
        view.setText(text);
        view.setVisibility(text != null ? View.VISIBLE : View.GONE);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        private ViewHolder(View view) {
            super(view);
            tvTitle = view.findViewById(R.id.tv_title);
            tvContainer = view.findViewById(R.id.tv_container);
            tvDates = view.findViewById(R.id.tv_dates);
            tvStatus = view.findViewById(R.id.tv_status);
            progressRow = view.findViewById(R.id.progress_row);
            progress = view.findViewById(R.id.progress);
            tvProgress = view.findViewById(R.id.tv_progress);
            // As the row's other text; its layout is the milestone page's too (#379)
            AppFonts.setRowText(tvProgress);
            tvCounts = view.findViewById(R.id.tv_counts);
        }

        private final TextView tvTitle;
        private final TextView tvContainer;
        private final TextView tvDates;
        private final TextView tvStatus;
        private final View progressRow;
        private final ProgressBar progress;
        private final TextView tvProgress;
        private final TextView tvCounts;
    }
}
