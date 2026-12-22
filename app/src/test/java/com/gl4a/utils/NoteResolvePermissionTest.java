package com.gl4a.utils;

import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabNoteReactionsResponse;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * GitLab's word on resolving a thread (Note.userPermissions.resolveNote), asked with an issue's
 * or merge request's notes in the request the app already makes, and given to every note of
 * the thread from its first note, as GitLab checks it (#386).
 */
@RunWith(RobolectricTestRunner.class)
public class NoteResolvePermissionTest {
    /**
     * gitlab.com's answer to the app's merge request notes query for gitlab-org/cli !4809, cut
     * to its thread notes, as a signed-in non-member gets it (and signed out): GitLab Duo's
     * resolved diff thread, its reply, and an unresolved thread. Shape as GitLab sent it.
     */
    private static final String NON_MEMBER_ANSWER = "{\"data\":{\"noteable\":{"
            + "\"notes\":{\"pageInfo\":{\"hasNextPage\":false,\"endCursor\":\"x\"},\"nodes\":["
            + "{\"id\":\"gid://gitlab/DiscussionNote/4528990317\",\"bodyHtml\":\"<p>a</p>\","
            + "\"lastEditedAt\":\"2026-11-01T10:00:00Z\",\"lastEditedBy\":null,"
            + "\"awardEmoji\":{\"nodes\":[]},\"userPermissions\":{\"resolveNote\":false}},"
            + "{\"id\":\"gid://gitlab/DiffNote/4528994688\",\"bodyHtml\":\"<p>b</p>\","
            + "\"lastEditedAt\":\"2026-11-01T10:00:00Z\",\"lastEditedBy\":null,"
            + "\"awardEmoji\":{\"nodes\":[]},\"userPermissions\":{\"resolveNote\":false}},"
            + "{\"id\":\"gid://gitlab/DiffNote/4530680503\",\"bodyHtml\":\"<p>c</p>\","
            + "\"lastEditedAt\":\"2026-11-01T10:00:00Z\",\"lastEditedBy\":null,"
            + "\"awardEmoji\":{\"nodes\":[]},\"userPermissions\":{\"resolveNote\":false}}"
            + "]},\"discussions\":{\"pageInfo\":{\"hasNextPage\":false,\"endCursor\":\"y\"},"
            + "\"nodes\":[]}}}}";

    private static Map<Long, NoteReactionsLoader.NoteDetails> details(String answer)
            throws Exception {
        GitLabNoteReactionsResponse response = ServiceFactory.moshi()
                .adapter(GitLabNoteReactionsResponse.class).fromJson(answer);
        Map<Long, NoteReactionsLoader.NoteDetails> result = new HashMap<>();
        for (GitLabNoteReactionsResponse.Note note : response.data.noteable.notes.nodes) {
            result.put(NoteReactionsLoader.parseNoteId(note.id),
                    NoteReactionsLoader.toDetails(note));
        }
        return result;
    }

    private static GitLabComment note(long id, String thread, boolean reply) {
        GitLabComment c = new GitLabComment();
        c.id = id;
        c.body = "n" + id;
        c.resolvable = true;
        c.withThread(thread, reply);
        return c;
    }

    @Test
    public void queries_askResolveNote_withTheNotes_notForCommits() {
        assertTrue(NoteReactionsLoader.query(false, true).contains(
                "nodes { id bodyHtml lastEditedAt lastEditedBy { username name } awardEmoji"
                        + " { nodes { name user { username } } } userPermissions { resolveNote } }"));
        assertTrue(NoteReactionsLoader.query(true, true).contains("mergeRequest(id: $id)"));
        assertTrue(NoteReactionsLoader.mergeRequestQuery(true).contains(
                "userPermissions { resolveNote }"));
        // One more selection in the query the app already makes, not another request
        assertEquals(1, count(NoteReactionsLoader.mergeRequestQuery(true), "noteable:"));
        // Without it: exactly the queries as before (#386)
        assertEquals("query($id: IssueID!, $after: String) { noteable: issue(id: $id) {"
                        + " notes(first: 100, after: $after) { pageInfo { hasNextPage endCursor }"
                        + " nodes { id bodyHtml lastEditedAt lastEditedBy { username name }"
                        + " awardEmoji { nodes { name user { username } } } } } } }",
                NoteReactionsLoader.query(false, false));
        assertEquals(NoteReactionsLoader.mergeRequestQuery(true)
                        .replace(" userPermissions { resolveNote }", ""),
                NoteReactionsLoader.mergeRequestQuery(false));
        assertFalse(NoteReactionsLoader.mergeRequestQuery(false).contains("userPermissions"));
        // A commit's notes aren't resolvable: its query is as before
        assertFalse(NoteReactionsLoader.COMMIT_QUERY.contains("userPermissions"));
    }

    private static int count(String s, String part) {
        int n = 0;
        for (int i = s.indexOf(part); i >= 0; i = s.indexOf(part, i + 1)) n++;
        return n;
    }

    @Test
    public void realAnswer_nonMember_parsedAsFalse_onEveryNoteOfTheThread() throws Exception {
        Map<Long, NoteReactionsLoader.NoteDetails> details = details(NON_MEMBER_ANSWER);
        assertEquals(Boolean.FALSE, details.get(4528994688L).canResolve);
        // Its stored HTML and the rest as before
        assertEquals("<p>b</p>", details.get(4528994688L).bodyHtml);

        List<GitLabComment> comments = new ArrayList<>(Arrays.asList(
                note(4528990317L, "efc27fc0", false),
                note(4528994688L, "bec06bc2", false),
                note(4530680503L, "bec06bc2", true)));
        NoteReactionsLoader.applyResolvePermission(comments, details);
        for (GitLabComment c : comments) assertEquals(Boolean.FALSE, c.userCanResolve);
    }

    @Test
    public void answerWithoutThePermission_unknown_keptAsBefore() throws Exception {
        String old = NON_MEMBER_ANSWER.replace(",\"userPermissions\":{\"resolveNote\":false}", "");
        Map<Long, NoteReactionsLoader.NoteDetails> details = details(old);
        assertNull(details.get(4528994688L).canResolve);
        List<GitLabComment> comments = new ArrayList<>(Arrays.asList(
                note(4528994688L, "bec06bc2", false), note(4530680503L, "bec06bc2", true)));
        NoteReactionsLoader.applyResolvePermission(comments, details);
        assertNull(comments.get(0).userCanResolve);
        assertNull(comments.get(1).userCanResolve);

        // GraphQL unavailable: no details at all, nothing changed either
        comments.get(1).userCanResolve = Boolean.TRUE;
        NoteReactionsLoader.applyResolvePermission(comments, Collections.emptyMap());
        assertNull(comments.get(0).userCanResolve);
        assertEquals(Boolean.TRUE, comments.get(1).userCanResolve);
    }

    @Test
    public void authorOrDeveloper_firstNoteTrue_everyNoteOfTheThreadTrue() throws Exception {
        // As the internal server answers its MR author (and a Developer): true
        Map<Long, NoteReactionsLoader.NoteDetails> details = details(
                NON_MEMBER_ANSWER.replace("\"resolveNote\":false", "\"resolveNote\":true"));
        List<GitLabComment> comments = new ArrayList<>(Arrays.asList(
                note(4528994688L, "bec06bc2", false), note(4530680503L, "bec06bc2", true)));
        NoteReactionsLoader.applyResolvePermission(comments, details);
        assertEquals(Boolean.TRUE, comments.get(0).userCanResolve);
        assertEquals(Boolean.TRUE, comments.get(1).userCanResolve);
    }

    @Test
    public void ownReplyInSomeoneElsesThread_followsTheFirstNote() throws Exception {
        // GitLab lets a note's author resolve_note their own note, but resolves a thread only
        // by its first note (Discussion#can_resolve?): the thread's first note decides
        Map<Long, NoteReactionsLoader.NoteDetails> details = details(NON_MEMBER_ANSWER
                .replace("4530680503\",\"bodyHtml\":\"<p>c</p>\",\"lastEditedAt\":"
                                + "\"2026-11-01T10:00:00Z\",\"lastEditedBy\":null,\"awardEmoji\":"
                                + "{\"nodes\":[]},\"userPermissions\":{\"resolveNote\":false}",
                        "4530680503\",\"bodyHtml\":\"<p>c</p>\",\"lastEditedAt\":"
                                + "\"2026-11-01T10:00:00Z\",\"lastEditedBy\":null,\"awardEmoji\":"
                                + "{\"nodes\":[]},\"userPermissions\":{\"resolveNote\":true}"));
        assertEquals(Boolean.TRUE, details.get(4530680503L).canResolve);
        List<GitLabComment> comments = new ArrayList<>(Arrays.asList(
                note(4528994688L, "bec06bc2", false), note(4530680503L, "bec06bc2", true)));
        NoteReactionsLoader.applyResolvePermission(comments, details);
        assertEquals(Boolean.FALSE, comments.get(1).userCanResolve);
    }

    @Test
    public void groupWorkItemNotes_sameRule() {
        // A group's own work item's notes, asked with adminNote and resolveNote (#377, #378)
        Map<String, Object> first = new HashMap<>();
        first.put("id", "gid://gitlab/Note/11");
        first.put("userPermissions", map("adminNote", false, "resolveNote", true));
        Map<String, Object> reply = new HashMap<>();
        reply.put("id", "gid://gitlab/Note/12");
        reply.put("userPermissions", map("adminNote", false, "resolveNote", false));
        Map<Long, NoteReactionsLoader.NoteDetails> details =
                NoteReactionsLoader.detailsOf(Arrays.asList(first, reply));
        List<GitLabComment> comments = new ArrayList<>(Arrays.asList(
                note(11, "t1", false), note(12, "t1", true)));
        comments.get(0).userCanResolve = true;
        comments.get(1).userCanResolve = false;
        NoteReactionsLoader.applyResolvePermission(comments, details);
        assertEquals(Boolean.TRUE, comments.get(0).userCanResolve);
        assertEquals(Boolean.TRUE, comments.get(1).userCanResolve);

        // Asked signed out, without permissions: as GroupWorkItems left them
        Map<String, Object> bare = new HashMap<>();
        bare.put("id", "gid://gitlab/Note/11");
        comments.get(0).userCanResolve = null;
        NoteReactionsLoader.applyResolvePermission(comments,
                NoteReactionsLoader.detailsOf(Collections.singletonList(bare)));
        assertNull(comments.get(0).userCanResolve);
        assertEquals(Boolean.TRUE, comments.get(1).userCanResolve);
    }

    @Test
    public void standaloneNote_itsOwn() throws Exception {
        Map<Long, NoteReactionsLoader.NoteDetails> details = details(NON_MEMBER_ANSWER);
        GitLabComment standalone = note(4528990317L, null, false);
        NoteReactionsLoader.applyResolvePermission(
                new ArrayList<>(Collections.singletonList(standalone)), details);
        assertEquals(Boolean.FALSE, standalone.userCanResolve);
    }

    // ── An older server refusing the permission: asked again without it, remembered ──

    private static final String SERVER = "https://old.example.com";

    /** GitLab's answer refusing an unknown field, as an older server's would read. */
    private static final String REFUSED = "{\"errors\":[{\"message\":\"Field 'userPermissions'"
            + " doesn't exist on type 'Note'\",\"locations\":[{\"line\":1,\"column\":200}],"
            + "\"path\":[\"query\",\"noteable\",\"notes\",\"nodes\",\"userPermissions\"],"
            + "\"extensions\":{\"code\":\"undefinedField\",\"typeName\":\"Note\","
            + "\"fieldName\":\"userPermissions\"}}]}";

    /** The answer without the permission: reactions and stored HTML as before. */
    private static final String WITHOUT = "{\"data\":{\"noteable\":{\"notes\":{\"pageInfo\":"
            + "{\"hasNextPage\":false,\"endCursor\":\"x\"},\"nodes\":["
            + "{\"id\":\"gid://gitlab/DiffNote/7\",\"bodyHtml\":\"<p>stored</p>\","
            + "\"lastEditedAt\":\"2026-11-01T10:00:00Z\",\"lastEditedBy\":null,"
            + "\"awardEmoji\":{\"nodes\":[{\"name\":\"thumbsup\",\"user\":{\"username\":\"a\"}}]}}"
            + "]},\"discussions\":{\"pageInfo\":{\"hasNextPage\":false,\"endCursor\":null},"
            + "\"nodes\":[]}}}}";

    /** Answers as an older server: refuses any query asking the permission. */
    private static final class OldServer implements NoteReactionsLoader.Fetcher {
        final List<String> queries = new ArrayList<>();

        @Override
        public retrofit2.Response<GitLabNoteReactionsResponse> fetch(Map<String, Object> body) {
            String query = (String) body.get("query");
            queries.add(query);
            try {
                return retrofit2.Response.success(ServiceFactory.moshi()
                        .adapter(GitLabNoteReactionsResponse.class)
                        .fromJson(query.contains("userPermissions") ? REFUSED : WITHOUT));
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        }
    }

    @Test
    public void refused_askedAgainWithout_reactionsAndHtmlKept_nextLoadWithout()
            throws Exception {
        ServerCapabilities.useMemoryStore();
        NoteReactionsLoader.Fetcher original = NoteReactionsLoader.sFetcher;
        OldServer server = new OldServer();
        NoteReactionsLoader.sFetcher = server;
        try {
            assertTrue(NoteReactionsLoader.asksResolvePermission(SERVER));
            Map<Long, NoteReactionsLoader.NoteDetails> details =
                    NoteReactionsLoader.loadAllPages(SERVER, false, 1);
            // Asked with it, refused, asked again at once without it: two requests, once
            assertEquals(2, server.queries.size());
            assertTrue(server.queries.get(0).contains("userPermissions { resolveNote }"));
            assertFalse(server.queries.get(1).contains("userPermissions"));
            // The reactions and stored HTML as before; the permission unknown
            NoteReactionsLoader.NoteDetails note = details.get(7L);
            assertEquals("<p>stored</p>", note.bodyHtml);
            assertEquals(1, note.reactions.size());
            assertEquals("thumbsup", note.reactions.get(0).name);
            assertNull(note.canResolve);
            // ...so Resolve is offered as before
            GitLabComment comment = note(7, "t7", false);
            NoteReactionsLoader.applyResolvePermission(
                    new ArrayList<>(Collections.singletonList(comment)), details);
            assertNull(comment.userCanResolve);

            // Remembered for the server: the next load asks without it, one request
            assertFalse(NoteReactionsLoader.asksResolvePermission(SERVER));
            server.queries.clear();
            details = NoteReactionsLoader.loadAllPages(SERVER, true, 1);
            assertEquals(1, server.queries.size());
            assertFalse(server.queries.get(0).contains("userPermissions"));
            assertEquals("<p>stored</p>", details.get(7L).bodyHtml);

            // A merge request's notes with their code lines, the same way
            server.queries.clear();
            NoteReactionsLoader.MergeRequestDetails mr =
                    NoteReactionsLoader.loadWithDiffLines(SERVER, 1);
            assertEquals(1, server.queries.size());
            assertFalse(server.queries.get(0).contains("userPermissions"));
            assertEquals("<p>stored</p>", mr.notes.get(7L).bodyHtml);
            // Another server is still asked with it
            assertTrue(NoteReactionsLoader.asksResolvePermission("https://gitlab.com"));
        } finally {
            NoteReactionsLoader.sFetcher = original;
        }
    }

    @Test
    public void mergeRequestWithDiffLines_refused_askedAgainWithout() throws Exception {
        ServerCapabilities.useMemoryStore();
        NoteReactionsLoader.Fetcher original = NoteReactionsLoader.sFetcher;
        OldServer server = new OldServer();
        NoteReactionsLoader.sFetcher = server;
        try {
            NoteReactionsLoader.MergeRequestDetails mr =
                    NoteReactionsLoader.loadWithDiffLines(SERVER, 1);
            assertEquals(2, server.queries.size());
            assertTrue(server.queries.get(0).contains("userPermissions { resolveNote }"));
            assertFalse(server.queries.get(1).contains("userPermissions"));
            assertEquals("<p>stored</p>", mr.notes.get(7L).bodyHtml);
            assertEquals(1, mr.notes.get(7L).reactions.size());
            assertFalse(NoteReactionsLoader.asksResolvePermission(SERVER));
        } finally {
            NoteReactionsLoader.sFetcher = original;
        }
    }

    @Test
    public void otherErrors_notRemembered() throws Exception {
        GitLabNoteReactionsResponse timeout = ServiceFactory.moshi()
                .adapter(GitLabNoteReactionsResponse.class)
                .fromJson("{\"errors\":[{\"message\":\"Timeout on Note.userPermissions\"}]}");
        assertFalse(NoteReactionsLoader.refusedResolvePermission(timeout));
        GitLabNoteReactionsResponse other = ServiceFactory.moshi()
                .adapter(GitLabNoteReactionsResponse.class)
                .fromJson("{\"errors\":[{\"message\":\"Field 'truncatedDiffLines' doesn't exist"
                        + " on type 'Discussion'\"}]}");
        assertFalse(NoteReactionsLoader.refusedResolvePermission(other));
        assertTrue(NoteReactionsLoader.refusedResolvePermission(ServiceFactory.moshi()
                .adapter(GitLabNoteReactionsResponse.class).fromJson(REFUSED)));
        assertFalse(NoteReactionsLoader.refusedResolvePermission(null));
    }

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], pairs[i + 1]);
        return m;
    }
}
