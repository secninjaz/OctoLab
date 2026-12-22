package com.gl4a.utils;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.gl4a.R;
import com.gl4a.widget.BadgePillSpan;
import com.gl4a.widget.CenteredIconSpan;

import java.util.Arrays;
import java.util.List;

/**
 * THE row meta elements (#398): the small items of a list row's line, each drawn one way in
 * every list, in the icon-and-text look of the issue and merge request rows' milestone and
 * due date and the release rows' details ("⊸ 76d56dca · ⊏ v1.6.7"): the app's icon centred on
 * the text, at the rows' milestone size, then the value, " · " between items
 * (CenteredIconSpan.appendIconValue). The row's text view keeps its own appearance and width
 * (RowText); a commit ID is in the fixed-width span at full width (AppFonts.monospaceSpan).
 * <p>
 * Every row showing one of these elements builds it here; a new element, or a new look for
 * one, is added here, never in a row's adapter. One per adapter: the icons are read once for
 * its list.
 */
public final class RowMeta {
    private final Context mContext;
    // Read once for the list
    private Drawable mCommitIcon;
    private Drawable mTagIcon;

    public RowMeta(@NonNull Context context) {
        mContext = context;
    }

    /**
     * Adds a commit's short ID (CommitIds.shortId): the commit icon and the ID, fixed-width.
     * Nothing without one.
     *
     * @return whether it was added
     */
    public boolean appendCommitId(@NonNull SpannableStringBuilder line,
            @Nullable String shortId) {
        return appendCommitId(line, shortId, null);
    }

    /**
     * {@link #appendCommitId(SpannableStringBuilder, String)}, with the commit's signature
     * (GitLab's verificationStatus, CommitSignatures): a Verified one draws the ID itself as
     * GitLab's Verified badge (#398), its rounded background and text colour around the
     * fixed-width ID, still after the commit icon, read out as "Commit signature verified";
     * the row then shows no separate badge ({@link #signatureOnId}). Any other status, or
     * none, adds the ID as without one.
     */
    public boolean appendCommitId(@NonNull SpannableStringBuilder line,
            @Nullable String shortId, @Nullable String signatureStatus) {
        if (TextUtils.isEmpty(shortId)) return false;
        SpannableString sha = new SpannableString(shortId);
        sha.setSpan(AppFonts.monospaceSpan(), 0, sha.length(), 0);
        if (signatureOnId(signatureStatus)) {
            CommitSignatures.Badge badge = CommitSignatures.Badge.VERIFIED;
            sha.setSpan(CiStatus.badgeSpan(mContext, badge.variant,
                    CommitSignatures.spoken(mContext, badge,
                            R.string.release_commit_signature_description)),
                    0, sha.length(), 0);
        }
        if (mCommitIcon == null) {
            mCommitIcon = ContextCompat.getDrawable(mContext, R.drawable.ci_commit_small);
        }
        return CenteredIconSpan.appendIconValue(line, icon(mCommitIcon), sha);
    }

    /**
     * Whether a commit's signature is drawn on its ID ({@link #appendCommitId(
     * SpannableStringBuilder, String, String)}) rather than as a badge of its own: GitLab's
     * Verified, in its success colours. Unverified, an unverified committer email's included
     * (CommitSignatures), and the rest keep their badge.
     */
    public static boolean signatureOnId(@Nullable String signatureStatus) {
        return CommitSignatures.badgeOf(signatureStatus) == CommitSignatures.Badge.VERIFIED;
    }

    /**
     * What a row's line of these elements is read out as, when one says more than its text:
     * the text, each badge-drawn ID followed by what its badge says ("9e245abc, Commit
     * signature verified"), so its colour never carries the meaning alone (#398); the icons'
     * placeholders left out. Null when the text says it all: the view is then read as its
     * text, as before.
     */
    @Nullable
    public static CharSequence contentDescription(@Nullable CharSequence line) {
        if (!(line instanceof Spanned)) return null;
        Spanned spanned = (Spanned) line;
        BadgePillSpan[] pills = spanned.getSpans(0, line.length(), BadgePillSpan.class);
        if (pills.length == 0) return null;
        Arrays.sort(pills, (a, b) -> spanned.getSpanStart(a) - spanned.getSpanStart(b));
        StringBuilder out = new StringBuilder();
        int at = 0;
        for (BadgePillSpan pill : pills) {
            int end = spanned.getSpanEnd(pill);
            out.append(line, at, end);
            if (!TextUtils.isEmpty(pill.description())) {
                out.append(", ").append(pill.description());
            }
            at = end;
        }
        out.append(line, at, line.length());
        // The icons' placeholders and the no-break space after each
        return out.toString().replace(ICON_PLACEHOLDER + " ", "")
                .replace(ICON_PLACEHOLDER, "");
    }

    private static final String ICON_PLACEHOLDER = "￼";

    /**
     * Adds a tag: the tag icon and {@code tag}, a tag's name or {@link #tagsText}'s "2 tags".
     * Nothing without one.
     *
     * @return whether it was added
     */
    public boolean appendTag(@NonNull SpannableStringBuilder line, @Nullable CharSequence tag) {
        if (TextUtils.isEmpty(tag)) return false;
        if (mTagIcon == null) {
            mTagIcon = ContextCompat.getDrawable(mContext, R.drawable.ci_tag_small);
        }
        return CenteredIconSpan.appendIconValue(line, icon(mTagIcon), tag);
    }

    /**
     * The text of a commit's tags: its one tag's name, or GitLab's "N tags" for more, as
     * GitLab web's commit rows; null for none.
     */
    @Nullable
    public static String tagsText(@NonNull Context context, @Nullable List<String> tags) {
        if (tags == null || tags.isEmpty()) return null;
        return tags.size() == 1 ? tags.get(0)
                : context.getString(R.string.commit_tags_count, tags.size());
    }

    /**
     * {@code items} continuing a line that another view of the row begins (a commit row's
     * tag, after its short ID and signature badge): " · " first, as between items of one
     * line; empty stays empty.
     */
    @NonNull
    public static SpannableStringBuilder continuing(@NonNull SpannableStringBuilder items) {
        // Appended after it, not inserted before: an icon's span at the start would grow over
        // an insert there
        return items.length() > 0
                ? new SpannableStringBuilder(CenteredIconSpan.SEPARATOR).append(items) : items;
    }

    @Nullable
    private static CenteredIconSpan icon(@Nullable Drawable drawable) {
        // GitLab's 16-unit icons in a 20-unit box, at the issue rows' milestone size
        return drawable != null
                ? new CenteredIconSpan(drawable, CenteredIconSpan.BOXED_ICON_SCALE) : null;
    }
}
