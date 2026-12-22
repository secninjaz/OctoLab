package com.gl4a.utils;

import android.util.Log;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabNoteReactionsResponse;
import com.gl4a.gitlab.model.GitLabNotesByIdResponse;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabGraphQLService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import retrofit2.Response;

/**
 * Loads the award emoji and edit details of every note on an issue or MR in one paged GraphQL
 * query, so the timeline can show reactions (#162) and "Edited … by …" (#151) from loaded data
 * instead of fetching them per row while scrolling. REST's notes API has neither.
 */
public final class NoteReactionsLoader {
    /** A note's reactions and who last edited it (null editor: never edited). */
    public static final class NoteDetails {
        final List<GitLabReaction> reactions;
        final String lastEditedAt;
        final GitLabUser lastEditedBy;
        final String bodyHtml;
        /** GitLab's userPermissions.resolveNote; null where not asked or not said (#386). */
        final Boolean canResolve;

        NoteDetails(List<GitLabReaction> reactions, String lastEditedAt, GitLabUser lastEditedBy,
                String bodyHtml) {
            this(reactions, lastEditedAt, lastEditedBy, bodyHtml, null);
        }

        NoteDetails(List<GitLabReaction> reactions, String lastEditedAt, GitLabUser lastEditedBy,
                String bodyHtml, Boolean canResolve) {
            this.reactions = reactions;
            this.lastEditedAt = lastEditedAt;
            this.lastEditedBy = lastEditedBy;
            this.bodyHtml = bodyHtml;
            this.canResolve = canResolve;
        }
    }

    // bodyHtml: GitLab's stored rendering, shown as GitLab web does instead of rendering each
    // note again on the markdown API (#199)
    private static final String NOTE_FIELDS = "id bodyHtml"
            + " lastEditedAt lastEditedBy { username name }"
            + " awardEmoji { nodes { name user { username } } }";
    /**
     * Whether GitLab lets the user resolve each note's thread (userPermissions.resolveNote,
     * not deprecated), asked with an issue's or merge request's notes, so Resolve / Unresolve
     * thread is offered only where GitLab allows it, as GitLab web does, in the same request
     * (#386); 4 more of the complexity a query. The optional part: a server whose answer
     * refuses it is asked the same page again at once without it, and remembered for good
     * ({@link #RESOLVE_PERMISSION_CAPABILITY}), so its reactions and stored HTML load as
     * before and Resolve is offered as before. A commit's notes aren't resolvable, so its
     * queries don't ask it.
     * <p>
     * GitLab also has {@code Discussion.userPermissions.resolveNote}, with the same value: its
     * policy is the first note's (Discussion#can_resolve? asks resolve_note of first_note),
     * checked on gitlab.com for gitlab-org/cli !4809. It isn't used because these queries ask
     * notes, not threads: an issue's has no threads connection, and a merge request's asks its
     * threads only for their code lines, on GitLab 19.1 and later, so the threads' would cost
     * a second connection, paged on its own, where the notes' costs one field each. The
     * thread takes its first note's instead ({@link #applyResolvePermission}).
     */
    static final String RESOLVE_PERMISSION = " userPermissions { resolveNote }";

    /** Servers that refused {@link #RESOLVE_PERMISSION} (false): asked without it. */
    static final String RESOLVE_PERMISSION_CAPABILITY = "note_resolve_permission";

    /** An issue's or merge request's notes, with the resolve permission or without it. */
    static String query(boolean isMergeRequest, boolean withResolvePermission) {
        return "query($id: " + (isMergeRequest ? "MergeRequestID" : "IssueID")
                + "!, $after: String) {"
                + " noteable: " + (isMergeRequest ? "mergeRequest" : "issue") + "(id: $id) {"
                + " notes(first: 100, after: $after) {"
                + " pageInfo { hasNextPage endCursor }"
                + " nodes { " + noteFields(withResolvePermission) + " }"
                + " } } }";
    }

    private static String noteFields(boolean withResolvePermission) {
        return withResolvePermission ? NOTE_FIELDS + RESOLVE_PERMISSION : NOTE_FIELDS;
    }

