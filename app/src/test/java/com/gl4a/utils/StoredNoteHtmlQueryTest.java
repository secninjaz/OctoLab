package com.gl4a.utils;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A file's comments' stored HTML for the diff viewer, asked for alone, in one request (#392).
 * Plain JUnit.
 */
public class StoredNoteHtmlQueryTest {
    @Test
    public void query_onlyIdAndStoredHtml_byNoteId() {
        String q = NoteReactionsLoader.storedHtmlQuery(Arrays.asList(11L, 12L));
        assertEquals("query { n0: note(id: \"gid://gitlab/Note/11\") { id bodyHtml }"
                + " n1: note(id: \"gid://gitlab/Note/12\") { id bodyHtml } }", q);
        assertFalse(q.contains("awardEmoji"));
    }

    @Test
    public void batch_withinTheLimit_andAFilesCommentsInOneRequest() {
        // 4 of the complexity a note and 3 for the rest, measured with queryComplexity
        assertTrue(4 * NoteReactionsLoader.storedHtmlPerQuery(true) + 3 <= 250);
        assertTrue(4 * NoteReactionsLoader.storedHtmlPerQuery(false) + 3 <= 200);
        assertTrue(NoteReactionsLoader.storedHtmlPerQuery(false) >= 40);
    }

    @Test
    public void answer_readByNoteId_missingNotesLeftOut() {
        Map<String, Object> n0 = new HashMap<>();
        n0.put("id", "gid://gitlab/DiffNote/11");
        n0.put("bodyHtml", "<p>a</p>");
        Map<String, Object> data = new HashMap<>();
        data.put("n0", n0);
        data.put("n1", null);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        Map<Long, String> html = NoteReactionsLoader.storedHtmlOf(response);
        assertEquals(1, html.size());
        assertEquals("<p>a</p>", html.get(11L));
        assertTrue(NoteReactionsLoader.storedHtmlOf(null).isEmpty());
    }
}
