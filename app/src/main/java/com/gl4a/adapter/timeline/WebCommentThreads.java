package com.gl4a.adapter.timeline;

import android.content.Context;
import android.view.Menu;
import android.view.View;
import android.widget.PopupMenu;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabDiscussion;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabReactions;
import com.gl4a.model.TimelineItem;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.DiffComments;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.WebCommentCards;
import com.gl4a.widget.ReactionBar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;

/**
 * THE Discussion tab's comment cards in a web view, e.g. the diff viewer's line comments
 * (#392): drawn as cards in the page (WebCommentCards), they behave as the Discussion tab's
 * (CommentViewHolder in a TimelineItemAdapter) because every action goes to that same code:
 * <ul>
 * <li>the author's avatar and name open the profile (CommentViewHolder.openAuthor);</li>
 * <li>the ⋯ menu is the Discussion tab's (comment_menu, CommentViewHolder.bindMenu, with its
 * React submenu, CommentViewHolder.setUpReactMenu), its items handled by the Discussion tab's
 * code (TimelineItemAdapter's comment callback) and the screen's actions
 * (TimelineItemAdapter.OnCommentAction); Reply and Edit are left out until they can be done
 * here (#399), and "View in file", as the file is shown;</li>
 * <li>a reaction opens who reacted, the user's entry adding or removing theirs, and the React
 * button the menu of reactions (ReactionBar's own, with its shared details cache);</li>
 * <li>replies collapse and expand by the Discussion tab's rule and toggle
 * (CommentViewHolder.threadToggleText), and "Resolved … by …" is its line
 * (CommentViewHolder.resolvedText).</li>
 * </ul>
 * A tap on a comment itself opens nothing, as on the Discussion tab.
 */
public class WebCommentThreads implements ReactionBar.ReactionDetailsCache.Listener {
    /** The screen showing the page. */
    public interface Host {
        /** A view where the user last tapped, for a menu or list to show at. */
        View anchor();

        /** Runs a script in the shown page. */
        void runScript(String script);

        /** A comment's body as the page shows it. */
        String bodyHtml(GitLabComment comment);

        /** Whether the comment is the one the page was opened at, shown highlighted. */
        boolean isHighlighted(GitLabComment comment);
    }

    private final Context mContext;
    private final Host mHost;
    private final String mRepoOwner;
    private final TimelineItemAdapter mAdapter;
    private final CommentViewHolder.Callback mCallback;
    private final ReactionBar.ReactionDetailsCache mReactionCache;
    private final WebCommentCards.ReactionIcons mIcons;
    private WebCommentCards.Icons mCardIcons;

    // What the page shows: its notes by ID, its threads by key, and each line's threads
    private final Map<Long, NoteItem> mNotes = new HashMap<>();
    private final Map<String, List<NoteItem>> mThreads = new LinkedHashMap<>();
    private final Map<Integer, List<String>> mLineThreads = new HashMap<>();

    public WebCommentThreads(Context context, String repoOwner, String repoName,
            boolean isMergeRequest, TimelineItemAdapter.OnCommentAction actions, Host host) {
        mContext = context;
        mHost = host;
        mRepoOwner = repoOwner;
        // The Discussion tab's comment behaviour, for cards drawn elsewhere: none of its rows
        mAdapter = TimelineItemAdapter.withoutRows(context, repoOwner, repoName, isMergeRequest,
                actions);
        mCallback = mAdapter.commentCallback();
        mReactionCache = new ReactionBar.ReactionDetailsCache(this);
        mIcons = new WebCommentCards.ReactionIcons(context);
    }

    /** Whether the user's own comments offer Delete (TimelineItemAdapter's, #377). */
    public void setCommentsEditable(boolean editable) {
        mAdapter.setCommentsEditable(editable);
    }

    /**
     * Whether threads can be resolved here; not where the screen has no way to (a commit's
     * file view, whose threads GitLab doesn't resolve), whatever a note says (#392).
     */
    public void setThreadsResolvable(boolean resolvable) {
        mThreadsResolvable = resolvable;
    }

    private boolean mThreadsResolvable = true;

    /** Whether reactions can be added and removed here (TimelineItemAdapter's, #378). */
    public void setReactionsAllowed(boolean allowed) {
        mAdapter.setReactionsAllowed(allowed);
    }

    public void destroy() {
        mAdapter.destroy();
        mReactionCache.destroy();
    }

