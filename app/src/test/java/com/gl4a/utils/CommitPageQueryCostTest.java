package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * The commit pages' query, pinned field by field (#398): it costs 191 of GitLab's limit of 200
 * without a token (25 commits' statuses without warnings, their tags and signatures) and 216 of
 * 250 signed in (with warnings), measured on gitlab.com on 19 Dec 2026. Each field asked per
 * commit is paid 25 times, so a field added here fails this test rather than silently taking
 * the signed-out query over its limit: re-measure it with queryComplexity, then update the
 * numbers here, in GraphQLLimits and in CiStatus.PIPELINE_FIELDS.
 */
public class CommitPageQueryCostTest {

    /** The query for 25 commits, as built from its pinned per-commit parts. */
    private static String expected(String statusFields) {
        StringBuilder q = new StringBuilder("query($path: ID!, $ref: String!, $after: String");
        for (int i = 0; i < 25; i++) q.append(", $s").append(i).append(": String!");
        q.append(") { project(fullPath: $path) {");
        for (int i = 0; i < 25; i++) {
            q.append(" c").append(i).append(": pipelines(sha: $s").append(i)
                    .append(", first: 1) { nodes { ").append(statusFields).append(" } }");
        }
        q.append(" repository { commits(ref: $ref, first: 25, after: $after)"
                + " { nodes { sha tags signature { verificationStatus } } } } } }");
        return q.toString();
    }

    @Test
    public void signedOut__191of200_statusesWithoutWarnings() {
        assertEquals(expected("path status"),
                CommitPages.combinedQuery(25, false, false, true));
    }

    @Test
    public void signedIn__216of250_statusesWithWarnings() {
        assertEquals(expected("path status warnings"),
                CommitPages.combinedQuery(25, true, false, true));
    }

    @Test
    public void limits__asMeasured() {
        assertEquals(200, GraphQLLimits.SIGNED_OUT);
        assertEquals(250, GraphQLLimits.SIGNED_IN);
        assertEquals(25, Pipelines.COMMIT_STATUS_BATCH);
    }
}
