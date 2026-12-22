package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.gitlab.model.GitLabComment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * THE way the diff viewer (DiffViewerActivity) shows the comments on a file's lines (#392), as
 * every other comment: where each one goes, and its HTML, GitLab's stored rendering where the
 * app has it (handed over by the screen that opened the file, else asked for the file's
 * comments alone, NoteReactionsLoader.loadStoredHtml), else the app's own rendering as before
 * (SuggestedChanges.localHtml). Plain Java, no Android.
 */
public final class DiffComments {
    private DiffComments() {
    }

    /** The intent extra the stored HTML of the file's comments is handed over in. */
    public static final String EXTRA_STORED_HTML = "comment_html";

    /** The class of a comment's content on the page, the scope of the comment look. */
    public static final String BODY_CLASS = "note-body";

    // ── Where a comment goes ─────────────────────────────────────────────────

    /**
     * The key of a line of the diff ({@code line} with its +, - or space), with its numbers in
     * the old and new file: "n" and its new number for an added or unchanged line, "o" and its
     * old number for a removed one, as GitLab places a comment (its position's new_line, or
     * old_line for a removed line); null for a hunk header or "\ No newline at end of file".
     */
    @Nullable
    public static String lineKey(String line, int oldLine, int newLine) {
        if (line.startsWith("@@") || line.startsWith("\\")) return null;
        if (line.startsWith("-")) return oldLine > 0 ? "o" + oldLine : null;
        return newLine > 0 ? "n" + newLine : null;
    }

    /**
     * The key of the line a comment is on ({@link #lineKey}): its position's new line, else its
     * old line; a comment on several lines is shown under the last, as on GitLab web. Null for a
     * comment that isn't on a line of the diff.
     */
    @Nullable
    public static String keyOf(GitLabComment comment) {
        GitLabComment.DiffPosition position = comment.diffPosition;
        if (position == null) return null;
        if (position.newLine != null && position.newLine > 0) return "n" + position.newLine;
        if (position.oldLine != null && position.oldLine > 0) return "o" + position.oldLine;
        return null;
    }

    /**
     * Whether a comment is on an older version of the changes than {@code latestHeadSha} (the
     * merge request's head): its position no longer maps to the latest version, and GitLab's
     * Changes tab doesn't show it (it stays in the Overview). Never without a head to compare.
     */
    public static boolean isOutdated(GitLabComment comment, @Nullable String latestHeadSha) {
        GitLabComment.DiffPosition position = comment.diffPosition;
        return latestHeadSha != null && !latestHeadSha.isEmpty() && position != null
                && position.headSha != null && !position.headSha.isEmpty()
                && !position.headSha.equals(latestHeadSha);
    }

    /** The comments on {@code path}, by the key of their line ({@link #keyOf}), in order. */
    public static Map<String, List<GitLabComment>> byLine(
            List<? extends GitLabComment> comments, @Nullable String path) {
        return byLine(comments, path, null);
    }

    /**
     * {@link #byLine(List, String)}, only those the file view shows ({@link
     * #isShownInFileView}): without system notes, nor the comments on an older version than
     * {@code latestHeadSha} ({@link #isOutdated}), as GitLab's Changes tab.
     */
    public static Map<String, List<GitLabComment>> byLine(
            List<? extends GitLabComment> comments, @Nullable String path,
            @Nullable String latestHeadSha) {
        Map<String, List<GitLabComment>> byLine = new HashMap<>();
        for (GitLabComment comment : comments) {
            if (!equals(comment.path(), path)) continue;
            // The one rule the Files tab's counts use too, so it shows what they count: not
            // system notes, nor those on an older version (#392)
            if (!isShownInFileView(comment, latestHeadSha)) continue;
            String key = keyOf(comment);
            List<GitLabComment> onLine = byLine.get(key);
            if (onLine == null) {
                onLine = new ArrayList<>();
                byLine.put(key, onLine);
            }
            onLine.add(comment);
        }
        for (Map.Entry<String, List<GitLabComment>> entry : byLine.entrySet()) {
            entry.setValue(byThread(entry.getValue()));
        }
        return byLine;
    }