    /**
     * A merge request's notes as {@link #query}, with its threads' code lines in the same
     * answer (#355): GitLab's truncatedDiffLines (GitLab 19.1 and later), the lines GitLab web
     * shows above a thread, syntax coloured. Each connection is asked for until it has no next
     * page; 55 of the complexity limit (200 signed out, 250 signed in) on gitlab.com,
     * 51 without the notes' resolve permission (#386).
     */
    static String mergeRequestQuery(boolean withResolvePermission) {
        return "query($id: MergeRequestID!, $after: String, $discussionsAfter: String,"
                + " $withNotes: Boolean!, $withDiffLines: Boolean!) {"
                + " noteable: mergeRequest(id: $id) {"
                + " notes(first: 100, after: $after) @include(if: $withNotes) {"
                + " pageInfo { hasNextPage endCursor }"
                + " nodes { " + noteFields(withResolvePermission) + " }"
                + " }"
                + " discussions(first: 100, after: $discussionsAfter)"
                + " @include(if: $withDiffLines) {"
                + " pageInfo { hasNextPage endCursor }"
                + " nodes { id truncatedDiffLines { oldLine newLine type text richText } }"
                + " } } }";
    }

    /** A notes query, with the resolve permission or without it. */
    private interface NotesQuery {
        String build(boolean withResolvePermission);
    }

    /** How a notes query is sent: to GitLab's GraphQL endpoint; elsewhere in tests. */
    interface Fetcher {
        Response<GitLabNoteReactionsResponse> fetch(Map<String, Object> body);
    }

    @androidx.annotation.VisibleForTesting
    static Fetcher sFetcher = body -> ServiceFactory.getGraphQL(GitLabGraphQLService.class)
            .getNoteReactions(body).blockingGet();

    /**
     * One page of a notes query as the server takes it: with the resolve permission unless
     * {@code withPermission[0]} is false (the server refused it before); if the answer refuses
     * it now (a schema error naming it), the server is remembered without it, for good, and
     * the same page asked again at once without it, so nothing else is lost (#386).
     * {@code withPermission[0]} is left saying whether it's asked.
     */
    private static Response<GitLabNoteReactionsResponse> fetchPage(
            @androidx.annotation.Nullable String server, NotesQuery query,
            Map<String, Object> variables, boolean[] withPermission) {
        Response<GitLabNoteReactionsResponse> response =
                sFetcher.fetch(body(query.build(withPermission[0]), variables));
        if (withPermission[0] && refusedResolvePermission(response.body())) {
            ServerCapabilities.putBoolean(server, RESOLVE_PERMISSION_CAPABILITY, false);
            withPermission[0] = false;
            response = sFetcher.fetch(body(query.build(false), variables));
        }
        return response;
    }

    private static Map<String, Object> body(String query, Map<String, Object> variables) {
        Map<String, Object> body = new HashMap<>();
        body.put("query", query);
        body.put("variables", variables);
        return body;
    }

    /** Whether {@code server} is asked the notes' resolve permission: unless it refused it. */
    static boolean asksResolvePermission(@androidx.annotation.Nullable String server) {
        return ServerCapabilities.getBoolean(server, RESOLVE_PERMISSION_CAPABILITY, true);
    }

    /**
     * Whether an answer refuses the resolve permission: a schema error (a field or type the
     * server hasn't, ServerCapabilities.isSchemaError) naming it. Other errors aren't
     * remembered and fail as before.
     */
    static boolean refusedResolvePermission(@androidx.annotation.Nullable
            GitLabNoteReactionsResponse payload) {
        if (payload == null || payload.errors == null) return false;
        for (Object error : payload.errors) {
            String text = String.valueOf(error);
            if (ServerCapabilities.isSchemaError(error) && (text.contains("userPermissions")
                    || text.contains("resolveNote") || text.contains("NotePermissions"))) {
                return true;
            }
        }
        return false;
    }

    /** GitLab instances without truncatedDiffLines (before 19.1): not asked for again. */
    private static final java.util.Set<String> sNoDiffLines =
            Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    /** A merge request's note details and its threads' code lines, as GitLab web shows them. */
    public static final class MergeRequestDetails {
        final Map<Long, NoteDetails> notes;
        /** By the thread's (REST) discussion ID; only threads GitLab gave lines for. */
        final Map<String, List<DiffLines.Line>> diffLines;

