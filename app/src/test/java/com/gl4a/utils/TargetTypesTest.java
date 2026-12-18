package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * How the target_type GitLab sends is read (#376): newer GitLab sends an issue in activity as
 * "WorkItem" (e.g. {"action_name":"opened","target_iid":96,"target_type":"WorkItem"}), which
 * is the same project item as an "Issue". Plain JUnit, no Android.
 */
public class TargetTypesTest {

    @Test
    public void issueAndWorkItem__bothAnIssue() {
        assertTrue(TargetTypes.isIssue("Issue"));
        assertTrue(TargetTypes.isIssue("WorkItem"));
    }

    @Test
    public void otherTypes__notAnIssue() {
        assertFalse(TargetTypes.isIssue(null));
        assertFalse(TargetTypes.isIssue("MergeRequest"));
        assertFalse(TargetTypes.isIssue("Epic"));
        assertFalse(TargetTypes.isIssue("Note"));
        assertFalse(TargetTypes.isIssue("issue"));
    }

    @Test
    public void onlyWorkItem__isWorkItem() {
        assertTrue(TargetTypes.isWorkItem("WorkItem"));
        assertFalse(TargetTypes.isWorkItem("Issue"));
        assertFalse(TargetTypes.isWorkItem(null));
    }

    @Test
    public void workItem__opensAtTheIssueAddress() {
        assertEquals("/-/issues/96", TargetTypes.projectPath("WorkItem", 96));
        assertEquals("/-/issues/361", TargetTypes.projectPath("Issue", 361));
    }

    @Test
    public void otherLinkedTypes__keepTheirAddresses() {
        assertEquals("/-/merge_requests/39", TargetTypes.projectPath("MergeRequest", 39));
        assertEquals("/-/snippets/7", TargetTypes.projectPath("Snippet", 7));
    }

    @Test
    public void unlinkedTypeOrNoNumber__noAddress() {
        assertNull(TargetTypes.projectPath("Milestone", 3));
        assertNull(TargetTypes.projectPath("Project", 11488420));
        assertNull(TargetTypes.projectPath(null, 3));
        assertNull(TargetTypes.projectPath("WorkItem", 0));
    }

    @Test
    public void label__prefersTheWorkItemType() {
        // A to-do's target as GitLab sends it: {"target_type":"Issue","target":{"type":"TASK"}}
        assertEquals("Task", TargetTypes.label("Issue", "TASK", false));
        assertEquals("Incident", TargetTypes.label("Issue", "INCIDENT", false));
        assertEquals("Key result", TargetTypes.label("WorkItem", "KEY_RESULT", false));
        assertEquals("Test case", TargetTypes.label("Issue", "TEST_CASE", false));
        assertEquals("Issue", TargetTypes.label("Issue", "ISSUE", false));
        assertEquals("Epic", TargetTypes.label("WorkItem", "EPIC", false));
    }

    @Test
    public void label__fromTheTargetType() {
        assertEquals("Issue", TargetTypes.label("Issue", null, false));
        assertEquals("Issue", TargetTypes.label("WorkItem", null, false));
        assertEquals("Merge request", TargetTypes.label("MergeRequest", null, false));
        assertEquals("Commit", TargetTypes.label("Commit", null, false));
        assertEquals("Epic", TargetTypes.label("Epic", null, false));
        assertEquals("Epic", TargetTypes.label("WorkItem", null, true));
        assertEquals("Alert", TargetTypes.label("AlertManagement::Alert", null, false));
        assertEquals("Design", TargetTypes.label("DesignManagement::Design", null, false));
        assertEquals("Wiki page", TargetTypes.label("WikiPage::Meta", null, false));
        assertEquals("Group", TargetTypes.label("Namespace", null, false));
        assertEquals("SSH key", TargetTypes.label("Key", null, false));
        assertEquals("Project", TargetTypes.label("Project", null, false));
        assertEquals("Vulnerability", TargetTypes.label("Vulnerability", null, false));
        assertEquals("Compliance violation", TargetTypes.label(
                "ComplianceManagement::Projects::ComplianceViolation", null, false));
        assertEquals("Workflow", TargetTypes.label("Ai::DuoWorkflows::Workflow", null, false));
        assertNull(TargetTypes.label(null, null, false));
        assertNull(TargetTypes.label("", "  ", false));
    }

    // #377: GitLab's comment kinds, a line comment too ({"target_type":"DiffNote"})
    @Test
    public void everyCommentKind__isNote() {
        assertTrue(TargetTypes.isNote("Note"));
        assertTrue(TargetTypes.isNote("DiscussionNote"));
        assertTrue(TargetTypes.isNote("DiffNote"));
        assertTrue(TargetTypes.isNote("LegacyDiffNote"));
        assertFalse(TargetTypes.isNote("MergeRequest"));
        assertFalse(TargetTypes.isNote(null));
    }

    @Test
    public void newerTypes__readByName() {
        assertTrue(TargetTypes.isProject("Project"));
        assertTrue(TargetTypes.isDesign("DesignManagement::Design"));
        assertTrue(TargetTypes.isWikiPage("WikiPage::Meta"));
        assertTrue(TargetTypes.isAlert("AlertManagement::Alert"));
        assertTrue(TargetTypes.isVulnerability("Vulnerability"));
        assertTrue(TargetTypes.isMergeRequest("MergeRequest"));
        assertFalse(TargetTypes.isProject(null));
        assertFalse(TargetTypes.isDesign("Design"));
    }

    @Test
    public void noun__asGitLabWebNamesIt() {
        assertEquals("issue", TargetTypes.noun("WorkItem"));
        assertEquals("issue", TargetTypes.noun("Issue"));
        assertEquals("merge request", TargetTypes.noun("MergeRequest"));
        assertEquals("design", TargetTypes.noun("DesignManagement::Design"));
        assertEquals("wiki page", TargetTypes.noun("WikiPage::Meta"));
        assertEquals("alert", TargetTypes.noun("AlertManagement::Alert"));
        assertEquals("project", TargetTypes.noun("Project"));
        assertEquals("milestone", TargetTypes.noun("Milestone"));
        assertEquals("compliance violation",
                TargetTypes.noun("ComplianceManagement::Projects::ComplianceViolation"));
        assertEquals("workflow", TargetTypes.noun("Ai::DuoWorkflows::Workflow"));
        assertEquals("", TargetTypes.noun(null));
    }

    @Test
    public void referencePrefix__asGitLabWritesIt() {
        assertEquals("!", TargetTypes.referencePrefix("MergeRequest"));
        assertEquals("#", TargetTypes.referencePrefix("Issue"));
        assertEquals("#", TargetTypes.referencePrefix("WorkItem"));
        assertEquals("&", TargetTypes.referencePrefix("Epic"));
        assertNull(TargetTypes.referencePrefix("DesignManagement::Design"));
        assertNull(TargetTypes.referencePrefix("WikiPage::Meta"));
        assertEquals("#", TargetTypes.referencePrefix(null));
    }
}