    /**
     * A line's comments thread by thread, as GitLab shows them: each thread's notes together,
     * in the order the threads first appear; a note not known to be in a thread stays where it
     * is. The lists handed over are already in that order.
     */
    static List<GitLabComment> byThread(List<GitLabComment> comments) {
        Map<String, List<GitLabComment>> threads = new java.util.LinkedHashMap<>();
        for (GitLabComment comment : comments) {
            String thread = comment.discussionId() != null
                    ? "d" + comment.discussionId() : "n" + comment.id();
            List<GitLabComment> notes = threads.get(thread);
            if (notes == null) {
                notes = new ArrayList<>();
                threads.put(thread, notes);
            }
            notes.add(comment);
        }
        List<GitLabComment> ordered = new ArrayList<>(comments.size());
        for (List<GitLabComment> notes : threads.values()) ordered.addAll(notes);
        return ordered;
    }

    /**
     * A line's comments ({@link #byLine}, already thread by thread) as their threads: each
     * thread's notes in one list, shown in one card as on the Discussion tab (#392); a note
     * not known to be in a thread is a thread of its own.
     */
    public static List<List<GitLabComment>> threadsOf(List<GitLabComment> lineComments) {
        List<List<GitLabComment>> threads = new ArrayList<>();
        String current = null;
        for (GitLabComment comment : lineComments) {
            String thread = comment.discussionId();
            if (thread == null || !thread.equals(current) || threads.isEmpty()) {
                threads.add(new ArrayList<>());
            }
            threads.get(threads.size() - 1).add(comment);
            current = thread;
        }
        return threads;
    }

    /**
     * Whether the file view shows {@code comment} where it is: on a line of the diff
     * ({@link #keyOf}), not a system note, and not on an older version of the changes than
     * {@code latestHeadSha} ({@link #isOutdated}), from GitLab's own fields. The one rule for
     * what the file view shows ({@link #byLine}) and what the Files tab's comment counts count
     * (#392).
     */
    public static boolean isShownInFileView(GitLabComment comment,
            @Nullable String latestHeadSha) {
        return keyOf(comment) != null && !comment.isSystemNote()
                && !isOutdated(comment, latestHeadSha);
    }

    /** The comments the file view shows ({@link #isShownInFileView}), in order; none for null. */
    public static List<GitLabComment> shownInFileView(
            @Nullable List<? extends GitLabComment> comments, @Nullable String latestHeadSha) {
        List<GitLabComment> shown = new ArrayList<>();
        if (comments == null) return shown;
        for (GitLabComment comment : comments) {
            if (isShownInFileView(comment, latestHeadSha)) shown.add(comment);
        }
        return shown;
    }

    // ── Their reactions ──────────────────────────────────────────────────────

    /** The intent extra the reactions of the file's comments are handed over in (#392). */
    public static final String EXTRA_REACTIONS = "comment_reactions";

    /**
     * The reactions the screen opening the file view has loaded for {@code comments}, by note
     * ID, to hand over with them, as a comment's reactions don't go with it (#392): the
     * counts in GitLabReactions' order (👍 👎 laugh hooray heart confused rocket eyes), then
     * the viewer's own as bits in that order (-1: not known). Only those on {@code path}
     * with reactions, as {@link #storedHtmlOf}.
     */
    public static HashMap<Long, int[]> reactionsOf(
            @Nullable List<? extends GitLabComment> comments, @Nullable String path) {
        HashMap<Long, int[]> reactions = new HashMap<>();
        if (comments == null) return reactions;
        for (GitLabComment comment : comments) {
            com.gl4a.gitlab.model.GitLabReactions r = comment.reactions();
            if (comment.id() <= 0 || r == null || r.totalCount() <= 0
                    || !equals(comment.path(), path)) {
                continue;
            }
            int own = -1;
            java.util.Set<String> viewer = comment.viewerReactedContents();
            if (viewer != null) {
                own = 0;
                for (int i = 0; i < REACTION_CONTENTS.length; i++) {
                    if (viewer.contains(REACTION_CONTENTS[i])) own |= 1 << i;
                }
            }
            reactions.put(comment.id(), new int[] { r.plusOne(), r.minusOne(), r.laugh(),
                    r.hooray(), r.heart(), r.confused(), r.rocket(), r.eyes(), own });
        }
        return reactions;
    }

