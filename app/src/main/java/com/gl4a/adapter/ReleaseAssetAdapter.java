package com.gl4a.adapter;
import com.gl4a.gitlab.model.GitLabRelease;

import android.content.Context;
import androidx.recyclerview.widget.RecyclerView;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.gl4a.R;

public class ReleaseAssetAdapter extends RootAdapter<GitLabRelease.Asset, ReleaseAssetAdapter.ViewHolder> {
    public ReleaseAssetAdapter(Context context) {
        super(context);
    }

    @Override
    public ViewHolder onCreateViewHolder(LayoutInflater inflater, ViewGroup parent, int viewType) {
        View v = inflater.inflate(R.layout.row_download, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, GitLabRelease.Asset asset) {
        // GitLab's icon for its kind, then GitLab web's mark (#386): download on source code,
        // right after its name; external content on every other link, as its titled
        // sections, at the row's far right, so a long name wraps before it (#393)
        android.text.SpannableStringBuilder title =
                new android.text.SpannableStringBuilder(asset.name() != null ? asset.name() : "");
        if (asset.source) {
            android.graphics.drawable.Drawable mark = androidx.core.content.ContextCompat
                    .getDrawable(mContext, R.drawable.release_download_small);
            if (mark != null) {
                int at = title.length();
                title.append("\u2009 ");
                title.setSpan(new com.gl4a.widget.CenteredIconSpan(mark), at + 1, at + 2, 0);
            }
        }
        holder.tvTitle.setText(title);
        holder.ivExternal.setVisibility(asset.source ? View.GONE : View.VISIBLE);
        holder.ivKind.setImageResource(com.gl4a.utils.ReleaseDetails.iconOf(asset));
        holder.itemView.setContentDescription(asset.name() + ", " + mContext.getString(
                asset.source ? R.string.download : R.string.release_link_external));
        // GitLab assets don't expose a label field
        holder.tvDesc.setVisibility(View.GONE);
        // GitLab assets don't expose createdAt or downloadCount
        holder.tvCreatedAt.setVisibility(View.GONE);
        long size = asset.size();
        if (size > 0) {
            holder.tvSize.setVisibility(android.view.View.VISIBLE);
            holder.tvSize.setText(Formatter.formatFileSize(mContext, size));
        } else {
            holder.tvSize.setVisibility(android.view.View.GONE);
        }
        holder.tvDownloads.setVisibility(View.GONE);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        private ViewHolder(View view) {
            super(view);
            tvTitle = view.findViewById(R.id.tv_title);
            ivKind = view.findViewById(R.id.iv_kind);
            ivExternal = view.findViewById(R.id.iv_external);
            tvDesc = view.findViewById(R.id.tv_desc);
            tvCreatedAt = view.findViewById(R.id.tv_created_at);
            tvSize = view.findViewById(R.id.tv_size);
            tvDownloads = view.findViewById(R.id.tv_downloads);
        }

        private final TextView tvTitle;
        private final android.widget.ImageView ivKind;
        private final android.widget.ImageView ivExternal;
        private final TextView tvDesc;
        private final TextView tvSize;
        private final TextView tvDownloads;
        private final TextView tvCreatedAt;
    }
}
