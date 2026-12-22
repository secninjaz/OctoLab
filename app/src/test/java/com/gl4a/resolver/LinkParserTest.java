package com.gl4a.resolver;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * LinkParser's pipeline and job links (#171), through CiLinks, which LinkParser hands the
 * path after the project's "/-/"; and its /dashboard/... links, through DashboardLinks
 * (#375). Plain JUnit, no Android: runs with javac and junit alone, as the redaction test
 * does.
 */
public class LinkParserTest {

    /** The path's segments, as Uri.getPathSegments gives them. */
    private static List<String> parts(String path) {
        List<String> parts = new ArrayList<>();
        for (String part : path.split("/")) {
            if (!part.isEmpty()) parts.add(part);
        }
        return parts;
    }

    private static CiLinks.Target parse(String path) {
        List<String> parts = parts(path);
        return CiLinks.parse(parts, parts.indexOf("-"));
    }

    @Test
    public void pipelineLink__opensPipelineTab() {
        CiLinks.Target target = parse("/testg/octolab/-/pipelines/10499");
        assertNotNull(target);
        assertEquals(CiLinks.KIND_PIPELINE, target.kind);
        assertEquals(10499L, target.id);
        assertEquals(CiLinks.TAB_PIPELINE, target.tab);
    }

    @Test
    public void pipelineLinkInNestedGroup__opensPipeline() {
        CiLinks.Target target = parse("/it/int/proxmox/-/pipelines/7");
        assertNotNull(target);
        assertEquals(7L, target.id);
    }

    @Test
    public void pipelineTabs__openTheirTab() {
        assertEquals(CiLinks.TAB_JOBS, parse("/g/p/-/pipelines/12/builds").tab);
        assertEquals(CiLinks.TAB_FAILED, parse("/g/p/-/pipelines/12/failures").tab);
        assertEquals(CiLinks.TAB_TESTS, parse("/g/p/-/pipelines/12/test_report").tab);
        assertEquals(CiLinks.TAB_PIPELINE, parse("/g/p/-/pipelines/12/dag").tab);
    }

    @Test
    public void pipelinesListAndOtherPages__openBrowser() {
        assertNull(parse("/g/p/-/pipelines"));
        assertNull(parse("/g/p/-/pipelines/new"));
        assertNull(parse("/g/p/-/pipelines/charts"));
        assertNull(parse("/g/p/-/pipelines/12/codequality_report"));
    }

    @Test
    public void pipelinesList__opensTheList() {
        // The list itself, with or without its tab and filters (#372)
        List<String> parts = parts("/g/sub/p/-/pipelines");
        assertTrue(CiLinks.isList(parts, parts.indexOf("-")));
        // Not a pipeline, a new pipeline or the charts
        for (String other : new String[] { "/g/p/-/pipelines/12", "/g/p/-/pipelines/new",
                "/g/p/-/pipelines/charts", "/g/p/-/jobs" }) {
            List<String> p = parts(other);
            assertFalse(other, CiLinks.isList(p, p.indexOf("-")));
        }
        List<String> noDash = parts("/g/p/pipelines");
        assertFalse(CiLinks.isList(noDash, noDash.indexOf("-")));
    }

    @Test
    public void jobLink__opensJob() {
        CiLinks.Target target = parse("/testg/octolab/-/jobs/50518");
        assertNotNull(target);
        assertEquals(CiLinks.KIND_JOB, target.kind);
        assertEquals(50518L, target.id);
    }

    @Test
    public void rawJobLog__opensJob() {
        CiLinks.Target target = parse("/testg/octolab/-/jobs/50518/raw");
        assertNotNull(target);
        assertEquals(CiLinks.KIND_JOB, target.kind);
    }

    @Test
    public void jobArtifactsAndList__openBrowser() {
        assertNull(parse("/g/p/-/jobs/50518/artifacts/browse"));
        assertNull(parse("/g/p/-/jobs/50518/artifacts/download"));
        assertNull(parse("/g/p/-/jobs"));
        assertNull(parse("/g/p/-/jobs/artifacts/main/download"));
    }

    @Test
    public void oldBuildsLink__opensJob() {
        CiLinks.Target target = parse("/g/p/-/builds/34");
        assertNotNull(target);
        assertEquals(CiLinks.KIND_JOB, target.kind);
    }

    @Test
    public void legacyLinksWithoutDash__areRecognised() {
        // LinkParser.legacyActionIndex inserts the "-" where these say
        assertTrue(CiLinks.isLegacyAction("pipelines", "12"));
        assertTrue(CiLinks.isLegacyAction("jobs", "34"));
        assertTrue(CiLinks.isLegacyAction("builds", "34"));
        assertFalse(CiLinks.isLegacyAction("pipelines", null));
        assertFalse(CiLinks.isLegacyAction("jobs", "artifacts"));
        assertFalse(CiLinks.isLegacyAction("issues", "12"));
    }

    @Test
    public void legacyLinkWithDashInserted__opensPipeline() {
        List<String> parts = new ArrayList<>(Arrays.asList("g", "p", "pipelines", "12"));
        parts.add(2, "-");
        CiLinks.Target target = CiLinks.parse(parts, 2);
        assertNotNull(target);
        assertEquals(12L, target.id);
    }

    @Test
    public void jobLinkToALogLine__givesTheLine_asGitLabWritesIt() {
        assertEquals(120, CiLinks.logLine("L120"));
        assertEquals(0, CiLinks.logLine(null));
        assertEquals(0, CiLinks.logLine(""));
        assertEquals(0, CiLinks.logLine("note_12"));
        assertEquals(0, CiLinks.logLine("L"));
        assertEquals(0, CiLinks.logLine("L12a"));
    }

    // --- /dashboard/... links (DashboardLinks), routed by LinkParser

    @Test
    public void dashboardIssuesAndWorkItems__openMyIssues() {
        assertEquals(DashboardLinks.MY_ISSUES, DashboardLinks.screen(parts("/dashboard/issues")));
        assertEquals(DashboardLinks.MY_ISSUES,
                DashboardLinks.screen(parts("/dashboard/work_items")));
    }

    @Test
    public void dashboardMergeRequests__openMyMergeRequests() {
        assertEquals(DashboardLinks.MY_MERGE_REQUESTS,
                DashboardLinks.screen(parts("/dashboard/merge_requests")));
        assertEquals(DashboardLinks.MY_MERGE_REQUESTS,
                DashboardLinks.screen(parts("/dashboard/merge_requests/search")));
        assertEquals(DashboardLinks.MY_MERGE_REQUESTS,
                DashboardLinks.screen(parts("/dashboard/merge_requests/merged")));
    }

    @Test
    public void restOfTheDashboard__stillOpensNewsFeed() {
        for (String path : new String[] { "/dashboard", "/dashboard/activity",
                "/dashboard/projects", "/dashboard/projects/starred", "/dashboard/groups",
                "/dashboard/todos", "/dashboard/milestones", "/dashboard/snippets",
                "/dashboard/issues.ics", "/dashboard/issues/extra" }) {
            assertEquals(path, DashboardLinks.NEWS_FEED, DashboardLinks.screen(parts(path)));
        }
    }

    @Test
    public void dashboardQuery__passedOn_mergedPageAsMergedState() {
        assertNull(DashboardLinks.listQuery(parts("/dashboard/merge_requests"), null));
        assertNull(DashboardLinks.listQuery(parts("/dashboard/work_items"), ""));
        assertEquals("assignee_username=jay", DashboardLinks.listQuery(
                parts("/dashboard/work_items"), "assignee_username=jay"));
        assertEquals("state=merged",
                DashboardLinks.listQuery(parts("/dashboard/merge_requests/merged"), null));
        assertEquals("state=merged&reviewer_username=jay", DashboardLinks.listQuery(
                parts("/dashboard/merge_requests/merged"), "reviewer_username=jay"));
        // The link's own state stays
        assertEquals("state=closed", DashboardLinks.listQuery(
                parts("/dashboard/merge_requests/merged"), "state=closed"));
        assertEquals("state=opened", DashboardLinks.listQuery(
                parts("/dashboard/merge_requests/search"), "state=opened"));
    }

    // Incidents are issues (#377)

    private static String issueId(String path) {
        List<String> parts = parts(path);
        return IssueLinks.issueId(parts, parts.indexOf("-"));
    }

    @Test
    public void incidentLink__opensTheIssue() {
        assertEquals("7", issueId("/testg/octolab/-/issues/incident/7"));
        assertEquals("7", issueId("/testg/octolab/-/issues/incident/7/timeline"));
        assertEquals("7", issueId("/it/int/proxmox/-/issues/incident/7/alerts"));
        assertEquals("7", issueId("/testg/octolab/-/incidents/7"));
    }

    @Test
    public void incidentsList__opensTheIssueList() {
        assertNull(issueId("/testg/octolab/-/incidents"));
    }

    @Test
    public void issueAndWorkItemLinks__unchanged() {
        assertEquals("96", issueId("/testg/octolab/-/issues/96"));
        assertEquals("96", issueId("/testg/octolab/-/work_items/96"));
        assertEquals("new", issueId("/testg/octolab/-/issues/new"));
        assertNull(issueId("/testg/octolab/-/issues"));
        // No number after it: not an issue's, so the browser
        assertEquals("incident", issueId("/testg/octolab/-/issues/incident"));
    }

    // A group's work item that isn't an epic (#377), from GitLab's GraphQL answer

    private static Map<String, Object> workItem(String type, String projectPath, String webUrl) {
        return workItem(type, null, projectPath, webUrl);
    }

    private static Map<String, Object> workItem(String type, String iconName, String projectPath,
            String webUrl) {
        Map<String, Object> item = new HashMap<>();
        Map<String, Object> workItemType = new HashMap<>();
        workItemType.put("name", type);
        if (iconName != null) workItemType.put("iconName", iconName);
        item.put("workItemType", workItemType);
        item.put("webUrl", webUrl);
        if (projectPath != null) {
            Map<String, Object> project = new HashMap<>();
            project.put("fullPath", projectPath);
            item.put("project", project);
        } else {
            item.put("project", null);
        }
        Map<String, Object> group = new HashMap<>();
        group.put("workItem", item);
        Map<String, Object> data = new HashMap<>();
        data.put("group", group);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        return response;
    }

    @Test
    public void groupsOwnIssue__opensItsPage() {
        // gitlab.com: {"workItemType":{"name":"Issue"},"webUrl":".../groups/gitlab-org/-/work_items/22257","project":null}
        IssueLinks.NotAnEpic item = IssueLinks.notAnEpic(workItem("Issue", null,
                "https://gitlab.com/groups/gitlab-org/-/work_items/22257"));
        assertNotNull(item);
        assertNull(item.projectPath);
        assertEquals("https://gitlab.com/groups/gitlab-org/-/work_items/22257", item.webUrl);
    }

    @Test
    public void projectsWorkItem__opensTheIssue() {
        IssueLinks.NotAnEpic item = IssueLinks.notAnEpic(
                workItem("Task", "testg/octolab", "https://h/testg/octolab/-/work_items/5"));
        assertNotNull(item);
        assertEquals("testg/octolab", item.projectPath);
    }

    @Test
    public void epicOrNothing__staysAnEpicsFailure() {
        assertNull(IssueLinks.notAnEpic(workItem("Epic", null, "https://h/groups/g/-/work_items/1")));
        Map<String, Object> group = new HashMap<>();
        group.put("workItem", null);
        Map<String, Object> data = new HashMap<>();
        data.put("group", group);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        assertNull(IssueLinks.notAnEpic(response));
        assertNull(IssueLinks.notAnEpic(new HashMap<>()));
        assertNull(IssueLinks.notAnEpic(null));
    }

    @Test
    public void groupWorkItemQuery__asksTheTypesIcon() {
        for (boolean features : new boolean[] { true, false }) {
            String query = com.gl4a.utils.GroupWorkItems.itemQuery(features,
                    com.gl4a.utils.GroupWorkItems.LEVEL_WHERE);
            assertTrue(query.contains("workItemType { name iconName }"));
            assertTrue(query.contains("project { fullPath }"));
        }
    }

    @Test
    public void epicByIcon__evenRenamed() {
        // An instance that renamed its epic type: still an epic by GitLab's icon
        assertNull(IssueLinks.notAnEpic(workItem("Initiative", "work-item-epic", null,
                "https://h/groups/g/-/work_items/1")));
        assertNull(IssueLinks.notAnEpic(workItem("Epic", "work-item-epic", null,
                "https://h/groups/g/-/work_items/1")));
        // A renamed issue type called "Epic" is not one
        assertNotNull(IssueLinks.notAnEpic(workItem("Epic", "work-item-issue", null,
                "https://h/groups/g/-/work_items/2")));
        // As gitlab.com answers a group's own issue
        IssueLinks.NotAnEpic item = IssueLinks.notAnEpic(workItem("Issue", "work-item-issue",
                null, "https://gitlab.com/groups/gitlab-org/-/work_items/22257"));
        assertNotNull(item);
        assertNull(item.projectPath);
    }
}
