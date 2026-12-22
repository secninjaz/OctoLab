package com.gl4a.utils;

import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabAwardEmoji;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.service.GitLabAwardEmojiService;
import com.gl4a.gitlab.service.GitLabIssueService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;

/**
 * THE requests behind a merge request comment's actions: its reactions (who reacted, adding
 * and removing the user's, RestReactions) and resolving its thread. The merge request's
 * Discussion tab (PullRequestConversationFragment, IssueFragmentBase) and the diff viewer's
 * comment cards (#392) both use them, so a comment behaves the same on either.
 */
public final class MergeRequestNotes {
    private MergeRequestNotes() {
    }

    /** Who reacted to note {@code noteId} of merge request {@code iid}, with each one's ID. */
    public static Single<List<GitLabReaction>> loadReactions(long projectId, int iid,
            long noteId, boolean bypassCache) {
        GitLabAwardEmojiService service =
                ServiceFactory.get(GitLabAwardEmojiService.class, bypassCache);
        return service.getMergeRequestNoteAwardEmojis(projectId, iid, noteId, 1, 50)
                .map(response -> {
                    List<GitLabReaction> result = new ArrayList<>();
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

    /** Adds the user's {@code content} reaction to the note. */
    public static Single<GitLabReaction> addReaction(long projectId, int iid, long noteId,
            String content) {
        GitLabAwardEmojiService service = ServiceFactory.get(GitLabAwardEmojiService.class, false);
        Map<String, Object> body = new HashMap<>();
        body.put("name", GitLabReaction.emojiNameOf(content));
        // GitLab's reason when it refuses; one there already gets its real ID (#378)
        return RestReactions.added(
                        service.addMergeRequestNoteAwardEmoji(projectId, iid, noteId, body),
                        (String) body.get("name"),
                        Single.defer(() -> loadReactions(projectId, iid, noteId, true)))
                .compose(RxUtils::doInBackground);
    }

    /** Removes the user's reaction {@code reactionId} from the note. */
    public static Single<Boolean> removeReaction(long projectId, int iid, long noteId,
            long reactionId) {
        GitLabAwardEmojiService service = ServiceFactory.get(GitLabAwardEmojiService.class, false);
        // Gone already counts as done; GitLab's reason when it refuses; never by an ID that
        // isn't GitLab's (#378)
        return RestReactions.removed(reactionId,
                        id -> service.deleteMergeRequestNoteAwardEmoji(projectId, iid, noteId, id),
                        Single.defer(() -> loadReactions(projectId, iid, noteId, true)))
                .compose(RxUtils::doInBackground);
    }

    /**
     * THE request resolving or unresolving a thread of an issue or merge request
     * ({@code noteableType} "issues" or "merge_requests", #206).
     */
    public static Single<Boolean> resolveThread(long projectId, String noteableType, int iid,
            String discussionId, boolean resolve) {
        return ServiceFactory.get(GitLabIssueService.class, false)
                .resolveDiscussion(projectId, noteableType, iid, discussionId, resolve)
                .map(ApiHelpers::mapToBooleanOrThrowOnFailure);
    }
}
