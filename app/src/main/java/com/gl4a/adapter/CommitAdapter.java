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
import android.net.Uri;
import android.text.SpannableStringBuilder;

import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.Pipelines;
import com.gl4a.utils.RowMeta;
import com.gl4a.utils.StringUtils;

import java.util.Collection;
import java.util.List;

public class CommitAdapter extends RootAdapter<GitLabCommit, CommitAdapter.ViewHolder> {
    // The rows' commit ID and tag, the shared row elements (#398)
    private final RowMeta mRowMeta;

    public CommitAdapter(Context context) {
        super(context);
        mRowMeta = new RowMeta(context);
    }

    @Override
    public ViewHolder onCreateViewHolder(LayoutInflater inflater, ViewGroup parent, int viewType) {
        View v = inflater.inflate(R.layout.row_commit, parent, false);
        ViewHolder holder = new ViewHolder(v);
        holder.ivGravatar.setOnClickListener(this);
        holder.ivPipelineStatus.setOnClickListener(this);
        return holder;
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, GitLabCommit commit) {
        AvatarHandler.assignCommitAuthorAvatar(holder.ivGravatar, commit);
        holder.ivGravatar.setTag(commit);

        String message = commit.commit().message();
        if (message == null) message = "";
        int pos = message.indexOf('\n');
        if (pos > 0) {
            message = message.substring(0, pos);
        }
        message = StringUtils.withEmoji(message);

        holder.tvDesc.setText(message);
        bindCommitId(holder, commit);
        holder.ivDescriptionIndicator.setVisibility(pos > 0 ? View.VISIBLE : View.GONE);

        // GitLab commit API does not return a comment count inline; hide the field
        holder.tvComments.setVisibility(View.GONE);

        holder.tvExtra.setText(ApiHelpers.getAuthorName(mContext, commit));
        GitLabCommit.GitLabGitUser gitAuthor = commit.commit().author();
        CharSequence authored = gitAuthor != null && gitAuthor.date() != null
                ? StringUtils.formatRelativeTime(mContext, gitAuthor.date(), true) : null;
        if (authored != null) {
            // "<author> authored 2 hours ago", as GitLab web's commit rows (#398)
            holder.tvTimestamp.setText(mContext.getString(R.string.commit_row_authored,
                    authored));
        } else {
            holder.tvTimestamp.setText("");
        }

        bindPipeline(holder, commit);
        bindSignature(holder, commit);
        bindTags(holder, commit);
    }

    /**
     * GitLab's signature badge for a signed commit, as GitLab web's commit rows (#398),
     * through the commit page's shared badge (CommitSignatures), read out as "Commit
     * signature unverified"; a Verified one is drawn on the short ID instead. It comes with
     * the tags, from the requests the list already makes; a tap or long press on it is the
     * row's.
     */
    private void bindSignature(ViewHolder holder, GitLabCommit commit) {
        if (RowMeta.signatureOnId(commit.signatureStatus)) {
            // Verified is drawn on the short ID itself (bindCommitId): no badge, and the tags
            // right after the ID (#398)
            holder.tvSignature.setVisibility(View.GONE);
            return;
        }
        com.gl4a.utils.CommitSignatures.bind(holder.tvSignature, commit.signatureStatus,
                R.string.release_commit_signature_description);
    }

    /**
     * GitLab's 8-character short ID, as everywhere, with the commit icon, as the release
     * rows' (#398): the shared row element (RowMeta), the ID itself in GitLab's Verified
     * badge's look for a Verified signature, read out with it.
     */
    private void bindCommitId(ViewHolder holder, GitLabCommit commit) {
        SpannableStringBuilder sha = new SpannableStringBuilder();
        mRowMeta.appendCommitId(sha, com.gl4a.utils.CommitIds.shortId(commit),
                commit.signatureStatus);
        holder.tvSha.setText(sha);
        holder.tvSha.setContentDescription(RowMeta.contentDescription(sha));
        holder.boundSignatureStatus = commit.signatureStatus;
    }

    /**
     * The commit's tags on its short ID's line, as GitLab web's commit rows (#398): the tag
     * icon and one tag's name, opening the repository at it (Pills.openRef, as the commit
     * page's pills), or GitLab's "N tags", which, as on GitLab web, opens the commit with the
     * rest of the row. The shared row element (RowMeta), as the release rows', after " · ".
     */
    private void bindTags(ViewHolder holder, GitLabCommit commit) {
        TextView view = holder.tvTags;
        // Nothing kept from the commit this row showed before
        view.setOnClickListener(null);
        view.setOnLongClickListener(null);
        view.setClickable(false);
        view.setLongClickable(false);
        view.setForeground(null);
        String text = RowMeta.tagsText(mContext, commit.tags);
        if (text == null) {
            view.setText(null);
            view.setVisibility(View.GONE);
            return;
        }
        SpannableStringBuilder tags = new SpannableStringBuilder();
        mRowMeta.appendTag(tags, text);
        // A long name is cut short at its end within the space before the row's right column,
        // which it never pushes (#398)
        view.setText(RowMeta.continuing(tags));
        String[] project = ApiHelpers.projectFromWebUrl(commit.webUrl);
        if (commit.tags.size() == 1 && project != null) {
            final String tag = commit.tags.get(0);
            view.setForeground(com.gl4a.utils.Pills.ripple(mContext));
            view.setOnClickListener(v -> com.gl4a.utils.Pills.openRef(v.getContext(),
                    project[0], project[1], tag));
            // A long press is the row's, its menu, as anywhere on the row
            view.setOnLongClickListener(v -> holder.itemView.isLongClickable()
                    && holder.itemView.performLongClick());
        }
        view.setVisibility(View.VISIBLE);
    }

