package com.gl4a.utils;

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
import static org.junit.Assert.fail;

/**
 * A project's pipelines list (#372): the query as the app builds it, how GitLab's answer is
 * read, the link's tab and filters, and the shared row's "where" line, with the merge
 * request's Pipelines tab's row kept as approved (#390). Answers in the shape GitLab 19.6.2-ee
 * and gitlab.com sent on 19 Dec 2026, where the query measured 68 for a page of 20 (signed in,
 * limit 250; no token, limit 200). Plain JUnit: no Android.
 */
public class ProjectPipelinesTest {

    private static final String STATUS = CiStatus.FIELDS;

    @Test
    public void query_noFilter__onlyThePageAsked() {
        String query = Pipelines.projectPipelinesQuery(new Pipelines.Filter());
        assertEquals("query($path: ID!, $first: Int, $after: String) {"
                + " project(fullPath: $path) {"
                + " pipelines(first: $first, after: $after) { pageInfo { hasNextPage endCursor }"
                + " nodes {"
                + " id iid path ref sha source createdAt finishedAt duration " + STATUS
                + " user { id username name avatarUrl webUrl }"
                + " commit { shortId title }"
                + " stages { nodes { name " + STATUS + " } }"
                + "%s } } } }", query);
        // A server without one of GitLab's newer filter arguments still lists
        for (String arg : new String[] { "scope", "status", "ref", "source", "username" }) {
            assertFalse(arg, query.contains("$" + arg));
        }
    }

    @Test
    public void query_eachFilter__declaredAndPassed() {
        String query = Pipelines.projectPipelinesQuery(
                new Pipelines.Filter("TAGS", "FAILED", "v1.0", "push", "jo"));
        assertTrue(query.startsWith("query($path: ID!, $first: Int, $after: String,"
                + " $scope: PipelineScopeEnum, $status: PipelineStatusEnum, $ref: String,"
                + " $source: String, $username: String) {"));
        assertTrue(query.contains("pipelines(first: $first, after: $after, scope: $scope,"
                + " status: $status, ref: $ref, source: $source, username: $username)"));
        // The optional part (the pipeline's name) once, at the nodes' end
        assertEquals(1, query.split("%s", -1).length - 1);
        // GitLab's newest first: no sort asked
        assertFalse(query.contains("sort"));
    }

    @Test
    public void variables__pageAndOnlyTheFiltersSet() {
        Map<String, Object> first = Pipelines.projectPipelinesVariables("g/p",
                new Pipelines.Filter("FINISHED", null, null, null, null), null);
        assertEquals(3, first.size());
        assertEquals("g/p", first.get("path"));
        assertEquals(Pipelines.PROJECT_PIPELINES_PAGE, first.get("first"));
        assertEquals("FINISHED", first.get("scope"));

        Map<String, Object> next = Pipelines.projectPipelinesVariables("g/p",
                new Pipelines.Filter(null, "SUCCESS", "main", "schedule", "jo"), "MjA");
        assertEquals("MjA", next.get("after"));
        assertEquals("SUCCESS", next.get("status"));
        assertEquals("main", next.get("ref"));
        assertEquals("schedule", next.get("source"));
        assertEquals("jo", next.get("username"));
        assertFalse(next.containsKey("scope"));
    }

    @Test
    public void filter__emptyIsNoneAndTheTabIsNoFilter() {
        Pipelines.Filter none = new Pipelines.Filter("", "", "", "", "");
        assertNull(none.scope);
        assertNull(none.ref);
        assertFalse(none.isFiltering());
        assertFalse(new Pipelines.Filter("TAGS", null, null, null, null).isFiltering());
        assertTrue(new Pipelines.Filter(null, null, null, null, "jo").isFiltering());
        assertTrue(new Pipelines.Filter(null, null, "main", null, null).isFiltering());
    }

