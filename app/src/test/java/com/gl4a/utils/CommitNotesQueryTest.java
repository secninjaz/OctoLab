package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** A commit's notes in one query, within GitLab's complexity limit (#378). */
public class CommitNotesQueryTest {
    @Test
    public void commitNotes__connectionPagedBy100_notTheExperimentField() {
        String q = NoteReactionsLoader.COMMIT_QUERY;
        assertTrue(q.contains("repository { commit(ref: $sha) { notes(first: 100, after: $after)"));
        assertTrue(q.contains("pageInfo { hasNextPage endCursor }"));
        assertTrue(q.contains("bodyHtml"));
        assertTrue(q.contains("awardEmoji"));
        assertFalse(q.contains("note(id:"));
    }

    @Test
    public void byId__withinTheLimit() {
        // 13 of the complexity a note, measured on gitlab.com: 250 signed in, 200 signed out
        assertTrue(13 * NoteReactionsLoader.notesPerQuery(true) + 3 <= 250);
        assertTrue(13 * NoteReactionsLoader.notesPerQuery(false) + 3 <= 200);
    }
}
