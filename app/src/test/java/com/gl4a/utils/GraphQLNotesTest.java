package com.gl4a.utils;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Comments on a group's own work item, written, edited and deleted with GraphQL (#377). */
public class GraphQLNotesTest {
    @Test
    public void mutations__oneEach() {
        assertTrue(GraphQLNotes.CREATE.contains("createNote(input: $input) { errors"));
        assertTrue(GraphQLNotes.UPDATE.contains("updateNote(input: $input) { errors"));
        assertTrue(GraphQLNotes.DESTROY.contains("destroyNote(input: $input) { errors"));
        assertTrue(GraphQLNotes.RESOLVE.contains(
                "discussionToggleResolve(input: $input) { errors"));
        assertEquals("gid://gitlab/Note/12", GraphQLNotes.noteId(12));
        assertEquals("gid://gitlab/Discussion/ab12", GraphQLNotes.discussionId("ab12"));
    }

    private static Map<String, Object> error(Object message) {
        Map<String, Object> error = new HashMap<>();
        error.put("message", message);
        return error;
    }

    @Test
    public void firstMessage__gitLabsWords_orNone() {
        assertEquals("The resource that you are attempting to access does not exist",
                GraphQLNotes.firstMessage(Arrays.asList(
                        error("The resource that you are attempting to access does not exist"),
                        error("second"))));
        // Nothing to show of GitLab's: the app's own words, not "null" (#378)
        assertNull(GraphQLNotes.firstMessage(null));
        assertNull(GraphQLNotes.firstMessage(Collections.emptyList()));
        assertNull(GraphQLNotes.firstMessage(Collections.singletonList(error(null))));
        assertNull(GraphQLNotes.firstMessage(Collections.singletonList(error(" "))));
        assertNull(GraphQLNotes.firstMessage(Collections.singletonList("not a map")));
    }
}
