package com.gl4a.resolver;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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
}
