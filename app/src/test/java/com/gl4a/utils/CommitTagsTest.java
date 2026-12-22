package com.gl4a.utils;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Commit rows' tag pills (#398): GraphQL's Commit.tags, asked with the Commits tab's first page
 * in the project's overview (92 to 94 complexity on GitLab 19.6 and gitlab.com, signed in and
 * out), and a server without Commit.tags asked again without them, once, and remembered.
 * GitLab fills Commit.tags only for commits listed by Repository.commits (on 19 Dec 2026 a
 * tagged commit asked by repository.commit(ref:) answered "tags": []).
 */
public class CommitTagsTest {

    @Test
    public void overviewQuery__tagsOnItsCommits() {
        assertTrue(ProjectOverview.QUERY_WITH_TAGS.contains(
                "author { id username name avatarUrl webUrl } tags }"));
    }

    @Test
    public void tagsOf__namesOnly() {
        Map<String, Object> commit = new HashMap<>();
        commit.put("tags", Arrays.asList("v1.6.7", "", 3, "v1.6.7-test-386m"));
        assertEquals(Arrays.asList("v1.6.7", "v1.6.7-test-386m"),
                ProjectOverview.tagsOf(commit));
        commit.put("tags", Collections.emptyList());
        assertTrue(ProjectOverview.tagsOf(commit).isEmpty());
        assertTrue(ProjectOverview.tagsOf(null).isEmpty());
    }

    @Test
    public void overviewRefusedForTags__onlyThatSchemaError() {
        assertTrue(ProjectOverview.refusedForTags(refused("tags")));
        // Another field the server lacks: as before (the overview isn't asked again)
        assertFalse(ProjectOverview.refusedForTags(refused("languages")));
        Map<String, Object> answered = refused("tags");
        answered.put("data", new HashMap<>());
        assertFalse(ProjectOverview.refusedForTags(answered));
        assertFalse(ProjectOverview.refusedForTags(null));
    }

    private static Map<String, Object> refused(String field) {
        Map<String, Object> extensions = new HashMap<>();
        extensions.put("code", "undefinedField");
        Map<String, Object> error = new HashMap<>();
        error.put("message", "Field '" + field + "' doesn't exist on type 'Commit'");
        error.put("extensions", extensions);
        Map<String, Object> response = new HashMap<>();
        response.put("errors", Collections.singletonList(error));
        return response;
    }
}
