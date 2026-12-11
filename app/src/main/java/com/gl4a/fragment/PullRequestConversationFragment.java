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

import android.content.Intent;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.EditIssueCommentActivity;
import com.gl4a.activities.EditMergeRequestCommentActivity;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabMergeRequest;
import com.gl4a.gitlab.service.GitLabIssueService;
import com.gl4a.gitlab.service.GitLabMergeRequestService;
import com.gl4a.model.TimelineItem;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.RxUtils;
import com.gl4a.widget.MergeRequestBranchInfoView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import androidx.annotation.AttrRes;
import androidx.annotation.StringRes;
import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;
import retrofit2.Response;

/**
 * Conversation tab for a GitLab Merge Request.
 * Replaces the former PullRequestConversationFragment which used GitHub SDK types.
 * All PullRequest references have been updated to GitLabMergeRequest.
 */
public class PullRequestConversationFragment extends IssueFragmentBase {
    private static final int ID_LOADER_HEAD_REF = 1;
    /** The pipeline box's query (#351), kept when the phone is turned. */
    private static final int ID_LOADER_PIPELINE = 2;
    private static final String STATE_PIPELINE_EXPANDED = "pipeline_failed_expanded";

    private GitLabMergeRequest mMergeRequest;
    private boolean mHasLoadedHeadInfo;
    private boolean mPipelineFailedExpanded;
    private io.reactivex.disposables.Disposable mPipelineSubscription;
    /** The pipeline the box's query answered for; another one is asked again. */
    private long mPipelineLoadedId;

    public static PullRequestConversationFragment newInstance(GitLabMergeRequest mr,
            String repoOwner, String repoName,
            GitLabIssue issue, boolean isCollaborator,
            IntentUtils.InitialCommentMarker initialComment) {
        PullRequestConversationFragment f = new PullRequestConversationFragment();

        // Use the caller-provided owner/repo (from PullRequestActivity.mRepoOwner/mRepoName)
        // rather than base.repo() which is often null/empty. An empty owner corrupts the
        // global currentProjectPath and breaks Phase 2 Markdown API rendering everywhere.
        if (android.text.TextUtils.isEmpty(repoOwner) || android.text.TextUtils.isEmpty(repoName)) {
            GitLabMergeRequest.GitLabMRBranch base = mr.base();
            repoOwner = base != null && base.repo() != null ? base.repo().owner().login() : "";
            repoName  = base != null && base.repo() != null ? base.repo().name() : "";
        }

        // When issue is null, derive a stub GitLabIssue from the MR so that
        // IssueFragmentBase.fillData() does not NPE on mIssue.user(), mIssue.createdAt(), etc.
        if (issue == null) {
            issue = buildStubIssueFromMR(mr);
        }

        Bundle args = buildArgs(repoOwner, repoName, issue, isCollaborator, initialComment);
        args.putParcelable("mr", mr);
        f.setArguments(args);

        return f;
    }

    /** Constructs a GitLabIssue stub populated from MR fields so the base class header renders. */
    private static GitLabIssue buildStubIssueFromMR(GitLabMergeRequest mr) {
        GitLabIssue stub = new GitLabIssue();
        stub.id = mr.id;
        stub.iid = mr.iid;
        stub.projectId = mr.projectId;
        stub.title = mr.title;
        stub.description = mr.description;
        stub.state = mr.state;
        stub.author = mr.author;
        stub.createdAt = mr.createdAt;
        stub.updatedAt = mr.updatedAt;
        stub.webUrl = mr.webUrl;
        stub.commentsCount = mr.commentsCount;
        stub.labelNames = mr.labelNames;
        stub.milestone = mr.milestone;
        stub.assignees = mr.assignees;
        stub.assignee = mr.assignee;
        stub.timeStats = mr.timeStats;
        return stub;
    }

    @Override
    protected boolean isMergeRequestView() { return true; }

    /** GitLab's rendering of the description, which came with the MR (render_html, #366). */
    @androidx.annotation.Nullable
    @Override
    protected String getStoredDescriptionHtml() {
        String html = mMergeRequest != null ? mMergeRequest.descriptionHtml : null;
        return html != null && !html.isEmpty() ? html : null;
    }