    @Test
    public void answer__rowsWithStagesAndTheNextPage() {
        Map<String, Object> node = pipeline("13349", "v1.6.8-test", "push");
        Map<String, Object> stage = new HashMap<>();
        stage.put("name", "build");
        stage.put("detailedStatus", status("SUCCESS", "status_success"));
        Map<String, Object> running = new HashMap<>();
        running.put("name", "security");
        running.put("detailedStatus", status("RUNNING", "status_running"));
        node.put("stages", connection(stage, running));

        Map<String, Object> pipelines = connection(node, pipeline("13348", "main", "web"));
        Map<String, Object> info = new HashMap<>();
        info.put("hasNextPage", true);
        info.put("endCursor", "eyJpZCI6IjEzMTcxIn0");
        pipelines.put("pageInfo", info);

        Pipelines.ProjectPipelinesPage page =
                Pipelines.projectPipelinesFrom(answer(pipelines), "g/p");
        assertEquals(2, page.items.size());
        assertTrue(page.hasNextPage);
        assertEquals("eyJpZCI6IjEzMTcxIn0", page.endCursor);
        Pipelines.ListItem first = page.items.get(0);
        assertEquals(13349, first.id);
        assertEquals("/g/p/-/pipelines/13349", first.path);
        assertEquals("76d56dca", first.commitShortId);
        assertEquals("root", first.user.username);
        assertEquals(2, first.stages.size());
        assertEquals("build", first.stages.get(0).name);
        assertEquals("status_running", first.stages.get(1).detailedStatus.iconName());
        assertTrue(page.items.get(1).stages.isEmpty());
    }

    @Test
    public void answer_lastPage__noNext() {
        Map<String, Object> pipelines = connection(pipeline("1", "main", "push"));
        Map<String, Object> info = new HashMap<>();
        info.put("hasNextPage", false);
        info.put("endCursor", "MQ");
        pipelines.put("pageInfo", info);
        assertFalse(Pipelines.projectPipelinesFrom(answer(pipelines), "g/p").hasNextPage);

        // GitLab saying there's more without saying where: no next page asked for
        info.put("hasNextPage", true);
        info.put("endCursor", null);
        assertFalse(Pipelines.projectPipelinesFrom(answer(pipelines), "g/p").hasNextPage);
    }

    @Test
    public void answer_noProject__refusedNeverNoPipelines() {
        Map<String, Object> data = new HashMap<>();
        data.put("project", null);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        try {
            Pipelines.projectPipelinesFrom(response, "g/p");
            fail("no project read as no pipelines");
        } catch (PathResolver.NotFoundException expected) {
            assertTrue(ProjectAccess.isRefused(expected));
        }
    }

    @Test
    public void mergeRequestPage__stagesAsAProjectsList() {
        // As gitlab.com answered for a merge request's pipeline (#390), a page of its tab
        Map<String, Object> node = pipeline("3223976092",
                "fix/issue-8892-skip-telemetry-job-token", "merge_request_event");
        Map<String, Object> warning = new HashMap<>();
        warning.put("name", "application-security-testing");
        warning.put("detailedStatus", status("SUCCESS", "status_warning"));
        Map<String, Object> failed = new HashMap<>();
        failed.put("name", "checks");
        failed.put("detailedStatus", status("FAILED", "status_failed"));
        node.put("stages", connection(warning, failed));
        Map<String, Object> pipelines = connection(node);
        Map<String, Object> mr = new HashMap<>();
        mr.put("pipelines", pipelines);
        Map<String, Object> project = new HashMap<>();
        project.put("mergeRequest", mr);
        Map<String, Object> data = new HashMap<>();
        data.put("project", project);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        Pipelines.ProjectPipelinesPage answer = Pipelines.mergeRequestPipelinesPageFrom(response);
        assertEquals(1, answer.items.size());
        List<Pipelines.Stage> stages = answer.items.get(0).stages;
        assertEquals(2, stages.size());
        assertEquals("application-security-testing", stages.get(0).name);
        assertEquals("status_warning", stages.get(0).detailedStatus.iconName());
        assertEquals("status_failed", stages.get(1).detailedStatus.iconName());
        // The stages are asked in the tab's page's optional part
        assertTrue(Pipelines.MERGE_REQUEST_PIPELINES_TAB_OPTIONAL.contains(
                " stages { nodes { name " + STATUS + " } }"));
    }