        MergeRequestDetails(Map<Long, NoteDetails> notes,
                Map<String, List<DiffLines.Line>> diffLines) {
            this.notes = notes;
            this.diffLines = diffLines;
        }
    }

    private NoteReactionsLoader() {}

    /**
     * Like {@link #load} for a merge request, with the code lines GitLab web shows above each
     * thread on its changes in the same request (#355). On a server without them (before
     * GitLab 19.1, remembered) or when they fail, the notes are asked for without them, and
     * the threads take their lines from the diff (DiffSnippetLoader). Emits no details at all
     * if GraphQL is unavailable or the query fails.
     */
    public static Single<MergeRequestDetails> loadMergeRequest(long globalId,
            boolean bypassCache) {
        return Single.fromCallable(() -> loadMergeRequestPages(globalId, bypassCache))
                .onErrorReturn(error -> {
                    Log.d(Gl4Application.LOG_TAG, "GraphQL note reactions unavailable", error);
                    return new MergeRequestDetails(Collections.emptyMap(),
                            Collections.emptyMap());
                });
    }

    /** {@link #apply(List, Map)}, then each diff thread's code lines from GitLab (#355). */
    public static List<GitLabComment> apply(List<GitLabComment> comments,
            MergeRequestDetails details) {
        apply(comments, details.notes);
        for (GitLabComment comment : comments) {
            String discussionId = comment.discussionId();
            List<DiffLines.Line> lines = discussionId != null
                    ? details.diffLines.get(discussionId) : null;
            if (lines != null && !lines.isEmpty() && comment.diffPosition != null) {
                comment.withGitLabDiffLines(DiffLines.highlightFrom(lines,
                        DiffLines.highlightStart(lines, comment.diffPosition)));
            }
        }
        return comments;
    }

    private static MergeRequestDetails loadMergeRequestPages(long globalId,
            boolean bypassCache) throws Exception {
        String instance = Gl4Application.get().getInstanceUrl();
        if (instance != null && !sNoDiffLines.contains(instance)) {
            try {
                return loadWithDiffLines(ServiceFactory.currentServer(), globalId);
            } catch (Exception e) {
                // Older than GitLab 19.1: "Field 'truncatedDiffLines' doesn't exist on type
                // 'Discussion'". Anything else (e.g. a file GitLab couldn't read) is asked for
                // again on the next load.
                String message = e.getMessage();
                if (message != null && message.contains("truncatedDiffLines")
                        && (message.contains("doesn't exist")
                                || message.contains("undefinedField"))) {
                    sNoDiffLines.add(instance);
                }
                Log.d(Gl4Application.LOG_TAG, "GraphQL diff thread lines unavailable", e);
            }
        }
        return new MergeRequestDetails(loadAllPages(ServiceFactory.currentServer(), true,
                globalId), Collections.emptyMap());
    }

