package com.gl4a.fragment;

import android.content.Intent;
import androidx.annotation.AttrRes;
import android.view.View;
import android.widget.TextView;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.EditIssueCommentActivity;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.service.GitLabIssueService;
import com.gl4a.model.TimelineItem;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.NoteReactionsLoader;
import com.gl4a.utils.RxUtils;

import java.util.List;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;
import retrofit2.Response;

public class IssueFragment extends IssueFragmentBase {
    public static IssueFragment newInstance(String repoOwner, String repoName, GitLabIssue issue,
            boolean isCollaborator, IntentUtils.InitialCommentMarker initialComment) {
        IssueFragment f = new IssueFragment();
        f.setArguments(buildArgs(repoOwner, repoName, issue, isCollaborator, initialComment));
        return f;
    }

    public void updateState(GitLabIssue issue) {
        mIssue = issue;
        assignHighlightColor();
        reloadEvents(false);
    }

    @Override
    protected void bindSpecialViews(View headerView) {
        TextView tvPull = headerView.findViewById(R.id.tv_pull);
        // GitLab issues are not linked to MRs via diffUrl; hide the pull-link view
        tvPull.setVisibility(View.GONE);
    }

    @Override
    protected void assignHighlightColor() {
        if ("closed".equals(mIssue.state())) {
            setHighlightColors(R.attr.colorIssueClosed, R.attr.colorIssueClosedDark);
        } else {
            setHighlightColors(R.attr.colorIssueOpen, R.attr.colorIssueOpenDark);
        }
    }

    @Override
    public void onClick(View v) {
        super.onClick(v);
    }

    @Override
    protected Single<List<TimelineItem>> onCreateDataSingle(boolean bypassCache) {
        final int issueIid = mIssue.number();
        final long projectId = mIssue.projectId;
        final GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, bypassCache);

        // Discussions rather than flat notes, so replies can be shown under their thread (#123).
        return ApiHelpers.PageIterator
                .<com.gl4a.gitlab.model.GitLabDiscussion>toSingle(page -> service.getDiscussions(projectId, issueIid, (int) page, 100)
                        .map(response -> {
                            if (!response.isSuccessful() || response.body() == null) {
                                return retrofit2.Response.<com.gl4a.gitlab.model.GitLabPage<
                                        com.gl4a.gitlab.model.GitLabDiscussion>>error(
                                        response.errorBody(), response.raw());
                            }
                            return retrofit2.Response.success(ApiHelpers.toPage(response));
                        }))
                // Label/milestone/state changes live in resource events, not notes (#180).
                .zipWith(com.gl4a.utils.TimelineEvents.load(projectId, false, issueIid, bypassCache),
                        com.gl4a.gitlab.model.GitLabDiscussion::flattenWithEvents)
                // Include system notes (mentions in commits, state changes, etc.)
                // so the issue timeline matches GitLab web. System notes render with
                // a distinct appearance via CommentViewHolder.isSystemNote().
                // Reactions for all notes come from one GraphQL query instead of per row (#162).
                .zipWith(NoteReactionsLoader.load(false, mIssue.id(), bypassCache),
                        NoteReactionsLoader::apply)
                // Some users (e.g. token bots) come back named "****" (#193)
                .map(com.gl4a.utils.MaskedNames::unmask)
                .compose(RxUtils.<GitLabComment, TimelineItem>mapList(
                        c -> new TimelineItem.TimelineComment(c)))
                .subscribeOn(Schedulers.io());
    }

    @Override
    public void editComment(GitLabComment comment) {
        @AttrRes int highlightColorAttr = "closed".equals(mIssue.state())
                ? R.attr.colorIssueClosed : R.attr.colorIssueOpen;
        // Pass mIssue.projectId so EditIssueCommentActivity does not have to do a redundant lookup.
        Intent intent = EditIssueCommentActivity.makeIntent(getActivity(), mRepoOwner, mRepoName,
                mIssue.projectId, mIssue.number(), comment.id(), comment.body(), highlightColorAttr);
        // Its preview formatted against the issue's project, as its comments are (#378)
        intent.putExtra(com.gl4a.activities.EditCommentActivity.EXTRA_MARKDOWN_PROJECT,
                getMarkdownProjectPath());
        mEditLauncher.launch(intent);
    }

    @Override
    protected Single<Response<Void>> doDeleteComment(GitLabComment comment) {
        GitLabIssueService service = ServiceFactory.get(GitLabIssueService.class, false);
        return service.deleteComment(mIssue.projectId, mIssue.number(), comment.id());
    }

    @Override
    public int getCommentEditorHintResId() {
        return getCommentHint(R.string.issue_comment_hint);
    }
}