    /** Gives each comment with an entry ({@link #reactionsOf}) its reactions. */
    public static void applyReactions(List<? extends GitLabComment> comments,
            @Nullable Map<Long, int[]> reactions) {
        if (reactions == null || reactions.isEmpty()) return;
        for (GitLabComment comment : comments) {
            int[] r = reactions.get(comment.id());
            if (r == null || r.length < 9 || comment.reactions() != null) continue;
            comment.withReactions(com.gl4a.gitlab.model.GitLabReactions.builder()
                    .plusOne(r[0]).minusOne(r[1]).laugh(r[2]).hooray(r[3]).heart(r[4])
                    .confused(r[5]).rocket(r[6]).eyes(r[7]).build());
            if (r[8] >= 0) {
                java.util.Set<String> own = new java.util.HashSet<>();
                for (int i = 0; i < REACTION_CONTENTS.length; i++) {
                    if ((r[8] & (1 << i)) != 0) own.add(REACTION_CONTENTS[i]);
                }
                comment.withViewerReactedContents(own);
            }
        }
    }

    // The reactions' contents in the order reactionsOf keeps their counts
    private static final String[] REACTION_CONTENTS = {
            com.gl4a.gitlab.model.GitLabReaction.CONTENT_PLUS_ONE,
            com.gl4a.gitlab.model.GitLabReaction.CONTENT_MINUS_ONE,
            com.gl4a.gitlab.model.GitLabReaction.CONTENT_LAUGH,
            com.gl4a.gitlab.model.GitLabReaction.CONTENT_HOORAY,
            com.gl4a.gitlab.model.GitLabReaction.CONTENT_HEART,
            com.gl4a.gitlab.model.GitLabReaction.CONTENT_CONFUSED,
            com.gl4a.gitlab.model.GitLabReaction.CONTENT_ROCKET,
            com.gl4a.gitlab.model.GitLabReaction.CONTENT_EYES
    };

    // ── Their stored HTML ────────────────────────────────────────────────────

    /**
     * The stored HTML of the comments on {@code path} that have it, by note ID, to hand over
     * to the diff viewer, so it needn't ask GitLab again (#392).
     */
    public static HashMap<Long, String> storedHtmlOf(
            @Nullable List<? extends GitLabComment> comments, @Nullable String path) {
        HashMap<Long, String> html = new HashMap<>();
        if (comments == null) return html;
        for (GitLabComment comment : comments) {
            if (comment.id() > 0 && comment.storedHtml() != null
                    && comment.diffPosition != null && equals(comment.path(), path)) {
                html.put(comment.id(), comment.storedHtml());
            }
        }
        return html;
    }

    /** Gives each comment with an entry its stored HTML. */
    public static void applyStoredHtml(List<? extends GitLabComment> comments,
            @Nullable Map<Long, String> html) {
        if (html == null || html.isEmpty()) return;
        for (GitLabComment comment : comments) {
            String stored = html.get(comment.id());
            if (stored != null) comment.withStoredHtml(stored);
        }
    }

    /**
     * The IDs of the comments on {@code path} on a line of the diff that have no stored HTML
     * yet: the ones to ask GitLab for.
     */
    public static List<Long> withoutStoredHtml(List<? extends GitLabComment> comments,
            @Nullable String path) {
        return withoutStoredHtml(comments, path, null);
    }

