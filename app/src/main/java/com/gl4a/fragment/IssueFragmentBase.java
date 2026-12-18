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
package com.gl4a.fragment;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.service.GitLabIssueService;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabAwardEmoji;
import com.gl4a.gitlab.service.GitLabAwardEmojiService;
import java.util.HashMap;
import java.util.Map;
import com.gl4a.gitlab.model.GitLabReactions;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.model.GitLabLabel;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.BaseActivity;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.UserActivity;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.adapter.timeline.TimelineItemAdapter;
import com.gl4a.model.TimelineItem;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.HttpImageGetter;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.EditorBottomSheet;
import com.gl4a.widget.ReactionBar;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.recyclerview.widget.RecyclerView;
import io.reactivex.Single;
import retrofit2.Response;
import com.gl4a.gitlab.model.GitLabIssueEventType;

public abstract class IssueFragmentBase extends ListDataBaseFragment<TimelineItem> implements
        View.OnClickListener, TimelineItemAdapter.OnCommentAction,
        ConfirmationDialogFragment.Callback,
        EditorBottomSheet.Callback, EditorBottomSheet.Listener,
        ReactionBar.Callback, ReactionBar.Item, ReactionBar.ReactionDetailsCache.Listener {
    protected static final List<String> INTERESTING_EVENTS = Arrays.asList(
            GitLabIssueEventType.Closed, GitLabIssueEventType.Reopened, GitLabIssueEventType.Merged,
            GitLabIssueEventType.Referenced, GitLabIssueEventType.Assigned, GitLabIssueEventType.Unassigned,
            GitLabIssueEventType.Labeled, GitLabIssueEventType.Unlabeled, GitLabIssueEventType.Locked,
            GitLabIssueEventType.Unlocked, GitLabIssueEventType.Milestoned, GitLabIssueEventType.Demilestoned,
            GitLabIssueEventType.Renamed, GitLabIssueEventType.HeadRefDeleted, GitLabIssueEventType.HeadRefRestored,
            GitLabIssueEventType.HeadRefForcePushed, GitLabIssueEventType.AutoMergeDisabled,
            GitLabIssueEventType.AutoMergeEnabled, GitLabIssueEventType.AutoRebaseEnabled,
            GitLabIssueEventType.AutoSquashEnabled, GitLabIssueEventType.AddedToMergeQueue,
            GitLabIssueEventType.RemovedFromMergeQueue, GitLabIssueEventType.CommentDeleted,
            GitLabIssueEventType.ReviewRequested, GitLabIssueEventType.ReviewRequestRemoved,
            GitLabIssueEventType.ConvertToDraft, GitLabIssueEventType.ReadyForReview,
            GitLabIssueEventType.ReviewDismissed, GitLabIssueEventType.CrossReferenced,
            GitLabIssueEventType.Transferred, GitLabIssueEventType.Commented
    );

    protected View mListHeaderView;
    protected GitLabIssue mIssue;
    protected String mRepoOwner;
    protected String mRepoName;
    private IntentUtils.InitialCommentMarker mInitialComment;
    private boolean mIsCollaborator;
    private boolean mListShown;
    private int mPendingScrollPosition = -1;
    private ReactionBar.AddReactionMenuHelper mReactionMenuHelper;
    private final ReactionBar.ReactionDetailsCache mReactionDetailsCache =
            new ReactionBar.ReactionDetailsCache(this);
    private TimelineItemAdapter mAdapter;
    // Thread being replied to via the comment menu's "Reply", or null (#123).
    protected GitLabComment mReplyToThread;
    private View mReplyBar;
    private HttpImageGetter mImageGetter;
    private EditorBottomSheet mBottomSheet;

    protected final ActivityResultLauncher<Intent> mEditLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(() -> {
                reloadEvents(true);
                getActivity().setResult(Activity.RESULT_OK);
            }));

    protected static Bundle buildArgs(String repoOwner, String repoName,
            GitLabIssue issue, boolean isCollaborator, IntentUtils.InitialCommentMarker initialComment) {
        Bundle args = new Bundle();
        args.putString("owner", repoOwner);
        args.putString("repo", repoName);
        args.putParcelable("issue", issue);
        args.putBoolean("collaborator", isCollaborator);
        args.putParcelable("initial_comment", initialComment);
        return args;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle args = getArguments();
        mRepoOwner = args.getString("owner");
        mRepoName = args.getString("repo");
        mIssue = args.getParcelable("issue");
        mIsCollaborator = args.getBoolean("collaborator");
        mInitialComment = args.getParcelable("initial_comment");
        args.remove("initial_comment");

        setHasOptionsMenu(true);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
            Bundle savedInstanceState) {
        View listContent = super.onCreateView(inflater, container, savedInstanceState);
        View v = inflater.inflate(R.layout.comment_list, container, false);

        FrameLayout listContainer = v.findViewById(R.id.list_container);
        listContainer.addView(listContent);

        mBottomSheet = v.findViewById(R.id.bottom_sheet);
        mBottomSheet.setCallback(this);
        mBottomSheet.setResizingView(listContainer);
        mBottomSheet.setListener(this);

        mImageGetter = new HttpImageGetter(inflater.getContext());
        mImageGetter.setProjectPath(getProjectPath());
        updateCommentSectionVisibility(v);
        updateCommentLockState();

        return v;
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (mInitialComment == null) {
            // We want to make the user able to read the issue/PR while the rest of the conversation is still loading,
            // but at the same time we want to avoid item pop-in when the conversation loads quickly
            View contentContainer = view.findViewById(R.id.content_container);
            contentContainer.postDelayed(
                    () -> UiUtils.updateViewVisibility(contentContainer, isResumed(), true),
                    800);
        }

        BaseActivity activity = getBaseActivity();
        activity.addAppBarOffsetListener(mBottomSheet);
        mBottomSheet.post(() -> {
            // Fix an issue where the bottom sheet is initially located outside of the visible screen area
            mBottomSheet.resetPeekHeight(activity.getAppBarTotalScrollRange());
        });

        fillData();
        fillLabels(mIssue.labels());
        updateCommentLockState();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mReactionDetailsCache.destroy();
        mImageGetter.destroy();
        mImageGetter = null;
        if (mAdapter != null) {
            mAdapter.destroy();
            mAdapter = null;
        }

        getBaseActivity().removeAppBarOffsetListener(mBottomSheet);
        // The reply bar belonged to this view's editor; a new view starts without a reply.
        mReplyBar = null;
        mReplyToThread = null;
    }

    @Override
    protected void onRecyclerViewInflated(RecyclerView view, LayoutInflater inflater) {
        super.onRecyclerViewInflated(view, inflater);
        // GitLab web's timeline line instead of row dividers (#179).
        view.addItemDecoration(new com.gl4a.widget.TimelineLineDecoration(view.getContext(), true));
        com.gl4a.widget.StableScrollbarLayoutManager.setUpCommentList(view);

        mListHeaderView = inflater.inflate(R.layout.issue_comment_list_header, view, false);
        mAdapter.setHeaderView(mListHeaderView);
        // "Activity" above the timeline, as on GitLab (#369), in the app's section header
        // as the milestone page uses it: the title only, no "Show all"
        View activityHeading = mListHeaderView.findViewById(R.id.activity_heading);
        ((TextView) activityHeading.findViewById(R.id.tv_title))
                .setText(R.string.timeline_activity_heading);
        activityHeading.findViewById(R.id.tv_show_all).setVisibility(View.GONE);
        View loadingView = com.gl4a.utils.InlineLoading.create(view);
        showLoadingIndicator(loadingView);
    }

    @Override
    public boolean onBackPressed() {
        if (mBottomSheet != null && mBottomSheet.isInAdvancedMode()) {
            mBottomSheet.setAdvancedMode(false);
            return true;
        }
        return false;
    }

    @Override
    public void onRefresh() {
        if (mListHeaderView != null) {
            getActivity().invalidateOptionsMenu();
            fillLabels(null);
        }
        if (mImageGetter != null) {
            mImageGetter.clearHtmlCache();
        }
        mReactionDetailsCache.clear();
        forgetBodyAwardEmojis();
        super.onRefresh();
    }

    @Override
    public void onResume() {
        super.onResume();
        mImageGetter.resume();
        mAdapter.resume();
    }

    @Override
    public void onPause() {
        super.onPause();
        mImageGetter.pause();
        mAdapter.pause();
    }

    @Override
    public boolean canChildScrollUp() {
        return (mBottomSheet != null && mBottomSheet.isExpanded()) || super.canChildScrollUp();
    }

    @Override
    public CoordinatorLayout getRootLayout() {
        return getBaseActivity().getRootLayout();
    }

    @androidx.annotation.Nullable
    @Override
    public String getMarkdownProjectPath() {
        return getProjectPath();
    }

    @Override
    protected void setHighlightColors(int colorAttrId, int statusBarColorAttrId) {
        super.setHighlightColors(colorAttrId, statusBarColorAttrId);
        // Use primary (theme nav colour) for the editor toolbar — state-based green/red is
        // not desired; the toolbar should always match the nav background for consistency.
        mBottomSheet.setHighlightColor(androidx.appcompat.R.attr.colorPrimary);
    }

    @Override
    public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        inflater.inflate(R.menu.issue_fragment_menu, menu);

        MenuItem reactItem = menu.findItem(R.id.react);
        // canAddReaction: also not where GitLab's data says no, e.g. a locked epic (#378)
        if (!Gl4Application.get().isAuthorized() || !canAddReaction()) {
            reactItem.setVisible(false);
            mReactionMenuHelper = null;
        } else {
            inflater.inflate(R.menu.reaction_menu, reactItem.getSubMenu());
            mReactionMenuHelper = new ReactionBar.AddReactionMenuHelper(getActivity(),
                    reactItem.getSubMenu(), this, this, mReactionDetailsCache);
            mReactionMenuHelper.startLoadingIfNeeded();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (mReactionMenuHelper != null && mReactionMenuHelper.onItemClick(item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    public void reloadEvents(boolean alsoClearCaches) {
        if (mAdapter != null && !alsoClearCaches) {
            // Don't clear adapter's cache, we're only interested in the new event
            mAdapter.suppressCacheClearOnNextClear();
        }
        super.onRefresh();
    }

    @Override
    protected RootAdapter<TimelineItem, ? extends RecyclerView.ViewHolder> onCreateAdapter() {
        mAdapter = new TimelineItemAdapter(getActivity(), mRepoOwner, mRepoName, mIssue.number(),
                mIssue.pullRequest() != null, true, this);
        mAdapter.setLocked(isLocked());
        mAdapter.setReactionsAllowed(mReactionsAllowed);
        mAdapter.setCommentsEditable(canEditComments());
        mAdapter.setProjectPath(getProjectPath());
        return mAdapter;
    }

    @Override
    protected androidx.recyclerview.widget.LinearLayoutManager createLayoutManager(
            android.content.Context context) {
        // Keeps the scrollbar's size steady while scrolling a timeline of very different
        // row heights (#152)
        return com.gl4a.widget.StableScrollbarLayoutManager.forComments(context,
                position -> mAdapter != null && mAdapter.isRowCollapsed(position));
    }

    @Override
    protected void onAddData(RootAdapter<TimelineItem, ?> adapter, List<TimelineItem> data) {
        super.onAddData(adapter, data);
        // Render all notes now rather than as each scrolls in, so rows keep their height (#152)
        if (mAdapter != null) {
            mAdapter.prerenderMarkdown(data);
        }
        if (mInitialComment != null) {
            for (int i = 0; i < data.size(); i++) {
                TimelineItem item = data.get(i);
                long itemId = 0;
                if (item instanceof TimelineItem.TimelineComment) {
                    itemId = ((TimelineItem.TimelineComment) item).comment().id();
                } else if (item instanceof TimelineItem.TimelineReview) {
                    itemId = ((TimelineItem.TimelineReview) item).review().id();
                }
                if (mInitialComment.matches(itemId, item.getCreatedAt())) {
                    // A reply in a collapsed thread has no height; open its thread first (#179).
                    if (item instanceof TimelineItem.TimelineComment && mAdapter != null) {
                        mAdapter.expandThread(
                                ((TimelineItem.TimelineComment) item).comment().discussionId());
                    }
                    final int scrollPos = i + 1; /* adjust for header view */
                    mPendingScrollPosition = scrollPos;
                    // Also post directly so the scroll fires after setContentShown(true)
                    // returns and the content_container is guaranteed to be visible.
                    android.view.View v = getView();
                    if (v != null) v.post(() -> scrollToAndHighlightPosition(scrollPos));
                    break;
                }
            }
            mInitialComment = null;
        }

        updateMentionUsers();
        removeLoadingIndicator(adapter);
    }

    private void showLoadingIndicator(View loadingView) {
        loadingView.setVisibility(View.VISIBLE);
        mAdapter.setFooterView(loadingView, null);
    }

    private void removeLoadingIndicator(RootAdapter<TimelineItem, ?> adapter) {
        adapter.setFooterView(null, null);
    }

    @Override
    protected int getEmptyTextResId() {
        return 0;
    }

    @Override
    protected void updateEmptyState() {
        // we're never empty -> don't call super
    }

    @Override
    protected void setContentShown(boolean shown) {
        super.setContentShown(shown);
        mListShown = shown;
        updateCommentSectionVisibility(getView());
        // mPendingScrollPosition is cleared here as a fallback; primary scroll is
        // via getView().post() in onAddData() which fires after setContentShown(true).
        mPendingScrollPosition = -1;
    }

    private void updateCommentSectionVisibility(View v) {
        if (v == null) {
            return;
        }

        int commentVisibility = mListShown && Gl4Application.get().isAuthorized()
                ? View.VISIBLE : View.GONE;
        mBottomSheet.setVisibility(commentVisibility);
    }

    private boolean isLocked() {
        return mIssue.locked() && !mIsCollaborator || !canComment();
    }

    /** What the comment box says while commenting isn't possible here. */
    protected int getCommentLockedHintResId() {
        return R.string.comment_editor_locked_hint;
    }

    /** Whether GitLab lets the user comment here; the item's lock decides elsewhere (#377). */
    protected boolean canComment() {
        return true;
    }

    /** Whether the user's own comments offer Edit and Delete here (#377). */
    protected boolean canEditComments() {
        return true;
    }

    private void updateMentionUsers() {
        Set<GitLabUser> users = mAdapter.getUsers();
        if (mIssue.user() != null) {
            users.add(mIssue.user());
        }
        mBottomSheet.setMentionUsers(users);
    }

    private void updateCommentLockState() {
        mBottomSheet.setLocked(isLocked(), getCommentLockedHintResId());
    }

    /** The description's Quote, only while commenting is open (#378). */
    private void bindDescriptionQuote(TextView descriptionView) {
        if (!isLocked()) {
            descriptionView.setCustomSelectionActionModeCallback(
                    new UiUtils.QuoteActionModeCallback(descriptionView) {
                @Override
                public void onTextQuoted(CharSequence text) {
                    quoteText(text);
                }
            });
        } else {
            descriptionView.setCustomSelectionActionModeCallback(null);
        }
    }

    /**
     * Commenting became locked once the page knew it (canComment), e.g. from an epic's details:
     * the comment box, replies, quotes and reactions follow, as when known from the start
     * (#378).
     */
    protected void refreshCommentLock() {
        if (mBottomSheet != null) updateCommentLockState();
        if (mAdapter != null) mAdapter.setLocked(isLocked());
        if (mListHeaderView != null) {
            ((ReactionBar) mListHeaderView.findViewById(R.id.reactions)).setCallback(this, this);
            // The description's Quote too
            bindDescriptionQuote(mListHeaderView.findViewById(R.id.tv_desc));
        }
        // The toolbar's Add reaction too (#378)
        if (getActivity() != null) getActivity().invalidateOptionsMenu();
    }

    private void fillData() {
        ImageView ivGravatar = mListHeaderView.findViewById(R.id.iv_gravatar);
        AvatarHandler.assignAvatar(ivGravatar, mIssue.user());
        ivGravatar.setTag(mIssue.user());
        ivGravatar.setOnClickListener(this);

        TextView tvExtra = mListHeaderView.findViewById(R.id.tv_extra);
        tvExtra.setText(ApiHelpers.getUserNameWithLogin(getActivity(), mIssue.user()));
        tvExtra.setOnClickListener(this);
        tvExtra.setTag(mIssue.user());

        TextView tvTimestamp = mListHeaderView.findViewById(R.id.tv_timestamp);
        tvTimestamp.setText(StringUtils.formatRelativeTime(getActivity(),
                mIssue.createdAt(), true));

        String body = mIssue.body();
        TextView descriptionView = mListHeaderView.findViewById(R.id.tv_desc);
        boolean hasBody = !StringUtils.isBlank(body);
        // GitLab's stored rendering of the description, in as few requests as can be (#366):
        // with the merge request itself, else in the "Edited by" query's answer, else in a
        // query of its own; the markdown API only if none of these has it
        String storedHtml = hasBody ? getStoredDescriptionHtml() : null;
        boolean htmlWithEdited = hasBody && storedHtml == null && asksDescriptionEdited();
        loadDescriptionEdited(mListHeaderView.findViewById(R.id.tv_edited),
                htmlWithEdited ? descriptionView : null, body);

        if (hasBody) {
            boolean htmlQuery = storedHtml == null && !htmlWithEdited
                    && getDescriptionHtmlPath() != null;
            mImageGetter.bindMarkdown(descriptionView, body, mIssue.id(), storedHtml,
                    htmlWithEdited || htmlQuery);
            if (htmlQuery) {
                loadDescriptionHtml(descriptionView, body);
            }

            bindDescriptionQuote(descriptionView);
        } else {
            SpannableString noDescriptionString = new SpannableString(getString(R.string.issue_no_description));
            noDescriptionString.setSpan(new StyleSpan(Typeface.ITALIC), 0, noDescriptionString.length(), 0);
            descriptionView.setText(noDescriptionString);
        }

        View milestoneGroup = mListHeaderView.findViewById(R.id.milestone_container);
        if (mIssue.milestone() != null) {
            TextView tvMilestone = mListHeaderView.findViewById(R.id.tv_milestone);
            tvMilestone.setText(mIssue.milestone().title());
            // Opens the milestone's page, as the Parent row opens the parent (#370)
            com.gl4a.gitlab.model.GitLabMilestone milestone = mIssue.milestone();
            com.gl4a.utils.Milestones.Ref projectRef =
                    new com.gl4a.utils.Milestones.Ref(false, getProjectPath());
            if (com.gl4a.utils.Milestones.webUrlOf(milestone, projectRef) != null) {
                // In the link colour, as the Parent row's title
                tvMilestone.setTextColor(tvMilestone.getLinkTextColors());
                milestoneGroup.setOnClickListener(v -> com.gl4a.utils.Milestones.open(
                        v.getContext(), milestone, projectRef));
            } else {
                tvMilestone.setTextColor(com.gl4a.utils.UiUtils.resolveColor(
                        tvMilestone.getContext(), android.R.attr.textColorTertiary));
                milestoneGroup.setOnClickListener(null);
                milestoneGroup.setClickable(false);
            }
            milestoneGroup.setVisibility(View.VISIBLE);
        } else {
            milestoneGroup.setVisibility(View.GONE);
        }

        bindAssignees(mIssue.assignees());
        bindWorkItemRows();

        ReactionBar reactions = mListHeaderView.findViewById(R.id.reactions);
        reactions.setCallback(this, this);
        // Under the description, 👍 and 👎 always, as GitLab web (#346)
        reactions.setAlwaysShowThumbs(true);
        reactions.setDetailsCache(mReactionDetailsCache);
        // GitLabIssue.reactions() always returns null — fetch award emojis from API instead
        loadIssueBodyReactions(reactions);

        assignHighlightColor();
        bindSpecialViews(mListHeaderView);
    }

    // %1$s: the work item's container, "project", or "group" for epics (#312), read as
    // project; %2$s: its description and notifications widgets, as the server takes them
    // (descriptionEditQuery, #377)
    private static final String DESCRIPTION_EDIT_QUERY =
            "query($path: ID!, $iid: String!) { project: %1$s(fullPath: $path) {"
            + " workItems(iid: $iid) { nodes { %2$s } } } }";

    /**
     * {@link #DESCRIPTION_EDIT_QUERY} for {@code container}, its widgets asked with features
     * or widgets (#377); with GitLab's stored rendering of the description if {@code withHtml}
     * (#366).
     */
    static String descriptionEditQuery(String container, boolean features, boolean withHtml) {
        return String.format(DESCRIPTION_EDIT_QUERY, container,
                com.gl4a.utils.WorkItemFeatures.select(features, false,
                        com.gl4a.utils.WorkItemFeatures.description(
                                "lastEditedAt lastEditedBy { username name }"
                                + (withHtml ? " descriptionHtml" : "")),
                        com.gl4a.utils.WorkItemFeatures.notifications("subscribed")));
    }

    /** Whether {@link #loadDescriptionEdited} asks GitLab: for issues and epics, not MRs. */
    private boolean asksDescriptionEdited() {
        return !isMergeRequestView() && getWorkItemContainerPath() != null;
    }

    /** GitLab's answer to {@link #DESCRIPTION_EDIT_QUERY}. */
    private static final class DescriptionEdit {
        /** The edit details, on a comment so the line reads the same as on notes. */
        final GitLabComment edit = new GitLabComment();
        Boolean subscribed;
        /** GitLab's stored rendering of the description, if asked for and there's one. */
        String descriptionHtml;
    }

    /** A request started by {@link #prefetchDescriptionEdit}, and when. */
    private static final class Prefetched {
        final Single<DescriptionEdit> answer;
        final long startedAt;

        Prefetched(Single<DescriptionEdit> answer, long startedAt) {
            this.answer = answer;
            this.startedAt = startedAt;
        }
    }

    /** Not taken by then (e.g. the page failed to load): asked for again (#366). */
    private static final long PREFETCH_VALID_MILLIS = 2 * 60 * 1000;

    /** Requests started by {@link #prefetchDescriptionEdit}, by {@link #prefetchKey}; main thread. */
    private static final Map<String, Prefetched> sPrefetched = new HashMap<>();

    private static String prefetchKey(String container, String path, int iid) {
        return Gl4Application.get().getInstanceUrl() + '\n' + container + '\n'
                + path.toLowerCase(java.util.Locale.ROOT) + '\n' + iid;
    }

    /**
     * Asks GitLab for a work item's "Edited by" line, subscription and stored rendering of the
     * description (the query {@link #loadDescriptionEdited} makes) as soon as its page is
     * opened, alongside the page's other requests, instead of only once they've answered: the
     * page then shows the formatted description sooner (#366). Taken by the page when it's
     * built for the same item, so nothing extra is asked. {@code container}: "project", or
     * "group" for an epic; {@code path}: its path. Main thread.
     */
    public static void prefetchDescriptionEdit(String container,
            @androidx.annotation.Nullable String path, int iid) {
        if (android.text.TextUtils.isEmpty(path) || iid <= 0) {
            return;
        }
        Single<DescriptionEdit> answer = requestDescriptionEdit(container, path, iid, true)
                .subscribeOn(io.reactivex.schedulers.Schedulers.io())
                .cache();
        // Started now; the page subscribes to the same answer later
        answer.subscribe(result -> { }, error -> { });
        sPrefetched.put(prefetchKey(container, path, iid),
                new Prefetched(answer, android.os.SystemClock.elapsedRealtime()));
    }

    /** The answer {@link #prefetchDescriptionEdit} asked for, if any and recent; once. */
    @androidx.annotation.Nullable
    private static Single<DescriptionEdit> takePrefetchedDescriptionEdit(String container,
            String path, int iid) {
        Prefetched prefetched = sPrefetched.remove(prefetchKey(container, path, iid));
        long now = android.os.SystemClock.elapsedRealtime();
        // Left over from pages that never took theirs
        java.util.Iterator<Prefetched> it = sPrefetched.values().iterator();
        while (it.hasNext()) {
            if (now - it.next().startedAt > PREFETCH_VALID_MILLIS) it.remove();
        }
        return prefetched != null && now - prefetched.startedAt <= PREFETCH_VALID_MILLIS
                ? prefetched.answer : null;
    }

    /** {@link #DESCRIPTION_EDIT_QUERY} for the work item, with the description's HTML if asked. */
    private static Single<DescriptionEdit> requestDescriptionEdit(String container, String path,
            int iid, boolean withHtml) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", path);
        variables.put("iid", String.valueOf(iid));
        return com.gl4a.utils.WorkItemWidgets.withWidgets(features -> {
                    Map<String, Object> body = new HashMap<>();
                    body.put("query", descriptionEditQuery(container, features, withHtml));
                    body.put("variables", variables);
                    return ServiceFactory.getGraphQL(
                            com.gl4a.gitlab.service.GitLabGraphQLService.class)
                            .getDescriptionEdit(body);
                }, response -> response.body() != null ? response.body().errors : null)
                .map(response -> {
                    DescriptionEdit result = new DescriptionEdit();
                    com.gl4a.gitlab.model.GitLabDescriptionEditResponse payload = response.body();
                    if (payload == null || payload.data == null || payload.data.project == null
                            || payload.data.project.workItems == null
                            || payload.data.project.workItems.nodes == null) {
                        return result;
                    }
                    for (com.gl4a.gitlab.model.GitLabDescriptionEditResponse.WorkItem item
                            : payload.data.project.workItems.nodes) {
                        if (item == null || item.widgets() == null) continue;
                        for (com.gl4a.gitlab.model.GitLabDescriptionEditResponse.Widget widget
                                : item.widgets()) {
                            if (widget != null && widget.subscribed != null) {
                                result.subscribed = widget.subscribed;
                            }
                            if (widget != null && widget.descriptionHtml != null
                                    && !widget.descriptionHtml.isEmpty()) {
                                result.descriptionHtml = widget.descriptionHtml;
                            }
                            if (widget != null && widget.lastEditedBy != null) {
                                GitLabUser editor = GitLabUser.create(
                                        widget.lastEditedBy.username, 0);
                                editor.name = widget.lastEditedBy.name;
                                result.edit.withEditInfo(widget.lastEditedAt, editor);
                            }
                        }
                    }
                    return result;
                });
    }

    /**
     * Shows who last edited the issue description and when, like GitLab web (#151). REST has
     * no such field (an issue's updated_at changes with every comment), so it comes from the
     * work item's description widget over GraphQL; hidden if that's unavailable. GitLab
     * doesn't expose this for merge request descriptions. With {@code descriptionView}, GitLab's
     * stored rendering of the description comes in the same answer and is shown there; if it
     * doesn't, it's asked for on its own (#366). Asked for when the page was opened, if it was
     * ({@link #prefetchDescriptionEdit}).
     */
    private void loadDescriptionEdited(TextView view,
            @androidx.annotation.Nullable TextView descriptionView, String markdown) {
        view.setVisibility(View.GONE);
        if (!asksDescriptionEdited()) {
            return;
        }
        String container = getWorkItemContainer();
        String path = getWorkItemContainerPath();
        int iid = mIssue.number();
        Single<DescriptionEdit> answer = takePrefetchedDescriptionEdit(container, path, iid);
        if (answer == null) {
            answer = requestDescriptionEdit(container, path, iid, descriptionView != null);
        }
        Object descriptionId = mIssue.id();
        answer.compose(RxUtils::doInBackground)
                .subscribe(result -> {
                    if (isAdded()) {
                        com.gl4a.adapter.timeline.CommentViewHolder.bindEdited(view, result.edit);
                        // Whether you're subscribed comes in the same answer, for the
                        // screen's menu (#290)
                        if (result.subscribed != null
                                && getActivity() instanceof com.gl4a.utils.Subscriptions.Host) {
                            ((com.gl4a.utils.Subscriptions.Host) getActivity())
                                    .onSubscriptionKnown(result.subscribed);
                        }
                        if (descriptionView != null) {
                            showDescriptionHtml(descriptionView, markdown, descriptionId,
                                    result.descriptionHtml, true);
                        }
                    }
                }, error -> {
                    android.util.Log.d(Gl4Application.LOG_TAG,
                            "Description edit details unavailable", error);
                    if (descriptionView != null) {
                        showDescriptionHtml(descriptionView, markdown, descriptionId, null, true);
                    }
                });
    }

    /**
     * Shows GitLab's stored rendering of the description once it's come (#366). Without it:
     * asked for on its own if {@code askAlone} and it can be, else the markdown API renders
     * the description.
     */
    private void showDescriptionHtml(TextView descriptionView, String markdown, Object id,
            @androidx.annotation.Nullable String html, boolean askAlone) {
        if (!isAdded() || mImageGetter == null || mListHeaderView == null) {
            return;
        }
        if (html != null && !html.isEmpty()) {
            mImageGetter.bindMarkdown(descriptionView, markdown, id, html);
        } else if (askAlone && getDescriptionHtmlPath() != null) {
            loadDescriptionHtml(descriptionView, markdown);
        } else {
            mImageGetter.bindMarkdown(descriptionView, markdown, id, null, false);
        }
    }

    /**
     * The rows GitLab web shows beside an issue (#344): weight, due date and time tracking
     * from REST first, then status, parent, weight, iteration, dates and health from the work
     * item. Each row only when set. An epic binds its own dates and parent (#312).
     */
    private void bindWorkItemRows() {
        if (mIssue.isEpic()) {
            return;
        }
        bindTextRow(R.id.weight_container, R.id.tv_weight,
                mIssue.weight != null ? String.valueOf(mIssue.weight) : null);
        bindDatesRow(null, mIssue.dueDate);
        bindTimeTracking();
        loadWorkItemRows();
    }

    /** Shows a header row with its text, or hides it when there's none (#344). */
    private void bindTextRow(int containerId, int textId,
            @androidx.annotation.Nullable CharSequence text) {
        View container = mListHeaderView.findViewById(containerId);
        if (!android.text.TextUtils.isEmpty(text)) {
            ((TextView) mListHeaderView.findViewById(textId)).setText(text);
            container.setVisibility(View.VISIBLE);
        } else {
            container.setVisibility(View.GONE);
        }
    }

    /** "Start: 1 Nov 2026 · Due: 30 Nov 2026", the parts that are set; hidden if neither. */
    protected void bindDatesRow(@androidx.annotation.Nullable String start,
            @androidx.annotation.Nullable String due) {
        List<String> parts = new java.util.ArrayList<>();
        if (start != null) {
            parts.add(getString(R.string.epic_start_date, formatDate(start)));
        }
        if (due != null) {
            parts.add(getString(R.string.epic_due_date, formatDate(due)));
        }
        bindTextRow(R.id.dates_container, R.id.tv_dates,
                android.text.TextUtils.join(" · ", parts));
    }

    private CharSequence formatDate(String date) {
        return com.gl4a.utils.WorkItemWidgets.formatDate(getActivity(), date);
    }

    /** The parent row, opening the parent on tap; left as it is without a link. */
    protected void bindParentRow(@androidx.annotation.Nullable String title,
            @androidx.annotation.Nullable String webUrl) {
        if (webUrl == null) return;
        View container = mListHeaderView.findViewById(R.id.parent_container);
        ((TextView) mListHeaderView.findViewById(R.id.tv_parent)).setText(title);
        container.setOnClickListener(v -> IntentUtils.openLinkInternallyOrExternally(
                getActivity(), android.net.Uri.parse(webUrl)));
        container.setVisibility(View.VISIBLE);
    }

    /**
     * "Spent 2h of 5h estimate", "Spent 2h" or "Estimate 5h", in GitLab's own words for the
     * times; hidden when neither is set (#344).
     */
    protected void bindTimeTracking() {
        if (mListHeaderView == null) return;
        GitLabIssue.TimeStats stats = mIssue != null ? mIssue.timeStats : null;
        String spent = stats != null && stats.totalTimeSpent > 0
                && !StringUtils.isBlank(stats.humanTotalTimeSpent)
                ? stats.humanTotalTimeSpent : null;
        String estimate = stats != null && stats.timeEstimate > 0
                && !StringUtils.isBlank(stats.humanTimeEstimate)
                ? stats.humanTimeEstimate : null;
        String text = null;
        if (spent != null && estimate != null) {
            text = getString(R.string.issue_time_spent_of_estimate, spent, estimate);
        } else if (spent != null) {
            text = getString(R.string.issue_time_spent, spent);
        } else if (estimate != null) {
            text = getString(R.string.issue_time_estimate, estimate);
        }
        bindTextRow(R.id.time_container, R.id.tv_time, text);
    }

    /**
     * Status, parent, weight, iteration, dates and health from the issue's work item (#344),
     * best effort: if GitLab can't answer, the rows keep what REST had. Not for merge
     * requests, which aren't work items. Kept apart from the "Edited by" query: a widget type
     * GitLab doesn't know (GitLab Free, older versions) fails the whole query, so the shared
     * query, also the edit screen's, asks once more without those (#348).
     */
    protected void loadWorkItemRows() {
        String path = getWorkItemContainerPath();
        if (isMergeRequestView() || path == null) {
            return;
        }
        com.gl4a.utils.WorkItemWidgets.load(getWorkItemContainer(), path, mIssue.number())
                .compose(RxUtils::doInBackground)
                .subscribe(rows -> {
                    if (isAdded() && mListHeaderView != null) {
                        showWorkItemRows(rows);
                    }
                }, error -> com.gl4a.utils.DebugLogger.get().error("UI",
                        "Work item details unavailable", error));
    }

    protected void showWorkItemRows(com.gl4a.utils.WorkItemWidgets.Fields rows) {
        bindTextRow(R.id.status_container, R.id.tv_status, rows.status);
        bindParentRow(rows.parentTitle, rows.parentUrl);
        if (mIssue.weight == null && rows.weight != null) {
            bindTextRow(R.id.weight_container, R.id.tv_weight, String.valueOf(rows.weight));
        }
        bindTextRow(R.id.iteration_container, R.id.tv_iteration, rows.iteration);
        // The work item's dates include its start, which REST leaves out
        if (rows.startDate != null || rows.dueDate != null) {
            bindDatesRow(rows.startDate, rows.dueDate);
        }
        int health = com.gl4a.utils.WorkItemWidgets.healthStatusName(rows.healthStatus);
        bindTextRow(R.id.health_container, R.id.tv_health,
                health != 0 ? getString(health) : null);
    }

    /**
     * Shows GitLab's stored rendering of the description, as GitLab web does, once loaded:
     * REST has none, so it comes over GraphQL. Its references stay linked even to renamed
     * projects, which rendering the markdown again can't resolve (#199).
     */
    private void loadDescriptionHtml(TextView descriptionView, String markdown) {
        String projectPath = getDescriptionHtmlPath();
        Object id = mIssue.id();
        if (projectPath == null) {
            showDescriptionHtml(descriptionView, markdown, id, null, false);
            return;
        }
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        variables.put("iid", String.valueOf(mIssue.number()));
        // A server without the query's field (an older one): its older query, remembered for
        // the server for good, so it's asked that way first from then on; if that fails too
        // (e.g. after an upgrade), the newer one again, once (#377)
        String fallback = getDescriptionHtmlFallbackQuery();
        String capability = fallback != null ? getDescriptionHtmlCapability() : null;
        String server = Gl4Application.get().getInstanceUrl();
        boolean older = capability != null && com.gl4a.utils.ServerCapabilities.is(server,
                capability, DESCRIPTION_HTML_OLDER);
        String first = older ? fallback : getDescriptionHtmlQuery();
        String other = fallback == null ? null : older ? getDescriptionHtmlQuery() : fallback;
        descriptionHtmlRequest(first, variables)
                .flatMap(response -> other != null && needsOtherQuery(response)
                        ? descriptionHtmlRequest(other, variables).doOnSuccess(again -> {
                            if (capability != null && !needsOtherQuery(again)) {
                                com.gl4a.utils.ServerCapabilities.put(server, capability,
                                        older ? null : DESCRIPTION_HTML_OLDER);
                            }
                        })
                        : io.reactivex.Single.just(response))
                .map(response -> {
                    com.gl4a.gitlab.model.GitLabDescriptionHtmlResponse payload =
                            response.body();
                    String html = payload != null && payload.data != null
                            && payload.data.project != null && payload.data.project.item != null
                            ? payload.data.project.item.descriptionHtml : null;
                    return html != null ? html : "";
                })
                .compose(RxUtils::doInBackground)
                // Without it, the markdown API renders the description: only then, so there's
                // one request for its formatted text at a time (#366)
                .subscribe(html -> showDescriptionHtml(descriptionView, markdown, id, html, false),
                        error -> {
                            android.util.Log.d(Gl4Application.LOG_TAG,
                                    "Stored description rendering unavailable", error);
                            showDescriptionHtml(descriptionView, markdown, id, null, false);
                        });
    }

    private static final String DESCRIPTION_HTML_OLDER = "older";

    /** GitLab answered with errors and no data: a field or argument it doesn't have. */
    private static boolean isRefusedQuery(
            retrofit2.Response<com.gl4a.gitlab.model.GitLabDescriptionHtmlResponse> response) {
        return response.body() != null && response.body().data == null
                && response.body().errors != null;
    }

    /**
     * Asked the other way (only where there is one, an epic's): GitLab refused the query, or
     * answered it with no item, as a group's workItem can for an epic on a server that has it
     * only as an epic; the same as a refusal, remembered the same way (#377).
     */
    private static boolean needsOtherQuery(
            retrofit2.Response<com.gl4a.gitlab.model.GitLabDescriptionHtmlResponse> response) {
        if (isRefusedQuery(response)) return true;
        com.gl4a.gitlab.model.GitLabDescriptionHtmlResponse payload = response.body();
        return payload != null && payload.data != null && payload.data.project != null
                && payload.data.project.item == null;
    }

    private static io.reactivex.Single<retrofit2.Response<
            com.gl4a.gitlab.model.GitLabDescriptionHtmlResponse>> descriptionHtmlRequest(
            String query, Map<String, Object> variables) {
        Map<String, Object> body = new HashMap<>();
        body.put("query", query);
        body.put("variables", variables);
        return ServiceFactory.getGraphQL(com.gl4a.gitlab.service.GitLabGraphQLService.class)
                .getDescriptionHtml(body);
    }

    /**
     * GitLab's stored rendering of the description when it came with the item itself, so it's
     * shown at once with no further request (#366); null if it didn't. A merge request's comes
     * with it (render_html).
     */
    @androidx.annotation.Nullable
    protected String getStoredDescriptionHtml() {
        return null;
    }

    /**
     * What holds the work item, for its "Edited … by …" line and subscription: "project", or
     * "group" for an epic (#312), with its path, null if unknown.
     */
    protected String getWorkItemContainer() {
        return "project";
    }

    @androidx.annotation.Nullable
    protected String getWorkItemContainerPath() {
        // The one project path the description already uses: opened from a list with only the
        // project's number, owner/repo aren't known, so status, start date and health weren't
        // asked for until a refresh brought them (#348)
        return getProjectPath();
    }

    /**
     * The GraphQL query for GitLab's stored rendering of the description, answering as
     * project.item.descriptionHtml for $path and $iid, and the path it's asked for.
     */
    protected String getDescriptionHtmlQuery() {
        String field = isMergeRequestView() ? "mergeRequest" : "issue";
        return "query($path: ID!, $iid: String!) { project(fullPath: $path) {"
                + " item: " + field + "(iid: $iid) { descriptionHtml } } }";
    }

    @androidx.annotation.Nullable
    protected String getDescriptionHtmlPath() {
        return getProjectPath();
    }

    /**
     * The same as {@link #getDescriptionHtmlQuery} for servers without one of its fields,
     * asked when GitLab answers that one with errors and no data; null for none.
     */
    @androidx.annotation.Nullable
    protected String getDescriptionHtmlFallbackQuery() {
        return null;
    }

    /**
     * The name under which a server's need for {@link #getDescriptionHtmlFallbackQuery} is
     * remembered for good (ServerCapabilities, #377); null not to remember it.
     */
    @androidx.annotation.Nullable
    protected String getDescriptionHtmlCapability() {
        return null;
    }

    /**
     * The issue's or MR's project path: from owner/repo, or, when opened from a cross-project
     * list with only a project ID, from its web URL (namespace/repo before "/-/"). Notes are
     * rendered against it so their references link to the right project (#197).
     */
    @androidx.annotation.Nullable
    private String getProjectPath() {
        // The web URL first: it's the project's current path. owner/repo can be an old one, from
        // a link to a moved or renamed project (Nulide/findmydevice → fmd-foss/fmd-android); the
        // REST API follows those redirects, but the markdown API answers 404, so no note got its
        // links (#199); the shared rule (#378)
        return ApiHelpers.markdownProjectPath(mIssue != null ? mIssue.webUrl : null,
                mRepoOwner, mRepoName);
    }

    /** Subclasses override to true when displaying a merge request rather than an issue. */
    protected boolean isMergeRequestView() { return false; }

    /** The reactions on the issue's or MR's own description. */
    protected Single<Response<List<GitLabAwardEmoji>>> loadBodyAwardEmojis(boolean bypassCache) {
        GitLabAwardEmojiService service =
                ServiceFactory.get(GitLabAwardEmojiService.class, bypassCache);
        return isMergeRequestView()
                ? service.getMergeRequestAwardEmojis(mIssue.projectId, mIssue.iid, 1, 100)
                : service.getIssueAwardEmojis(mIssue.projectId, mIssue.iid, 1, 100);
    }

    // The description's reactions, asked once and shared by its reaction bar and the React
    // menu, which both asked GitLab for them as the page opened (#378)
    private Single<Response<List<GitLabAwardEmoji>>> mBodyAwardEmojis;

    /**
     * The description's reactions: one request, its answer shared by every caller until the
     * page is refreshed or they change; asked again after a failure. {@code bypassCache}: a
     * new request.
     */
    private Single<Response<List<GitLabAwardEmoji>>> bodyAwardEmojis(boolean bypassCache) {
        if (bypassCache || mBodyAwardEmojis == null) {
            mBodyAwardEmojis = loadBodyAwardEmojis(bypassCache)
                    .doOnError(error -> mBodyAwardEmojis = null)
                    .cache();
        }
        return mBodyAwardEmojis;
    }

    /** The description's reactions are to be asked again, e.g. once the page knows them. */
    protected void forgetBodyAwardEmojis() {
        mBodyAwardEmojis = null;
    }

    protected void loadIssueBodyReactions(ReactionBar bar) {
        bodyAwardEmojis(false).map(ApiHelpers::throwOnFailure)
                .compose(RxUtils::doInBackground)
                .subscribe(emojis -> {
                    Map<String, Integer> counts = new HashMap<>();
                    String ownLogin = com.gl4a.utils.Accounts.myUsername();
                    java.util.Set<String> viewerReacted = new java.util.HashSet<>();
                    for (GitLabAwardEmoji e : emojis) {
                        counts.merge(e.name, 1, Integer::sum);
                        if (ApiHelpers.loginEquals(e.user, ownLogin)) {
                            GitLabReaction tmp = new GitLabReaction();
                            tmp.name = e.name;
                            viewerReacted.add(tmp.content());
                        }
                    }
                    GitLabReactions r = GitLabReactions.builder()
                            .plusOne(counts.getOrDefault("thumbsup", 0))
                            .minusOne(counts.getOrDefault("thumbsdown", 0))
                            .laugh(counts.getOrDefault("laughing", 0))
                            .hooray(counts.getOrDefault("tada", 0))
                            .heart(counts.getOrDefault("heart", 0))
                            .confused(counts.getOrDefault("confused", 0))
                            .rocket(counts.getOrDefault("rocket", 0))
                            .eyes(counts.getOrDefault("eyes", 0))
                            .build();
                    bar.setReactions(r);
                    bar.setViewerReactedContents(viewerReacted);
                }, error -> { /* non-fatal — leave bar hidden */ });
    }

    /** The header's assignees, hidden when there are none. */
    protected void bindAssignees(List<GitLabUser> assignees) {
        View assigneeGroup = mListHeaderView.findViewById(R.id.assignee_container);
        if (assignees != null && !assignees.isEmpty()) {
            ViewGroup assigneeContainer = mListHeaderView.findViewById(R.id.assignee_list);
            LayoutInflater inflater = getLayoutInflater();
            assigneeContainer.removeAllViews();
            for (GitLabUser assignee : assignees) {
                View row = inflater.inflate(R.layout.row_assignee, assigneeContainer, false);
                TextView tvAssignee = row.findViewById(R.id.tv_assignee);
                tvAssignee.setText(ApiHelpers.getUserDisplayName(getActivity(), assignee));

                ImageView ivAssignee = row.findViewById(R.id.iv_assignee);
                AvatarHandler.assignAvatar(ivAssignee, assignee);
                ivAssignee.setTag(assignee);
                ivAssignee.setOnClickListener(this);

                assigneeContainer.addView(row);
            }
            assigneeGroup.setVisibility(View.VISIBLE);
        } else {
            assigneeGroup.setVisibility(View.GONE);
        }
    }

    protected void fillLabels(List<GitLabLabel> labels) {
        View labelGroup = mListHeaderView.findViewById(R.id.label_container);
        if (labels != null && !labels.isEmpty()) {
            TextView labelView = mListHeaderView.findViewById(R.id.labels);
            labelView.setText(UiUtils.formatLabelList(getActivity(), labels));
            labelGroup.setVisibility(View.VISIBLE);
        } else {
            labelGroup.setVisibility(View.GONE);
        }
    }

    @Override
    public Object getCacheKey() {
        return mIssue.id();
    }

    @Override
    public Single<List<GitLabReaction>> loadReactionDetails(ReactionBar.Item item, boolean bypassCache) {
        // The issue's, MR's or epic's own reactions (the popup and the React menu): the same
        // answer as its reaction bar's, not asked again (#378)
        return bodyAwardEmojis(bypassCache).map(response -> {
            List<GitLabReaction> result = new java.util.ArrayList<>();
            if (response.isSuccessful() && response.body() != null) {
                for (GitLabAwardEmoji e : response.body()) {
                    GitLabReaction r = new GitLabReaction();
                    r.id = e.id; r.name = e.name; r.user = e.user; r.createdAt = e.createdAt;
                    result.add(r);
                }
            }
            return result;
        }).compose(RxUtils::doInBackground);
    }

    @Override
    public boolean canAddReaction() {
        return !isLocked() && mReactionsAllowed;
    }

    // Whether GitLab's data allows reactions here (#378)
    private boolean mReactionsAllowed = true;

    /**
     * GitLab's data says reactions can't be added here, e.g. an epic whose discussion is
     * locked: the reaction buttons go, on the item and its comments, as on GitLab web (#378).
     */
    protected void setReactionsAllowed(boolean allowed) {
        if (mReactionsAllowed == allowed) return;
        mReactionsAllowed = allowed;
        if (mListHeaderView != null) {
            ((ReactionBar) mListHeaderView.findViewById(R.id.reactions)).setCallback(this, this);
        }
        if (mAdapter != null) mAdapter.setReactionsAllowed(allowed);
        // The toolbar's Add reaction too (#378)
        if (getActivity() != null) getActivity().invalidateOptionsMenu();
    }

    @Override
    public Single<GitLabReaction> addReaction(ReactionBar.Item item, String content) {
        // Add award emoji on the issue itself
        GitLabAwardEmojiService service = ServiceFactory.get(GitLabAwardEmojiService.class, false);
        HashMap<String, Object> body = new HashMap<>();
        // Map reaction content to GitLab emoji name
        body.put("name", mapContentToEmojiName(content));
        // GitLab's reason when it refuses; one there already gets its real ID (#378)
        return com.gl4a.utils.RestReactions.added(
                        service.addIssueAwardEmoji(mIssue.projectId, mIssue.iid, body),
                        (String) body.get("name"),
                        Single.defer(() -> loadReactionDetails(item, true)))
                .compose(RxUtils::doInBackground);
    }

    @Override
    public Single<Boolean> deleteReaction(ReactionBar.Item item, long reactionId) {
        GitLabAwardEmojiService service = ServiceFactory.get(GitLabAwardEmojiService.class, false);
        // Gone already counts as done; GitLab's reason when it refuses; never by an ID that
        // isn't GitLab's (#378)
        return com.gl4a.utils.RestReactions.removed(reactionId,
                        id -> service.deleteIssueAwardEmoji(mIssue.projectId, mIssue.iid, id),
                        Single.defer(() -> loadReactionDetails(item, true)))
                .compose(RxUtils::doInBackground);
    }

    @Override
    public Single<List<GitLabReaction>> loadReactionDetails(final GitLabComment comment,
            boolean bypassCache) {
        // Load award emojis on a note (comment)
        GitLabAwardEmojiService service = ServiceFactory.get(GitLabAwardEmojiService.class, bypassCache);
        return service.getIssueNoteAwardEmojis(mIssue.projectId, mIssue.iid, comment.id(), 1, 50)
                .map(response -> {
                    java.util.List<GitLabReaction> result = new java.util.ArrayList<>();
                    if (response.isSuccessful() && response.body() != null) {
                        for (GitLabAwardEmoji e : response.body()) {
                            GitLabReaction r = new GitLabReaction();
                            r.id = e.id; r.name = e.name; r.user = e.user; r.createdAt = e.createdAt;
                            result.add(r);
                        }
                    }
                    return result;
                })
                .compose(RxUtils::doInBackground);
    }

    @Override
    public Single<GitLabReaction> addReaction(GitLabComment comment, String content) {
        // Add award emoji on a comment/note
        GitLabAwardEmojiService service = ServiceFactory.get(GitLabAwardEmojiService.class, false);
        HashMap<String, Object> body = new HashMap<>();
        body.put("name", mapContentToEmojiName(content));
        // GitLab's reason when it refuses; one there already gets its real ID (#378)
        return com.gl4a.utils.RestReactions.added(
                        service.addIssueNoteAwardEmoji(mIssue.projectId, mIssue.iid,
                                comment.id(), body),
                        (String) body.get("name"),
                        Single.defer(() -> loadReactionDetails(comment, true)))
                .compose(RxUtils::doInBackground);
    }

    @Override
    public Single<Boolean> deleteReaction(GitLabComment comment, long reactionId) {
        GitLabAwardEmojiService service = ServiceFactory.get(GitLabAwardEmojiService.class, false);
        // Gone already counts as done; GitLab's reason when it refuses; never by an ID that
        // isn't GitLab's (#378)
        return com.gl4a.utils.RestReactions.removed(reactionId,
                        id -> service.deleteIssueNoteAwardEmoji(mIssue.projectId, mIssue.iid,
                                comment.id(), id),
                        Single.defer(() -> loadReactionDetails(comment, true)))
                .compose(RxUtils::doInBackground);
    }

    protected static String mapContentToEmojiName(String content) {
        // The shared table (GitLabReaction)
        return GitLabReaction.emojiNameOf(content);
    }

    @Override
    public void onReactionsUpdated(ReactionBar.Item item, GitLabReactions reactions) {
        // Only handle updates for the issue/MR body itself.
        // Comment reaction changes share the same cache but must not touch the issue bar.
        if (item != IssueFragmentBase.this) return;
        // Changed: asked again next time (#378)
        forgetBodyAwardEmojis();
        loadIssue(true);
        if (mListHeaderView != null) {
            ReactionBar bar = mListHeaderView.findViewById(R.id.reactions);
            bar.setReactions(reactions);
            bar.refreshViewerStateFromCache();
        }
        if (mReactionMenuHelper != null) {
            mReactionMenuHelper.updateMenuItems();
            getActivity().invalidateOptionsMenu();
        }
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.tv_extra) {
            GitLabUser user = (GitLabUser) v.getTag();
            addText(StringUtils.formatMention(getContext(), user));
            return;
        }
        Intent intent = UserActivity.makeIntent(getActivity(), (GitLabUser) v.getTag());
        if (intent != null) {
            startActivity(intent);
        }
    }

    @Override
    public void quoteText(CharSequence text) {
        mBottomSheet.addQuote(text);
    }

    @Override
    public void addText(CharSequence text) {
        mBottomSheet.addText(text);
    }

    @Override
    public Single<?> onEditorDoSend(String comment) {
        GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
        java.util.Map<String, Object> request = new java.util.HashMap<>();
        request.put("body", comment);
        if (mReplyToThread != null) {
            return service.addDiscussionNote(mIssue.projectId, mIssue.number(),
                    mReplyToThread.discussionId(), request)
                    .map(ApiHelpers::throwOnFailure);
        }
        return service.createComment(mIssue.projectId, mIssue.number(), request)
                .map(ApiHelpers::throwOnFailure);
    }

    @Override
    public void onEditorTextSent() {
        if (mReplyToThread != null) {
            setReplyToThread(null);
        }
        // reload comments
        if (isAdded()) {
            reloadEvents(false);
        }
        getActivity().setResult(Activity.RESULT_OK);
    }

    @Override
    public int getEditorErrorMessageResId() {
        return R.string.issue_error_comment;
    }

    @Override
    public void deleteComment(final GitLabComment comment) {
        ConfirmationDialogFragment.show(this, R.string.delete_comment_message,
                R.string.delete, comment, "deleteconfirm");
    }

    @Override
    public void onConfirmed(String tag, Parcelable data) {
        GitLabComment comment = (GitLabComment) data;
        handleDeleteComment(comment);
    }

    @Override
    public String getShareUrl(GitLabComment comment) {
        return IntentUtils.commentWebUrl(mIssue != null ? mIssue.webUrl : null, comment.id());
    }

    @Override
    public String getShareSubject(GitLabComment comment) {
        return getString(R.string.share_comment_subject, comment.id(), mIssue.number(),
                mRepoOwner + "/" + mRepoName);
    }

    @Override
    public void onToggleAdvancedMode(boolean advancedMode) {
        getBaseActivity().collapseAppBar();
        getBaseActivity().setAppBarLocked(advancedMode);
        mBottomSheet.resetPeekHeight(0);
    }

    @Override
    public void onScrollingInBasicEditor(boolean scrolling) {
        getBaseActivity().setAppBarLocked(scrolling);
    }

    @Override
    protected boolean hasDividers() {
        // Cards and the timeline line separate rows instead (#179).
        return false;
    }

    @Override
    public void onReplyCommentSelected(long replyToId) {
        // Not used in this screen; thread replies go through replyToThread() (#123)
    }

    @Override
    public long getSelectedReplyCommentId() {
        return mReplyToThread != null ? mReplyToThread.id() : 0;
    }

    @Override
    public String getSelectedReplyDiscussionId() {
        return mReplyToThread != null ? mReplyToThread.discussionId() : null;
    }

    @Override
    public void replyToThread(GitLabComment comment) {
        boolean cancel = mReplyToThread != null && comment.discussionId() != null
                && comment.discussionId().equals(mReplyToThread.discussionId());
        setReplyToThread(cancel ? null : comment);
    }

    /**
     * Sets the thread the editor posts into; other threads are dimmed and a bar with a cancel
     * button stays above the editor while one is set.
     */
    protected void setReplyToThread(@androidx.annotation.Nullable GitLabComment comment) {
        mReplyToThread = comment;
        if (mReplyBar == null && comment != null) {
            mReplyBar = LayoutInflater.from(getContext())
                    .inflate(R.layout.editor_reply_bar, mBottomSheet, false);
            mReplyBar.findViewById(R.id.btn_cancel_reply).setOnClickListener(
                    v -> setReplyToThread(null));
            mBottomSheet.addHeaderView(mReplyBar);
        } else if (mReplyBar != null && comment == null) {
            mBottomSheet.removeHeaderView(mReplyBar);
            mReplyBar = null;
        }
        if (mReplyBar != null) {
            GitLabUser author = comment.user();
            String name = author != null ? ApiHelpers.getUserDisplayName(getActivity(), author) : "";
            ((TextView) mReplyBar.findViewById(R.id.tv_reply_to))
                    .setText(getString(R.string.replying_to_thread_by, name));
        }
        mBottomSheet.updateHint();
        if (mAdapter != null) {
            mAdapter.notifyDataSetChanged();
        }
    }

    /** Editor hint: the screen's usual hint, or a reply hint while replying to a thread. */
    @androidx.annotation.StringRes
    protected int getCommentHint(@androidx.annotation.StringRes int defaultHintResId) {
        return mReplyToThread != null ? R.string.reply_to_thread_hint : defaultHintResId;
    }

    /** Override in subclass to reload the parent issue/PR object. */
    protected void loadIssue(boolean force) {
        // no-op by default; subclasses may override to refresh the issue header
    }

    protected abstract void bindSpecialViews(View headerView);
    protected abstract void assignHighlightColor();
    protected abstract Single<Response<Void>> doDeleteComment(GitLabComment comment);

    @Override
    public void resolveThread(GitLabComment comment, boolean resolve) {
        if (comment.discussionId() == null) {
            return;
        }
        ServiceFactory.get(com.gl4a.gitlab.service.GitLabIssueService.class, false)
                .resolveDiscussion(mIssue.projectId,
                        isMergeRequestView() ? "merge_requests" : "issues", mIssue.number(),
                        comment.discussionId(), resolve)
                .map(ApiHelpers::mapToBooleanOrThrowOnFailure)
                .compose(RxUtils.wrapForBackgroundTask(getBaseActivity(),
                        R.string.resolving_thread_msg, R.string.error_resolve_thread))
                // Reloaded, so the thread collapses or opens and shows "Resolved by" (#206)
                .subscribe(result -> reloadEvents(false),
                        error -> handleActionFailure("Updating the thread failed", error));
    }

    private void handleDeleteComment(GitLabComment comment) {
        doDeleteComment(comment)
                .map(ApiHelpers::mapToBooleanOrThrowOnFailure)
                .compose(RxUtils.wrapForBackgroundTask(getBaseActivity(),
                        R.string.deleting_msg, R.string.error_delete_comment))
                .subscribe(result -> {
                    reloadEvents(false);
                    getActivity().setResult(Activity.RESULT_OK);
                }, error -> handleActionFailure("Deleting comment failed", error));
    }
}
