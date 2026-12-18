package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import androidx.annotation.AttrRes;

import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.utils.GraphQLNotes;

import io.reactivex.Single;

/**
 * Edit a comment on a group's own work item that isn't an epic, e.g. a group-level issue
 * (#377): GraphQL's updateNote, as GitLab has no REST API for it. The issue page's editor.
 */
public class EditGroupWorkItemCommentActivity extends EditCommentActivity {
    public static Intent makeIntent(Context context, long id, String body,
            @AttrRes int highlightColorAttr) {
        return EditCommentActivity.fillInIntent(
                new Intent(context, EditGroupWorkItemCommentActivity.class), null, null, id,
                0L, body, highlightColorAttr);
    }

    @Override
    protected Single<GitLabComment> createComment(String repoOwner, String repoName,
            String body, long replyToCommentId) {
        // Only editing comes here: new comments and replies are sent from the page itself
        return Single.error(new UnsupportedOperationException("Comments are added on the page"));
    }

    @Override
    protected Single<GitLabComment> editComment(String repoOwner, String repoName,
            long commentId, String body) {
        return GraphQLNotes.update(commentId, body).map(answer -> {
            GitLabComment comment = new GitLabComment();
            comment.id = commentId;
            comment.body = body;
            return comment;
        });
    }
}
