package com.gl4a.adapter;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.UiUtils;

import java.util.Collections;

/**
 * The project's labels as on GitLab's Labels page (#359): each label as its pill, its
 * description below, and Edit / Delete in the row's menu. Tapping the row edits it too.
 */
public class IssueLabelAdapter extends
        RootAdapter<GitLabLabel, IssueLabelAdapter.ViewHolder> {
    public interface OnLabelActionListener {
        void onEditLabel(GitLabLabel label);
        void onDeleteLabel(GitLabLabel label);
    }

    private final OnLabelActionListener mActionListener;

    public IssueLabelAdapter(Context context, OnLabelActionListener actionListener) {
        super(context);
        mActionListener = actionListener;
    }

    @Override
    public ViewHolder onCreateViewHolder(LayoutInflater inflater, ViewGroup parent, int viewType) {
        View v = inflater.inflate(R.layout.row_issue_label, parent, false);
        return new ViewHolder(v, mActionListener);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, GitLabLabel label) {
        holder.label = label;
        // As labels show everywhere: GitLab's pill, a scoped one in two parts (#341)
        holder.title.setText(UiUtils.formatLabelList(mContext, Collections.singletonList(label)));
        String description = label.description();
        String text = TextUtils.isEmpty(description) ? null : StringUtils.withEmoji(description);
        // A milestone's labels: their open and closed work items, as GitLab's Labels tab (#157)
        if (label.openIssuesCount != null && label.closedIssuesCount != null) {
            String counts = mContext.getString(R.string.milestone_label_counts,
                    mContext.getResources().getQuantityString(R.plurals.milestone_open_issues,
                            label.openIssuesCount, label.openIssuesCount),
                    mContext.getResources().getQuantityString(R.plurals.milestone_closed_issues,
                            label.closedIssuesCount, label.closedIssuesCount));
            text = text != null ? text + "\n" + counts : counts;
        }
        if (text == null) {
            holder.description.setVisibility(View.GONE);
        } else {
            holder.description.setVisibility(View.VISIBLE);
            holder.description.setText(text);
        }
        // A group's label: no Edit / Delete here, as on GitLab, where these failed (#359);
        // none where the list is read-only, as a milestone's labels (#157)
        holder.menuButton.setVisibility(mActionListener != null && label.isEditableInProject()
                ? View.VISIBLE : View.GONE);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder implements
            View.OnClickListener, PopupMenu.OnMenuItemClickListener {
        private ViewHolder(View view, OnLabelActionListener actionListener) {
            super(view);
            title = view.findViewById(R.id.tv_title);
            description = view.findViewById(R.id.tv_desc);
            mActionListener = actionListener;

            menuButton = view.findViewById(R.id.iv_menu);
            menuButton.setOnClickListener(this);
            mPopupMenu = new PopupMenu(view.getContext(), menuButton);
            mPopupMenu.getMenuInflater().inflate(R.menu.label_menu, mPopupMenu.getMenu());
            mPopupMenu.setOnMenuItemClickListener(this);
        }

        private GitLabLabel label;

        private final TextView title;
        private final TextView description;
        private final ImageView menuButton;
        private final PopupMenu mPopupMenu;
        private final OnLabelActionListener mActionListener;

        @Override
        public void onClick(View v) {
            if (v.getId() == R.id.iv_menu && label != null) {
                mPopupMenu.show();
            }
        }

        @Override
        public boolean onMenuItemClick(android.view.MenuItem item) {
            if (label == null) return false;
            int id = item.getItemId();
            if (id == R.id.edit) {
                mActionListener.onEditLabel(label);
                return true;
            } else if (id == R.id.delete) {
                mActionListener.onDeleteLabel(label);
                return true;
            }
            return false;
        }
    }
}