    static MergeRequestDetails loadWithDiffLines(@androidx.annotation.Nullable String server,
            long globalId) throws Exception {
        boolean[] withPermission = { asksResolvePermission(server) };
        Map<Long, NoteDetails> notes = new HashMap<>();
        Map<String, List<DiffLines.Line>> diffLines = new HashMap<>();
        String notesCursor = null;
        String discussionsCursor = null;
        boolean withNotes = true;
        boolean withDiffLines = true;
        do {
            Map<String, Object> variables = new HashMap<>();
            variables.put("id", "gid://gitlab/MergeRequest/" + globalId);
            variables.put("withNotes", withNotes);
            variables.put("withDiffLines", withDiffLines);
            if (notesCursor != null) variables.put("after", notesCursor);
            if (discussionsCursor != null) variables.put("discussionsAfter", discussionsCursor);
            Response<GitLabNoteReactionsResponse> response = fetchPage(server,
                    NoteReactionsLoader::mergeRequestQuery, variables, withPermission);
            GitLabNoteReactionsResponse payload = response.body();
            // GraphQL reports query errors (e.g. unknown fields on older servers) with HTTP 200
            if (!response.isSuccessful() || payload == null
                    || (payload.errors != null && !payload.errors.isEmpty())
                    || payload.data == null || payload.data.noteable == null) {
                throw new IllegalStateException("GraphQL notes with diff lines failed: HTTP "
                        + response.code() + " " + (payload != null ? payload.errors : null));
            }
            GitLabNoteReactionsResponse.Noteable noteable = payload.data.noteable;
            if (withNotes) {
                if (noteable.notes == null) throw new IllegalStateException("no notes");
                if (noteable.notes.nodes != null) {
                    for (GitLabNoteReactionsResponse.Note note : noteable.notes.nodes) {
                        long noteId = parseNoteId(note.id);
                        if (noteId > 0) notes.put(noteId, toDetails(note));
                    }
                }
                notesCursor = nextCursor(noteable.notes.pageInfo);
                withNotes = notesCursor != null;
            }
            if (withDiffLines) {
                if (noteable.discussions == null) throw new IllegalStateException("no threads");
                if (noteable.discussions.nodes != null) {
                    for (GitLabNoteReactionsResponse.Discussion discussion
                            : noteable.discussions.nodes) {
                        if (discussion == null || discussion.id == null) continue;
                        List<DiffLines.Line> lines = toLines(discussion.truncatedDiffLines);
                        if (!lines.isEmpty()) {
                            // gid://gitlab/Discussion/<id>: the REST discussion's ID
                            diffLines.put(discussion.id.substring(
                                    discussion.id.lastIndexOf('/') + 1), lines);
                        }
                    }
                }
                discussionsCursor = nextCursor(noteable.discussions.pageInfo);
                withDiffLines = discussionsCursor != null;
            }
        } while (withNotes || withDiffLines);
        return new MergeRequestDetails(notes, diffLines);
    }

    private static String nextCursor(GitLabNoteReactionsResponse.PageInfo pageInfo) {
        return pageInfo != null && pageInfo.hasNextPage ? pageInfo.endCursor : null;
    }

    /**
     * GitLab's lines above a thread as DiffLines' lines: "new" added, "old" removed, null
     * unchanged; GitLab's syntax coloured HTML without the leading +, - or space, as GitLab web
     * shows it (diff_with_note.vue), else the plain text. GitLab leaves out its meta lines (hunk
     * headers, "\ No newline") and those above them; were one sent, the same is done here.
     */
    private static List<DiffLines.Line> toLines(
            @androidx.annotation.Nullable List<GitLabNoteReactionsResponse.DiffLine> lines) {
        List<DiffLines.Line> out = new ArrayList<>();
        if (lines == null) return out;
        for (GitLabNoteReactionsResponse.DiffLine line : lines) {
            if (line == null) continue;
            String type = line.type;
            if ("match".equals(type) || (type != null && type.endsWith("-nonewline"))) {
                out.clear();
                continue;
            }
            char marker = type != null && type.startsWith("new") ? '+'
                    : type != null && type.startsWith("old") ? '-' : ' ';
            int oldNo = line.oldLine != null ? line.oldLine : 0;
            int newNo = line.newLine != null ? line.newLine : 0;
            if (line.richText != null) {
                out.add(DiffLines.Line.ofHtml(marker, oldNo, newNo, withoutSign(line.richText)));
            } else {
                out.add(DiffLines.Line.ofText(marker, oldNo, newNo,
                        withoutSign(line.text != null ? line.text : "")));
            }
        }
        return out;
    }

    /** A diff line without its leading +, - or space and its line break. */
    private static String withoutSign(String line) {
        int start = !line.isEmpty() && "+- ".indexOf(line.charAt(0)) >= 0 ? 1 : 0;
        int end = line.length();
        while (end > start && (line.charAt(end - 1) == '\n' || line.charAt(end - 1) == '\r')) {
            end--;
        }
        return line.substring(start, end);
    }

