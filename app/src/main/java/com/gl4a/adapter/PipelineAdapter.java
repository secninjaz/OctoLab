package com.gl4a.adapter;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AppFonts;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.Pipelines;
import com.gl4a.utils.StringUtils;
import com.gl4a.widget.CenteredIconSpan;
import com.gl4a.widget.PartsTextView;

import java.util.ArrayList;
import java.util.List;

/**
 * THE pipeline row of the app's pipeline lists, the pipeline page's row (row_ci_job): GitLab's
 * status icon, the pipeline's name (or its commit's title), "#12 · branch · Push" (all of it,
 * wrapping at its " · " onto another line where it's long, or inside the branch where that
 * saves a line, PartsTextView), who started it and when on their own line, its duration,
 * and the stages' status icons below, as GitLab web's list. A merge request's Pipelines tab
 * (#390) shows the source where it was approved; a project's pipelines list (#372) shows the
 * commit's short ID in place of the source where the ref says where it ran.
 */
public class PipelineAdapter extends RootAdapter<Pipelines.ListItem, PipelineAdapter.ViewHolder> {
    private final boolean mProjectList;

    /**
     * @param projectList a project's list (#372): with the commit's short ID; false for a merge
     * request's Pipelines tab, with the source, as approved (#390)
     */
    public PipelineAdapter(Context context, boolean projectList) {
        super(context);
        mProjectList = projectList;
    }

    @Override
    protected ViewHolder onCreateViewHolder(LayoutInflater inflater, ViewGroup parent,
            int viewType) {
        View view = inflater.inflate(R.layout.row_ci_job, parent, false);
        setListRowText(view);
        TextView extra = view.findViewById(R.id.tv_extra);
        ViewGroup text = (ViewGroup) extra.getParent();
        // The "where" line on its own above who and when (#390): all of it, a long branch
        // too, wrapping at its " · " onto another line rather than cut; as tv_extra's text,
        // a row's info line (RowInfoText, #379). tv_extra keeps who and when
        PartsTextView where = new PartsTextView(view.getContext());
        where.setId(R.id.tv_where);
        AppFonts.setRowInfoText(where);
        text.addView(where, text.indexOfChild(extra), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // The stages under the text, as GitLab web's list, in both lists' rows (#372, #390):
        // only in these rows, so the shared row stays as it is everywhere else
        LinearLayout stages = new LinearLayout(view.getContext());
        stages.setOrientation(LinearLayout.HORIZONTAL);
        stages.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                view.getResources().getDimensionPixelSize(R.dimen.pipeline_stage_row_height));
        stages.setLayoutParams(params);
        stages.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        text.addView(stages);
        return new ViewHolder(view, where, stages);
    }

    /**
     * THE list look of row_ci_job's texts (#379), for the pipeline lists' rows and the
     * pipeline page's job rows: the title as other lists' titles (TextAppearance.ItemTitle),
     * the line under it as their info line (RowInfoText); the duration stays as it is. Not for
     * the merge request page's pipeline widget, whose rows are the page's text
     * (CommitStatusBox).
     */
    public static void setListRowText(View row) {
        AppFonts.setRowTitle(row.findViewById(R.id.tv_name));
        AppFonts.setRowInfoText(row.findViewById(R.id.tv_extra));
    }

    @Override
    protected void onBindViewHolder(ViewHolder holder, Pipelines.ListItem item) {
        View view = holder.itemView;
        CiStatus.bindIcon(view.findViewById(R.id.iv_status), item.detailedStatus);
        String title = !TextUtils.isEmpty(item.name) ? item.name
                : !TextUtils.isEmpty(item.commitTitle) ? item.commitTitle
                : mContext.getString(R.string.pipeline_title, item.id);
        ((TextView) view.findViewById(R.id.tv_name)).setText(title);

        // Who started it and when, as GitLab's triggerer and created columns
        List<String> who = new ArrayList<>();
        if (item.user != null) who.add(ApiHelpers.getUserDisplayName(mContext, item.user));
        CharSequence created = StringUtils.formatRelativeTime(mContext, item.createdAt, true);
        if (!TextUtils.isEmpty(created)) who.add(created.toString());
        TextView extra = view.findViewById(R.id.tv_extra);
        extra.setText(TextUtils.join(CenteredIconSpan.SEPARATOR, who));
        extra.setVisibility(who.isEmpty() ? View.GONE : View.VISIBLE);

        // "#12 · branch · source", nothing cut; read as one item, the whole line
        holder.where.setParts(Pipelines.rowWhere(item, mProjectList),
                CenteredIconSpan.SEPARATOR);

        TextView duration = view.findViewById(R.id.tv_duration);
        duration.setVisibility(item.duration >= 0 ? View.VISIBLE : View.GONE);
        if (item.duration >= 0) duration.setText(CiStatus.clock(item.duration, true));
        view.findViewById(R.id.iv_expand).setVisibility(View.GONE);

        holder.stages.removeAllViews();
        CiStatus.addStageIcons(holder.stages, item.stages);
        // A row shown before its stages came (#390) keeps their place, so it doesn't move
        holder.stages.setVisibility(!item.stages.isEmpty() ? View.VISIBLE
                : item.stagesPending ? View.INVISIBLE : View.GONE);
    }

    public static final class ViewHolder extends RecyclerView.ViewHolder {
        /** "#12 · branch · source", above who and when. */
        final PartsTextView where;
        /** The stages' icons; hidden for a pipeline GitLab answered none for. */
        final LinearLayout stages;

        ViewHolder(View view, PartsTextView where, LinearLayout stages) {
            super(view);
            this.where = where;
            this.stages = stages;
        }
    }
}
