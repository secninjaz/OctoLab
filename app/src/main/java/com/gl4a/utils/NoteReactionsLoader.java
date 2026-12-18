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

        NoteDetails(List<GitLabReaction> reactions, String lastEditedAt, GitLabUser lastEditedBy,
                String bodyHtml) {
            this.reactions = reactions;
            this.lastEditedAt = lastEditedAt;
            this.lastEditedBy = lastEditedBy;
            this.bodyHtml = bodyHtml;
        }
    }

    // bodyHtml: GitLab's stored rendering, shown as GitLab web does instead of rendering each
    // note again on the markdown API (#199)
    private static final String NOTE_FIELDS = "id bodyHtml"
            + " lastEditedAt lastEditedBy { username name }"
            + " awardEmoji { nodes { name user { username } } }";
    private static final String QUERY =
            "query($id: %s!, $after: String) {"
            + " noteable: %s(id: $id) {"
            + " notes(first: 100, after: $after) {"
            + " pageInfo { hasNextPage endCursor }"
            + " nodes { " + NOTE_FIELDS + " }"
            + " } } }";

    /**
     * A merge request's notes as {@link #QUERY}, with its threads' code lines in the same
     * answer (#355): GitLab's truncatedDiffLines (GitLab 19.1 and later), the lines GitLab web
     * shows above a thread, syntax coloured. Each connection is asked for until it has no next
     * page; 51 of the complexity limit (200 signed out, 250 signed in) on gitlab.com.
     */
    private static final String MERGE_REQUEST_QUERY =
            "query($id: MergeRequestID!, $after: String, $discussionsAfter: String,"
            + " $withNotes: Boolean!, $withDiffLines: Boolean!) {"
            + " noteable: mergeRequest(id: $id) {"
            + " notes(first: 100, after: $after) @include(if: $withNotes) {"
            + " pageInfo { hasNextPage endCursor }"
            + " nodes { " + NOTE_FIELDS + " }"
            + " }"
            + " discussions(first: 100, after: $discussionsAfter) @include(if: $withDiffLines) {"
            + " pageInfo { hasNextPage endCursor }"
            + " nodes { id truncatedDiffLines { oldLine newLine type text richText } }"
            + " } } }";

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
                return loadWithDiffLines(globalId);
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
        return new MergeRequestDetails(loadAllPages(true, globalId, bypassCache),
                Collections.emptyMap());
    }

    private static MergeRequestDetails loadWithDiffLines(long globalId) throws Exception {
        GitLabGraphQLService service = ServiceFactory.getGraphQL(GitLabGraphQLService.class);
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
            Map<String, Object> body = new HashMap<>();
            body.put("query", MERGE_REQUEST_QUERY);
            body.put("variables", variables);

            Response<GitLabNoteReactionsResponse> response =
                    service.getNoteReactions(body).blockingGet();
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
        return Single.fromCallable(() -> loadAllPages(isMergeRequest, globalId, bypassCache))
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

    /** Stores the loaded reactions and edit details on each comment that has an entry. */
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
        return comments;
    }

    private static Map<Long, NoteDetails> loadAllPages(boolean isMergeRequest,
            long globalId, boolean bypassCache) throws Exception {
        GitLabGraphQLService service = ServiceFactory.getGraphQL(GitLabGraphQLService.class);
        String query = isMergeRequest
                ? String.format(QUERY, "MergeRequestID", "mergeRequest")
                : String.format(QUERY, "IssueID", "issue");
        String gid = (isMergeRequest ? "gid://gitlab/MergeRequest/" : "gid://gitlab/Issue/")
                + globalId;

        Map<Long, NoteDetails> result = new HashMap<>();
        String cursor = null;
        do {
            Map<String, Object> variables = new HashMap<>();
            variables.put("id", gid);
            if (cursor != null) variables.put("after", cursor);
            Map<String, Object> body = new HashMap<>();
            body.put("query", query);
            body.put("variables", variables);

            Response<GitLabNoteReactionsResponse> response =
                    service.getNoteReactions(body).blockingGet();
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

    private static NoteDetails toDetails(GitLabNoteReactionsResponse.Note note) {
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
        return new NoteDetails(reactions, note.lastEditedAt, editor, note.bodyHtml);
    }

    /** Extracts the numeric note ID from gid://gitlab/{Note,DiscussionNote,DiffNote}/123. */
    private static long parseNoteId(String gid) {
        if (gid == null) return -1;
        try {
            return Long.parseLong(gid.substring(gid.lastIndexOf('/') + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