    /**
     * Returns note ID → reactions and edit details for every note of the issue or MR with the
     * given global (non-iid) ID. Emits an empty map if GraphQL is unavailable or the query fails; notes
     * missing from the map fall back to the per-note REST fetch.
     */
    public static Single<Map<Long, NoteDetails>> load(boolean isMergeRequest,
            long globalId, boolean bypassCache) {
        return Single.fromCallable(() -> loadAllPages(ServiceFactory.currentServer(),
                        isMergeRequest, globalId))
                .onErrorReturn(error -> {
                    Log.d(Gl4Application.LOG_TAG, "GraphQL note reactions unavailable", error);
                    return Collections.<Long, NoteDetails>emptyMap();
                });
    }

    /**
     * A commit's notes, 100 per query (#159, #378): GitLab's {@code Commit.notes}, 41 of the
     * complexity limit on gitlab.com, so a commit's notes are one request. The notes were
     * looked up by ID, 50 aliased {@code note(id:)} fields a query (an Experiment field), 13
     * each: 20 notes or more (16 signed out) went over GitLab's limit (250, 200 signed out),
     * so GitLab refused the whole query and every note was formatted with a markdown request
     * of its own, without its reactions. A server without {@code Commit.notes} is remembered,
     * for good, and asked by ID, in batches within the limit.
     */
    static final String COMMIT_QUERY = "query($path: ID!, $sha: String!, $after: String) {"
            + " project(fullPath: $path) { repository { commit(ref: $sha) {"
            + " notes(first: 100, after: $after) {"
            + " pageInfo { hasNextPage endCursor } nodes { " + NOTE_FIELDS + " } } } } } }";

    /** Servers without {@code Commit.notes}: their commit notes are asked by ID. */
    static final String COMMIT_NOTES_CAPABILITY = "commit_notes_by_id";

    /**
     * Note IDs asked per query where a commit's notes are asked by ID: 13 of the complexity
     * each, measured on gitlab.com, so 19 stay within the limit signed in (250), 15 signed out
     * (200).
     */
    static int notesPerQuery(boolean signedIn) {
        return GraphQLLimits.aliasesPerQuery(13, 3, signedIn);
    }

    /**
     * Like {@link #load}, for a commit's notes ({@code noteIds}, the ones shown), of the
     * project at {@code projectPath} (its current path, ApiHelpers.markdownProjectPath). Emits
     * an empty map if GraphQL is unavailable or the query fails.
     */
    public static Single<Map<Long, NoteDetails>> loadForCommit(@androidx.annotation.Nullable
            String projectPath, String sha, List<Long> noteIds) {
        return Single.fromCallable(() -> loadCommitNotes(projectPath, sha, noteIds))
                .onErrorReturn(error -> {
                    Log.d(Gl4Application.LOG_TAG, "GraphQL note reactions unavailable", error);
                    return Collections.<Long, NoteDetails>emptyMap();
                });
    }

