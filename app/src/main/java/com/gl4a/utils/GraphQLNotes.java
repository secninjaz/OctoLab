package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.ApiRequestException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;

/**
 * THE way comments are written, edited and deleted with GraphQL, where GitLab has no REST API
 * for them: a group's own work item that isn't an epic (#377). {@code createNote} (also a reply
 * in a thread, by its discussion), {@code updateNote} and {@code destroyNote}, none of them or
 * their fields deprecated on gitlab.com; one request each, made as the screen's account
 * (WorkItemWidgets.graphQL). GitLab's reason when it refuses.
 */
public final class GraphQLNotes {
    private GraphQLNotes() {
    }

    static final String CREATE = "mutation($input: CreateNoteInput!) {"
            + " createNote(input: $input) { errors note { id } } }";
    static final String UPDATE = "mutation($input: UpdateNoteInput!) {"
            + " updateNote(input: $input) { errors note { id } } }";
    static final String DESTROY = "mutation($input: DestroyNoteInput!) {"
            + " destroyNote(input: $input) { errors } }";
    static final String RESOLVE = "mutation($input: DiscussionToggleResolveInput!) {"
            + " discussionToggleResolve(input: $input) { errors discussion { resolved } } }";

    /** A note's global ID, from its REST ID: the one shared helper, GraphQLReactions'. */
    public static String noteId(long noteId) {
        return GraphQLReactions.noteId(noteId);
    }

    /** A thread's global ID, from its REST discussion ID. */
    public static String discussionId(String discussionId) {
        return "gid://gitlab/Discussion/" + discussionId;
    }

    /** A comment on {@code noteableId}, or with {@code discussionId} a reply in that thread. */
    public static Single<Map<String, Object>> create(String noteableId, String body,
            @Nullable String discussionId) {
        Map<String, Object> input = new HashMap<>();
        input.put("noteableId", noteableId);
        input.put("body", body);
        if (discussionId != null) input.put("discussionId", discussionId(discussionId));
        return send(CREATE, "createNote", input);
    }

    /** The comment {@code noteId} with {@code body} as its text. */
    public static Single<Map<String, Object>> update(long noteId, String body) {
        Map<String, Object> input = new HashMap<>();
        input.put("id", noteId(noteId));
        input.put("body", body);
        return send(UPDATE, "updateNote", input);
    }

    /** The thread {@code discussionId} resolved, or with {@code resolve} false reopened (#378). */
    public static Single<Map<String, Object>> resolve(String discussionId, boolean resolve) {
        Map<String, Object> input = new HashMap<>();
        input.put("id", discussionId(discussionId));
        input.put("resolve", resolve);
        return send(RESOLVE, "discussionToggleResolve", input);
    }

    /** The comment {@code noteId} deleted. */
    public static Single<Map<String, Object>> destroy(long noteId) {
        Map<String, Object> input = new HashMap<>();
        input.put("id", noteId(noteId));
        return send(DESTROY, "destroyNote", input);
    }

    /**
     * The first of GitLab's error messages, or null when it gave none, so what's shown is the
     * app's own words rather than "null" (#378).
     */
    @Nullable
    static String firstMessage(@Nullable Object errors) {
        Object first = errors instanceof List && !((List<?>) errors).isEmpty()
                ? ((List<?>) errors).get(0) : null;
        Object message = first instanceof Map ? ((Map<?, ?>) first).get("message") : null;
        return message instanceof String && !((String) message).trim().isEmpty()
                ? (String) message : null;
    }

    private static Single<Map<String, Object>> send(String mutation, String field,
            Map<String, Object> input) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("input", input);
        return WorkItemWidgets.graphQL(mutation, variables).map(answer -> {
            if (WorkItemWidgets.at(answer, "data", field) == null) {
                // Refused as a whole (no access, or no such note): GitLab's reason
                throw new ApiRequestException(firstMessage(WorkItemWidgets.at(answer,
                        "errors")));
            }
            Object errors = WorkItemWidgets.at(answer, "data", field, "errors");
            if (errors instanceof List && !((List<?>) errors).isEmpty()) {
                throw new ApiRequestException(android.text.TextUtils.join(", ",
                        (List<?>) errors));
            }
            return answer;
        });
    }
}
