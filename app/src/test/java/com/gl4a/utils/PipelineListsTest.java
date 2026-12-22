package com.gl4a.utils;

import com.gl4a.utils.Pipelines.Summary;

import org.junit.Test;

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
 * A merge request's Pipelines tab (#390) and commit rows' pipeline statuses (#398): the
 * requests as the app builds them and how GitLab's answers are read. Answers in the shape
 * GitLab 19.6.2-ee and gitlab.com sent them on 19 Dec 2026, where the queries measured: the
 * Commits tab's merge request pipelines 69 for 100 without stages, the Pipelines tab's page 69
 * for 20 with them (gitlab.com, no token, 20 Dec 2026), the commits' statuses 204 for 25 with
 * warnings (signed
 * in, limit 250) and 179 without (no token, limit 200). Plain JUnit: no Android.
 */
public class PipelineListsTest {

    // ---------------------------------------------------------------------------------------
    // Commit rows (#398)
    // ---------------------------------------------------------------------------------------

    @Test
    public void commitStatusesQuery__onePipelinesPerCommitAliased() {
        assertEquals("query($path: ID!, $s0: String!, $s1: String!) {"
                + " project(fullPath: $path) {"
                + " c0: pipelines(sha: $s0, first: 1) { nodes { path status warnings } }"
                + " c1: pipelines(sha: $s1, first: 1) { nodes { path status warnings } } } }",
                Pipelines.commitStatusesQuery(2, true));
    }

    @Test
    public void commitStatusesQuery_withoutToken__withoutWarnings() {
        String query = Pipelines.commitStatusesQuery(Pipelines.COMMIT_STATUS_BATCH, false);
        assertFalse(query.contains("warnings"));
        assertEquals(Pipelines.COMMIT_STATUS_BATCH, occurrences(query, "{ nodes { path status } }"));
        // Never GitLab's pipeline(sha:): it answers the commit's oldest pipeline
        assertFalse(query.contains("pipeline("));
        // The SHAs as variables, never in the query's text
        assertTrue(query.contains("$s24: String!"));
    }

    @Test
    public void commitStatusesVariables__pathAndEachSha() {
        Map<String, Object> variables = Pipelines.commitStatusesVariables("g/p",
                Arrays.asList("aaa", "bbb"));
        assertEquals(3, variables.size());
        assertEquals("g/p", variables.get("path"));
        assertEquals("aaa", variables.get("s0"));
        assertEquals("bbb", variables.get("s1"));
    }

    @Test
    public void commitBatches__aPageIsOneRequest() {
        List<String> shas = new ArrayList<>();
        for (int i = 0; i < 25; i++) shas.add("sha" + i);
        assertEquals(1, Pipelines.commitBatches(shas).size());
        // Each once; none for nothing
        shas.add("sha0");
        shas.add(null);
        shas.add("");
        assertEquals(1, Pipelines.commitBatches(shas).size());
        assertEquals(25, Pipelines.commitBatches(shas).get(0).size());
        assertTrue(Pipelines.commitBatches(Collections.emptyList()).isEmpty());
        // A comparison of 60 commits: in pages' sizes
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 60; i++) many.add("c" + i);
        List<List<String>> batches = Pipelines.commitBatches(many);
        assertEquals(3, batches.size());
        assertEquals(25, batches.get(1).size());
        assertEquals(10, batches.get(2).size());
        assertEquals("c50", batches.get(2).get(0));
    }

    @Test
    public void commitStatusesFrom__eachCommitsNewestPipeline() {
        Map<String, Object> project = new HashMap<>();
        project.put("c0", connection(pipeline("/g/p/-/pipelines/13314", "SUCCESS", false)));
        project.put("c1", connection());
        project.put("c2", connection(pipeline("/g/p/-/pipelines/13025", "SUCCESS", true)));
        project.put("c3", connection(pipeline("/g/p/-/pipelines/12448", "FAILED", null)));
        Map<String, Summary> statuses = Pipelines.commitStatusesFrom(answer("project", project),
                Arrays.asList("a", "b", "c", "d"));

        assertEquals(3, statuses.size());
        Summary a = statuses.get("a");
        assertEquals(13314, a.id);
        assertEquals("/g/p/-/pipelines/13314", a.path);
        assertEquals("status_success", a.detailedStatus.iconName());
        assertEquals("Passed", a.detailedStatus.text);
        // No pipeline the user may see: no icon
        assertNull(statuses.get("b"));
        // Passed with warnings, as the merge request lists show it
        assertEquals("status_warning", statuses.get("c").detailedStatus.iconName());
        // Without warnings asked (no token)
        assertEquals("status_failed", statuses.get("d").detailedStatus.iconName());
    }

    @Test
    public void commitStatusesFrom_noProject__nothing() {
        assertTrue(Pipelines.commitStatusesFrom(new HashMap<>(), Arrays.asList("a")).isEmpty());
        Map<String, Object> project = new HashMap<>();
        project.put("c0", null);
        assertTrue(Pipelines.commitStatusesFrom(answer("project", project),
                Arrays.asList("a")).isEmpty());
    }

    @Test
    public void idOfPath__theNumberAtTheEnd() {
        assertEquals(12, Pipelines.idOfPath("/g/sub/p/-/pipelines/12"));
        assertEquals(12, Pipelines.idOfPath("/g/p/-/pipelines/12/"));
        assertEquals(0, Pipelines.idOfPath("/g/p/-/pipelines/latest"));
        assertEquals(0, Pipelines.idOfPath(null));
    }

    // ---------------------------------------------------------------------------------------
    // A merge request's Pipelines tab (#390)
    // ---------------------------------------------------------------------------------------

    @Test
    public void commitsTabQuery__asBefore390b_noStages() {
        // The whole query the Commits tab's statuses send, as before #390's stages: one
        // request, the first 100, without stages
        String query = String.format(Pipelines.MERGE_REQUEST_PIPELINES_QUERY,
                Pipelines.MERGE_REQUEST_PIPELINES_OPTIONAL);
        assertEquals("query($path: ID!, $iid: String!, $first: Int) {"
                + " project(fullPath: $path) { mergeRequest(iid: $iid) {"
                + " pipelines(first: $first) { count nodes {"
                + " id iid path ref sha source createdAt finishedAt duration " + CiStatus.FIELDS
                + " user { id username name avatarUrl webUrl }"
                + " commit { shortId title }"
                + " name } } } } }", query);
        assertEquals(" name", Pipelines.MERGE_REQUEST_PIPELINES_OPTIONAL);
        assertFalse(query.contains("stages"));
        // Older servers: asked again without the pipeline's name, nothing else lost
        String without = String.format(Pipelines.MERGE_REQUEST_PIPELINES_QUERY, "");
        assertFalse(without.contains("title } name"));
        assertTrue(without.endsWith("commit { shortId title } } } } } }"));
        // As many as before; GitLab's complexity 69 for them on gitlab.com on 20 Dec 2026
        // (limits 200 without a token, 250 with)
        assertEquals(100, Pipelines.MERGE_REQUEST_PIPELINES);
    }

    // ---------------------------------------------------------------------------------------
    // The Pipelines tab, paged as a project's list (#390)
    // ---------------------------------------------------------------------------------------

    @Test
    public void mergeRequestPipelinesPageQuery__aPageWithItsStages() {
        String query = String.format(Pipelines.MERGE_REQUEST_PIPELINES_PAGE_QUERY,
                Pipelines.MERGE_REQUEST_PIPELINES_TAB_OPTIONAL);
        assertEquals("query($path: ID!, $iid: String!, $first: Int, $after: String) {"
                + " project(fullPath: $path) { mergeRequest(iid: $iid) {"
                + " pipelines(first: $first, after: $after) { pageInfo { hasNextPage endCursor }"
                + " nodes {"
                + " id iid path ref sha source createdAt finishedAt duration " + CiStatus.FIELDS
                + " user { id username name avatarUrl webUrl }"
                + " commit { shortId title }"
                + " name stages { nodes { name " + CiStatus.FIELDS + " } } } } } } }", query);
        // Older servers: asked again without the name and the stages, the rows still shown
        String without = String.format(Pipelines.MERGE_REQUEST_PIPELINES_PAGE_QUERY, "");
        assertFalse(without.contains("stages"));
        assertTrue(without.endsWith("commit { shortId title } } } } } }"));
    }

    @Test
    public void mergeRequestPipelinesPageVariables__firstPageOf20_thenTheCursor() {
        Map<String, Object> first = Pipelines.mergeRequestPipelinesPageVariables("g/p", 4809,
                null);
        assertEquals(3, first.size());
        assertEquals("g/p", first.get("path"));
        assertEquals("4809", first.get("iid"));
        assertEquals(20, first.get("first"));
        assertEquals(Pipelines.PROJECT_PIPELINES_PAGE, first.get("first"));
        Map<String, Object> second = Pipelines.mergeRequestPipelinesPageVariables("g/p", 4809,
                "eyJpZCI6IjMxNzYxNDY4NTMifQ");
        assertEquals(4, second.size());
        assertEquals(20, second.get("first"));
        assertEquals("eyJpZCI6IjMxNzYxNDY4NTMifQ", second.get("after"));
    }

    @Test
    public void mergeRequestPipelinesPageFrom__rowsStagesAndTheNextPage() {
        Map<String, Object> node = new HashMap<>();
        node.put("id", "gid://gitlab/Ci::Pipeline/3223976092");
        node.put("path", "/g/p/-/pipelines/3223976092");
        node.put("ref", "fix/issue-8892-skip-telemetry-job-token");
        node.put("source", "merge_request_event");
        Map<String, Object> stage = new HashMap<>();
        stage.put("name", "checks");
        Map<String, Object> failed = new HashMap<>();
        failed.put("name", "FAILED");
        failed.put("icon", "status_failed");
        stage.put("detailedStatus", failed);
        node.put("stages", connection(stage));
        Map<String, Object> pipelines = connection(node);
        Map<String, Object> info = new HashMap<>();
        info.put("hasNextPage", true);
        info.put("endCursor", "MjA");
        pipelines.put("pageInfo", info);
        Map<String, Object> mr = new HashMap<>();
        mr.put("pipelines", pipelines);
        Map<String, Object> project = new HashMap<>();
        project.put("mergeRequest", mr);

        Pipelines.ProjectPipelinesPage page =
                Pipelines.mergeRequestPipelinesPageFrom(answer("project", project));
        assertEquals(1, page.items.size());
        assertEquals(3223976092L, page.items.get(0).id);
        assertEquals(1, page.items.get(0).stages.size());
        assertEquals("status_failed", page.items.get(0).stages.get(0).detailedStatus.iconName());
        assertTrue(page.hasNextPage);
        assertEquals("MjA", page.endCursor);

        // The last page
        info.put("hasNextPage", false);
        assertFalse(Pipelines.mergeRequestPipelinesPageFrom(answer("project", project))
                .hasNextPage);
        // No project or merge request for the user: no pipelines, as the tab had it
        Pipelines.ProjectPipelinesPage none =
                Pipelines.mergeRequestPipelinesPageFrom(answer("project", null));
        assertTrue(none.items.isEmpty());
        assertFalse(none.hasNextPage);
    }

    @Test
    public void mergeRequestPipelinesFrom__rowsAndGitLabsCount() {
        Map<String, Object> fork = new HashMap<>();
        fork.put("id", "gid://gitlab/Ci::Pipeline/13333");
        fork.put("iid", "1392");
        fork.put("path", "/fork-owner/p/-/pipelines/13333");
        fork.put("ref", "fix/footer");
        fork.put("sha", "f850fc9a1");
        fork.put("source", "push");
        fork.put("createdAt", "2026-12-18T11:25:32Z");
        fork.put("finishedAt", "2026-12-18T11:26:35Z");
        fork.put("duration", 61);
        fork.put("name", null);
        Map<String, Object> status = new HashMap<>();
        status.put("name", "SUCCESS");
        status.put("icon", "status_success");
        status.put("text", "Passed");
        status.put("label", "passed");
        status.put("group", "success");
        fork.put("detailedStatus", status);
        Map<String, Object> user = new HashMap<>();
        user.put("id", "gid://gitlab/User/61");
        user.put("username", "someone");
        user.put("name", "Some One");
        user.put("avatarUrl", "https://example.com/a.png");
        user.put("webUrl", "https://example.com/someone");
        fork.put("user", user);
        Map<String, Object> commit = new HashMap<>();
        commit.put("shortId", "f850fc9a");
        commit.put("title", "fix: the footer");
        fork.put("commit", commit);

        Map<String, Object> older = new HashMap<>();
        older.put("id", "gid://gitlab/Ci::Pipeline/13300");
        older.put("path", "/g/p/-/pipelines/13300");
        older.put("ref", "refs/merge-requests/7/head");
        older.put("sha", "f850fc9a1");
        older.put("source", "merge_request_event");

        Map<String, Object> pipelines = connection(fork, older);
        pipelines.put("count", 120);
        Map<String, Object> mr = new HashMap<>();
        mr.put("pipelines", pipelines);
        Map<String, Object> project = new HashMap<>();
        project.put("mergeRequest", mr);

        Pipelines.MergeRequestPipelines answer =
                Pipelines.mergeRequestPipelinesFrom(answer("project", project));
        assertEquals(120, answer.count);
        assertEquals(2, answer.items.size());
        Pipelines.ListItem first = answer.items.get(0);
        assertEquals(13333, first.id);
        assertEquals("1392", first.iid);
        // A fork's pipeline: GitLab's own path, so it opens in the fork
        assertEquals("/fork-owner/p/-/pipelines/13333", first.path);
        assertEquals("fix/footer", first.ref);
        assertEquals("push", first.source);
        assertEquals(61, first.duration);
        assertNull(first.name);
        assertEquals("status_success", first.detailedStatus.iconName());
        assertEquals("someone", first.user.username);
        assertEquals("Some One", first.user.name);
        assertEquals(61, first.user.id);
        assertEquals("fix: the footer", first.commitTitle);
        Pipelines.ListItem second = answer.items.get(1);
        assertEquals(-1, second.duration);
        assertNull(second.detailedStatus);
        assertNull(second.user);

        // The Commits tab: each commit's newest of them
        Map<String, Summary> bySha = Pipelines.statusesBySha(answer);
        assertEquals(1, bySha.size());
        assertEquals(13333, bySha.get("f850fc9a1").id);
        assertEquals("/fork-owner/p/-/pipelines/13333", bySha.get("f850fc9a1").path);
    }

    @Test
    public void prune__keptAnswersStayFewAndFresh() {
        Map<String, Object[]> kept = new java.util.LinkedHashMap<>();
        // Oldest first, a second apart; the newest just put in
        for (int i = 0; i < 14; i++) {
            kept.put("mr" + i, new Object[] { 100_000L + i * 1_000L, null });
        }
        Pipelines.prune(kept, 113_000L, 60_000L, Pipelines.KEEP_MERGE_REQUESTS);
        assertEquals(Pipelines.KEEP_MERGE_REQUESTS, kept.size());
        assertTrue(kept.containsKey("mr13"));
        assertFalse(kept.containsKey("mr3"));
        assertTrue(kept.containsKey("mr4"));
        // A minute on, all but the one just put in are dropped
        kept.put("new", new Object[] { 175_000L, null });
        Pipelines.prune(kept, 175_000L, 60_000L, Pipelines.KEEP_MERGE_REQUESTS);
        assertEquals(1, kept.size());
        assertTrue(kept.containsKey("new"));
    }

    @Test
    public void mergeRequestPipelinesFrom_noneOrNoAccess__empty() {
        Pipelines.MergeRequestPipelines none = Pipelines.mergeRequestPipelinesFrom(
                answer("project", null));
        assertEquals(0, none.count);
        assertTrue(none.items.isEmpty());
        assertTrue(Pipelines.statusesBySha(none).isEmpty());
    }

    // ---------------------------------------------------------------------------------------
    // The commit page's pipeline, from REST's last_pipeline (#398)
    // ---------------------------------------------------------------------------------------

    @Test
    public void restLabel__asGitLabsCommitBox() {
        assertEquals("passed", CiStatus.restLabel("success"));
        assertEquals("failed", CiStatus.restLabel("failed"));
        assertEquals("running", CiStatus.restLabel("running"));
        assertEquals("waiting for manual action", CiStatus.restLabel("manual"));
        assertEquals("waiting for delayed job", CiStatus.restLabel("scheduled"));
        assertEquals("waiting for resource", CiStatus.restLabel("waiting_for_resource"));
        assertNull(CiStatus.restLabel(null));
        assertNull(CiStatus.restLabel(" "));
    }

    @Test
    public void ofRest__looksAsTheLists() {
        CiStatus.Status success = CiStatus.Status.ofRest("success");
        assertEquals("SUCCESS", success.name);
        assertEquals("status_success", success.iconName());
        assertEquals("Passed", success.text);
        assertEquals("passed", success.label);
        assertEquals("status_failed", CiStatus.Status.ofRest("failed").iconName());
        assertEquals("status_canceled", CiStatus.Status.ofRest("canceling").iconName());
        // One GitLab added since: readable, GitLab's neutral look
        CiStatus.Status unknown = CiStatus.Status.ofRest("something_new");
        assertNull(unknown.iconName());
        assertEquals("something new", unknown.label);
        assertNull(CiStatus.Status.ofRest(null));
    }

    // ---------------------------------------------------------------------------------------

    private static Map<String, Object> pipeline(String path, String status, Boolean warnings) {
        Map<String, Object> node = new HashMap<>();
        node.put("path", path);
        node.put("status", status);
        if (warnings != null) node.put("warnings", warnings);
        return node;
    }

    @SafeVarargs
    private static Map<String, Object> connection(Map<String, Object>... nodes) {
        Map<String, Object> connection = new HashMap<>();
        connection.put("nodes", new ArrayList<>(Arrays.asList(nodes)));
        return connection;
    }

    private static Map<String, Object> answer(String key, Object value) {
        Map<String, Object> data = new HashMap<>();
        data.put(key, value);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        return response;
    }

    private static int occurrences(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) count++;
        return count;
    }
}