    /** A new page: its threads are drawn again ({@link #lineHtml}). */
    public void clearPage() {
        mNotes.clear();
        mThreads.clear();
        mLineThreads.clear();
    }

    /** Comments loaded anew (a refresh): who reacted is asked again when needed. */
    public void clearReactionDetails() {
        mReactionCache.clear();
    }

    /**
     * The cards of a line's comments ({@code lineComments}, DiffComments.byLine), thread by
     * thread, as the Discussion tab shows each thread: its state (GitLabDiscussion.applyThread)
     * from the notes on the line.
     */
    public String lineHtml(int line, List<GitLabComment> lineComments, String bodyClass) {
        StringBuilder html = new StringBuilder();
        List<String> keys = new ArrayList<>();
        for (List<GitLabComment> notes : DiffComments.threadsOf(lineComments)) {
            GitLabComment first = notes.get(0);
            String key = first.discussionId() != null
                    ? WebCommentCards.safe(first.discussionId()) : "n" + first.id();
            GitLabDiscussion.applyThread(first.discussionId(), false, notes);
            List<NoteItem> items = new ArrayList<>();
            for (GitLabComment note : notes) {
                NoteItem item = new NoteItem(new TimelineItem.TimelineComment(note), key);
                mNotes.put(note.id(), item);
                items.add(item);
                // The comment a link opened the page at is shown, its thread expanded, as
                // the Discussion tab expands it before scrolling to it
                if (first.discussionId() != null && mHost.isHighlighted(note)) {
                    mAdapter.expandThread(first.discussionId());
                }
            }
            mThreads.put(key, items);
            keys.add(key);
            html.append(WebCommentCards.thread(card(key, items, true), bodyClass, icons()));
        }
        mLineThreads.put(line, keys);
        return html.toString();
    }

    /** The marker at a commented line: its first commenter's avatar (DiffComments.marker). */
    public static String markerHtml(int line, List<GitLabComment> lineComments) {
        return DiffComments.marker(AvatarHandler.webAvatarUrl(lineComments.get(0).user()), line);
    }

    // ── What the page's taps do ──────────────────────────────────────────────

    /** The author's avatar or name: their profile, as on the Discussion tab. */
    public void onAuthor(long noteId) {
        NoteItem item = mNotes.get(noteId);
        if (item != null) {
            CommentViewHolder.openAuthor(mContext, item.item.getUser());
        }
    }

    /** ⋯: the Discussion tab's menu for the comment, shown at the tap. */
    @Nullable
    public PopupMenu onMenu(long noteId) {
        PopupMenu popup = menu(noteId);
        if (popup != null) popup.show();
        return popup;
    }

    /** The comment's ⋯ menu, as the Discussion tab's, without Reply and Edit (#399). */
    @VisibleForTesting
    @Nullable
    PopupMenu menu(long noteId) {
        NoteItem note = mNotes.get(noteId);
        if (note == null) return null;
        PopupMenu popup = new PopupMenu(mContext, mHost.anchor());
        popup.getMenuInflater().inflate(R.menu.comment_menu, popup.getMenu());
        ReactionBar.AddReactionMenuHelper reactMenu = CommentViewHolder.setUpReactMenu(
                mContext, popup, mCallback, note, note, mReactionCache);
        if (reactMenu != null) {
            // Who reacted, for the React submenu, asked as the Discussion tab's ⋯ asks it
            reactMenu.startLoadingIfNeeded();
        }
        CommentViewHolder.bindMenu(popup.getMenu(), note.item, mCallback, mRepoOwner,
                reactMenu != null);
        Menu menu = popup.getMenu();
        // Not yet here: replying and editing a comment on a line (#399)
        menu.findItem(R.id.reply).setVisible(false);
        menu.findItem(R.id.edit).setVisible(false);
        // The file is the one shown
        menu.findItem(R.id.view_in_file).setVisible(false);
        if (!mThreadsResolvable) {
            menu.findItem(R.id.resolve_thread).setVisible(false);
        }
        popup.setOnMenuItemClickListener(menuItem ->
                reactMenu != null && reactMenu.onItemClick(menuItem)
                        || mCallback.onMenItemClick(note.item, menuItem));
        return popup;
    }

    /** A reaction: who reacted with it, the user's own entry adding or removing theirs. */
    public void onReaction(long noteId, String content) {
        NoteItem note = mNotes.get(noteId);
        if (note == null || !note.canAddReaction() && !reactionsKnown(note)) return;
        ReactionBar.showReactionUsers(mContext, mHost.anchor(), content, note, note,
                mReactionCache);
    }

