package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A milestone's sections request (#382): its merge request rows carry their head pipeline's
 * status, at its cheapest, only for merge requests. The queries as run against gitlab.com on
 * 14 Dec 2026, project's and group's milestones: 237 with features, 234 with widgets, under
 * GitLab's signed-in limit of 250; a merge request section's "Show more" 35. Plain JUnit: only
 * the queries' text.
 */
public class MilestoneSectionsQueryTest {

    private static final String MERGE_REQUEST_ROWS = " count pageInfo { hasNextPage endCursor }"
            + " nodes { iid title webUrl createdAt userNotesCount"
            + " headPipeline { status warnings }"
            + " author { id username name avatarUrl }"
            + " labels { nodes { title color textColor } } }";

    private static int occurrences(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) count++;
        return count;
    }

    @Test
    public void firstRequest__pipelineOnlyInTheFourMergeRequestSections() {
        for (boolean group : new boolean[] { false, true }) {
            for (boolean features : new boolean[] { true, false }) {
                String query = Milestones.sectionsQuery(
                        new Milestones.Ref(group, group ? "a" : "a/b"), features, true);
                assertEquals(4, occurrences(query, "headPipeline { status warnings }"));
                assertEquals(4, occurrences(query, MERGE_REQUEST_ROWS));
                // Still 12 rows of each of the seven sections
                assertEquals(7, occurrences(query, "first: " + Milestones.SECTION_FIRST_ROWS
                        + ")"));
                assertTrue(query.endsWith(" mr: mergeRequests(milestoneTitle: $title"
                        + (group ? ", includeSubgroups: true" : "") + ") { count } } }"));
            }
        }
    }

    @Test
    public void showMore_mergeRequests_project__asTheFirstRows() {
        assertEquals("query($path: ID!, $title: String!, $after: String) {"
                + " c: project(fullPath: $path) {"
                + " rm: mergeRequests(milestoneTitle: $title, state: merged,"
                + " sort: LABEL_PRIORITY_ASC, first: 20, after: $after) {"
                + MERGE_REQUEST_ROWS + " } } }",
                Milestones.sectionPageQuery(new Milestones.Ref(false, "a/b"),
                        Milestones.sectionOf("rm"), "cursor", true, true));
    }

    @Test
    public void showMore_mergeRequests_group__includesSubgroups() {
        assertEquals("query($path: ID!, $title: String!, $after: String) {"
                + " c: group(fullPath: $path) {"
                + " ro: mergeRequests(milestoneTitle: $title, includeSubgroups: true,"
                + " state: opened, assigneeWildcardId: ANY,"
                + " sort: LABEL_PRIORITY_ASC, first: 20, after: $after) {"
                + MERGE_REQUEST_ROWS + " } } }",
                Milestones.sectionPageQuery(new Milestones.Ref(true, "a"),
                        Milestones.sectionOf("ro"), "cursor", false, true));
    }

    @Test
    public void showMore_workItems__noPipeline() {
        String query = Milestones.sectionPageQuery(new Milestones.Ref(false, "a/b"),
                Milestones.sectionOf("d"), "cursor", true, true);
        assertEquals(-1, query.indexOf("headPipeline"));
    }

    private static final String MERGE_REQUEST_ROWS_WITHOUT_PIPELINE =
            MERGE_REQUEST_ROWS.replace(" headPipeline { status warnings }", "");

    /**
     * A server that refused the first request over its complexity: asked without the
     * pipeline status, the rows as before #382, in the first request and Show more alike.
     */
    @Test
    public void withoutPipelines__rowsAsBefore() {
        for (boolean group : new boolean[] { false, true }) {
            for (boolean features : new boolean[] { true, false }) {
                String query = Milestones.sectionsQuery(
                        new Milestones.Ref(group, group ? "a" : "a/b"), features, false);
                assertEquals(-1, query.indexOf("headPipeline"));
                assertEquals(4, occurrences(query, MERGE_REQUEST_ROWS_WITHOUT_PIPELINE));
            }
        }
        assertEquals("query($path: ID!, $title: String!, $after: String) {"
                + " c: project(fullPath: $path) {"
                + " rm: mergeRequests(milestoneTitle: $title, state: merged,"
                + " sort: LABEL_PRIORITY_ASC, first: 20, after: $after) {"
                + MERGE_REQUEST_ROWS_WITHOUT_PIPELINE + " } } }",
                Milestones.sectionPageQuery(new Milestones.Ref(false, "a/b"),
                        Milestones.sectionOf("rm"), "cursor", true, false));
    }

    /** GitLab's refusal over complexity, as gitlab.com wrote it on 14 Dec 2026. */
    @Test
    public void isTooComplex__onlyComplexityRefusals() {
        assertTrue(Milestones.isTooComplex(
                "Query has complexity of 237, which exceeds max complexity of 200\n"));
        assertFalse(Milestones.isTooComplex(
                "Field 'features' doesn't exist on type 'WorkItem'\n"));
        assertFalse(Milestones.isTooComplex(""));
        assertFalse(Milestones.isTooComplex(null));
    }
}
