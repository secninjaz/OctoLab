package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.ApiRequestException;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabUser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.Single;

/**
 * THE way reactions are added and removed with GraphQL, where GitLab has no REST award emoji
 * API: a group's own work item that isn't an epic and its notes (#377), and commit comments.
 * One request per tap, as REST's add and remove are, made as the screen's account
 * (WorkItemWidgets.graphQL).
 * <p>
 * {@code awardEmojiAdd} and {@code awardEmojiRemove}, not a toggle: a second tap, or a page
 * older than a reaction made elsewhere, never does the opposite of what was tapped. A reaction
 * already there when adding, or already gone when removing, counts as done, as REST's delete
 * takes a 404. A tap while the same reaction's request is under way sends nothing more.
 * <p>
 * GraphQL gives a reaction no ID, which the reaction bar removes one by. The viewer's own get
 * one here from the emoji's name ({@link #idFor}), so removing one knows which, and only the
 * viewer's own entry is taken off the list.
 */
public final class GraphQLReactions {
    private GraphQLReactions() {
    }

    // None of these is deprecated (gitlab.com's schema, 14 Dec 2026)
    static final String ADD = "mutation($input: AwardEmojiAddInput!) {"
            + " awardEmojiAdd(input: $input) { errors awardEmoji { name user { username } } } }";
    static final String REMOVE = "mutation($input: AwardEmojiRemoveInput!) {"
            + " awardEmojiRemove(input: $input) { errors } }";

    /**
     * A tap on a reaction whose request is already under way: nothing is sent, and it isn't a
     * failure to show (#378).
     */
    public static final class AlreadySent extends IllegalStateException {
        AlreadySent(String name) {
            super("Already sent: " + name);
        }
    }

    /** The reactions whose request is under way, by awardable and emoji name. */
    private static final Set<String> sInFlight =
            Collections.synchronizedSet(new HashSet<String>());

    /**
     * The ID the viewer's own reaction of {@code name} is kept by: below zero, so never a REST
     * ID; 0 for another's, or an emoji the app doesn't react with.
     */
    public static long idFor(@Nullable String name, @Nullable GitLabUser user,
            @Nullable String ownLogin) {
        if (!ApiHelpers.loginEquals(user, ownLogin)) return 0;
        // By its place in the shared table of reactions (GitLabReaction)
        int index = GitLabReaction.indexOfEmojiName(name);
        return index >= 0 ? -(index + 1) : 0;
    }

    /** The emoji name an ID from {@link #idFor} stands for, or null. */
    @Nullable
    static String nameOf(long id) {
        int index = (int) -id - 1;
        return id < 0 && index < GitLabReaction.EMOJI_COUNT
                ? GitLabReaction.emojiNameAt(index) : null;
    }

    /** A note's global ID, from its REST ID. */
    public static String noteId(long noteId) {
        return "gid://gitlab/Note/" + noteId;
    }

    /** Copies of {@code reactions}, the viewer's own with their ID ({@link #idFor}). */
    public static List<GitLabReaction> withOwnIds(@Nullable List<GitLabReaction> reactions,
            @Nullable String ownLogin) {
        List<GitLabReaction> result = new ArrayList<>();
        if (reactions == null) return result;
        for (GitLabReaction reaction : reactions) {
            GitLabReaction copy = new GitLabReaction();
            copy.name = reaction.name;
            copy.user = reaction.user;
            copy.createdAt = reaction.createdAt;
            copy.id = reaction.id != 0 ? reaction.id : idFor(reaction.name, reaction.user,
                    ownLogin);
            result.add(copy);
        }
        return result;
    }

    /** Adds the viewer's reaction {@code name} on {@code awardableId}. */
    public static Single<GitLabReaction> add(String awardableId, String name) {
        return send(ADD, "awardEmojiAdd", awardableId, name).map(answer -> {
            Object user = WorkItemWidgets.at(answer, "data", "awardEmojiAdd", "awardEmoji",
                    "user", "username");
            GitLabReaction reaction = new GitLabReaction();
            reaction.name = name;
            reaction.user = GitLabUser.create(user instanceof String ? (String) user
                    : Accounts.myUsername(), 0);
            reaction.id = idFor(name, reaction.user, reaction.user.username);
            return reaction;
        });
    }

    /** Removes the viewer's reaction {@code name} from {@code awardableId}. */
    public static Single<Boolean> remove(String awardableId, String name) {
        return send(REMOVE, "awardEmojiRemove", awardableId, name).map(answer -> true);
    }

    /** Removes the viewer's reaction kept by {@code reactionId} ({@link #idFor}). */
    public static Single<Boolean> removeOwn(String awardableId, long reactionId) {
        String name = nameOf(reactionId);
        if (name == null) {
            return Single.error(new IllegalArgumentException("Not an own reaction: "
                    + reactionId));
        }
        return remove(awardableId, name);
    }

    private static Single<Map<String, Object>> send(String mutation, String field,
            String awardableId, String name) {
        String key = awardableId + '\n' + name;
        return Single.defer(() -> {
            if (!sInFlight.add(key)) {
                return Single.error(new AlreadySent(name));
            }
            Map<String, Object> input = new HashMap<>();
            input.put("awardableId", awardableId);
            input.put("name", name);
            Map<String, Object> variables = new HashMap<>();
            variables.put("input", input);
            return WorkItemWidgets.graphQL(mutation, variables)
                    .map(answer -> {
                        if (WorkItemWidgets.at(answer, "data", field) == null) {
                            // Refused as a whole (no access, or no such item): GitLab's reason
                            throw new ApiRequestException(GraphQLNotes.firstMessage(
                                    WorkItemWidgets.at(answer, "errors")));
                        }
                        List<String> errors = refusals(WorkItemWidgets.at(answer, "data", field,
                                "errors"));
                        if (!errors.isEmpty()) {
                            throw new ApiRequestException(android.text.TextUtils.join(", ",
                                    errors));
                        }
                        return answer;
                    })
                    .doFinally(() -> sInFlight.remove(key));
        });
    }

    /**
     * GitLab's reasons for not doing it, but for its reaction being there already ("User has
     * already been taken") or gone already ("User has not awarded emoji of type … on the
     * awardable"): that is what was asked for.
     */
    static List<String> refusals(@Nullable Object errors) {
        List<String> result = new ArrayList<>();
        if (!(errors instanceof List)) return result;
        for (Object error : (List<?>) errors) {
            String message = String.valueOf(error);
            if (message.contains("already been taken") || message.contains("has not awarded")) {
                continue;
            }
            result.add(message);
        }
        return result;
    }
}