    /** The React button: the menu of reactions to add or remove. */
    public void onReact(long noteId) {
        NoteItem note = mNotes.get(noteId);
        if (note == null || !note.canAddReaction()) return;
        ReactionBar.addReactionPopup(mContext, mHost.anchor(), R.menu.reaction_menu, note,
                note, mReactionCache).show();
    }

    /** The toggle: the thread's replies collapsed or shown, as on the Discussion tab. */
    public void onToggle(String key) {
        List<NoteItem> thread = mThreads.get(key);
        if (thread == null) return;
        mCallback.toggleThread(thread.get(0).item);
        showThreadState(key);
    }

    /** A line's marker: its threads opened (their replies shown), and scrolled to. */
    public void onLine(int line) {
        List<String> keys = mLineThreads.get(line);
        if (keys == null || keys.isEmpty()) return;
        for (String key : keys) {
            List<NoteItem> thread = mThreads.get(key);
            GitLabComment first = thread.get(0).item.comment();
            if (first.discussionId() != null && isCollapsed(thread.get(0))) {
                mAdapter.expandThread(first.discussionId());
                showThreadState(key);
            }
        }
        mHost.runScript("window.scrollToElement&&scrollToElement('th"
                + WebCommentCards.safe(keys.get(0)) + "');");
    }

    // ── What changes on the page ─────────────────────────────────────────────

    @Override
    public void onReactionsUpdated(ReactionBar.Item item, GitLabReactions reactions) {
        NoteItem note = mNotes.get((Long) item.getCacheKey());
        if (note == null) return;
        note.item.setReactions(reactions);
        List<GitLabReaction> details = mReactionCache.getReactions(note);
        if (details != null) {
            note.item.comment().withViewerReactedContents(ReactionBar.viewerReacted(details));
        }
        WebCommentCards.Note card = new WebCommentCards.Note();
        card.id = note.item.comment().id();
        fillReactions(card, note.item.comment());
        mHost.runScript(WebCommentCards.setScript("rx" + card.id,
                WebCommentCards.reactions(card, icons())));
    }

    /**
     * The comments as GitLab now has them (after a thread was resolved, as the Discussion tab
     * loads them again): each shown note takes GitLab's resolved state, and its thread's
     * "Resolved … by …", toggle and collapsing follow.
     */
    public void onReloaded(List<? extends GitLabComment> comments) {
        Map<Long, GitLabComment> byId = new HashMap<>();
        for (GitLabComment comment : comments) byId.put(comment.id(), comment);
        for (Map.Entry<String, List<NoteItem>> thread : mThreads.entrySet()) {
            List<GitLabComment> notes = new ArrayList<>();
            for (NoteItem item : thread.getValue()) {
                GitLabComment shown = item.item.comment();
                GitLabComment now = byId.get(shown.id());
                if (now != null) {
                    shown.resolvable = now.resolvable;
                    shown.resolved = now.resolved;
                    shown.resolvedAt = now.resolvedAt;
                    shown.resolvedBy = now.resolvedBy;
                    shown.resolvedByPush = now.resolvedByPush;
                    // GitLab's word on resolving it, kept where the reload (REST) has none,
                    // so a thread the user may not resolve doesn't offer it again (#386)
                    if (now.userCanResolve != null) shown.userCanResolve = now.userCanResolve;
                }
                notes.add(shown);
            }
            GitLabDiscussion.applyThread(notes.get(0).discussionId(), false, notes);
            showThreadState(thread.getKey());
        }
    }

    /** A thread's resolved line, toggle and collapsing, as its state now is. */
    private void showThreadState(String key) {
        List<NoteItem> items = mThreads.get(key);
        WebCommentCards.Thread thread = card(key, items, false);
        WebCommentCards.Note first = thread.notes.get(0);
        mHost.runScript(WebCommentCards.setScript("nr" + first.id,
                first.resolved != null ? first.resolved : "")
                + WebCommentCards.setScript("tg" + key,
                        WebCommentCards.toggle(thread.toggle, icons()))
                + WebCommentCards.collapseScript(key, thread.collapsed));
    }

    // ── The cards ────────────────────────────────────────────────────────────