    public void updateState(GitLabMergeRequest mr) {
        mMergeRequest = mr;
        if (mIssue != null) {
            mIssue.labelNames = mr.labelNames;
            mIssue.milestone  = mr.milestone;
            mIssue.assignees  = mr.assignees;
            mIssue.assignee   = mr.assignee;
            mIssue.timeStats  = mr.timeStats;
        }
        if (mListHeaderView != null) {
            fillReviewers(mListHeaderView);
            bindTimeTracking();
            bindPipeline(mListHeaderView, false);
        }
        assignHighlightColor();
        reloadEvents(false);
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        mMergeRequest = getArguments().getParcelable("mr");
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            mPipelineFailedExpanded = savedInstanceState.getBoolean(STATE_PIPELINE_EXPANDED);
        }
        // If no GitLabIssue was passed (common for MR screens), synthesise a stub from
        // the MergeRequest so that IssueFragmentBase.fillData() does not NPE.
        if (mIssue == null && mMergeRequest != null) {
            mIssue = new GitLabIssue();
            mIssue.id = mMergeRequest.id;
            mIssue.iid = mMergeRequest.iid;
            mIssue.projectId = mMergeRequest.projectId;
            mIssue.title = mMergeRequest.title;
            mIssue.description = mMergeRequest.description;
            mIssue.state = mMergeRequest.state;
            mIssue.author = mMergeRequest.author;
            mIssue.createdAt = mMergeRequest.createdAt;
            mIssue.updatedAt = mMergeRequest.updatedAt;
            mIssue.webUrl = mMergeRequest.webUrl;
            mIssue.commentsCount = mMergeRequest.commentsCount;
            mIssue.confidential = false;
            // MR labels now have colour data (with_labels_details=true on MR endpoints).
            mIssue.labelNames = mMergeRequest.labelNames;
            mIssue.milestone = mMergeRequest.milestone;
            mIssue.assignees = mMergeRequest.assignees;
            mIssue.assignee = mMergeRequest.assignee;
            mIssue.timeStats = mMergeRequest.timeStats;
        }
        setHasOptionsMenu(true);
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
    }

    @Override
    public void onSaveInstanceState(@androidx.annotation.NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_PIPELINE_EXPANDED, pipelineFailedExpanded());
    }

    @Override
    public void onDestroyView() {
        // Whether its failed jobs were open, for the next view (the phone turned)
        mPipelineFailedExpanded = pipelineFailedExpanded();
        if (mPipelineSubscription != null) {
            mPipelineSubscription.dispose();
            mPipelineSubscription = null;
        }
        mPipelineLoadedId = 0;
        super.onDestroyView();
    }

    @Override
    public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        inflater.inflate(R.menu.pull_request_fragment_menu, menu);

        // GitLab does not support restoring a deleted source branch via API in the same way;
        // hide the delete/restore branch menu item.
        menu.removeItem(R.id.delete_branch);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onRefresh() {
        if (mListHeaderView != null) {
            // Asked again, with the merge request, when the page is filled again
            hidePipeline(mListHeaderView);
        }
        super.onRefresh();
    }

    @Override
    protected void bindSpecialViews(View headerView) {
        MergeRequestBranchInfoView branchContainer =
                headerView.findViewById(R.id.branch_container);
        if (branchContainer != null && mMergeRequest != null) {
            branchContainer.bind(mMergeRequest.head(), mMergeRequest.base());
            branchContainer.setVisibility(View.VISIBLE);
        }
        fillReviewers(headerView);
        bindPipeline(headerView, false);
    }

    private void fillReviewers(View headerView) {
        android.view.View reviewerGroup = headerView.findViewById(R.id.reviewer_container);
        if (reviewerGroup == null) return;
        java.util.List<com.gl4a.gitlab.model.GitLabUser> reviewers =
                mMergeRequest != null ? mMergeRequest.reviewers : null;
        if (reviewers != null && !reviewers.isEmpty()) {
            android.widget.LinearLayout reviewerList =
                    headerView.findViewById(R.id.reviewer_list);
            android.view.LayoutInflater inflater = getLayoutInflater();
            reviewerList.removeAllViews();
            for (com.gl4a.gitlab.model.GitLabUser reviewer : reviewers) {
                android.view.View row =
                        inflater.inflate(R.layout.row_assignee, reviewerList, false);
                android.widget.TextView tvReviewer = row.findViewById(R.id.tv_assignee);
                tvReviewer.setText(
                        com.gl4a.utils.ApiHelpers.getUserDisplayName(getActivity(), reviewer));
                android.widget.ImageView ivReviewer = row.findViewById(R.id.iv_assignee);
                com.gl4a.utils.AvatarHandler.assignAvatar(ivReviewer, reviewer);
                ivReviewer.setTag(reviewer);
                ivReviewer.setOnClickListener(this);
                reviewerList.addView(row);
            }
            reviewerGroup.setVisibility(android.view.View.VISIBLE);
        } else {
            reviewerGroup.setVisibility(android.view.View.GONE);
        }
    }

    @Override
    protected void assignHighlightColor() {
        if (mMergeRequest == null) {
            setHighlightColors(R.attr.colorIssueOpen, R.attr.colorIssueOpenDark);
            return;
        }
        if (mMergeRequest.isMerged()) {
            setHighlightColors(R.attr.colorPullRequestMerged, R.attr.colorPullRequestMergedDark);
        } else if ("closed".equals(mMergeRequest.state())) {
            setHighlightColors(R.attr.colorMergeRequestClosed, R.attr.colorMergeRequestClosedDark);
        } else if (mMergeRequest.isDraft()) {
            setHighlightColors(R.attr.colorPullRequestDraft, R.attr.colorPullRequestDraftDark);
        } else {
            setHighlightColors(R.attr.colorIssueOpen, R.attr.colorIssueOpenDark);
        }
    }

    // ---- The pipeline box (#351) ----

    /**
     * The merge request's head pipeline, as GitLab's merge request widget: the header from
     * the merge request's own answer (head_pipeline), at once; its stages and failed jobs from
     * one query, best effort (without them the header stays). Not there without a head
     * pipeline, or for a role that may not see the project's pipelines (ProjectAccess, from
     * the project the page looked up, kept for a minute: usually no extra request).
     */
    private void bindPipeline(View headerView, boolean force) {
        com.gl4a.widget.CommitStatusBox box = headerView.findViewById(R.id.commit_status_box);
        if (box == null) return;
        GitLabMergeRequest.HeadPipeline pipeline =
                mMergeRequest != null ? mMergeRequest.headPipeline : null;
        if (pipeline == null || android.text.TextUtils.isEmpty(mRepoOwner)
                || android.text.TextUtils.isEmpty(mRepoName)) {
            hidePipeline(headerView);
            return;
        }
        if (!force && pipeline.id == mPipelineLoadedId && box.getVisibility() == View.VISIBLE) {
            // Already shown for this pipeline (e.g. the merge request was edited)
            return;
        }
        if (mPipelineSubscription != null) {
            mPipelineSubscription.dispose();
        }
        box.setFailedExpanded(mPipelineFailedExpanded);
        box.bindHeader(pipeline);
        final String projectPath = mRepoOwner + "/" + mRepoName;
        final int iid = mMergeRequest.iid;
        final long pipelineId = pipeline.id;
        // A different pipeline than the one asked about before (or a refresh): asked again
        final boolean ask = force || (mPipelineLoadedId != 0 && mPipelineLoadedId != pipelineId);
        mPipelineLoadedId = pipelineId;
        mPipelineSubscription = com.gl4a.utils.ProjectLookup
                .byPath(android.net.Uri.encode(projectPath), false)
                .map(response -> com.gl4a.utils.ProjectAccess.canSeePipelines(
                        response.isSuccessful() ? response.body() : null))
                // Without the project's answer, as the other rules: shown
                .onErrorReturnItem(true)
                .compose(RxUtils::doInBackground)
                .flatMap(allowed -> {
                    // At once, the project being kept from the page's own lookup
                    box.setVisibility(allowed ? View.VISIBLE : View.GONE);
                    if (!allowed) return Single.<com.gl4a.utils.Pipelines.Summary>never();
                    return com.gl4a.utils.Pipelines.loadMergeRequestPipeline(projectPath, iid)
                            // Best effort: without it, the header alone
                            .onErrorReturn(error -> new com.gl4a.utils.Pipelines.Summary())
                            .compose(makeLoaderSingle(ID_LOADER_PIPELINE, ask));
                })
                .subscribe(summary -> {
                    // A newer pipeline than the merge request's answer named: its stages
                    // aren't this one's, so the header alone until the page is loaded again
                    box.bindDetails(summary.id == 0 || summary.id == pipelineId ? summary : null);
                }, error -> box.bindDetails(null));
    }

    private void hidePipeline(View headerView) {
        if (mPipelineSubscription != null) {
            mPipelineSubscription.dispose();
            mPipelineSubscription = null;
        }
        mPipelineLoadedId = 0;
        View box = headerView.findViewById(R.id.commit_status_box);
        if (box != null) box.setVisibility(View.GONE);
    }

    private boolean pipelineFailedExpanded() {
        com.gl4a.widget.CommitStatusBox box = mListHeaderView != null
                ? mListHeaderView.findViewById(R.id.commit_status_box) : null;
        return box != null ? box.isFailedExpanded() : mPipelineFailedExpanded;
    }

    @Override
    protected Single<List<TimelineItem>> onCreateDataSingle(boolean bypassCache) {
        if (mMergeRequest == null) {
            return Single.just(new ArrayList<>());
        }

        final long projectId = mMergeRequest.projectId;
        final int mrIid = mMergeRequest.iid;
        final GitLabMergeRequestService mrService =
                ServiceFactory.get(GitLabMergeRequestService.class, bypassCache);

        // Load ALL MR notes across pages so the scroll-to-comment works regardless
        // of how far into the conversation the target note is.
        // Discussions rather than flat notes, so replies can be shown under their thread (#123).
        return ApiHelpers.PageIterator
                .<com.gl4a.gitlab.model.GitLabDiscussion>toSingle(
                        page -> mrService.getDiscussions(projectId, mrIid, (int) page, 100)
                                .map(response -> {
                                    if (!response.isSuccessful() || response.body() == null) {
                                        return retrofit2.Response.<com.gl4a.gitlab.model.GitLabPage<
                                                com.gl4a.gitlab.model.GitLabDiscussion>>error(
                                                response.errorBody(), response.raw());
                                    }
                                    return retrofit2.Response.success(ApiHelpers.toPage(response));
                                }))
                // Label/milestone/state changes live in resource events, not notes (#180).
                .zipWith(com.gl4a.utils.TimelineEvents.load(projectId, true, mrIid, bypassCache),
                        com.gl4a.gitlab.model.GitLabDiscussion::flattenWithEvents)
                // Reactions for all notes come from one GraphQL query instead of per row (#162),
                // with the code lines above each diff thread as GitLab web shows them (#355);
                // in the timeline's answer, so a thread's row is drawn with its lines (#256)
                .zipWith(com.gl4a.utils.NoteReactionsLoader.loadMergeRequest(
                                mMergeRequest.id(), bypassCache),
                        (comments, details) -> com.gl4a.utils.NoteReactionsLoader.apply(
                                comments, details))
                // Suggested changes as GitLab web shows them, from GitLab's stored HTML (#368)
                .flatMap(com.gl4a.utils.SuggestedChanges::apply)
                // Some users (e.g. token bots) come back named "****" (#193)
                .map(com.gl4a.utils.MaskedNames::unmask)
                .compose(com.gl4a.utils.RxUtils.<com.gl4a.gitlab.model.GitLabComment,
                        TimelineItem>mapList(
                        c -> new TimelineItem.TimelineComment(c)))
                .subscribeOn(Schedulers.io());
    }

    @Override
    public String getMergeRequestHeadSha() {
        return mMergeRequest != null ? mMergeRequest.sha : null;
    }

    // ---- Override IssueFragmentBase API calls to use MR endpoints instead of Issue endpoints ----

    @Override
    public Single<?> onEditorDoSend(String comment) {
        com.gl4a.gitlab.service.GitLabMergeRequestService service =
                com.gl4a.ServiceFactory.get(com.gl4a.gitlab.service.GitLabMergeRequestService.class, false);
        java.util.Map<String, Object> req = new java.util.HashMap<>();
        req.put("body", comment);
        if (mReplyToThread != null) {
            return service.addDiscussionNote(mMergeRequest.projectId, mMergeRequest.iid,
                    mReplyToThread.discussionId(), req)
                    .map(com.gl4a.utils.ApiHelpers::throwOnFailure)
                    .compose(com.gl4a.utils.RxUtils::doInBackground);
        }
        return service.createComment(mMergeRequest.projectId, mMergeRequest.iid, req)
                .map(com.gl4a.utils.ApiHelpers::throwOnFailure)
                .compose(com.gl4a.utils.RxUtils::doInBackground);
    }

    @Override
    public io.reactivex.Single<com.gl4a.gitlab.model.GitLabReaction> addReaction(
            com.gl4a.widget.ReactionBar.Item item, String content) {
        com.gl4a.gitlab.service.GitLabAwardEmojiService service =
                com.gl4a.ServiceFactory.get(com.gl4a.gitlab.service.GitLabAwardEmojiService.class, false);
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("name", mapContentToEmojiName(content));
        return service.addMergeRequestAwardEmoji(mMergeRequest.projectId, mMergeRequest.iid, body)
                .map(r -> {
                    if (!r.isSuccessful() || r.body() == null)
                        throw new RuntimeException("Failed to add reaction: " + r.code());
                    com.gl4a.gitlab.model.GitLabAwardEmoji e = r.body();
                    com.gl4a.gitlab.model.GitLabReaction reaction = new com.gl4a.gitlab.model.GitLabReaction();
                    reaction.id = e.id; reaction.name = e.name; reaction.user = e.user;
                    return reaction;
                })
                .compose(com.gl4a.utils.RxUtils::doInBackground);
    }

    @Override
    public io.reactivex.Single<Boolean> deleteReaction(
            com.gl4a.widget.ReactionBar.Item item, long reactionId) {
        com.gl4a.gitlab.service.GitLabAwardEmojiService service =
                com.gl4a.ServiceFactory.get(com.gl4a.gitlab.service.GitLabAwardEmojiService.class, false);
        return service.deleteMergeRequestAwardEmoji(mMergeRequest.projectId, mMergeRequest.iid, reactionId)
                .map(r -> r.isSuccessful() || r.code() == 404)
                .compose(com.gl4a.utils.RxUtils::doInBackground);
    }

    @Override
    public io.reactivex.Single<java.util.List<com.gl4a.gitlab.model.GitLabReaction>> loadReactionDetails(
            com.gl4a.widget.ReactionBar.Item item, boolean bypassCache) {
        com.gl4a.gitlab.service.GitLabAwardEmojiService service =
                com.gl4a.ServiceFactory.get(com.gl4a.gitlab.service.GitLabAwardEmojiService.class, bypassCache);
        return service.getMergeRequestAwardEmojis(mMergeRequest.projectId, mMergeRequest.iid, 1, 100)
                .map(response -> {
                    java.util.List<com.gl4a.gitlab.model.GitLabReaction> result = new java.util.ArrayList<>();
                    if (response.isSuccessful() && response.body() != null) {
                        for (com.gl4a.gitlab.model.GitLabAwardEmoji e : response.body()) {
                            com.gl4a.gitlab.model.GitLabReaction r = new com.gl4a.gitlab.model.GitLabReaction();
                            r.id = e.id; r.name = e.name; r.user = e.user; r.createdAt = e.createdAt;
                            result.add(r);
                        }
                    }
                    return result;
                })
                .compose(com.gl4a.utils.RxUtils::doInBackground);
    }

    @Override
    public io.reactivex.Single<java.util.List<com.gl4a.gitlab.model.GitLabReaction>> loadReactionDetails(
            com.gl4a.gitlab.model.GitLabComment comment, boolean bypassCache) {
        com.gl4a.gitlab.service.GitLabAwardEmojiService service =
                com.gl4a.ServiceFactory.get(com.gl4a.gitlab.service.GitLabAwardEmojiService.class, bypassCache);
        return service.getMergeRequestNoteAwardEmojis(
                        mMergeRequest.projectId, mMergeRequest.iid, comment.id(), 1, 50)
                .map(response -> {
                    java.util.List<com.gl4a.gitlab.model.GitLabReaction> result = new java.util.ArrayList<>();
                    if (response.isSuccessful() && response.body() != null) {
                        for (com.gl4a.gitlab.model.GitLabAwardEmoji e : response.body()) {
                            com.gl4a.gitlab.model.GitLabReaction r = new com.gl4a.gitlab.model.GitLabReaction();
                            r.id = e.id; r.name = e.name; r.user = e.user; r.createdAt = e.createdAt;
                            result.add(r);
                        }
                    }
                    return result;
                })
                .compose(com.gl4a.utils.RxUtils::doInBackground);
    }

    @Override
    public io.reactivex.Single<com.gl4a.gitlab.model.GitLabReaction> addReaction(
            com.gl4a.gitlab.model.GitLabComment comment, String content) {
        com.gl4a.gitlab.service.GitLabAwardEmojiService service =
                com.gl4a.ServiceFactory.get(com.gl4a.gitlab.service.GitLabAwardEmojiService.class, false);
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("name", mapContentToEmojiName(content));
        return service.addMergeRequestNoteAwardEmoji(
                        mMergeRequest.projectId, mMergeRequest.iid, comment.id(), body)
                .map(r -> {
                    if (!r.isSuccessful() || r.body() == null)
                        throw new RuntimeException("Failed to add reaction: " + r.code());
                    com.gl4a.gitlab.model.GitLabAwardEmoji e = r.body();
                    com.gl4a.gitlab.model.GitLabReaction reaction = new com.gl4a.gitlab.model.GitLabReaction();
                    reaction.id = e.id; reaction.name = e.name; reaction.user = e.user;
                    return reaction;
                })
                .compose(com.gl4a.utils.RxUtils::doInBackground);
    }

    @Override
    public io.reactivex.Single<Boolean> deleteReaction(
            com.gl4a.gitlab.model.GitLabComment comment, long reactionId) {
        com.gl4a.gitlab.service.GitLabAwardEmojiService service =
                com.gl4a.ServiceFactory.get(com.gl4a.gitlab.service.GitLabAwardEmojiService.class, false);
        return service.deleteMergeRequestNoteAwardEmoji(
                        mMergeRequest.projectId, mMergeRequest.iid, comment.id(), reactionId)
                .map(r -> r.isSuccessful() || r.code() == 404)
                .compose(com.gl4a.utils.RxUtils::doInBackground);
    }

    @Override
    public void editComment(GitLabComment comment) {
        final @AttrRes int highlightColorAttr = mMergeRequest != null && mMergeRequest.isMerged()
                ? R.attr.colorPullRequestMerged
                : "closed".equals(mMergeRequest != null ? mMergeRequest.state() : "")
                        ? R.attr.colorMergeRequestClosed : R.attr.colorIssueOpen;

        // Pass projectId so EditMergeRequestCommentActivity can call the API without a lookup.
        long projectId = mMergeRequest != null ? mMergeRequest.projectId : -1L;
        int mrIid = mMergeRequest != null ? mMergeRequest.iid : 0;
        Intent intent = EditMergeRequestCommentActivity.makeIntent(
                getActivity(), mRepoOwner, mRepoName,
                projectId, mrIid,
                comment.id(), comment.body(), highlightColorAttr);
        mEditLauncher.launch(intent);
    }

    @Override
    protected Single<Response<Void>> doDeleteComment(GitLabComment comment) {
        GitLabMergeRequestService service =
                ServiceFactory.get(GitLabMergeRequestService.class, false);
        return service.deleteComment(
                mMergeRequest.projectId, mMergeRequest.iid, comment.id());
    }

    @Override
    public int getCommentEditorHintResId() {
        return getCommentHint(R.string.pull_request_comment_hint);
    }

    @Override
    public void onConfirmed(String tag, Parcelable data) {
        super.onConfirmed(tag, data);
    }
}