    /** {@link #withoutStoredHtml(List, String)}, leaving out those not shown (outdated). */
    public static List<Long> withoutStoredHtml(List<? extends GitLabComment> comments,
            @Nullable String path, @Nullable String latestHeadSha) {
        List<Long> ids = new ArrayList<>();
        for (GitLabComment comment : comments) {
            if (comment.id() > 0 && comment.storedHtml() == null && keyOf(comment) != null
                    && equals(comment.path(), path)
                    && !isOutdated(comment, latestHeadSha)) {
                ids.add(comment.id());
            }
        }
        return ids;
    }

    /**
     * A comment's stored HTML ready for the diff viewer's page, as on every web view of GitLab
     * content: its pictures at their own addresses, loaded as they come near the view
     * ({@code lazy}), relative links and pictures on the account's {@code server}, and videos
     * as the app's tile (HtmlAddresses, #378). The page adds the loading near the view
     * (HtmlAddresses.withNearViewLoading) once, for all its comments.
     */
    public static String pageHtml(String storedHtml, @Nullable String server) {
        String html = HtmlAddresses.withImageSources(storedHtml, true);
        html = HtmlAddresses.absolute(html, server != null ? server + "/" : null);
        html = HtmlAddresses.withVideoTiles(html, true);
        // A wide table scrolls sideways in its box instead of being cut off, as in every
        // web view of GitLab content
        return HtmlAddresses.withScrollingTables(html);
    }

    /**
     * The page's style for its comments: the diff's own parts (a {@code pre} for its lines,
     * across the width of its widest line, as one {@code pre} was) around each comment, and
     * each thread's card (WebCommentCards, #392) as wide as the screen, kept in view when the
     * diff is scrolled sideways; within
     * the comment the shared look of GitLab content ({@code commentCss}, the scoped
     * MarkdownStyle.webViewCss), with the diff page's own rules for its {@code pre} undone.
     */
    public static String pageCss(String commentCss) {
        String body = "." + BODY_CLASS;
        return ".diff-file{display:table;min-width:100%;margin:1em 0}"
                + ".diff-file>pre{display:block;margin:0}"
                // A margin on the left for the commented lines' markers ({@link #marker})
                + ".diff-file>pre>div{position:relative;margin-left:" + MARKER_MARGIN + "px}"
                + ".line-marker{position:absolute;left:-" + (MARKER_SIZE + 3) + "px;top:0"
                + ";width:" + MARKER_SIZE + "px!important;height:" + MARKER_SIZE
                + "px!important;border-radius:50%}"
                + ".diff-file>." + WebCommentCards.THREAD_CLASS
                + "{position:sticky;left:6px;box-sizing:border-box"
                + ";width:calc(100vw - 12px);margin:3px 6px}"
                + commentCss
                + body + "{line-height:normal;white-space:normal}"
                + body + ">:last-child{margin-bottom:0}"
                + body + " pre{display:block;min-width:0}"
                + body + " pre>div{margin-left:0;margin-right:0}";
    }

    // The marker's size, and the left margin of the page's lines that makes room for it
    static final int MARKER_SIZE = 16;
    static final int MARKER_MARGIN = 24;

    /**
     * The marker at a commented line's start, in the page's left margin, as on GitLab web
     * (#392): the first commenter's avatar ({@code avatarSrc}, AvatarHandler.webAvatarUrl);
     * a tap on it goes to the app (WebCommentCards.BRIDGE's line), which opens the line's
     * threads and scrolls to them, not the line's own menu.
     */
    public static String marker(String avatarSrc, int line) {
        return "<img class=\"line-marker\" src=\"" + WebCommentCards.escape(avatarSrc)
                + "\" alt=\"\" onclick=\"" + WebCommentCards.call("line", line) + "\">";
    }

    private static boolean equals(@Nullable String a, @Nullable String b) {
        return a == null ? b == null : a.equals(b);
    }
}