    private static Map<Long, NoteDetails> loadCommitNotes(
            @androidx.annotation.Nullable String projectPath, String sha, List<Long> noteIds) {
        if (noteIds.isEmpty()) return Collections.emptyMap();
        String server = ServiceFactory.currentServer();
        if (projectPath != null
                && !ServerCapabilities.is(server, COMMIT_NOTES_CAPABILITY, "1")) {
            try {
                Map<Long, NoteDetails> result = new HashMap<>();
                String after = null;
                do {
                    Map<String, Object> variables = new HashMap<>();
                    variables.put("path", projectPath);
                    variables.put("sha", sha);
                    variables.put("after", after);
                    Object notes = WorkItemWidgets.at(WorkItemWidgets.graphQL(COMMIT_QUERY,
                                    variables).blockingGet(), "data", "project", "repository",
                            "commit", "notes");
                    if (!(notes instanceof Map)) break;
                    Object nodes = ((Map<?, ?>) notes).get("nodes");
                    if (nodes instanceof List) {
                        List<Map<String, Object>> list = new ArrayList<>();
                        for (Object node : (List<?>) nodes) {
                            if (node instanceof Map) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> m = (Map<String, Object>) node;
                                list.add(m);
                            }
                        }
                        result.putAll(detailsOf(list));
                    }
                    Object pageInfo = ((Map<?, ?>) notes).get("pageInfo");
                    Object cursor = pageInfo instanceof Map
                            ? ((Map<?, ?>) pageInfo).get("endCursor") : null;
                    after = pageInfo instanceof Map
                            && Boolean.TRUE.equals(((Map<?, ?>) pageInfo).get("hasNextPage"))
                            && cursor instanceof String ? (String) cursor : null;
                } while (after != null);
                if (!result.isEmpty()) return result;
                // None: GitLab didn't find the commit at that path; asked by ID below
            } catch (RuntimeException e) {
                if (!ServerCapabilities.isSchemaError(e.getMessage())) throw e;
                // Older than Commit.notes: remembered, for good
                ServerCapabilities.put(server, COMMIT_NOTES_CAPABILITY, "1");
            }
        }
        return loadByIds(noteIds);
    }

    /**
     * Whether a server has {@code Query.note}, to ask notes' stored HTML by ID: true until a
     * server's answer says it hasn't, then false for good.
     */
    static final String NOTE_BY_ID_CAPABILITY = "note_by_id";

    /**
     * The same, under its earlier name in test builds ("1": hasn't). Forgotten, not carried
     * over: the server is learnt again from its next answer.
     */
    static final String OLD_NOTE_BY_ID_CAPABILITY = "no_note_by_id";

    /** Servers whose earlier-named choice was forgotten in this run. */
    private static final java.util.Set<String> sOldNameForgotten =
            Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    /**
     * Note IDs asked per query for their stored HTML alone ({@link #storedHtmlQuery}): 4 of the
     * complexity each ({@code note} and its {@code id} and {@code bodyHtml}), 3 for the rest,
     * measured with {@code queryComplexity} on GitLab 19.6 (#392).
     */
    static int storedHtmlPerQuery(boolean signedIn) {
        return GraphQLLimits.aliasesPerQuery(4, 3, signedIn);
    }

    /** One query for the stored HTML of the notes with these IDs, and nothing else (#392). */
    static String storedHtmlQuery(List<Long> noteIds) {
        StringBuilder query = new StringBuilder("query {");
        for (int i = 0; i < noteIds.size(); i++) {
            query.append(" n").append(i).append(": note(id: \"gid://gitlab/Note/")
                    .append(noteIds.get(i)).append("\") { id bodyHtml }");
        }
        return query.append(" }").toString();
    }

    /**
     * GitLab's stored HTML of the notes with these IDs (#392), e.g. a file's comments in the
     * diff viewer, where no other screen handed it over: only {@code id bodyHtml}, as many
     * notes a query as GitLab's complexity limit allows, so one request for a file's comments.
     * Emits what it got, maybe nothing, never an error; a server without {@code Query.note}
     * is remembered for good and not asked again (ServerCapabilities, rule 25).
     */
    public static Single<Map<Long, String>> loadStoredHtml(List<Long> noteIds) {
        return Single.fromCallable(() -> loadStoredHtmlBlocking(noteIds))
                .onErrorReturn(error -> {
                    Log.d(Gl4Application.LOG_TAG, "GraphQL stored note HTML unavailable", error);
                    return Collections.<Long, String>emptyMap();
                });
    }

    private static Map<Long, String> loadStoredHtmlBlocking(List<Long> noteIds) {
        Map<Long, String> result = new HashMap<>();
        if (noteIds.isEmpty()) return result;
        String server = ServiceFactory.currentServer();
        if (server != null && sOldNameForgotten.add(server)) {
            ServerCapabilities.forget(server, OLD_NOTE_BY_ID_CAPABILITY);
        }
        if (!ServerCapabilities.getBoolean(server, NOTE_BY_ID_CAPABILITY, true)) return result;
        int perQuery = storedHtmlPerQuery(GraphQLLimits.signedIn());
        for (int start = 0; start < noteIds.size(); start += perQuery) {
            List<Long> batch = noteIds.subList(start,
                    Math.min(start + perQuery, noteIds.size()));
            Map<String, Object> response;
            try {
                response = WorkItemWidgets.graphQL(storedHtmlQuery(batch),
                        new HashMap<>()).blockingGet();
            } catch (RuntimeException e) {
                if (ServerCapabilities.isSchemaError(e.getMessage())) {
                    // Older than Query.note: remembered, for good
                    ServerCapabilities.putBoolean(server, NOTE_BY_ID_CAPABILITY, false);
                    return result;
                }
                throw e;
            }
            result.putAll(storedHtmlOf(response));
        }
        return result;
    }

    /** Note ID → stored HTML from an answer to {@link #storedHtmlQuery}. */
    static Map<Long, String> storedHtmlOf(@androidx.annotation.Nullable Map<String, Object> response) {
        Map<Long, String> result = new HashMap<>();
        Object data = response != null ? response.get("data") : null;
        if (!(data instanceof Map)) return result;
        for (Object node : ((Map<?, ?>) data).values()) {
            if (!(node instanceof Map)) continue;
            Object id = ((Map<?, ?>) node).get("id");
            Object html = ((Map<?, ?>) node).get("bodyHtml");
            long noteId = id instanceof String ? parseNoteId((String) id) : -1;
            if (noteId > 0 && html instanceof String) result.put(noteId, (String) html);
        }
        return result;
    }

    private static Map<Long, NoteDetails> loadByIds(List<Long> noteIds) {
        GitLabGraphQLService service = ServiceFactory.getGraphQL(GitLabGraphQLService.class);
        int perQuery = notesPerQuery(GraphQLLimits.signedIn());
        Map<Long, NoteDetails> result = new HashMap<>();
        for (int start = 0; start < noteIds.size(); start += perQuery) {
            List<Long> batch = noteIds.subList(start,
                    Math.min(start + perQuery, noteIds.size()));
            StringBuilder query = new StringBuilder("query {");
            for (int i = 0; i < batch.size(); i++) {
                query.append(" n").append(i).append(": note(id: \"gid://gitlab/Note/")
                        .append(batch.get(i)).append("\") {")
                        .append(" ").append(NOTE_FIELDS).append(" }");
            }
            query.append(" }");
            Map<String, Object> body = new HashMap<>();
            body.put("query", query.toString());

            Response<GitLabNotesByIdResponse> response =
                    service.getNotesById(body).blockingGet();
            GitLabNotesByIdResponse payload = response.body();
            if (!response.isSuccessful() || payload == null
                    || (payload.errors != null && !payload.errors.isEmpty())
                    || payload.data == null) {
                throw new IllegalStateException("GraphQL note reactions query failed: HTTP "
                        + response.code());
            }
            for (GitLabNoteReactionsResponse.Note note : payload.data.values()) {
                if (note == null) continue;
                long noteId = parseNoteId(note.id);
                if (noteId > 0) result.put(noteId, toDetails(note));
            }
        }
        return result;
    }

    /**
     * Stores the loaded reactions and edit details on each comment that has an entry, and
     * GitLab's word on resolving its thread ({@link #applyResolvePermission}).
     */
    public static List<GitLabComment> apply(List<GitLabComment> comments,
            Map<Long, NoteDetails> details) {
        String ownLogin = Accounts.myUsername();
        for (GitLabComment comment : comments) {
            NoteDetails note = details.get(comment.id());
            if (note != null) {
                comment.withReactionDetails(note.reactions, ownLogin);
                comment.withEditInfo(note.lastEditedAt, note.lastEditedBy);
                comment.withStoredHtml(note.bodyHtml);
            }
        }
        applyResolvePermission(comments, details);
        return comments;
    }

    /**
     * Whether the user may resolve each comment's thread, as GitLab says (#386): GitLab
     * resolves a thread only if the user may resolve its first note (the thread's
     * can_resolve?), so every note of a thread takes its first note's resolveNote; a note's
     * own differs where the user wrote it. A standalone note takes its own. Where GitLab
     * didn't say (not asked, an older answer, GraphQL unavailable), the comment keeps what it
     * had, so Resolve / Unresolve thread is offered as before.
     */
    static void applyResolvePermission(List<GitLabComment> comments,
            Map<Long, NoteDetails> details) {
        Map<String, Boolean> byThread = new HashMap<>();
        for (GitLabComment comment : comments) {
            NoteDetails note = details.get(comment.id());
            if (note == null || note.canResolve == null) continue;
            String thread = comment.discussionId();
            if (thread == null || !comment.isThreadReply()) {
                // A thread's first note, or a standalone note (no thread): its own word
                comment.userCanResolve = note.canResolve;
                if (thread != null) byThread.put(thread, note.canResolve);
            }
        }
        for (GitLabComment comment : comments) {
            if (!comment.isThreadReply()) continue;
            Boolean first = byThread.get(comment.discussionId());
            if (first != null) comment.userCanResolve = first;
        }
    }

    static Map<Long, NoteDetails> loadAllPages(@androidx.annotation.Nullable String server,
            boolean isMergeRequest, long globalId) throws Exception {
        boolean[] withPermission = { asksResolvePermission(server) };
        String gid = (isMergeRequest ? "gid://gitlab/MergeRequest/" : "gid://gitlab/Issue/")
                + globalId;

        Map<Long, NoteDetails> result = new HashMap<>();
        String cursor = null;
        do {
            Map<String, Object> variables = new HashMap<>();
            variables.put("id", gid);
            if (cursor != null) variables.put("after", cursor);
            Response<GitLabNoteReactionsResponse> response = fetchPage(server,
                    with -> query(isMergeRequest, with), variables, withPermission);
            GitLabNoteReactionsResponse payload = response.body();
            // GraphQL reports query errors (e.g. unknown fields on older servers) with HTTP 200.
            if (!response.isSuccessful() || payload == null
                    || (payload.errors != null && !payload.errors.isEmpty())
                    || payload.data == null || payload.data.noteable == null
                    || payload.data.noteable.notes == null) {
                throw new IllegalStateException("GraphQL note reactions query failed: HTTP "
                        + response.code());
            }
            GitLabNoteReactionsResponse.Notes notes = payload.data.noteable.notes;
            if (notes.nodes != null) {
                for (GitLabNoteReactionsResponse.Note note : notes.nodes) {
                    long noteId = parseNoteId(note.id);
                    if (noteId > 0) result.put(noteId, toDetails(note));
                }
            }
            cursor = notes.pageInfo != null && notes.pageInfo.hasNextPage
                    ? notes.pageInfo.endCursor : null;
        } while (cursor != null);
        return result;
    }

    /**
     * Note ID → reactions and edit details from notes another query asked with these fields
     * (a group's own work item's, #377), so they aren't asked a second time.
     */
    public static Map<Long, NoteDetails> detailsOf(List<Map<String, Object>> notes) {
        com.squareup.moshi.JsonAdapter<GitLabNoteReactionsResponse.Note> adapter =
                ServiceFactory.moshi().adapter(GitLabNoteReactionsResponse.Note.class);
        Map<Long, NoteDetails> result = new HashMap<>();
        for (Map<String, Object> node : notes) {
            GitLabNoteReactionsResponse.Note note = adapter.fromJsonValue(node);
            long noteId = note != null ? parseNoteId(note.id) : -1;
            if (noteId > 0) result.put(noteId, toDetails(note));
        }
        return result;
    }

    static NoteDetails toDetails(GitLabNoteReactionsResponse.Note note) {
        List<GitLabReaction> reactions = new ArrayList<>();
        if (note.awardEmoji != null && note.awardEmoji.nodes != null) {
            for (GitLabNoteReactionsResponse.AwardEmoji emoji : note.awardEmoji.nodes) {
                GitLabReaction r = new GitLabReaction();
                r.name = emoji.name;
                r.user = emoji.user != null ? GitLabUser.create(emoji.user.username, 0) : null;
                reactions.add(r);
            }
        }
        GitLabUser editor = null;
        if (note.lastEditedBy != null) {
            editor = GitLabUser.create(note.lastEditedBy.username, 0);
            editor.name = note.lastEditedBy.name;
        }
        return new NoteDetails(reactions, note.lastEditedAt, editor, note.bodyHtml,
                note.userPermissions != null ? note.userPermissions.resolveNote : null);
    }

    /** Extracts the numeric note ID from gid://gitlab/{Note,DiscussionNote,DiffNote}/123. */
    static long parseNoteId(String gid) {
        if (gid == null) return -1;
        try {
            return Long.parseLong(gid.substring(gid.lastIndexOf('/') + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
