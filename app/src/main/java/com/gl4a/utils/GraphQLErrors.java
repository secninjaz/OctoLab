package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.squareup.moshi.JsonAdapter;
import com.squareup.moshi.Moshi;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GitLab's GraphQL errors, for the debug log (#378): GitLab answers them with HTTP 200, so the
 * log's request line alone showed a refused reaction as done. Only GitLab's messages and which
 * operation they came from ("mutation awardEmojiAdd"), never the request's variables (the
 * user's text, IDs). Plain Java.
 */
public final class GraphQLErrors {
    private GraphQLErrors() {
    }

    private static final int MAX_LENGTH = 300;
    private static final Pattern OPERATION = Pattern.compile(
            "^\\s*(query|mutation)\\b[^{]*\\{\\s*(?:\\w+\\s*:\\s*)?(\\w+)");
    /** Something like "group/project" or "a/b/c" in a message. */
    private static final Pattern PATH = Pattern.compile("[\\w.-]+(?:/[\\w.-]+)+");
    private static final JsonAdapter<Object> JSON = new Moshi.Builder().build()
            .adapter(Object.class);

    /**
     * "mutation awardEmojiAdd: <GitLab's messages>" for an answer with errors, or null for one
     * without. {@code requestBody} is the request's JSON ({@code query}, {@code variables}).
     */
    @Nullable
    public static String summary(@Nullable String requestBody, @Nullable String responseBody) {
        String errors = errors(responseBody);
        if (errors == null) return null;
        return line(operation(requestBody), errors);
    }

    /**
     * Whether an answer may hold errors, before it's parsed a second time (#389): the
     * {@code "errors"} key, top level or in a mutation's payload. A quote inside a value is
     * escaped, so text such as a commit message saying "error" doesn't count.
     */
    static boolean mayHaveErrors(@Nullable String responseBody) {
        return responseBody != null && responseBody.contains("\"errors\"");
    }

    /** The log line's text: the operation and its errors, cut to a readable length. */
    public static String line(String operation, String errors) {
        String text = operation + ": " + errors;
        return text.length() > MAX_LENGTH ? text.substring(0, MAX_LENGTH) + "…" : text;
    }

    /**
     * GitLab's error messages in {@code responseBody}, as {@link #loggable}, or null for an
     * answer without errors: the request is only read when there are some.
     */
    @Nullable
    public static String errors(@Nullable String responseBody) {
        // Parsed only when GitLab's "errors" key is there (#389)
        if (!mayHaveErrors(responseBody)) return null;
        Object answer = parse(responseBody);
        if (!(answer instanceof Map)) return null;
        List<String> messages = new ArrayList<>();
        // Refused as a whole: top-level errors
        addMessages(messages, ((Map<?, ?>) answer).get("errors"));
        // Refused in a mutation's payload: data.<mutation>.errors, a list of strings
        Object data = ((Map<?, ?>) answer).get("data");
        if (data instanceof Map) {
            for (Object payload : ((Map<?, ?>) data).values()) {
                if (payload instanceof Map) {
                    addMessages(messages, ((Map<?, ?>) payload).get("errors"));
                }
            }
        }
        if (messages.isEmpty()) return null;
        return loggable(String.join("; ", messages));
    }

    /**
     * THE way GitLab's words go into the debug log (#157, #378), which is shared: what it quotes
     * (names, titles, the user's own values) as "…", and paths (a group's or project's) as
     * "<path>". An apostrophe inside a word ("don't") isn't a quote.
     */
    public static String loggable(@Nullable String message) {
        if (message == null) return "";
        String unquoted = QUOTED.matcher(message).replaceAll("\u2026");
        return PATH.matcher(unquoted).replaceAll("<path>");
    }

    /** Text GitLab quotes: "…", or '…' not within a word. */
    private static final Pattern QUOTED = Pattern.compile(
            "\"[^\"]*\"|(?<![\\w])'[^']*'(?![\\w])");

    /** "mutation awardEmojiAdd" or "query group", from the request's query; "graphql" else. */
    public static String operation(@Nullable String requestBody) {
        Object request = requestBody != null ? parse(requestBody) : null;
        Object query = request instanceof Map ? ((Map<?, ?>) request).get("query") : null;
        if (query instanceof String) {
            Matcher m = OPERATION.matcher((String) query);
            if (m.find()) return m.group(1) + " " + m.group(2);
        }
        return "graphql";
    }

    private static void addMessages(List<String> messages, @Nullable Object errors) {
        if (!(errors instanceof List)) return;
        for (Object error : (List<?>) errors) {
            Object message = error instanceof Map ? ((Map<?, ?>) error).get("message") : error;
            if (message instanceof String && !((String) message).trim().isEmpty()) {
                messages.add(((String) message).trim());
            }
        }
    }

    @Nullable
    private static Object parse(String json) {
        try {
            return JSON.fromJson(json);
        } catch (Exception e) {
            return null;
        }
    }
}
