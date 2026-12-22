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
package com.gl4a.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.fragment.ConfirmationDialogFragment;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.DiffComments;
import com.gl4a.utils.FileUtils;
import com.gl4a.utils.HtmlUtils;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

import io.reactivex.Single;
import retrofit2.Response;

/**
 * Base diff viewer activity. The generic type C is the comment type used for diff annotations.
 * For GitLab, both commit diffs and MR diffs use {@link GitLabComment}.
 */
public abstract class DiffViewerActivity<C extends GitLabComment> extends WebViewerActivity
        implements ConfirmationDialogFragment.Callback {

    protected static <C extends GitLabComment> Intent fillInIntent(Intent baseIntent,
            String repoOwner, String repoName, String commitSha, String path, String diff,
            List<C> comments, int initialLine, int highlightStartLine, int highlightEndLine,
            boolean highlightisRight, IntentUtils.InitialCommentMarker initialComment) {
        Intent intent = baseIntent.putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("sha", commitSha)
                .putExtra("path", path)
                .putExtra("diff", diff)
                .putExtra("initial_line", initialLine)
                .putExtra("highlight_start", highlightStartLine)
                .putExtra("highlight_end", highlightEndLine)
                .putExtra("highlight_right", highlightisRight)
                .putExtra("initial_comment", initialComment);
        if (comments != null) {
            IntentUtils.putCompressedExtra(intent, "comments", comments);
            // Their reactions the opening screen loaded, which don't go with them, so the
            // cards show them without asking (#392)
            HashMap<Long, int[]> reactions = DiffComments.reactionsOf(comments, path);
            if (!reactions.isEmpty()) {
                IntentUtils.putCompressedExtra(intent, DiffComments.EXTRA_REACTIONS, reactions);
            }
        }
        return intent;
    }

    private static final String COMMENT_ADD_URI_FORMAT =
            "comment://add?position=%d&l=%d&r=%d&isRightLine=%b";

    protected final ActivityResultLauncher<Intent> mEditLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(() -> refresh())
    );

    private static final int ID_LOADER_COMMENTS = 0;

    protected String mRepoOwner;
    protected String mRepoName;
    protected String mPath;
    protected String mSha;
    private int mInitialLine;
    private int mHighlightStartLine;
    private int mHighlightEndLine;
    private boolean mHighlightIsRight;
    private IntentUtils.InitialCommentMarker mInitialComment;

    private String mDiff;
    private String[] mDiffLines;
    // The file's comments by the line they're on (DiffComments.lineKey, #392)
    private Map<String, List<GitLabComment>> mCommentsByLine = new HashMap<>();
    // The comments' cards, behaving as the Discussion tab's (#392)
    private com.gl4a.adapter.timeline.WebCommentThreads mThreads;
    // Where the page was scrolled to, kept when it's drawn again after a deletion (CSS px)
    private int mRestoreScrollY = -1;

    private static final int MENU_ITEM_VIEW = 10;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mThreads = new com.gl4a.adapter.timeline.WebCommentThreads(this, mRepoOwner, mRepoName,
                isMergeRequest(), new CommentActions(), new ThreadsHost());
        // The user's Delete where the app can do it; reactions where it can add them (#392)
        mThreads.setCommentsEditable(canEditComments());
        mThreads.setReactionsAllowed(canReactToComments());
        mThreads.setThreadsResolvable(canResolveThreads());
        // Before the page loads: the web view offers it only from the next load
        addPageInterface(new NotesBridge(), com.gl4a.utils.WebCommentCards.BRIDGE);
        loadComments(true, false);
    }

    @Override
    protected void onDestroy() {
        if (mThreads != null) mThreads.destroy();
        super.onDestroy();
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return FileUtils.getFileName(mPath);
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's display name for the project, as on its own screen (#157)
        return com.gl4a.utils.ProjectTitles.project(this, mRepoOwner, mRepoName);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mRepoOwner = extras.getString("owner");
        mRepoName = extras.getString("repo");
        mPath = extras.getString("path");
        mSha = extras.getString("sha");
        mDiff = extras.getString("diff");
        mInitialLine = extras.getInt("initial_line", -1);
        mHighlightStartLine = extras.getInt("highlight_start", -1);
        mHighlightEndLine = extras.getInt("highlight_end", -1);
        mHighlightIsRight = extras.getBoolean("highlight_right", false);
        mInitialComment = extras.getParcelable("initial_comment");
        extras.remove("initial_comment");
    }

    @Override
    protected boolean canSwipeToRefresh() {
        return !getIntent().hasExtra("comments");
    }

    @Override
    public void onRefresh() {
        setContentShown(false);
        loadComments(true, true);
        super.onRefresh();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.file_viewer_menu, menu);

        String viewAtTitle = getString(R.string.object_view_file_at, com.gl4a.utils.CommitIds.shortId(mSha));
        menu.add(0, MENU_ITEM_VIEW, Menu.NONE, viewAtTitle)
                .setShowAsActionFlags(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.removeItem(R.id.download);

        return super.onCreateOptionsMenu(menu);
    }

    @Override
    protected String generateHtml(String cssTheme, boolean addTitleHeader) {
        StringBuilder content = new StringBuilder();
        boolean authorized = Gl4Application.get().isAuthorized();
        String title = addTitleHeader ? getDocumentTitle() : null;

        mDiffLines = mDiff != null ? mDiff.split("\n") : new String[0];

        // Each line's class and its numbers in the old and new file, as before; and the
        // comments on it, by the line GitLab gives them (#392)
        int count = mDiffLines.length;
        String[] cssClasses = new String[count];
        int[] leftPositions = new int[count];
        int[] rightPositions = new int[count];
        List<List<GitLabComment>> lineComments = new ArrayList<>(count);
        boolean hasComments = false;

        int highlightStartLine = -1, highlightEndLine = -1;
        int leftDiffPosition = -1, rightDiffPosition = -1;

        for (int i = 0; i < count; i++) {
            String line = mDiffLines[i];
            String cssClass = null;
            if (line.startsWith("@@")) {
                int[] lineNumbers = StringUtils.extractDiffHunkLineNumbers(line);
                if (lineNumbers != null) {
                    leftDiffPosition = lineNumbers[0];
                    rightDiffPosition = lineNumbers[1];
                }
                cssClass = "change";
            } else if (line.startsWith("+")) {
                ++rightDiffPosition;
                cssClass = "add";
            } else if (line.startsWith("-")) {
                ++leftDiffPosition;
                cssClass = "remove";
            } else {
                ++leftDiffPosition;
                ++rightDiffPosition;
            }

            int pos = mHighlightIsRight ? rightDiffPosition : leftDiffPosition;
            if (pos != -1 && pos == mHighlightStartLine && highlightStartLine == -1) {
                highlightStartLine = i;
            }
            if (pos != -1 && pos == mHighlightEndLine && highlightEndLine == -1) {
                highlightEndLine = i;
            }

            cssClasses[i] = cssClass;
            leftPositions[i] = leftDiffPosition;
            rightPositions[i] = rightDiffPosition;
            String key = DiffComments.lineKey(line, leftDiffPosition, rightDiffPosition);
            List<GitLabComment> comments = key != null ? mCommentsByLine.get(key) : null;
            lineComments.add(comments);
            hasComments |= comments != null;
        }

        content.append("<html><head><title>");
        if (title != null) {
            content.append(title);
        }
        content.append("</title>");
        if (hasComments) {
            // Pictures from other servers asked without the page's address, as in every web
            // view of GitLab content (MarkdownStyle.webViewPage, #378); a page without
            // comments loads nothing from anywhere, and stays as it was (#392)
            content.append("<meta name=\"referrer\" content=\"no-referrer\">");
        }
        HtmlUtils.writeCssInclude(content, "diff", cssTheme);
        // Added and removed lines in the theme's diff colours, as every diff in the app (#274)
        com.gl4a.utils.MarkdownStyle style = com.gl4a.utils.MarkdownStyle.of(this);
        content.append("<style>").append(style.diffViewCss())
                // Suggested changes in comments, as in the merge request's Overview (#368)
                .append(style.suggestionPageCss());
        if (hasComments) {
            // The comments in the app's comment look, outside the diff's lines (#392)
            content.append(DiffComments.pageCss(
                    style.webViewCssWithin("." + DiffComments.BODY_CLASS)))
                    // Each thread in the Discussion tab's card (#392)
                    .append(com.gl4a.utils.WebCommentCards.css(
                            com.gl4a.utils.WebCommentCards.Style.of(this, style)));
        }
        content.append("</style>");
        HtmlUtils.writeScriptInclude(content, "codeutils");
        content.append("</head><body");

        int highlightInsertPos = content.length();
        content.append(">");
        if (title != null) {
            content.append("<h2>").append(title).append("</h2>");
        }
        // With comments, the diff's lines in parts around them, as wide as one (#392)
        content.append(hasComments ? "<div class=\"diff-file\"><pre>" : "<pre>");

        String server = hasComments ? com.gl4a.utils.ScreenAccount.serverOf(this) : null;
        if (hasComments) {
            mThreads.clearPage();
        }
        for (int i = 0; i < count; i++) {
            String line = mDiffLines[i];
            String cssClass = cssClasses[i];
            leftDiffPosition = leftPositions[i];
            rightDiffPosition = rightPositions[i];

            content.append("<div id=\"line").append(i).append("\"");
            if (cssClass != null) {
                content.append("class=\"").append(cssClass).append("\"");
            }
            if (authorized) {
                String uri = String.format(Locale.US, COMMENT_ADD_URI_FORMAT,
                        i, leftDiffPosition, rightDiffPosition, line.startsWith("+"));
                content.append(" onclick=\"javascript:location.href='");
                content.append(uri).append("'\"");
            }
            content.append(">");
            List<GitLabComment> comments = lineComments.get(i);
            if (comments != null) {
                // The first commenter's avatar in the margin, as on GitLab web (#392)
                content.append(com.gl4a.adapter.timeline.WebCommentThreads.markerHtml(i,
                        comments));
            }
            content.append(TextUtils.htmlEncode(line)).append("</div>");

            if (comments != null) {
                // Outside the diff's pre: not in its fixed-width font, nor as wide as its
                // longest line (#392)
                content.append("</pre>");
                // Each thread in the Discussion tab's card, behaving as it does (#392)
                content.append(mThreads.lineHtml(i, comments, DiffComments.BODY_CLASS));
                content.append("<pre>");
            }
        }

        if (mRestoreScrollY >= 0 && !PRINT_CSS_THEME.equals(cssTheme)) {
            // Drawn again after a comment was deleted: where it was (#392)
            content.insert(highlightInsertPos, " onload='window.scrollTo(0,"
                    + mRestoreScrollY + ")'");
            mRestoreScrollY = -1;
        } else if (mInitialLine > 0) {
            content.insert(highlightInsertPos, " onload='scrollToElement(\"line"
                    + mInitialLine + "\")' onresize='scrollToHighlight();'");
        } else if (mInitialComment != null) {
            content.insert(highlightInsertPos, " onload='scrollToElement(\"comment"
                    + mInitialComment.commentId + "\")' onresize='scrollToHighlight();'");
        } else if (highlightStartLine != -1 && highlightEndLine != -1) {
            content.insert(highlightInsertPos, " onload='highlightDiffLines("
                    + highlightStartLine + "," + highlightEndLine
                    + ")' onresize='scrollToHighlight();'");
        }

        if (!hasComments) {
            content.append("</pre></body></html>");
            return content.toString();
        }
        content.append("</pre></div>");
        // Pictures sized as in a posted comment, "#x" links to their heading, and pictures
        // and video tiles loaded as they come near the view, as every web view of GitLab
        // content (#378)
        content.append("<script>").append(com.gl4a.utils.MarkdownStyle.IMAGE_SIZE_SCRIPT)
                .append(com.gl4a.utils.HeadingAnchors.LINK_SCRIPT)
                // What the app changes a card's parts with (#392)
                .append(com.gl4a.utils.WebCommentCards.SCRIPT).append("</script>");
        return com.gl4a.utils.HtmlAddresses.withNearViewLoading(content.toString(), server)
                + "</body></html>";
    }

    /**
     * A comment's body as its card shows it: GitLab's stored HTML, as the Overview and
     * Comments tab show it (#392), its suggested changes as GitLab web shows them (#368);
     * otherwise the app's own rendering as before.
     */
    private String commentBodyHtml(GitLabComment comment) {
        String stored = comment.storedHtml();
        return stored != null
                ? DiffComments.pageHtml(stored, com.gl4a.utils.ScreenAccount.serverOf(this))
                : com.gl4a.utils.SuggestedChanges.localHtml(comment);
    }

    @Override
    protected String getDocumentTitle() {
        return getString(R.string.diff_print_document_title,
                FileUtils.getFileName(mPath), com.gl4a.utils.CommitIds.shortId(mSha), mRepoOwner, mRepoName);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        Uri url = createUrl("", 0L);

        switch (item.getItemId()) {
            case R.id.browser:
                IntentUtils.launchBrowser(this, url);
                return true;
            case R.id.share:
                IntentUtils.share(this, getString(R.string.share_commit_subject,
                        com.gl4a.utils.CommitIds.shortId(mSha), mRepoOwner + "/" + mRepoName), url);
                return true;
            case MENU_ITEM_VIEW:
                startActivity(FileViewerActivity.makeIntent(this, mRepoOwner, mRepoName, mSha, mPath));
                return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onConfirmed(String tag, Parcelable data) {
        long id = ((Bundle) data).getLong("id");
        deleteComment(id);
    }

    /**
     * The line's own menu (commit_comment_actions): Share. Never a comment's actions, which
     * are on its card's ⋯ as on the Discussion tab, and no "Add comment" until the app can
     * add one here (#399, #392).
     */
    static void prepareLineMenu(Menu menu) {
        menu.removeItem(R.id.reply);
        menu.removeItem(R.id.add_comment);
        menu.removeItem(R.id.react);
        menu.removeItem(R.id.edit);
        menu.removeItem(R.id.delete);
    }

    private void addCommentsToMap(List<C> comments) {
        // By the line GitLab gives each one (its new or old line number), not by the line's
        // place in the diff, so each shows under its own line (#392)
        // Not those on an older version of the changes, as GitLab's Changes tab
        mCommentsByLine = DiffComments.byLine(comments, mPath, latestHeadSha());
    }

    @Override
    protected void handleUrlLoad(Uri uri) {
        if (!uri.getScheme().equals("comment")) {
            super.handleUrlLoad(uri);
            return;
        }

        // A line's own menu; a comment's card opens none (#392)
        int line = Integer.parseInt(uri.getQueryParameter("position"));
        int leftLine = Integer.parseInt(uri.getQueryParameter("l"));
        int rightLine = Integer.parseInt(uri.getQueryParameter("r"));
        boolean isRightLine = Boolean.parseBoolean(uri.getQueryParameter("isRightLine"));

        LineActionPopup p = new LineActionPopup(leftLine, rightLine,
                mLastTouchDown.x, mLastTouchDown.y, isRightLine);
        p.show();
    }

    private void refresh() {
        getIntent().removeExtra("comments");
        // The handed-over stored HTML goes with them: the comments are asked anew (#392)
        getIntent().removeExtra(DiffComments.EXTRA_STORED_HTML);
        getIntent().removeExtra(DiffComments.EXTRA_REACTIONS);
        setResult(RESULT_OK);
        mThreads.clearReactionDetails();
        loadComments(false, true);
        setContentShown(false);
    }

    protected abstract Single<List<C>> getCommentsSingle(boolean bypassCache);
    protected abstract void openCommentDialog(long id, long replyToId, String line,
            int position, int leftLine, int rightLine, GitLabComment commitComment);
    protected abstract Single<Response<Void>> deleteCommentSingle(long id);

    /**
     * Whether the comments' threads can be resolved here ({@link #resolveThreadSingle}); not by
     * default, e.g. a commit's (#392).
     */
    protected boolean canResolveThreads() {
        return false;
    }

    /** Whether the file is a merge request's (its comments' cards, #392). */
    protected boolean isMergeRequest() {
        return false;
    }

    /**
     * Whether reactions on the comments can be added and removed here, through the requests
     * the Discussion tab makes ({@link #addCommentReaction}); not by default (#392).
     */
    protected boolean canReactToComments() {
        return false;
    }

    /** Who reacted to the comment, as the Discussion tab asks it (#392). */
    protected Single<List<com.gl4a.gitlab.model.GitLabReaction>> loadCommentReactions(
            GitLabComment comment, boolean bypassCache) {
        return Single.error(new UnsupportedOperationException("No reactions here"));
    }

    /** Adds the user's reaction to the comment, as the Discussion tab does (#392). */
    protected Single<com.gl4a.gitlab.model.GitLabReaction> addCommentReaction(
            GitLabComment comment, String content) {
        return Single.error(new UnsupportedOperationException("No reactions here"));
    }

    /** Removes the user's reaction from the comment, as the Discussion tab does (#392). */
    protected Single<Boolean> removeCommentReaction(GitLabComment comment, long reactionId) {
        return Single.error(new UnsupportedOperationException("No reactions here"));
    }

    /**
     * Resolves or unresolves a thread, as the Discussion tab does (#392); only offered on a
     * resolvable thread (CommentViewHolder.bindMenu).
     */
    protected Single<Boolean> resolveThreadSingle(String discussionId, boolean resolve) {
        return Single.error(new UnsupportedOperationException("No threads to resolve here"));
    }

    /**
     * The file's comments as GitLab now has them, after a thread was resolved, as the
     * Discussion tab loads them again: only their threads, nothing else asked for (#392).
     */
    protected Single<List<C>> reloadThreadsSingle() {
        return getCommentsSingle(true);
    }

    /**
     * Whether the author's Delete is offered on a comment's ⋯ (Edit waits for #399); not where
     * the app can't do it yet (a commit's line comments, #392).
     */
    protected boolean canEditComments() {
        return true;
    }

    /**
     * The head of the latest version of the changes, where comments on older versions are
     * hidden as GitLab's Changes tab hides them (a merge request's, #392); null: all shown.
     */
    @Nullable
    protected String latestHeadSha() {
        return null;
    }

    protected abstract Uri createUrl(String lineId, long replyId);

    private String createLineLinkId(int line, boolean isRight) {
        return (isRight ? "R" : "L") + line;
    }

    private void deleteComment(long id) {
        deleteCommentSingle(id)
                .map(ApiHelpers::mapToBooleanOrThrowOnFailure)
                .compose(RxUtils.wrapForBackgroundTask(this, R.string.deleting_msg,
                        getString(R.string.error_delete_commit_comment)))
                .subscribe(result -> onCommentDeleted(id),
                        error -> handleActionFailure("Comment deletion failed", error));
    }

    /**
     * A comment deleted: gone from its thread, which is drawn again as it now is, the page
     * kept where it was; nothing more is asked of GitLab (#392). The screen that opened the
     * file loads its comments again (RESULT_OK), as before.
     */
    private void onCommentDeleted(long id) {
        if (isFinishing()) return;
        setResult(RESULT_OK);
        for (java.util.Iterator<Map.Entry<String, List<GitLabComment>>> it =
                mCommentsByLine.entrySet().iterator(); it.hasNext(); ) {
            List<GitLabComment> onLine = it.next().getValue();
            for (int i = onLine.size() - 1; i >= 0; i--) {
                if (onLine.get(i).id() == id) onLine.remove(i);
            }
            if (onLine.isEmpty()) it.remove();
        }
        runPageScript("window.scrollY", value -> {
            if (isFinishing()) return;
            try {
                mRestoreScrollY = Math.max(0, Math.round(Float.parseFloat(value)));
            } catch (NumberFormatException e) {
                mRestoreScrollY = -1;
            }
            onDataReady();
        });
    }

    /** After a thread was resolved: the threads as GitLab now has them (#392). */
    private void reloadThreads() {
        reloadThreadsSingle()
                .compose(RxUtils::doInBackground)
                .subscribe(comments -> {
                    if (isFinishing()) return;
                    setResult(RESULT_OK);
                    mThreads.onReloaded(comments);
                }, error -> handleActionFailure("Loading the threads failed", error));
    }

    /**
     * The comments handed over in the intent, made complete for this file where the screen
     * that opened it couldn't (#392); as they are by default.
     */
    protected Single<List<C>> completeHandedOver(List<C> comments) {
        return Single.just(comments);
    }

    /**
     * The comments, with GitLab's stored HTML for this file's that have none yet (#392): one
     * request for them all (NoteReactionsLoader.loadStoredHtml), none when every one has it,
     * and their suggested changes as in the Overview (#368). Any GitLab didn't give is shown
     * as before.
     */
    private Single<List<C>> withStoredHtml(List<C> comments) {
        List<Long> missing = DiffComments.withoutStoredHtml(comments, mPath, latestHeadSha());
        if (missing.isEmpty()) {
            return Single.just(comments);
        }
        return com.gl4a.utils.NoteReactionsLoader.loadStoredHtml(missing)
                .flatMap(html -> {
                    List<GitLabComment> fetched = new ArrayList<>();
                    for (C comment : comments) {
                        String stored = html.get(comment.id());
                        if (stored != null && comment.storedHtml() == null) {
                            comment.withStoredHtml(stored);
                            fetched.add(comment);
                        }
                    }
                    return com.gl4a.utils.SuggestedChanges.apply(fetched)
                            .map(ignored -> comments);
                });
    }

    /**
     * Hands the stored HTML of the file's comments to the diff viewer with its intent, from
     * the screen opening it (the merge request's Overview, a commit's Comments tab), so it
     * needn't ask GitLab for it again (#392). Nothing when there's none.
     */
    public static void putStoredHtml(Intent intent, @Nullable HashMap<Long, String> html) {
        if (html != null && !html.isEmpty()) {
            IntentUtils.putCompressedExtra(intent, DiffComments.EXTRA_STORED_HTML, html);
        }
    }

    private void loadComments(boolean useIntentExtraIfPresent, boolean force) {
        List<C> intentComments = useIntentExtraIfPresent
                ? IntentUtils.getCompressedExtra(getIntent(), "comments") : null;
        Map<Long, String> handedOverHtml = intentComments != null
                ? IntentUtils.getCompressedExtra(getIntent(), DiffComments.EXTRA_STORED_HTML)
                : null;
        Map<Long, int[]> handedOverReactions = intentComments != null
                ? IntentUtils.getCompressedExtra(getIntent(), DiffComments.EXTRA_REACTIONS)
                : null;
        // Kept when the phone is turned, as loaded comments are, so nothing is asked again
        Single<List<C>> commentsSingle = intentComments != null
                ? Single.just(intentComments)
                        .map(comments -> {
                            DiffComments.applyStoredHtml(comments, handedOverHtml);
                            DiffComments.applyReactions(comments, handedOverReactions);
                            return comments;
                        })
                        .flatMap(this::completeHandedOver)
                        .flatMap(this::withStoredHtml)
                        .compose(makeLoaderSingle(ID_LOADER_COMMENTS, false))
                : getCommentsSingle(force)
                        .flatMap(this::withStoredHtml)
                        .compose(makeLoaderSingle(ID_LOADER_COMMENTS, force));

        commentsSingle.subscribe(result -> {
            addCommentsToMap(result);
            onDataReady();
        }, this::handleLoadFailure);
    }

    private class LineActionPopup extends PopupMenu implements
            PopupMenu.OnMenuItemClickListener {
        private final int mLeftLine;
        private final int mRightLine;
        private final boolean mIsRightLine;

        public LineActionPopup(int leftLine, int rightLine, int x, int y, boolean isRightLine) {
            super(DiffViewerActivity.this, findViewById(R.id.popup_helper));

            mLeftLine = leftLine;
            mRightLine = rightLine;
            mIsRightLine = isRightLine;

            getMenuInflater().inflate(R.menu.commit_comment_actions, getMenu());
            prepareLineMenu(getMenu());

            View anchor = findViewById(R.id.popup_helper);
            anchor.layout(x, y, x + 1, y + 1);

            setOnMenuItemClickListener(this);
        }

        @Override
        public boolean onMenuItemClick(MenuItem item) {
            if (item.getItemId() == R.id.share) {
                Uri url = createUrl(createLineLinkId(mIsRightLine ? mRightLine : mLeftLine,
                        mIsRightLine), 0L);
                String subject = getString(R.string.share_commit_subject,
                        com.gl4a.utils.CommitIds.shortId(mSha), mRepoOwner + "/" + mRepoName);
                IntentUtils.share(DiffViewerActivity.this, subject, url);
            }
            return true;
        }
    }

    /** The view at the last tap, for a card's menu or list to show at. */
    private View tapAnchor() {
        View anchor = findViewById(R.id.popup_helper);
        anchor.layout(mLastTouchDown.x, mLastTouchDown.y, mLastTouchDown.x + 1,
                mLastTouchDown.y + 1);
        return anchor;
    }

    /** The page the cards are in, and their bodies (#392). */
    private final class ThreadsHost implements com.gl4a.adapter.timeline.WebCommentThreads.Host {
        @Override
        public View anchor() {
            return tapAnchor();
        }

        @Override
        public void runScript(String script) {
            runPageScript(script);
        }

        @Override
        public String bodyHtml(GitLabComment comment) {
            return commentBodyHtml(comment);
        }

        @Override
        public boolean isHighlighted(GitLabComment comment) {
            return mInitialComment != null && mInitialComment.matches(comment.id(), null);
        }
    }

    /**
     * What the cards' taps reach (WebCommentCards.BRIDGE): the shared card behaviour
     * (WebCommentThreads), on the main thread, never once the screen is going.
     */
    private final class NotesBridge {
        private void post(Runnable action) {
            // Only right after the user touched the page: a call no tap made (a script in a
            // comment's content, say) opens nothing
            if (!followsTouch(mLastTouchTime, android.os.SystemClock.uptimeMillis())) return;
            runOnUiThread(() -> {
                if (!isFinishing() && mThreads != null) action.run();
            });
        }

        @android.webkit.JavascriptInterface
        public void author(String id) {
            long noteId = parseId(id);
            post(() -> mThreads.onAuthor(noteId));
        }

        @android.webkit.JavascriptInterface
        public void menu(String id) {
            long noteId = parseId(id);
            post(() -> mThreads.onMenu(noteId));
        }

        @android.webkit.JavascriptInterface
        public void reaction(String id, String content) {
            long noteId = parseId(id);
            post(() -> mThreads.onReaction(noteId, content));
        }

        @android.webkit.JavascriptInterface
        public void react(String id) {
            long noteId = parseId(id);
            post(() -> mThreads.onReact(noteId));
        }

        @android.webkit.JavascriptInterface
        public void toggle(String key) {
            post(() -> mThreads.onToggle(key));
        }

        @android.webkit.JavascriptInterface
        public void line(String index) {
            int line = (int) parseId(index);
            post(() -> mThreads.onLine(line));
        }
    }

    /** How long after a touch on the page a card's tap may still reach the app (ms). */
    static final long TOUCH_WINDOW_MS = 1000;

    /**
     * Whether a call from the page at {@code now} follows a real touch, the page last touched
     * at {@code lastTouch} (uptime ms, 0: never): within {@link #TOUCH_WINDOW_MS} (#392).
     */
    static boolean followsTouch(long lastTouch, long now) {
        return lastTouch > 0 && now >= lastTouch && now - lastTouch <= TOUCH_WINDOW_MS;
    }

    private static long parseId(String id) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * The screen's part of the Discussion tab's comment actions (TimelineItemAdapter's
     * OnCommentAction), for the file's comments (#392): Delete, Resolve / Unresolve thread,
     * Share and reactions, by the requests the Discussion tab makes. Reply, Edit and quoting
     * aren't offered here (#399).
     */
    private final class CommentActions
            implements com.gl4a.adapter.timeline.TimelineItemAdapter.OnCommentAction {
        @Override
        public void editComment(GitLabComment comment) {
        }

        @Override
        public void deleteComment(GitLabComment comment) {
            Bundle data = new Bundle();
            data.putLong("id", comment.id());
            ConfirmationDialogFragment.show(DiffViewerActivity.this,
                    R.string.delete_comment_message, R.string.delete, data, "deleteconfirm");
        }

        @Override
        public void quoteText(CharSequence text) {
        }

        @Override
        public void addText(CharSequence text) {
        }

        @Override
        public void onReplyCommentSelected(long replyToId) {
        }

        @Override
        public long getSelectedReplyCommentId() {
            return 0;
        }

        @Override
        public void replyToThread(GitLabComment comment) {
        }

        @Override
        public String getSelectedReplyDiscussionId() {
            return null;
        }

        @Override
        public void resolveThread(GitLabComment comment, boolean resolve) {
            if (comment.discussionId() == null) return;
            resolveThreadSingle(comment.discussionId(), resolve)
                    .compose(RxUtils.wrapForBackgroundTask(DiffViewerActivity.this,
                            R.string.resolving_thread_msg, R.string.error_resolve_thread))
                    // Loaded again, as the Discussion tab does, so the thread collapses or
                    // opens and shows "Resolved by" (#206)
                    .subscribe(result -> {
                        if (!isFinishing()) reloadThreads();
                    }, error -> handleActionFailure("Updating the thread failed", error));
        }

        @Override
        public String getMergeRequestHeadSha() {
            return latestHeadSha();
        }

        @Override
        public String getShareSubject(GitLabComment comment) {
            return getString(R.string.share_commit_subject,
                    com.gl4a.utils.CommitIds.shortId(mSha), mRepoOwner + "/" + mRepoName);
        }

        @Override
        public String getShareUrl(GitLabComment comment) {
            return createUrl("", comment.id()).toString();
        }

        @Override
        public Single<List<com.gl4a.gitlab.model.GitLabReaction>> loadReactionDetails(
                GitLabComment comment, boolean bypassCache) {
            return loadCommentReactions(comment, bypassCache);
        }

        @Override
        public Single<com.gl4a.gitlab.model.GitLabReaction> addReaction(GitLabComment comment,
                String content) {
            return addCommentReaction(comment, content);
        }

        @Override
        public Single<Boolean> deleteReaction(GitLabComment comment, long reactionId) {
            return removeCommentReaction(comment, reactionId);
        }
    }
}