    private WebCommentCards.Thread card(String key, List<NoteItem> items, boolean bodies) {
        WebCommentCards.Thread thread = new WebCommentCards.Thread();
        thread.key = key;
        NoteItem firstItem = items.get(0);
        GitLabComment first = firstItem.item.comment();
        thread.collapsed = isCollapsed(firstItem);
        GitLabComment.ThreadSummary summary = first.threadSummary;
        if (first.threadPosition() == GitLabComment.THREAD_FIRST && summary != null) {
            WebCommentCards.Toggle toggle = new WebCommentCards.Toggle();
            toggle.text = CommentViewHolder.threadToggleText(mContext, summary,
                    thread.collapsed).toString();
            if (thread.collapsed) {
                for (com.gl4a.gitlab.model.GitLabUser author
                        : CommentViewHolder.toggleAvatars(summary)) {
                    toggle.avatarSrcs.add(AvatarHandler.webAvatarUrl(author));
                }
            }
            thread.toggle = toggle;
        }
        for (NoteItem item : items) {
            GitLabComment comment = item.item.comment();
            WebCommentCards.Note note = new WebCommentCards.Note();
            note.id = comment.id();
            note.avatarSrc = AvatarHandler.webAvatarUrl(comment.user());
            note.name = String.valueOf(CommentViewHolder.authorName(mContext, comment.user()));
            CharSequence time = StringUtils.formatRelativeTime(mContext,
                    comment.createdAtDate(), true);
            note.time = time != null ? time.toString() : null;
            CharSequence resolved = CommentViewHolder.resolvedText(mContext, comment);
            note.resolved = resolved != null ? resolved.toString() : null;
            if (bodies) {
                note.bodyHtml = mHost.bodyHtml(comment);
                if (mHost.isHighlighted(comment)) note.classes = "highlighted";
            }
            fillReactions(note, comment);
            thread.notes.add(note);
        }
        return thread;
    }

    /** The comment's reactions as its ReactionBar shows them, and its React button. */
    private void fillReactions(WebCommentCards.Note note, GitLabComment comment) {
        java.util.Set<String> own = comment.viewerReactedContents();
        for (ReactionBar.Chip chip : ReactionBar.shownChips(comment.reactions())) {
            boolean mine = own != null && own.contains(chip.content);
            note.reactions.add(new WebCommentCards.Reaction(chip.content,
                    mIcons.of(chip.icon, mine), chip.count, mine));
        }
        // As the ReactionBar shows its React button
        note.canReact = Gl4Application.get().isAuthorized() && mCallback.canAddReaction();
    }

    private boolean isCollapsed(NoteItem item) {
        // As CommentViewHolder.bind decides it
        return item.item.comment().threadPosition() != GitLabComment.THREAD_NONE
                && mCallback.isThreadCollapsed(item.item);
    }

    private boolean reactionsKnown(NoteItem note) {
        return mReactionCache.hasEntryFor(note);
    }

    private WebCommentCards.Icons icons() {
        if (mCardIcons == null) mCardIcons = WebCommentCards.Icons.of(mIcons);
        return mCardIcons;
    }

    @VisibleForTesting
    @Nullable
    TimelineItem.TimelineComment shown(long noteId) {
        NoteItem item = mNotes.get(noteId);
        return item != null ? item.item : null;
    }

    /**
     * A shown comment, for the shared reaction code (ReactionBar): it reacts through the
     * Discussion tab's comment callback, as CommentViewHolder does.
     */
    private final class NoteItem implements ReactionBar.Item, ReactionBar.Callback {
        final TimelineItem.TimelineComment item;
        final String threadKey;

        NoteItem(TimelineItem.TimelineComment item, String threadKey) {
            this.item = item;
            this.threadKey = threadKey;
        }

        @Override
        public Object getCacheKey() {
            return item.comment().id();
        }

        @Override
        public boolean canAddReaction() {
            return mCallback.canAddReaction();
        }

        @Override
        public Single<List<GitLabReaction>> loadReactionDetails(ReactionBar.Item ignored,
                boolean bypassCache) {
            return mCallback.loadReactionDetails(item, bypassCache);
        }

        @Override
        public Single<GitLabReaction> addReaction(ReactionBar.Item ignored, String content) {
            return mCallback.addReaction(item, content);
        }

        @Override
        public Single<Boolean> deleteReaction(ReactionBar.Item ignored, long reactionId) {
            return mCallback.deleteReaction(item, reactionId);
        }
    }
}
