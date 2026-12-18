package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.ApiRequestException;
import com.gl4a.gitlab.model.GitLabAwardEmoji;
import com.gl4a.gitlab.model.GitLabReaction;

import java.util.List;

import io.reactivex.Single;
import io.reactivex.functions.Function;
import retrofit2.Response;

/**
 * THE way reactions are added and removed over REST (issues, merge requests, an older server's
 * epics, and their comments), so the reaction bar always holds GitLab's own award ID (#378).
 * <p>
 * GitLab answers a reaction that's there already ("Name has already been taken") without its
 * ID. Only then, the item's or comment's reactions are asked once more, through the page's
 * own request for them, and the viewer's reaction of that emoji gets its real ID; until it
 * has one, it's kept by its emoji ({@link GraphQLReactions#idFor}). A reaction without a real
 * ID is never removed by it: its ID is looked up the same way first, so no DELETE is sent for
 * an award that isn't GitLab's.
 */
public final class RestReactions {
    private RestReactions() {
    }

    /**
     * The reaction {@code name} added by {@code request}; when GitLab says it's there already,
     * with its real ID from {@code reactions} (the item's or comment's, asked anew).
     */
    public static Single<GitLabReaction> added(
            Single<Response<GitLabAwardEmoji>> request, String name,
            Single<List<GitLabReaction>> reactions) {
        return request.map(response -> ApiHelpers.reactionAdded(response, name))
                .flatMap(reaction -> reaction.id > 0 ? Single.just(reaction)
                        : reactions.map(list -> {
                            long id = ownId(list, name, Accounts.myUsername());
                            if (id > 0) reaction.id = id;
                            return reaction;
                        }).onErrorReturnItem(reaction));
    }

    /**
     * The viewer's reaction {@code reactionId} removed by {@code delete}. One kept by its emoji
     * (no real ID yet) has its ID looked up in {@code reactions} first; gone already counts as
     * done, as GitLab's 404 does.
     */
    public static Single<Boolean> removed(long reactionId,
            Function<Long, Single<Response<Void>>> delete,
            Single<List<GitLabReaction>> reactions) {
        if (reactionId > 0) {
            return Single.defer(() -> delete.apply(reactionId)).map(ApiHelpers::reactionRemoved);
        }
        String name = GraphQLReactions.nameOf(reactionId);
        if (name == null) {
            // Not one the app can tell: nothing sent, said so in the app's words
            return Single.error(new ApiRequestException((String) null));
        }
        return reactions.flatMap(list -> {
            long id = ownId(list, name, Accounts.myUsername());
            return id > 0 ? delete.apply(id).map(ApiHelpers::reactionRemoved)
                    : Single.just(Boolean.TRUE);
        });
    }

    /** The real ID of the viewer's reaction {@code name} in {@code reactions}, or 0. */
    static long ownId(@Nullable List<GitLabReaction> reactions, String name,
            @Nullable String ownLogin) {
        if (reactions == null) return 0;
        for (GitLabReaction reaction : reactions) {
            if (reaction != null && reaction.id > 0 && name.equals(reaction.name)
                    && ApiHelpers.loginEquals(reaction.user, ownLogin)) {
                return reaction.id;
            }
        }
        return 0;
    }
}
