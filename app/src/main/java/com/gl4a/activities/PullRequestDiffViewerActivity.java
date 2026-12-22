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

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.service.GitLabMergeRequestService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.SingleFactory;

import java.util.List;

import io.reactivex.Single;
import retrofit2.Response;

public class PullRequestDiffViewerActivity extends DiffViewerActivity<GitLabComment> {
    public static Intent makeIntent(Context context, String repoOwner, String repoName, int number,
            String commitSha, String path, String diff, List<GitLabComment> comments,
            int initialLine, int highlightStartLine, int highlightEndLine, boolean highlightIsRight,
            IntentUtils.InitialCommentMarker initialComment) {
        Intent intent = new Intent(context, PullRequestDiffViewerActivity.class)
                .putExtra("number", number);
        return DiffViewerActivity.fillInIntent(intent, repoOwner, repoName, commitSha, path,
                diff, comments, initialLine, highlightStartLine, highlightEndLine,
                highlightIsRight, initialComment);
    }

    private int mMergeRequestNumber;
    private long mProjectId = -1L;

    @Override
    protected void openCommentDialog(long id, long replyToId, String line, int position,
            int leftLine, int rightLine, GitLabComment commitComment) {
        String body = commitComment == null ? "" : commitComment.body();
        Intent intent = EditPullRequestDiffCommentActivity.makeIntent(this,
                mRepoOwner, mRepoName, mSha, mPath, line, leftLine, rightLine,
                position, id, body, mMergeRequestNumber, replyToId);
        mEditLauncher.launch(intent);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mMergeRequestNumber = extras.getInt("number", -1);
    }

    @Override
    protected Single<List<GitLabComment>> getCommentsSingle(boolean bypassCache) {
        return threadsSingle(bypassCache)
                // The colours of this file's suggested changes, unless already kept (#368)
                .flatMap(comments -> com.gl4a.utils.SuggestedChanges.colour(comments, mPath)
                        .subscribeOn(io.reactivex.schedulers.Schedulers.io()));
    }

    /** The merge request's comments on lines, every page of its threads. */
    private Single<List<GitLabComment>> threadsSingle(boolean bypassCache) {
        return projectIdSingle()
                .flatMap(projectId -> {
                    GitLabMergeRequestService service =
                            ServiceFactory.get(GitLabMergeRequestService.class, bypassCache);
                    // Every page: only the first 100 notes showed. Its threads, so each
                    // line's comments show thread by thread, as on GitLab (#392)
                    return ApiHelpers.<com.gl4a.gitlab.model.GitLabDiscussion>allPages(
                            page -> service.getDiscussions(projectId, mMergeRequestNumber,
                                    page, 100))
                            .map(com.gl4a.gitlab.model.GitLabDiscussion::flatten);
                })
                .compose(RxUtils.<GitLabComment>filter(c -> c.position() != null));
    }

    /**
     * The project's ID: known once its comments were loaded, else GitLab's for its path
     * (kept by SingleFactory, so known already when opened from the merge request). Comments
     * handed over from the merge request left it unknown, so Delete failed (#392).
     */
    private Single<Long> projectIdSingle() {
        if (mProjectId >= 0) return Single.just(mProjectId);
        return SingleFactory.getProjectId(mRepoOwner, mRepoName)
                .doOnSuccess(id -> mProjectId = id);
    }

    /** Only the threads: resolving one needs nothing else asked again (#392). */
    @Override
    protected Single<List<GitLabComment>> reloadThreadsSingle() {
        return threadsSingle(true);
    }

    @Override
    protected boolean isMergeRequest() {
        return true;
    }

    @Override
    protected boolean canReactToComments() {
        return true;
    }

    @Override
    protected boolean canResolveThreads() {
        return true;
    }

    // The Discussion tab's requests for a comment's reactions and its thread (#392)

    @Override
    protected Single<List<com.gl4a.gitlab.model.GitLabReaction>> loadCommentReactions(
            GitLabComment comment, boolean bypassCache) {
        return projectIdSingle().flatMap(projectId -> com.gl4a.utils.MergeRequestNotes
                .loadReactions(projectId, mMergeRequestNumber, comment.id(), bypassCache));
    }

    @Override
    protected Single<com.gl4a.gitlab.model.GitLabReaction> addCommentReaction(
            GitLabComment comment, String content) {
        return projectIdSingle().flatMap(projectId -> com.gl4a.utils.MergeRequestNotes
                .addReaction(projectId, mMergeRequestNumber, comment.id(), content));
    }

    @Override
    protected Single<Boolean> removeCommentReaction(GitLabComment comment, long reactionId) {
        return projectIdSingle().flatMap(projectId -> com.gl4a.utils.MergeRequestNotes
                .removeReaction(projectId, mMergeRequestNumber, comment.id(), reactionId));
    }

    @Override
    protected Single<Boolean> resolveThreadSingle(String discussionId, boolean resolve) {
        return projectIdSingle().flatMap(projectId -> com.gl4a.utils.MergeRequestNotes
                .resolveThread(projectId, "merge_requests", mMergeRequestNumber, discussionId,
                        resolve));
    }

    @Override
    protected Uri createUrl(String lineId, long replyId) {
        Uri.Builder builder = IntentUtils.createBaseUriForRepo(mRepoOwner, mRepoName)
                .appendPath("-")
                .appendPath("merge_requests")
                .appendPath(String.valueOf(mMergeRequestNumber))
                .appendPath("diffs");
        if (replyId > 0L) {
            builder.fragment("note_" + replyId);
        } else {
            builder.fragment("diff-" + ApiHelpers.sha256Of(mPath) + lineId);
        }
        return builder.build();
    }

    @Override
    protected Intent navigateUp() {
        return PullRequestActivity.makeIntent(this, mRepoOwner, mRepoName, mMergeRequestNumber);
    }

    /**
     * The merge request's head, passed in: comments whose position is on an older version
     * aren't shown, as on GitLab's Changes tab; they stay in the Overview (#392).
     */
    @Override
    protected String latestHeadSha() {
        return mSha;
    }

    @Override
    protected Single<Response<Void>> deleteCommentSingle(long id) {
        // The Discussion tab's request (PullRequestConversationFragment.doDeleteComment): a
        // comment on a line is a note of the merge request as any other
        GitLabMergeRequestService service =
                ServiceFactory.get(GitLabMergeRequestService.class, false);
        return projectIdSingle().flatMap(projectId ->
                service.deleteComment(projectId, mMergeRequestNumber, id));
    }
}
