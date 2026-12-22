package com.gl4a.adapter;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.activities.UserActivity;
import com.gl4a.gitlab.model.GitLabRelease;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.ReleaseDetails;
import com.gl4a.utils.RowMeta;
import com.gl4a.utils.StringUtils;
import com.gl4a.widget.CenteredIconSpan;

public class ReleaseAdapter extends RootAdapter<GitLabRelease, ReleaseAdapter.ViewHolder> {
    public ReleaseAdapter(Context context) {
        super(context);
        mRowMeta = new RowMeta(context);
    }

    @Override
    public ViewHolder onCreateViewHolder(LayoutInflater inflater, ViewGroup parent, int viewType) {
        View v = inflater.inflate(R.layout.row_release, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, GitLabRelease release) {
        String name = release.name();
        if (TextUtils.isEmpty(name)) {
            name = release.tagName();
        }
        holder.tvTitle.setText(name);
        // GitLab's words, as the release's page; none for a release GitLab gives no label (#386)
        int type = ReleaseDetails.typeOf(release);
        if (type != 0) {
            holder.tvType.setText(type);
            holder.tvType.setVisibility(View.VISIBLE);
        } else {
            holder.tvType.setVisibility(View.GONE);
        }
        holder.tvCreatedAt.setText(formatReleaseDate(release));

        bindAuthor(holder, release);
        CharSequence details = detailsLine(release);
        holder.tvDetails.setText(details);
        // Read out with what its commit ID's badge says, when it's drawn on it (#398)
        holder.tvDetails.setContentDescription(RowMeta.contentDescription(details));
        holder.tvDetails.setVisibility(details.length() > 0 ? View.VISIBLE : View.GONE);
    }

    /**
     * Who made the release, as the issue rows and the release page (#393): the shared picture
     * and name; a release made by a pipeline may have no author, shown with the default
     * picture, through AvatarHandler too, so a reused row never keeps the previous author's
     * picture, and its picture opens nothing.
     */
    private void bindAuthor(ViewHolder holder, GitLabRelease release) {
        AvatarHandler.assignAvatar(holder.ivGravatar, release.author());
        if (release.author() != null) {
            holder.ivGravatar.setTag(release);
            holder.ivGravatar.setOnClickListener(this);
        } else {
            holder.ivGravatar.setTag(null);
            holder.ivGravatar.setOnClickListener(null);
            holder.ivGravatar.setClickable(false);
        }
        holder.tvAuthor.setText(ApiHelpers.getUserNameWithType(mContext, release.author()));
    }

    /**
     * The release's details, from the list's own answer and in the release page's order
     * (#393): its commit's short ID (GitLab's short_id, fixed-width), its tag, its milestones
     * when it has any, and GitLab's asset count, "Assets (5)". The app's commit, tag and
     * milestone icons, at the issue rows' milestone size. The commit ID and the tag are the
     * shared row elements (RowMeta), as the commit rows' (#398).
     */
    @VisibleForTesting
    CharSequence detailsLine(GitLabRelease release) {
        SpannableStringBuilder line = new SpannableStringBuilder();
        // GitLab's 8-character short ID, as everywhere (#398)
        // Its signature on the ID when the list knows it (#398)
        mRowMeta.appendCommitId(line, com.gl4a.utils.CommitIds.shortId(release.commit),
                release.commit != null ? release.commit.signatureStatus : null);
        mRowMeta.appendTag(line, release.tagName());
        CenteredIconSpan.appendIconValue(line, icon(R.drawable.milestone_small),
                ReleaseDetails.milestoneTitles(release));
        int assets = ReleaseDetails.assetCount(release);
        if (assets > 0) {
            CenteredIconSpan.appendIconValue(line, null,
                    mContext.getString(R.string.release_assets, assets));
        }
        return line;
    }

    // The details line's commit ID and tag (#398), and its milestone icon, read once for the
    // list
    private final RowMeta mRowMeta;
    private Drawable mMilestoneIcon;

    @Nullable
    private CenteredIconSpan icon(@DrawableRes int id) {
        if (mMilestoneIcon == null) mMilestoneIcon = ContextCompat.getDrawable(mContext, id);
        Drawable drawable = mMilestoneIcon;
        return drawable != null
                ? new CenteredIconSpan(drawable, CenteredIconSpan.BOXED_ICON_SCALE) : null;
    }

    private CharSequence formatReleaseDate(GitLabRelease release) {
        String dateToShow;
        int dateStringResId;
        if (release.publishedAt() != null) {
            dateToShow = release.publishedAt();
            dateStringResId = R.string.released_at;
        } else {
            dateToShow = release.createdAt;
            dateStringResId = R.string.download_created;
        }
        return mContext.getString(dateStringResId,
                StringUtils.formatRelativeTime(mContext, dateToShow, true));
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.iv_gravatar) {
            // The author's profile, as the release page's and the issue rows' pictures
            GitLabRelease release = (GitLabRelease) v.getTag();
            Intent intent = release != null && release.author() != null
                    ? UserActivity.makeIntent(mContext, release.author()) : null;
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
            tvAuthor = view.findViewById(R.id.tv_author);
            tvTitle = view.findViewById(R.id.tv_title);
            tvType = view.findViewById(R.id.tv_type);
            tvCreatedAt  = view.findViewById(R.id.tv_created_at);
            tvDetails = view.findViewById(R.id.tv_details);
        }

        private final ImageView ivGravatar;
        private final TextView tvAuthor;
        private final TextView tvTitle;
        private final TextView tvType;
        private final TextView tvCreatedAt;
        private final TextView tvDetails;
    }
}