    @Test
    public void commitsTabAnswer__noStages() {
        Map<String, Object> pipelines = connection(pipeline("5", "main", "push"));
        pipelines.put("count", 1);
        Map<String, Object> mr = new HashMap<>();
        mr.put("pipelines", pipelines);
        Map<String, Object> project = new HashMap<>();
        project.put("mergeRequest", mr);
        Map<String, Object> data = new HashMap<>();
        data.put("project", project);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        Pipelines.MergeRequestPipelines answer = Pipelines.mergeRequestPipelinesFrom(response);
        // The Commits tab's statuses: read as before, without stages
        assertEquals(1, answer.items.size());
        assertEquals(5, answer.items.get(0).id);
        assertTrue(answer.items.get(0).stages.isEmpty());
        // Never asked, with or without its optional part
        assertFalse(String.format(Pipelines.MERGE_REQUEST_PIPELINES_QUERY,
                Pipelines.MERGE_REQUEST_PIPELINES_OPTIONAL).contains("stages"));
        assertFalse(String.format(Pipelines.MERGE_REQUEST_PIPELINES_QUERY, "")
                .contains("stages"));
    }

    // ---------------------------------------------------------------------------------------
    // The shared row's "where" line
    // ---------------------------------------------------------------------------------------

    @Test
    public void rowWhere_mergeRequestTab__asApproved() {
        Pipelines.ListItem item = item("main", "push", "f850fc9a", "f850fc9a1b2c");
        assertEquals(Arrays.asList("#12", "main", "Push"), Pipelines.rowWhere(item, false));
        // A merge request's own ref is said by the source
        item.ref = "refs/merge-requests/39/head";
        item.source = "merge_request_event";
        assertEquals(Arrays.asList("#12", "Merge Request"), Pipelines.rowWhere(item, false));
        item.ref = null;
        item.source = null;
        assertEquals(Collections.singletonList("#12"), Pipelines.rowWhere(item, false));
    }

    @Test
    public void rowWhere_projectList__refAndShortSha() {
        Pipelines.ListItem item = item("main", "push", "f850fc9a", "f850fc9a1b2c");
        assertEquals(Arrays.asList("#12", "main", "f850fc9a"), Pipelines.rowWhere(item, true));
        // Without a name for where it ran, the source says it
        item.ref = "refs/merge-requests/39/head";
        item.source = "merge_request_event";
        assertEquals(Arrays.asList("#12", "Merge Request", "f850fc9a"),
                Pipelines.rowWhere(item, true));
        // GitLab's short ID, else the SHA's first 8
        item.commitShortId = null;
        assertEquals("f850fc9a", Pipelines.rowWhere(item, true).get(2));
        item.sha = null;
        assertEquals(2, Pipelines.rowWhere(item, true).size());
    }

    /** !4809's pipeline: the whole branch, one part, for the row to wrap whole (#390). */
    @Test
    public void rowWhere_longBranch__theWholeBranchAsOnePart() {
        Pipelines.ListItem item = item("fix/issue-8892-skip-telemetry-job-token",
                "merge_request_event", "2fb62102", "2fb62102aa");
        item.id = 3223976092L;
        assertEquals(Arrays.asList("#3223976092", "fix/issue-8892-skip-telemetry-job-token",
                "Merge Request"), Pipelines.rowWhere(item, false));
        assertEquals(Arrays.asList("#3223976092", "fix/issue-8892-skip-telemetry-job-token",
                "2fb62102"), Pipelines.rowWhere(item, true));
        assertEquals(" · ", com.gl4a.widget.CenteredIconSpan.SEPARATOR);
    }

    // ---------------------------------------------------------------------------------------
    // A link's tab and filters
    // ---------------------------------------------------------------------------------------

