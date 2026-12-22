package com.gl4a.adapter.timeline;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabReactions;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabUser;

import android.content.Context;
import android.content.Intent;
import android.text.SpannableStringBuilder;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.activities.UserActivity;
import com.gl4a.model.TimelineItem;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.HttpImageGetter;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.ReactionBar;

import java.util.Date;
import java.util.List;

import androidx.annotation.Nullable;
import io.reactivex.Single;

public class CommentViewHolder
        extends TimelineItemAdapter.TimelineItemViewHolder<TimelineItem.TimelineComment>
        implements View.OnClickListener, ReactionBar.Item, ReactionBar.Callback,
        PopupMenu.OnMenuItemClickListener {

    private final Context mContext;
    private final HttpImageGetter mImageGetter;
    private final Callback mCallback;
    private final String mRepoOwner;

    private final ImageView ivGravatar;
    private final TextView tvDesc;
    private android.webkit.WebView mWvTable;
    private final TextView tvExtra;
    private final TextView tvTimestamp;
    private final TextView tvEdited;
    private final ImageView ivMenu;
    private final ReactionBar reactions;
    private final PopupMenu mPopupMenu;
    private final ReactionBar.AddReactionMenuHelper mReactionMenuHelper;

    private TimelineItem.TimelineComment mBoundItem;
    /** The comment whose content (text or web view) the row shows (#355). */
    private TimelineItem.TimelineComment mShownItem;
    /**
     * The code lines shown above the comment (GitLab's or the diff's), so the same ones aren't
     * drawn again (#355).
     */
    private List<?> mShownSnippet;
    // The shared reactions of the timeline's comments, by comment (ReactionBar)
    @androidx.annotation.Nullable
    private final ReactionBar.ReactionDetailsCache mReactionDetailsCache;
    private final View mCard;
    private final ImageView mReplyAvatar;
    private final View mThreadToggle;
    private final ImageView mThreadChevron;
    private final android.view.ViewGroup mThreadAvatars;
    private final TextView mThreadToggleText;
    private final TextView mResolved;
    private final TextView mThreadContext;
    private final TextView mDiffFile;
    private final View mSnippetScroll;
    private final TextView mSnippet;
    private io.reactivex.disposables.Disposable mSnippetLoad;

    private final UiUtils.QuoteActionModeCallback mQuoteActionModeCallback;

    public interface Callback {
        boolean canAddReaction();
        /** Whether the user's own comments offer Edit and Delete (#377). */
        default boolean canEditComments() {
            return true;
        }
        boolean canQuote();
        void quoteText(CharSequence text);
        void addText(CharSequence text);
        boolean onMenItemClick(TimelineItem.TimelineComment comment, MenuItem menuItem);
        /** Whether "Reply" (add a note to this comment's thread) is offered (#123). */
        boolean canReplyToThread(TimelineItem.TimelineComment comment);
        /** Whether the comment's thread can be resolved or unresolved (#206). */
        boolean canResolveThread(TimelineItem.TimelineComment comment);
        boolean isThreadResolved(TimelineItem.TimelineComment comment);
        /** Whether this comment's thread shows only its first note (#179). */
        boolean isThreadCollapsed(TimelineItem.TimelineComment comment);
        void toggleThread(TimelineItem.TimelineComment comment);
        /** The code lines a diff thread is about, as GitLab web shows them (#179). */
        Single<List<com.gl4a.utils.DiffSnippetLoader.Line>> loadDiffSnippet(
                TimelineItem.TimelineComment comment);
        /** Whether a diff thread was started on an older version than the MR's current one. */
        boolean isOutdatedDiff(TimelineItem.TimelineComment comment);
        boolean isReplyThreadSelected(TimelineItem.TimelineComment comment);
        Single<List<GitLabReaction>> loadReactionDetails(TimelineItem.TimelineComment item, boolean bypassCache);
        Single<GitLabReaction> addReaction(TimelineItem.TimelineComment item, String content);
        Single<Boolean> deleteReaction(TimelineItem.TimelineComment item, long reactionId);
    }

    public CommentViewHolder(View view, HttpImageGetter imageGetter, String repoOwner,
            ReactionBar.ReactionDetailsCache reactionDetailsCache, Callback callback) {
        super(view);

        mContext = view.getContext();
        mCard = view.findViewById(R.id.card);
        mReplyAvatar = view.findViewById(R.id.iv_reply_avatar);
        // A reply's avatar opens its author's profile, as a comment's does (#252)
        mReplyAvatar.setOnClickListener(this);
        mThreadToggle = view.findViewById(R.id.ll_thread_toggle);
        mThreadChevron = view.findViewById(R.id.iv_thread_chevron);
        mThreadAvatars = view.findViewById(R.id.ll_thread_avatars);
        mThreadToggleText = view.findViewById(R.id.tv_thread_toggle);
        mResolved = view.findViewById(R.id.tv_resolved);
        mThreadContext = view.findViewById(R.id.tv_thread_context);
        mDiffFile = view.findViewById(R.id.tv_diff_file);
        // Long press copies the file's path (#355)
        mDiffFile.setOnLongClickListener(v -> {
            com.gl4a.utils.IntentUtils.copyToClipboard(mContext,
                    "File path", mDiffFile.getText());
            com.google.android.material.snackbar.Snackbar.make(v, R.string.file_path_copied,
                    com.google.android.material.snackbar.Snackbar.LENGTH_SHORT).show();
            return true;
        });
        mSnippetScroll = view.findViewById(R.id.sv_diff_snippet);
        mSnippet = view.findViewById(R.id.tv_diff_snippet);
        // A sideways drag anywhere on the card scrolls its code lines, not the tabs (#384)
        com.gl4a.utils.SidewaysDrags.scrollCodeFromCard(
                (android.widget.HorizontalScrollView) mSnippetScroll, mCard, mDiffFile,
                mThreadContext);
        mImageGetter = imageGetter;
        mCallback = callback;
        mRepoOwner = repoOwner;

        ivGravatar = view.findViewById(R.id.iv_gravatar);
        ivGravatar.setOnClickListener(this);
        tvDesc = view.findViewById(R.id.tv_desc);
        mWvTable = view.findViewById(R.id.wv_table);
        tvExtra = view.findViewById(R.id.tv_extra);
        tvExtra.setOnClickListener(this);
        tvTimestamp = view.findViewById(R.id.tv_timestamp);
        tvEdited = view.findViewById(R.id.tv_edited);
        reactions = view.findViewById(R.id.reactions);
        reactions.setCallback(this, this);
        reactions.setDetailsCache(reactionDetailsCache);
        mReactionDetailsCache = reactionDetailsCache;
        ivMenu = view.findViewById(R.id.iv_menu);
        ivMenu.setOnClickListener(this);

        mPopupMenu = new PopupMenu(view.getContext(), ivMenu);
        mPopupMenu.getMenuInflater().inflate(R.menu.comment_menu, mPopupMenu.getMenu());
        mPopupMenu.setOnMenuItemClickListener(this);

        mReactionMenuHelper = setUpReactMenu(view.getContext(), mPopupMenu, callback, this,
                this, reactionDetailsCache);

        mQuoteActionModeCallback = new UiUtils.QuoteActionModeCallback(tvDesc) {
            @Override
            public void onTextQuoted(CharSequence text) {
                mCallback.quoteText(text);
            }
        };
    }

    /**
     * Shows "Edited 2 days ago by Jay B" under a comment that was edited, like GitLab web
     * (#151). Only from GraphQL's edit details: REST's updated_at also changes when a note is
     * resolved or re-rendered, and on commit comments when their diff becomes outdated, so it
     * can't tell an edit apart.
     */
    public static void bindEdited(TextView view, GitLabComment comment) {
        GitLabUser editor = comment.lastEditedBy();
        Date editedAt = comment.lastEditedAtDate();
        if (editor == null || editedAt == null) {
            view.setVisibility(View.GONE);
            return;
        }
        Context context = view.getContext();
        String name = !StringUtils.isBlank(editor.name) ? editor.name : editor.username;
        view.setText(context.getString(R.string.comment_edited_by,
                StringUtils.formatRelativeTime(context, editedAt, true), name));
        view.setVisibility(View.VISIBLE);
    }

    /**
     * The author's name a comment card shows (in bold): the display name, like GitLab web on
     * mobile, which shows no @username (#179); the card in a web view too (WebCommentCards,
     * #392).
     */
    public static CharSequence authorName(Context context, @Nullable GitLabUser user) {
        return user != null && !StringUtils.isBlank(user.name()) ? user.name()
                : ApiHelpers.getUserNameWithType(context, user, true);
    }

    @Override
    public void bind(TimelineItem.TimelineComment item) {
        // If rebinding the same comment (scroll back up), keep WebView state as-is to
        // avoid the height-collapse-then-expand jump in RecyclerView.
        // The comment whose content the row shows, not merely the last one bound: a reply of
        // a collapsed thread is bound without its content, so the row still shows another
        // comment's, which must not be kept once the thread is expanded (#355)
        boolean sameItem = mShownItem != null
                && mShownItem.comment().id() == item.comment().id();
        mBoundItem = item;
        // Replies of a collapsed thread take no space; the first note shows "N replies" (#179).
        GitLabComment threadNote = item.comment();
        boolean collapsed = threadNote.threadPosition() != GitLabComment.THREAD_NONE
                && mCallback.isThreadCollapsed(item);
        boolean replyRow = threadNote.threadPosition() == GitLabComment.THREAD_MIDDLE
                || threadNote.threadPosition() == GitLabComment.THREAD_LAST;
        setRowShown(!(replyRow && collapsed));
        if (replyRow && collapsed) {
            return;
        }
        mShownItem = item;
        bindThreadCard(threadNote, collapsed);
        bindThreadToggle(item, collapsed);
        bindResolved(threadNote);
        bindDiffContext(item, collapsed);
        if (!sameItem) {
            // Different comment: hide WebView but do NOT load about:blank — that triggers
            // an extra layout pass. The WebView keeps its previous content invisibly.
            if (mWvTable != null) {
                mWvTable.setVisibility(android.view.View.GONE);
            }
            tvDesc.setVisibility(android.view.View.VISIBLE);
        }

        GitLabUser user = item.getUser();
        Date createdAt = item.getCreatedAt();

        tvExtra.setTag(user);

        AvatarHandler.assignAvatar(ivGravatar, user);
        ivGravatar.setTag(user);

        tvTimestamp.setText(StringUtils.formatRelativeTime(mContext, createdAt, true));
        bindEdited(tvEdited, item.comment());

        // Body — system notes route to SystemNoteViewHolder, not here.
        // GitLab's stored rendering when loaded, as GitLab web shows it (#199)
        mImageGetter.bindMarkdown(tvDesc, item.comment().body(), item.comment().id(),
                item.comment().storedHtml());
        // Debug log only: a comment with text shown blank noted (#376)
        if (com.gl4a.utils.BlankTextLog.on()) {
            com.gl4a.utils.BlankTextLog.watch(tvDesc, "comment", item.comment().id(),
                    com.gl4a.utils.BlankTextLog.sourceLength(item.comment().storedHtml(),
                            item.comment().body()), true, mImageGetter);
        }

        // Extra view
        // Display name in bold, like GitLab web on mobile, which shows no @username (#179).
        SpannableStringBuilder userName = new SpannableStringBuilder(authorName(mContext, user));
        userName.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                0, userName.length(), 0);

        String association = getString(item);
        if (association != null) {
            StringUtils.addUserTypeSpan(mContext, userName, userName.length(), association);
        }

        tvExtra.setText(userName);

        if (mCallback.canQuote()) {
            tvDesc.setCustomSelectionActionModeCallback(mQuoteActionModeCallback);
        } else {
            tvDesc.setCustomSelectionActionModeCallback(null);
        }

        ivMenu.setTag(item);

        java.util.Set<String> viewerReacted = item.comment().viewerReactedContents();
        boolean loadReactions = item.comment().reactions() == null;
        // Reaction details (with IDs, needed to remove a reaction) are only fetched when the
        // user opens the menu, unless the timeline load could not provide reactions (#162).
        // When the row loads them itself (below), that one request serves the menu too: both
        // asked for each comment within half a second (#378)
        if (mReactionMenuHelper != null && viewerReacted == null && !loadReactions) {
            mReactionMenuHelper.startLoadingIfNeeded();
        }
        // Show reactions from the comment's own data, loaded with the timeline via GraphQL,
        // instead of fetching them per row while scrolling (#162).
        reactions.setViewerReactedContents(viewerReacted != null
                ? viewerReacted : java.util.Collections.emptySet());
        reactions.setReactions(item.comment().reactions());
        // A details-cache entry is newer (set after add/remove), so it overrides the loaded state.
        reactions.refreshViewerStateFromCache();
        if (loadReactions) {
            // REST fallback for servers without GraphQL. Store the result on the comment it
            // was requested for; only update this row if it still shows that comment.
            final GitLabComment requested = item.comment();
            final Object key = requested.id();
            final int generation = mReactionDetailsCache != null
                    ? mReactionDetailsCache.generation() : 0;
            mCallback.loadReactionDetails(item, false)
                    .subscribe(details -> {
                        List<GitLabReaction> current = details;
                        // Kept for the comment's reaction menu, which reads them from here; not
                        // over a newer entry, e.g. a reaction added meanwhile, which the
                        // comment's counts and own reactions then come from too (#378)
                        if (mReactionDetailsCache != null) {
                            ReactionBar.keepIfAbsent(mReactionDetailsCache, generation, key,
                                    this, details);
                            List<GitLabReaction> kept = mReactionDetailsCache.getReactions(key);
                            if (kept != null) current = kept;
                        }
                        requested.withReactionDetails(current,
                                com.gl4a.utils.Accounts.myUsername());
                        if (mBoundItem != item) {
                            return;
                        }
                        if (mReactionMenuHelper != null) {
                            mReactionMenuHelper.startLoadingIfNeeded();
                        }
                        reactions.setViewerReactedContents(requested.viewerReactedContents());
                        updateReactions(requested.reactions());
                    }, error -> { /* non-fatal */ });
        }

        bindMenu(mPopupMenu.getMenu(), item, mCallback, mRepoOwner,
                mReactionMenuHelper != null);
        reactions.refreshReactButton();
    }

    /**
     * THE comment's ⋯ menu (comment_menu) as the Discussion tab offers it for {@code item}
     * and the user's role: React where reactions can be added ({@code hasReactMenu}: its
     * submenu set up, {@link #setUpReactMenu}), Edit and Delete for the author (or where
     * GitLab said, #377), Reply, Resolve / Unresolve thread, View in file. For every card of
     * a comment, e.g. the diff viewer's (#392).
     */
    public static void bindMenu(Menu menu, TimelineItem.TimelineComment item, Callback callback,
            String repoOwner, boolean hasReactMenu) {
        GitLabUser user = item.getUser();
        String ourLogin = com.gl4a.utils.Accounts.myUsername();
        // GitLab's own word where it gave it (a group's work item, #377), else the author's
        Boolean canAdmin = item.comment().userCanAdmin;
        boolean canEdit = callback.canEditComments()
                && (canAdmin != null ? canAdmin : (ApiHelpers.loginEquals(user, ourLogin)
                || ApiHelpers.loginEquals(repoOwner, ourLogin)));

        int position = item.getReviewComment() != null && item.getReviewComment().position() != null
                ? item.getReviewComment().position() : -1;

        // Reactions only where GitLab's data allows them now, e.g. not on a locked epic (#378)
        menu.findItem(R.id.react).setVisible(hasReactMenu && callback.canAddReaction());
        menu.findItem(R.id.edit).setVisible(canEdit);
        menu.findItem(R.id.delete).setVisible(canEdit);
        menu.findItem(R.id.view_in_file).setVisible(item.hasFilePatch() && position != -1);
        MenuItem replyItem = menu.findItem(R.id.reply);
        replyItem.setVisible(callback.canReplyToThread(item));
        replyItem.setTitle(callback.isReplyThreadSelected(item)
                ? R.string.reply_selected : R.string.reply);
        MenuItem resolveItem = menu.findItem(R.id.resolve_thread);
        resolveItem.setVisible(callback.canResolveThread(item));
        resolveItem.setTitle(callback.isThreadResolved(item)
                ? R.string.unresolve_thread : R.string.resolve_thread);
    }

    /**
     * THE ⋯ menu's React submenu (reaction_menu), through the shared reaction code
     * (ReactionBar.AddReactionMenuHelper), when signed in and reactions can be added; else
     * hidden, and null.
     */
    @Nullable
    public static ReactionBar.AddReactionMenuHelper setUpReactMenu(Context context,
            PopupMenu popupMenu, Callback callback, ReactionBar.Callback reactionCallback,
            ReactionBar.Item item, ReactionBar.ReactionDetailsCache reactionDetailsCache) {
        MenuItem reactItem = popupMenu.getMenu().findItem(R.id.react);
        if (Gl4Application.get().isAuthorized() && callback.canAddReaction()) {
            popupMenu.getMenuInflater().inflate(R.menu.reaction_menu, reactItem.getSubMenu());
            return new ReactionBar.AddReactionMenuHelper(context, reactItem.getSubMenu(),
                    reactionCallback, item, reactionDetailsCache);
        }
        reactItem.setVisible(false);
        return null;
    }

    /** THE author tap: a comment's avatar opens its author's profile (#252). */
    public static void openAuthor(Context context, @Nullable GitLabUser user) {
        Intent intent = UserActivity.makeIntent(context, user);
        if (intent != null) {
            context.startActivity(intent);
        }
    }

    private void setRowShown(boolean shown) {
        itemView.setVisibility(shown ? View.VISIBLE : View.GONE);
        android.view.ViewGroup.LayoutParams lp = itemView.getLayoutParams();
        if (lp != null) {
            int height = shown ? android.view.ViewGroup.LayoutParams.WRAP_CONTENT : 0;
            if (lp.height != height) {
                lp.height = height;
                itemView.setLayoutParams(lp);
            }
        }
    }

    /** "▸ 7 replies · Last reply by Jay B · 3 weeks ago" / "▾ Collapse replies", like GitLab web. */
    private void bindThreadToggle(TimelineItem.TimelineComment item, boolean collapsed) {
        GitLabComment.ThreadSummary summary = item.comment().threadSummary;
        boolean show = item.comment().threadPosition() == GitLabComment.THREAD_FIRST
                && summary != null;
        mThreadToggle.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        mThreadToggle.setOnClickListener(v -> mCallback.toggleThread(item));
        mThreadChevron.setRotation(collapsed ? -90 : 0);
        mThreadAvatars.removeAllViews();
        mThreadAvatars.setVisibility(collapsed ? View.VISIBLE : View.GONE);
        if (collapsed) {
            int size = Math.round(18 * mContext.getResources().getDisplayMetrics().density);
            int overlap = Math.round(-4 * mContext.getResources().getDisplayMetrics().density);
            List<GitLabUser> authors = toggleAvatars(summary);
            for (int i = 0; i < authors.size(); i++) {
                ImageView avatar = new ImageView(mContext);
                android.widget.LinearLayout.LayoutParams lp =
                        new android.widget.LinearLayout.LayoutParams(size, size);
                if (i > 0) lp.leftMargin = overlap;
                mThreadAvatars.addView(avatar, lp);
                AvatarHandler.assignAvatar(avatar, authors.get(i));
            }
        }
        mThreadToggleText.setText(threadToggleText(mContext, summary, collapsed));
    }

    /** The reply authors whose avatars a collapsed thread's toggle shows: the first three. */
    public static List<GitLabUser> toggleAvatars(GitLabComment.ThreadSummary summary) {
        return summary.replyAuthors.subList(0, Math.min(3, summary.replyAuthors.size()));
    }

    /**
     * THE thread toggle's text, like GitLab web: "7 replies · Last reply by Jay B · 3 weeks
     * ago" while collapsed, "Collapse replies" while expanded (#179).
     */
    public static CharSequence threadToggleText(Context context,
            GitLabComment.ThreadSummary summary, boolean collapsed) {
        if (!collapsed) {
            return context.getString(R.string.thread_collapse_replies);
        }
        StringBuilder text = new StringBuilder(context.getResources().getQuantityString(
                R.plurals.thread_replies, summary.replyCount, summary.replyCount));
        if (summary.lastReplyAuthor != null) {
            text.append(" · ").append(context.getString(R.string.thread_last_reply,
                    ApiHelpers.getUserDisplayName(context, summary.lastReplyAuthor)));
        }
        GitLabComment probe = new GitLabComment();
        probe.createdAt = summary.lastReplyAt;
        if (probe.createdAtDate() != null) {
            text.append(" · ").append(StringUtils.formatRelativeTime(
                    context, probe.createdAtDate(), true));
        }
        return text;
    }

    /** "Resolved 1 day ago by linsui" on a resolved thread, like GitLab web. */
    private void bindResolved(GitLabComment comment) {
        CharSequence text = resolvedText(mContext, comment);
        mResolved.setVisibility(text != null ? View.VISIBLE : View.GONE);
        if (text != null) {
            mResolved.setText(text);
        }
    }

    /**
     * THE "Resolved 1 day ago by linsui" line of a resolved thread, on its first note, like
     * GitLab web; null where none shows.
     */
    @Nullable
    public static CharSequence resolvedText(Context context, GitLabComment comment) {
        boolean show = comment.resolved && comment.resolvedBy != null
                && comment.threadPosition() != GitLabComment.THREAD_MIDDLE
                && comment.threadPosition() != GitLabComment.THREAD_LAST;
        if (!show) return null;
        CharSequence when = comment.resolvedAtDate() != null
                ? StringUtils.formatRelativeTime(context, comment.resolvedAtDate(), true) : "";
        return context.getString(comment.resolvedByPush
                ? R.string.thread_resolved_by_push : R.string.thread_resolved_by, when,
                ApiHelpers.getUserDisplayName(context, comment.resolvedBy));
    }

    /**
     * Diff threads: "started a thread on (an old version of) the diff", and, while expanded,
     * the file and the code lines the thread is about, like GitLab web (#179).
     */
    private void bindDiffContext(TimelineItem.TimelineComment item, boolean collapsed) {
        GitLabComment comment = item.comment();
        boolean diffThread = comment.diffPosition != null
                && comment.threadPosition() != GitLabComment.THREAD_MIDDLE
                && comment.threadPosition() != GitLabComment.THREAD_LAST;
        mThreadContext.setVisibility(diffThread ? View.VISIBLE : View.GONE);
        if (mSnippetLoad != null) {
            mSnippetLoad.dispose();
            mSnippetLoad = null;
        }
        mSnippetScroll.setVisibility(View.GONE);
        boolean showCode = diffThread && !collapsed;
        mDiffFile.setVisibility(showCode ? View.VISIBLE : View.GONE);
        if (!diffThread) return;
        GitLabComment.DiffPosition pos = comment.diffPosition;
        // GitLab's lines, as GitLab web shows them, came with the notes (#355); without them
        // the lines are the diff's at the thread's position, which on a thread still on the
        // changes is the latest version, not always the one it was started on: said so
        List<com.gl4a.utils.DiffLines.Line> gitLabLines = comment.gitLabDiffLines();
        boolean onLine = pos.newLine != null || pos.oldLine != null;
        mThreadContext.setText(mCallback.isOutdatedDiff(item) ? R.string.thread_on_old_diff
                : gitLabLines == null && onLine ? R.string.thread_on_diff_latest
                : R.string.thread_on_diff);
        if (!showCode) return;
        mDiffFile.setText(pos.newLine != null || pos.oldPath == null ? pos.newPath : pos.oldPath);
        if (gitLabLines != null) {
            // Nothing to load: drawn with the row, at its full height (#256)
            if (gitLabLines != mShownSnippet) {
                com.gl4a.utils.DiffLines.show(mSnippet, gitLabLines);
                mShownSnippet = gitLabLines;
            }
            mSnippetScroll.setVisibility(View.VISIBLE);
            return;
        }
        // Already loaded (the row is shown again): drawn at once, so the row doesn't grow
        // by the snippet's lines a moment after it's shown (#355)
        List<com.gl4a.utils.DiffSnippetLoader.Line> loaded =
                com.gl4a.utils.DiffSnippetLoader.loaded(pos);
        if (loaded != null && !loaded.isEmpty()) {
            showSnippet(loaded, pos);
            return;
        }
        mSnippetLoad = mCallback.loadDiffSnippet(item)
                .compose(com.gl4a.utils.RxUtils::doInBackground)
                .subscribe(lines -> {
                    if (mBoundItem != item || lines.isEmpty()) return;
                    showSnippet(lines, pos);
                }, error -> { /* the thread still shows without the code */ });
    }

    /**
     * The code lines above the comment, in the look all code lines with +/- share (DiffLines,
     * #355), with this row's context so they follow the app's theme; the same lines shown
     * again (the row bound again, e.g. its thread toggled) aren't made again.
     */
    private void showSnippet(List<com.gl4a.utils.DiffSnippetLoader.Line> lines,
            GitLabComment.DiffPosition pos) {
        if (lines != mShownSnippet) {
            com.gl4a.utils.DiffSnippetLoader.show(mSnippet, lines, pos);
            mShownSnippet = lines;
        }
        mSnippetScroll.setVisibility(View.VISIBLE);
    }

    private String displayName(GitLabUser user) {
        return ApiHelpers.getUserDisplayName(mContext, user);
    }

    /** Whether this row is a reply inside a thread (drawn without a divider above, #123). */
    public boolean isThreadReply() {
        return mBoundItem != null && mBoundItem.comment().isThreadReply();
    }

    /**
     * Thread notes share one card, like GitLab web's discussion box (#179): the first note is
     * the card's top, replies its middle/bottom, with no gap between them. Replies show a small
     * avatar in the card header instead of one in the timeline column.
     */
    private void bindThreadCard(GitLabComment comment, boolean collapsed) {
        int position = comment.threadPosition();
        if (collapsed && position == GitLabComment.THREAD_FIRST) {
            // Only the first note is shown, so it's a complete card.
            position = GitLabComment.THREAD_NONE;
        }
        boolean reply = position == GitLabComment.THREAD_MIDDLE
                || position == GitLabComment.THREAD_LAST;
        mCard.setBackgroundResource(position == GitLabComment.THREAD_FIRST
                ? R.drawable.timeline_card_top
                : position == GitLabComment.THREAD_MIDDLE ? R.drawable.timeline_card_middle
                : position == GitLabComment.THREAD_LAST ? R.drawable.timeline_card_bottom
                : R.drawable.timeline_card);
        int gap = mContext.getResources().getDimensionPixelSize(R.dimen.timeline_row_gap);
        itemView.setPaddingRelative(itemView.getPaddingStart(),
                reply ? 0 : gap, itemView.getPaddingEnd(),
                position == GitLabComment.THREAD_FIRST || position == GitLabComment.THREAD_MIDDLE
                        ? 0 : gap);
        ivGravatar.setVisibility(reply ? View.INVISIBLE : View.VISIBLE);
        mReplyAvatar.setVisibility(reply ? View.VISIBLE : View.GONE);
        if (reply) {
            AvatarHandler.assignAvatar(mReplyAvatar, comment.user());
            mReplyAvatar.setTag(comment.user());
        }
    }

    @Nullable
    private String getString(TimelineItem.TimelineComment item) {
        String authorAssociation = item.comment().authorAssociation();
        if (authorAssociation == null) {
            return null;
        }
        switch (authorAssociation) {
            case "COLLABORATOR": return mContext.getString(R.string.collaborator);
            case "CONTRIBUTOR": return mContext.getString(R.string.contributor);
            case "FIRST_TIME_CONTRIBUTOR": return mContext.getString(R.string.first_time_contributor);
            case "FIRST_TIMER": return mContext.getString(R.string.first_timer);
            case "MEMBER": return mContext.getString(R.string.member);
            case "OWNER": return mContext.getString(R.string.owner);
            default: return null;
        }
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_menu:
                if (mReactionMenuHelper != null) {
                    mReactionMenuHelper.startLoadingIfNeeded();
                }
                mPopupMenu.show();
                break;
            case R.id.iv_gravatar:
            case R.id.iv_reply_avatar:
                openAuthor(mContext, (GitLabUser) v.getTag());
                break;
            case R.id.tv_extra: {
                GitLabUser user = (GitLabUser) v.getTag();
                mCallback.addText(StringUtils.formatMention(mContext, user));
                break;
            }
        }
    }

    @Override
    public boolean onMenuItemClick(MenuItem menuItem) {
        TimelineItem.TimelineComment comment = (TimelineItem.TimelineComment) ivMenu.getTag();
        if (mReactionMenuHelper != null && mReactionMenuHelper.onItemClick(menuItem)) {
            return true;
        }
        return mCallback.onMenItemClick(comment, menuItem);
    }

    @Override
    public Object getCacheKey() {
        return mBoundItem.comment().id();
    }

    public void updateReactions(GitLabReactions reactions) {
        if (mBoundItem != null) {
            mBoundItem.setReactions(reactions);
        }
        this.reactions.setReactions(reactions);
        this.reactions.refreshViewerStateFromCache();
        if (mReactionMenuHelper != null) {
            mReactionMenuHelper.updateMenuItems();
        }
    }

    @Override
    public boolean canAddReaction() {
        return mCallback.canAddReaction();
    }

    @Override
    public Single<List<GitLabReaction>> loadReactionDetails(ReactionBar.Item item, boolean bypassCache) {
        return mCallback.loadReactionDetails(mBoundItem, bypassCache);
    }

    @Override
    public Single<GitLabReaction> addReaction(ReactionBar.Item item, String content) {
        return mCallback.addReaction(mBoundItem, content);
    }

    @Override
    public Single<Boolean> deleteReaction(ReactionBar.Item item, long reactionId) {
        return mCallback.deleteReaction(mBoundItem, reactionId);
    }
}
