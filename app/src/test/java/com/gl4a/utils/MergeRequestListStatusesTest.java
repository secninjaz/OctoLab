package com.gl4a.utils;

import com.gl4a.ApiRequestException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The pipeline statuses of merge request lists that span projects (#372): Home's merge request
 * tabs and Search. The query as the app builds it, a part per project; how pages are split to
 * fit GitLab's complexity limit (measured on gitlab.com without a token and on GitLab
 * 19.6.2-ee on 21 Dec 2026); how GitLab's answer maps to the rows of each project; and that a
 * refusal is remembered, never asked again in a loop. Robolectric for GitLab's error text.
 */
@RunWith(RobolectricTestRunner.class)
public class MergeRequestListStatusesTest {

    private static final String SERVER = "https://gitlab.example.com";
    private static final String SCOPE = SERVER + "|user1";

    @Before
    public void memory() {
        ServerCapabilities.useMemoryStore();
        Pipelines.forgetMergeRequestStatusesRefused(SERVER, SCOPE);
    }

    @After
    public void forget() {
        Pipelines.forgetMergeRequestStatusesRefused(SERVER, SCOPE);
    }

    private static Map<String, List<Integer>> projects(Object... pathsAndIids) {
        Map<String, List<Integer>> out = new LinkedHashMap<>();
        for (int i = 0; i < pathsAndIids.length; i += 2) {
            out.put((String) pathsAndIids[i], (List<Integer>) pathsAndIids[i + 1]);
        }
        return out;
    }