    @Test
    public void fromQuery__gitLabsListParameters() {
        Pipelines.Filter f = Pipelines.Filter.fromQuery(
                "scope=finished&status=failed&ref=feature%2Fx&source=push&username=jo");
        assertEquals("FINISHED", f.scope);
        assertEquals("FAILED", f.status);
        assertEquals("feature/x", f.ref);
        assertEquals("push", f.source);
        assertEquals("jo", f.username);
        assertTrue(f.isFiltering());
    }

    @Test
    public void fromQuery_unknownOrAll__leftOut() {
        Pipelines.Filter f = Pipelines.Filter.fromQuery(
                "scope=all&status=bogus&source=bogus&page=2&ref=&username=%40jo");
        assertNull(f.scope);
        assertNull(f.status);
        assertNull(f.source);
        assertNull(f.ref);
        assertEquals("jo", f.username);
        Pipelines.Filter none = Pipelines.Filter.fromQuery(null);
        assertFalse(none.isFiltering());
        assertNull(none.scope);
        assertEquals("TAGS", Pipelines.Filter.fromQuery("scope=tags").scope);
        assertEquals("BRANCHES", Pipelines.Filter.fromQuery("scope=branches").scope);
    }

    @Test
    public void filterLists__gitLabsValues() {
        assertEquals(Pipelines.FILTER_STATUSES.length, Pipelines.FILTER_STATUS_NAMES.length);
        // Every status GitLab's enum has a name for, as its filter writes it
        assertEquals("Passed", Pipelines.FILTER_STATUS_NAMES[
                Arrays.asList(Pipelines.FILTER_STATUSES).indexOf("SUCCESS")]);
        List<String> sources = new ArrayList<>(Arrays.asList(Pipelines.FILTER_SOURCES));
        assertFalse(sources.contains("unknown"));
        for (String source : sources) {
            assertFalse(source, PipelineSources.name(source).isEmpty());
        }
        assertEquals(4, Pipelines.PROJECT_SCOPES.length);
        assertNull(Pipelines.PROJECT_SCOPES[0]);
    }

    // ---------------------------------------------------------------------------------------

    private static Pipelines.ListItem item(String ref, String source, String shortId,
            String sha) {
        Pipelines.ListItem item = new Pipelines.ListItem();
        item.id = 12;
        item.ref = ref;
        item.source = source;
        item.commitShortId = shortId;
        item.sha = sha;
        return item;
    }

    private static Map<String, Object> pipeline(String id, String ref, String source) {
        Map<String, Object> node = new HashMap<>();
        node.put("id", "gid://gitlab/Ci::Pipeline/" + id);
        node.put("iid", "843");
        node.put("path", "/g/p/-/pipelines/" + id);
        node.put("ref", ref);
        node.put("sha", "76d56dca1e9a7af591fc97259caf0b892266b5d1");
        node.put("source", source);
        node.put("createdAt", "2026-12-19T12:29:19Z");
        node.put("finishedAt", null);
        node.put("duration", null);
        node.put("detailedStatus", status("RUNNING", "status_running"));
        Map<String, Object> user = new HashMap<>();
        user.put("id", "gid://gitlab/User/1");
        user.put("username", "root");
        user.put("name", "J");
        node.put("user", user);
        Map<String, Object> commit = new HashMap<>();
        commit.put("shortId", "76d56dca");
        commit.put("title", "chore: merge into the test line");
        node.put("commit", commit);
        return node;
    }

    private static Map<String, Object> status(String name, String icon) {
        Map<String, Object> status = new HashMap<>();
        status.put("name", name);
        status.put("icon", icon);
        status.put("label", name.toLowerCase(java.util.Locale.ROOT));
        return status;
    }

    @SafeVarargs
    private static Map<String, Object> connection(Map<String, Object>... nodes) {
        Map<String, Object> connection = new HashMap<>();
        connection.put("nodes", new ArrayList<>(Arrays.asList(nodes)));
        return connection;
    }

    private static Map<String, Object> answer(Map<String, Object> pipelines) {
        Map<String, Object> project = new HashMap<>();
        project.put("pipelines", pipelines);
        Map<String, Object> data = new HashMap<>();
        data.put("project", project);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        return response;
    }
}
