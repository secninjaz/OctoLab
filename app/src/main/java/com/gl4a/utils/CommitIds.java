package com.gl4a.utils;

import android.content.Context;
import android.view.ContextMenu;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.gl4a.R;
import com.gl4a.activities.RepositoryActivity;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.widget.LinkLongPress;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * THE commit ID helpers (#398): the short ID the app shows for a commit, GitLab's 8
 * characters, wherever it shows one; and what a commit row's long-press menu offers, as GitLab
 * web's commit row actions ("Copy commit SHA", "Browse files" at the commit), for every list
 * of commit rows. Navigation, links and copying keep the full SHA.
 */
public final class CommitIds {
    private CommitIds() {
    }

    /** GitLab's short commit ID length (short_id, shortId). */
    public static final int SHORT_LENGTH = 8;

    /**
     * The short ID to show: GitLab's own ({@code short_id}, {@code shortId}) where its answer
     * carries one, else the full SHA's first {@link #SHORT_LENGTH} characters; null for none.
     */
    @Nullable
    public static String shortId(@Nullable String gitLabShortId, @Nullable String sha) {
        if (gitLabShortId != null && !gitLabShortId.isEmpty()) return gitLabShortId;
        if (sha == null || sha.isEmpty()) return sha;
        return sha.length() > SHORT_LENGTH ? sha.substring(0, SHORT_LENGTH) : sha;
    }

    /** {@link #shortId(String, String)} of a full SHA. */
    @Nullable
    public static String shortId(@Nullable String sha) {
        return shortId(null, sha);
    }

    /** {@link #shortId(String, String)} of a commit. */
    @Nullable
    public static String shortId(@Nullable GitLabCommit commit) {
        return commit != null ? shortId(commit.shortId, commit.sha()) : null;
    }

    /** A commit row's actions after the menu's own: copy its SHA, browse its files. */
    public static void addRowActions(ContextMenu menu) {
        menu.add(Menu.NONE, R.id.commit_copy_sha, Menu.NONE, R.string.pipeline_copy_sha);
        menu.add(Menu.NONE, R.id.commit_browse_files, Menu.NONE, R.string.commit_browse_files);
    }

    /**
     * Does a row action of {@link #addRowActions} for {@code commit} of the project
     * {@code owner}/{@code repo}; false for another item.
     */
    public static boolean onRowAction(MenuItem item, @Nullable View anchor,
            @Nullable GitLabCommit commit, String owner, String repo) {
        if (commit == null || commit.sha() == null || anchor == null) return false;
        Context context = anchor.getContext();
        if (item.getItemId() == R.id.commit_copy_sha) {
            // The full SHA, as GitLab web's copy button
            copy(anchor, commit.sha(), R.string.release_commit_sha_copied);
            return true;
        }
        if (item.getItemId() == R.id.commit_browse_files) {
            // The repository's Files at this commit, as GitLab web's "Browse files"
            context.startActivity(RepositoryActivity.makeIntent(context, owner, repo,
                    commit.sha(), null, RepositoryActivity.PAGE_FILES));
            return true;
        }
        return false;
    }

    /**
     * A tappable commit ID (one that opens the commit): a long press offers to copy the short
     * ID shown or the full ID, with the app's usual "copied" message, the same for every such
     * ID (#398). Its tap stays as it is.
     */
    public static void copyOnLongPress(View view, @Nullable String fullSha) {
        copyOnLongPress(view, fullSha, null);
    }

    /**
     * {@link #copyOnLongPress(View, String)} where GitLab may give only the short ID
     * ({@code gitLabShortId}, e.g. a release's commit without its id): then only "Copy short
     * ID" is offered, never a full ID the app doesn't have.
     */
    public static void copyOnLongPress(View view, @Nullable String fullSha,
            @Nullable String gitLabShortId) {
        List<LinkLongPress.Action> actions = copyActions(fullSha, gitLabShortId);
        if (actions.isEmpty()) return;
        // The same menu as a commit link's in text (LinkLongPress)
        view.setOnLongClickListener(v -> {
            LinkLongPress.showMenu(v, actions);
            return true;
        });
    }

    /**
     * What a long press on a commit ID offers (#398): "Copy short ID" (the short ID shown) and
     * "Copy full ID", or only "Copy short ID" where the full ID isn't known ({@code fullSha}
     * null, {@code gitLabShortId} GitLab's short ID); nothing without either.
     */
    public static List<LinkLongPress.Action> copyActions(@Nullable String fullSha,
            @Nullable String gitLabShortId) {
        String shown = shortId(gitLabShortId, fullSha);
        if (shown == null || shown.isEmpty()) return Collections.emptyList();
        List<LinkLongPress.Action> actions = new ArrayList<>(2);
        actions.add(new CopyAction(R.string.commit_copy_short_id, shown));
        if (fullSha != null && !fullSha.isEmpty()) {
            actions.add(new CopyAction(R.string.commit_copy_full_id, fullSha));
        }
        return actions;
    }

    /** Copies a commit ID, with the app's usual "Commit SHA copied" message ({@link #copy}). */
    public static final class CopyAction implements LinkLongPress.Action {
        private final int mLabel;
        private final String mText;

        CopyAction(int label, String text) {
            mLabel = label;
            mText = text;
        }

        @Override
        public int label() {
            return mLabel;
        }

        /** What it copies. */
        public String text() {
            return mText;
        }

        @Override
        public void run(@NonNull View anchor) {
            copy(anchor, mText, R.string.release_commit_sha_copied);
        }
    }

    /**
     * A link in text that opens a commit without an address (e.g. an IntentSpan to the
     * commit's page): it gives its commit's SHA, for {@link #LINK_KIND}.
     */
    public interface CommitLink {
        @Nullable
        String commitSha();
    }

    // A commit's page: <namespace>/<project>/-/commit/<sha>, or without "-/" (older links)
    private static final Pattern COMMIT_LINK = Pattern.compile(
            "^(?:https?://[^/?#]+)?/[^?#]+?/(?:-/)?commit/([0-9a-fA-F]{7,64})(?=[/?#]|$)");
    // A merge request's changes at one of its commits, as GitLab links the merge request's
    // commits in its notes ("added 2 commits"): .../-/merge_requests/<iid>/diffs?commit_id=<sha>;
    // the same forms LinkParser opens as the commit (plain, /diffs or /commits, #398)
    private static final Pattern MR_COMMIT_LINK = Pattern.compile(
            "^(?:https?://[^/?#]+)?/[^?#]+?/(?:-/)?merge_requests/\\d+(?:/diffs|/commits)?/?"
                    + "\\?(?:[^#]*&)?commit_id=([0-9a-fA-F]{7,64})(?=[&#]|$)");

    /**
     * The commit ID in a link to a commit ({@code url}: a commit's page, or a merge request's
     * changes at one of its commits), full or short as the link has it; null for another link.
     */
    @Nullable
    public static String shaOfLink(@Nullable String url) {
        if (url == null) return null;
        Matcher m = COMMIT_LINK.matcher(url);
        if (m.find()) return m.group(1);
        m = MR_COMMIT_LINK.matcher(url);
        return m.find() ? m.group(1) : null;
    }

    /** Whether {@code sha} is a full commit ID: SHA-1's 40 or SHA-256's 64 hex characters. */
    public static boolean isFullSha(@Nullable String sha) {
        return sha != null && (sha.length() == 40 || sha.length() == 64)
                && sha.matches("[0-9a-fA-F]+");
    }

    /**
     * Commit links in text, for {@link LinkLongPress}: a long press offers what a standalone
     * commit ID's does ({@link #copyOnLongPress}), the full ID from the link's target; a link
     * with only a short ID offers only "Copy short ID".
     */
    public static final LinkLongPress.Kind LINK_KIND = (span, target) -> {
        String sha = span instanceof CommitLink ? ((CommitLink) span).commitSha()
                : shaOfLink(target);
        if (sha == null || sha.isEmpty()) return Collections.emptyList();
        return isFullSha(sha) ? copyActions(sha, null) : copyActions(null, shortId(sha));
    };

    /**
     * {@code text} copied, with the app's usual short "copied" message where Android doesn't
     * confirm the copy itself (Android 12 and older, IntentUtils.systemConfirmsCopy) (#398).
     *
     * @return whether the app's message was shown
     */
    public static boolean copy(View anchor, String text, int message) {
        return IntentUtils.copyToClipboard(anchor,
                anchor.getContext().getString(R.string.pipeline_copy_sha), text, message);
    }
}