    /** {@code count} projects with one merge request each. */
    private static Map<String, List<Integer>> distinct(int count) {
        Map<String, List<Integer>> out = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            out.put("group/project" + i, Collections.singletonList(i + 1));
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------
    // The query
    // ---------------------------------------------------------------------------------------

    @Test
    public void query_aPartPerProject_atTheCheapestStatus() {
        assertEquals("query($p0: ID!, $i0: [String!], $f0: Int, $p1: ID!, $i1: [String!],"
                + " $f1: Int) {"
                + " p0: project(fullPath: $p0) { mergeRequests(iids: $i0, first: $f0) {"
                + " nodes { iid headPipeline { status warnings } } } }"
                + " p1: project(fullPath: $p1) { mergeRequests(iids: $i1, first: $f1) {"
                + " nodes { iid headPipeline { status warnings } } } } }",
                Pipelines.mergeRequestStatusesQuery(2));
    }

    @Test
    public void rows_groupedByProject_eachNumberOnce_inOneQuery() {
        List<List<Pipelines.ProjectMergeRequests>> batches =
                Pipelines.mergeRequestStatusBatches(projects(
                        "group/app", Arrays.asList(12, 7, 12),
                        "other/sub/lib", Arrays.asList(3),
                        "group/app2", Arrays.asList(7, 8)), GraphQLLimits.SIGNED_OUT);
        assertEquals(1, batches.size());
        List<Pipelines.ProjectMergeRequests> batch = batches.get(0);
        assertEquals(3, batch.size());
        // The rows' order of projects
        assertEquals("group/app", batch.get(0).path);
        assertEquals(Arrays.asList(12, 7), batch.get(0).iids);
        assertEquals("other/sub/lib", batch.get(1).path);
        assertEquals("group/app2", batch.get(2).path);

        Map<String, Object> variables = Pipelines.mergeRequestStatusesVariables(batch);
        assertEquals("group/app", variables.get("p0"));
        assertEquals(Arrays.asList("12", "7"), variables.get("i0"));
        assertEquals(2, variables.get("f0"));
        assertEquals("other/sub/lib", variables.get("p1"));
        assertEquals(Arrays.asList("3"), variables.get("i1"));
        assertEquals(1, variables.get("f1"));
        assertEquals(Arrays.asList("7", "8"), variables.get("i2"));
    }

    @Test
    public void cost_asGitLabMeasuredIt() {
        // queryComplexity on gitlab.com (no token) and GitLab 19.6.2-ee, 21 Dec 2026
        assertEquals(8, Pipelines.mergeRequestStatusesCost(1));
        assertEquals(8, Pipelines.mergeRequestStatusesCost(2));
        assertEquals(9, Pipelines.mergeRequestStatusesCost(3));
        assertEquals(11, Pipelines.mergeRequestStatusesCost(10));
        assertEquals(14, Pipelines.mergeRequestStatusesCost(19));
        assertEquals(15, Pipelines.mergeRequestStatusesCost(20));
        assertEquals(16, Pipelines.mergeRequestStatusesCost(25));
        assertEquals(29, Pipelines.mergeRequestStatusesCost(60));
        assertEquals(37, Pipelines.mergeRequestStatusesCost(85));
        assertEquals(42, Pipelines.mergeRequestStatusesCost(99));
        assertEquals(43, Pipelines.mergeRequestStatusesCost(100));
    }

    @Test
    public void aPageOf25_fromAnyNumberOfProjects_isOneQuery() {
        // 25 projects: 25 × 8 = 200, GitLab's limit without a token
        assertEquals(1, Pipelines.mergeRequestStatusBatches(distinct(25),
                GraphQLLimits.SIGNED_OUT).size());
        assertEquals(1, Pipelines.mergeRequestStatusBatches(distinct(25),
                GraphQLLimits.SIGNED_IN).size());
        // 25 rows in one project: 16
        assertEquals(1, Pipelines.mergeRequestStatusBatches(projects("g/p",
                range(1, 25)), GraphQLLimits.SIGNED_OUT).size());
    }

    @Test
    public void overTheLimit_splitIntoTheFewestQueries_eachWithin() {
        // 26 projects at 200: 208, two queries
        assertEquals(2, Pipelines.mergeRequestStatusBatches(distinct(26),
                GraphQLLimits.SIGNED_OUT).size());
        // Search's first page at most: 60 of your own and 25 others, all in other projects
        assertBatches(distinct(85), GraphQLLimits.SIGNED_OUT, 4);
        assertBatches(distinct(85), GraphQLLimits.SIGNED_IN, 3);
        assertBatches(distinct(60), GraphQLLimits.SIGNED_IN, 2);
        // Mixed sizes
        Map<String, List<Integer>> mixed = new LinkedHashMap<>();
        mixed.put("big/one", range(1, 60));
        for (int i = 0; i < 25; i++) {
            mixed.put("group/project" + i, Collections.singletonList(1));
        }
        assertBatches(mixed, GraphQLLimits.SIGNED_OUT, 2);
    }

    /** Every row once, each query within {@code limit}, in the fewest queries possible. */
    private static void assertBatches(Map<String, List<Integer>> rows, int limit, int count) {
        List<List<Pipelines.ProjectMergeRequests>> batches =
                Pipelines.mergeRequestStatusBatches(rows, limit);
        assertEquals(count, batches.size());
        int total = 0;
        int asked = 0;
        for (List<Pipelines.ProjectMergeRequests> batch : batches) {
            int cost = 0;
            for (Pipelines.ProjectMergeRequests part : batch) {
                cost += part.cost();
                asked += part.iids.size();
            }
            assertTrue("within " + limit + ": " + cost, cost <= limit);
            total += cost;
        }
        int rowCount = 0;
        for (List<Integer> iids : rows.values()) rowCount += iids.size();
        assertEquals(rowCount, asked);
        // No fewer could hold them
        assertEquals((total + limit - 1) / limit, batches.size());
    }

    @Test
    public void aProjectWithMoreThan100_inPartsOf100() {
        List<List<Pipelines.ProjectMergeRequests>> batches =
                Pipelines.mergeRequestStatusBatches(projects("g/p", range(1, 150)),
                        GraphQLLimits.SIGNED_IN);
        assertEquals(1, batches.size());
        assertEquals(2, batches.get(0).size());
        assertEquals(100, batches.get(0).get(0).iids.size());
        assertEquals(50, batches.get(0).get(1).iids.size());
    }

    private static List<Integer> range(int from, int to) {
        List<Integer> out = new ArrayList<>();
        for (int i = from; i <= to; i++) out.add(i);
        return out;
    }

    // ---------------------------------------------------------------------------------------
    // GitLab's answer
    // ---------------------------------------------------------------------------------------

    private static Map<String, Object> mr(String iid, Map<String, Object> pipeline) {
        Map<String, Object> node = new HashMap<>();
        node.put("iid", iid);
        node.put("headPipeline", pipeline);
        return node;
    }

    private static Map<String, Object> pipeline(String status, boolean warnings) {
        Map<String, Object> p = new HashMap<>();
        p.put("status", status);
        p.put("warnings", warnings);
        return p;
    }

    private static Map<String, Object> project(Map<String, Object>... mrs) {
        Map<String, Object> nodes = new HashMap<>();
        nodes.put("nodes", Arrays.asList(mrs));
        Map<String, Object> project = new HashMap<>();
        project.put("mergeRequests", nodes);
        return project;
    }

    private static Map<String, Object> answer(Map<String, Object>... projects) {
        Map<String, Object> data = new HashMap<>();
        for (int i = 0; i < projects.length; i++) data.put("p" + i, projects[i]);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        return response;
    }

    @Test
    public void answer_mapsToEachProjectsRows_sameNumbersInTwoProjects() {
        List<Pipelines.ProjectMergeRequests> batch = Pipelines.mergeRequestStatusBatches(
                projects("Group/App", Arrays.asList(7, 9), "other/lib", Arrays.asList(7)),
                GraphQLLimits.SIGNED_IN).get(0);
        Map<String, Pipelines.Summary> found = Pipelines.mergeRequestStatusesFrom(answer(
                project(mr("7", pipeline("FAILED", false)), mr("9", pipeline("SUCCESS", true))),
                project(mr("7", pipeline("SUCCESS", false)))), batch);
        assertEquals("FAILED", found.get(Pipelines.mergeRequestKey("group/app", 7))
                .detailedStatus.name);
        assertEquals("SUCCESS_WITH_WARNINGS", found.get(Pipelines.mergeRequestKey("Group/App",
                9)).detailedStatus.name);
        assertEquals("SUCCESS", found.get(Pipelines.mergeRequestKey("other/lib", 7))
                .detailedStatus.name);
        // GitLab's icon for it, as the project list's
        assertEquals("status_failed", found.get(Pipelines.mergeRequestKey("group/app", 7))
                .detailedStatus.iconName());
    }

    @Test
    public void noHeadPipeline_orNoProject_answeredWithoutAnIcon() {
        List<Pipelines.ProjectMergeRequests> batch = Pipelines.mergeRequestStatusBatches(
                projects("g/a", Arrays.asList(1, 2), "g/gone", Arrays.asList(5)),
                GraphQLLimits.SIGNED_IN).get(0);
        Map<String, Object> response = answer(project(mr("1", null)));
        // A project the user can't see: GitLab answers null for it
        ((Map<String, Object>) response.get("data")).put("p1", null);
        Map<String, Pipelines.Summary> found =
                Pipelines.mergeRequestStatusesFrom(response, batch);
        // Answered (so the rows stop waiting), with no status
        assertEquals(3, found.size());
        assertTrue(found.containsKey(Pipelines.mergeRequestKey("g/a", 1)));
        assertNull(found.get(Pipelines.mergeRequestKey("g/a", 1)));
        assertNull(found.get(Pipelines.mergeRequestKey("g/a", 2)));
        assertNull(found.get(Pipelines.mergeRequestKey("g/gone", 5)));
    }

    // ---------------------------------------------------------------------------------------
    // Asking, and refusals
    // ---------------------------------------------------------------------------------------

    /** GitLab: its answers in turn, and what it was asked. */
    private static final class FakeGitLab implements Pipelines.GraphQL {
        final List<Single<Map<String, Object>>> answers = new ArrayList<>();
        final List<String> queries = new ArrayList<>();

        @Override
        public Single<Map<String, Object>> send(String query, Map<String, Object> variables) {
            queries.add(query);
            return answers.isEmpty() ? Single.just(answer())
                    : answers.remove(0);
        }
    }

    private final FakeGitLab mGitLab = new FakeGitLab();

    private List<Map<String, Pipelines.Summary>> load(Map<String, List<Integer>> rows,
            boolean signedIn) {
        List<Map<String, Pipelines.Summary>> out = new ArrayList<>();
        Pipelines.loadMergeRequestStatuses(rows, SERVER, SCOPE, signedIn, mGitLab)
                .subscribe(out::add, error -> { });
        return out;
    }

    @Test
    public void onePagePerRequest_splitPagesAskedInTurn() {
        assertEquals(1, load(distinct(10), true).size());
        assertEquals(1, mGitLab.queries.size());
        assertEquals(3, load(distinct(85), true).size());
        assertEquals(4, mGitLab.queries.size());
    }

    @Test
    public void schemaRefusal_rememberedForTheServer_neverAskedAgain() {
        mGitLab.answers.add(Single.error(new ApiRequestException(
                "Field 'warnings' doesn't exist on type 'Pipeline'")));
        // Split in two: the second isn't asked after the first was refused
        load(distinct(40), false);
        assertEquals(1, mGitLab.queries.size());
        assertFalse(Pipelines.asksMergeRequestStatuses(SERVER, SCOPE));
        assertFalse(Pipelines.asksMergeRequestStatuses(SERVER, SERVER + "|user2"));
        assertTrue(load(distinct(3), true).isEmpty());
        assertEquals(1, mGitLab.queries.size());
    }

    @Test
    public void tooComplexSignedIn_laterPagesForTheLowerLimit_thenNoIcons() {
        mGitLab.answers.add(Single.error(new ApiRequestException(
                "Query has complexity of 208, which exceeds max complexity of 200")));
        load(distinct(26), true);
        assertEquals(1, mGitLab.queries.size());
        assertTrue(Pipelines.asksMergeRequestStatuses(SERVER, SCOPE));
        assertEquals(GraphQLLimits.SIGNED_OUT,
                Pipelines.mergeRequestStatusesLimit(SCOPE, true));
        // The next page: packed for 200, two queries
        assertEquals(2, load(distinct(26), true).size());
        assertEquals(3, mGitLab.queries.size());
        // Refused again at the lower limit: no icons for the account
        mGitLab.answers.add(Single.error(new ApiRequestException(
                "Query has complexity of 201, which exceeds max complexity of 200")));
        load(distinct(3), true);
        assertEquals(4, mGitLab.queries.size());
        assertFalse(Pipelines.asksMergeRequestStatuses(SERVER, SCOPE));
        load(distinct(3), true);
        assertEquals(4, mGitLab.queries.size());
        // Another account on the server is asked
        assertTrue(Pipelines.asksMergeRequestStatuses(SERVER, SERVER + "|user2"));
    }

    @Test
    public void notReachingGitLab_onlyThatPage_noLoop() {
        mGitLab.answers.add(Single.error(new IOException("timeout")));
        assertTrue(load(distinct(40), true).isEmpty());
        // The page's other query isn't asked; nothing remembered
        assertEquals(1, mGitLab.queries.size());
        assertTrue(Pipelines.asksMergeRequestStatuses(SERVER, SCOPE));
        // The next page asks
        assertEquals(1, load(distinct(3), true).size());
        assertEquals(2, mGitLab.queries.size());
    }
}