    /** Asks a row to bind only its pipeline's status again (#398). */
    private static final Object PAYLOAD_PIPELINE = new Object();

    @Override
    public void onBindViewHolder(RecyclerView.ViewHolder holder, int position,
            List<Object> payloads) {
        if (holder instanceof ViewHolder && !payloads.isEmpty()
                && payloads.contains(PAYLOAD_PIPELINE)) {
            GitLabCommit commit = getItemFromAdapterPosition(position);
            bindPipeline((ViewHolder) holder, commit);
            // Tags and signatures come with the statuses for later pages (#398); a Verified
            // signature is drawn on the short ID, built again only when the signature changed
            if (!java.util.Objects.equals(((ViewHolder) holder).boundSignatureStatus,
                    commit.signatureStatus)) {
                bindCommitId((ViewHolder) holder, commit);
            }
            bindSignature((ViewHolder) holder, commit);
            bindTags((ViewHolder) holder, commit);
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    /**
     * These commits' pipelines came after their rows were shown (CommitPipelines): only their
     * status icons are bound again, in the rows as they are, so nothing else is redrawn.
     */
    public void pipelinesFound(Collection<GitLabCommit> commits) {
        for (GitLabCommit commit : commits) {
            for (int i = 0; i < getCount(); i++) {
                if (getItem(i) == commit) {
                    notifyItemChanged(getAdapterPositionForIndex(i), PAYLOAD_PIPELINE);
                    break;
                }
            }
        }
    }

    /** The commit's newest pipeline's status, as GitLab web's commit rows (#398). */
    private void bindPipeline(ViewHolder holder, GitLabCommit commit) {
        Pipelines.Summary pipeline = commit.pipeline;
        if (pipeline != null && pipeline.detailedStatus != null) {
            holder.ivPipelineStatus.setVisibility(View.VISIBLE);
            CiStatus.bindIcon(holder.ivPipelineStatus, pipeline.detailedStatus);
            holder.ivPipelineStatus.setTag(commit);
        } else {
            holder.ivPipelineStatus.setVisibility(View.GONE);
            holder.ivPipelineStatus.setTag(null);
        }
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.iv_gravatar) {
            GitLabCommit commit = (GitLabCommit) v.getTag();
            // The one way to open a git author's profile, also used by Contributors (#239)
            AvatarHandler.openGitAuthorProfile(mContext, commit);
        } else if (v.getId() == R.id.iv_pipeline_status) {
            // The pipeline's page, wherever GitLab says it is, through the app's link handling
            GitLabCommit commit = (GitLabCommit) v.getTag();
            String url = commit != null && commit.pipeline != null
                    ? Pipelines.webUrl(commit.pipeline.path) : null;
            if (url != null && mContext instanceof FragmentActivity) {
                IntentUtils.openLinkInternallyOrExternally((FragmentActivity) mContext,
                        Uri.parse(url));
            }
        } else {
            super.onClick(v);
        }
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        private ViewHolder(View view) {
            super(view);
            // The row's text; its ID fixed-width in the shared span (RowMeta, #398)
            tvSha = view.findViewById(R.id.tv_sha);

            tvDesc = view.findViewById(R.id.tv_desc);
            tvExtra = view.findViewById(R.id.tv_extra);
            tvTimestamp = view.findViewById(R.id.tv_timestamp);
            tvComments = view.findViewById(R.id.tv_comments);

            ivGravatar = view.findViewById(R.id.iv_gravatar);
            ivDescriptionIndicator = view.findViewById(R.id.iv_description_indicator);
            ivPipelineStatus = view.findViewById(R.id.iv_pipeline_status);
            tvTags = view.findViewById(R.id.tags);
            tvSignature = view.findViewById(R.id.tv_signature);
            // A 48dp touch area around the 14dp icon, which stays where it is (#398)
            com.gl4a.utils.TouchTargets.atLeastMinimum(ivPipelineStatus);
        }

        private final ImageView ivGravatar;
        private final TextView tvDesc;
        private final TextView tvExtra;
        private final TextView tvTimestamp;
        private final TextView tvSha;
        private final TextView tvComments;
        private final ImageView ivDescriptionIndicator;
        private final ImageView ivPipelineStatus;
        private final TextView tvTags;
        private final TextView tvSignature;
        // The signature status the short ID was last built with (bindCommitId)
        private String boundSignatureStatus;
    }
}
