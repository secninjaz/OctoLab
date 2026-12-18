package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A to-do's action in GitLab's words (#377), as its To-Do List writes each action_name
 * (todo_item_body.vue), shared by the To-dos list and the notifications. Plain JUnit, no
 * Android.
 */
public class TodoActionsTest {

    private static String line(String action, String author, boolean byYou, String target,
            String reference) {
        return TodoActions.line(action, author, byYou, target, reference, null, null);
    }

    @Test
    public void mentions__mentionedYouInTheTarget() {
        assertEquals("Jay mentioned you in Issue #34",
                line("mentioned", "Jay", false, "Issue #34", "#34"));
        assertEquals("Jay mentioned you in Issue #34",
                line("directly_addressed", "Jay", false, "Issue #34", "#34"));
        assertEquals("mentioned yourself in Task #5",
                line("mentioned", null, true, "Task #5", "#5"));
        assertEquals("mentioned you", line("mentioned", null, false, null, null));
    }

    @Test
    public void assignedAndReviews__asGitLabWritesThem() {
        assertEquals("assigned you to Issue #3", line("assigned", null, false, "Issue #3", "#3"));
        assertEquals("assigned Issue #3 to yourself",
                line("assigned", null, true, "Issue #3", "#3"));
        assertEquals("requested a review on Merge request !3",
                line("review_requested", null, false, "Merge request !3", "!3"));
        assertEquals("requested a review from yourself",
                line("review_requested", null, true, null, null));
        assertEquals("Jay reviewed your merge request !3",
                line("review_submitted", "Jay", false, "Merge request !3", "!3"));
        assertEquals("approved your merge request !3",
                line("review_approved", null, false, "Merge request !3", "!3"));
        assertEquals("requested changes to your merge request !3",
                line("review_changes_requested", null, false, "Merge request !3", "!3"));
        assertEquals("created merge request !3, which you can approve",
                line("approval_required", null, false, "Merge request !3", "!3"));
        assertEquals("created a merge request you can approve",
                line("added_approver", null, false, null, null));
    }

    @Test
    public void gitLabsOwnReports__withoutTheAuthor() {
        assertEquals("The pipeline failed on Merge request !3",
                line("build_failed", "Jay", false, "Merge request !3", "!3"));
        assertEquals("Could not merge Merge request !3",
                line("unmergeable", "Jay", false, "Merge request !3", "!3"));
        assertEquals("Removed Merge request !3 from Merge Train",
                line("merge_train_removed", "Jay", false, "Merge request !3", "!3"));
        assertEquals("Your SSH key has expired", line("ssh_key_expired", "Jay", false, null, null));
        assertEquals("Your SSH key is expiring soon",
                line("ssh_key_expiring_soon", "Jay", false, null, null));
        assertEquals("Getting started with GitLab Duo",
                line("duo_core_access_granted", "Jay", false, null, null));
        assertEquals("Getting started with GitLab Duo",
                line("duo_pro_access_granted", null, false, null, null));
        assertEquals("Set up GitLab Orbit", line("orbit_access_granted", null, false, null, null));
        assertEquals("Failed to transfer", line("transfer_failed", "Jay", false, null, null));
        assertFalse(TodoActions.byAuthor("build_failed"));
        assertTrue(TodoActions.byAuthor("mentioned"));
        assertTrue(TodoActions.byAuthor("some_new_action"));
    }

    @Test
    public void namedPlaces__accessRequestsAndFlows() {
        assertEquals("Jay has requested access to project OctoLab",
                TodoActions.line("member_access_requested", "Jay", false, null, null,
                        "OctoLab", "project"));
        assertEquals("has requested access to group testG",
                TodoActions.line("member_access_requested", null, false, null, null,
                        "testG", "group"));
        assertEquals("has requested access",
                TodoActions.line("member_access_requested", null, false, null, null,
                        null, null));
        assertEquals("Approval needed to proceed with next step in testG / OctoLab",
                TodoActions.line("duo_workflow_input_required", "Jay", false, null, null,
                        "testG / OctoLab", null));
        assertEquals("requested an OKR update for Objective #7",
                line("okr_checkin_requested", null, false, "Objective #7", "#7"));
    }

    @Test
    public void markedAndComments() {
        assertEquals("Jay added a to-do item for Issue #3",
                line("marked", "Jay", false, "Issue #3", "#3"));
        assertEquals("commented on Issue #3", line("commented", null, false, "Issue #3", "#3"));
    }

    /** The To-dos list as 1.6.6 worded the actions it handled (#377: kept). */
    @Test
    public void list__oneSixSixWording_forItsActions() {
        assertEquals("mentioned you in Issue #34",
                TodoActions.listText("mentioned", false, "Issue", "#34", null, null));
        assertEquals("mentioned you in Issue #34",
                TodoActions.listText("directly_addressed", true, "Issue", "#34", null, null));
        assertEquals("assigned you to Issue #3",
                TodoActions.listText("assigned", true, "Issue", "#3", null, null));
        assertEquals("requested your review on MR !3",
                TodoActions.listText("review_requested", false, "MR", "!3", null, null));
        assertEquals("requested your approval on MR !3",
                TodoActions.listText("approval_required", false, "MR", "!3", null, null));
        assertEquals("Build failed on MR !3",
                TodoActions.listText("build_failed", false, "MR", "!3", null, null));
        assertEquals("MR !3 cannot be merged",
                TodoActions.listText("unmergeable", false, "MR", "!3", null, null));
        assertEquals("marked Issue #3 as a to-do",
                TodoActions.listText("marked", false, "Issue", "#3", null, null));
        assertEquals("MR !3 was removed from the merge train",
                TodoActions.listText("merge_train_removed", false, "MR", "!3", null, null));
        assertEquals("commented on Issue #3",
                TodoActions.listText("commented", false, "Issue", "#3", null, null));
        assertEquals("mentioned you in Commit 1a2b3c4d",
                TodoActions.listText("mentioned", false, "Commit", "1a2b3c4d", null, null));
        // A work item's own type, approved (#377)
        assertEquals("mentioned you in Task #7",
                TodoActions.listText("mentioned", false, "Task", "#7", null, null));
        // A type with no number: the type alone, as 1.6.6
        assertEquals("mentioned you in Issue",
                TodoActions.listText("mentioned", false, "Issue", null, null, null));
        // A later action GitLab adds: in words, as 1.6.6
        assertEquals("some new action Issue #3",
                TodoActions.listText("some_new_action", false, "Issue", "#3", null, null));
    }

    @Test
    public void list__gitLabsWording_forActionsOneSixSixDidNotHandle() {
        assertEquals("approved your merge request !3",
                TodoActions.listText("review_approved", false, "MR", "!3", null, null));
        assertEquals("reviewed your merge request !3",
                TodoActions.listText("review_submitted", false, "MR", "!3", null, null));
        assertEquals("has requested access to project OctoLab",
                TodoActions.listText("member_access_requested", false, null, null,
                        "OctoLab", "project"));
        assertEquals("Your SSH key has expired",
                TodoActions.listText("ssh_key_expired", false, null, null, null, null));
        assertTrue(TodoActions.isNewSince166("review_changes_requested"));
        assertFalse(TodoActions.isNewSince166("review_requested"));
        assertFalse(TodoActions.isNewSince166(null));
    }

    @Test
    public void listLabel__issuesAndMrsAsOneSixSix_workItemTypesAsGitLab() {
        assertEquals("Issue", TodoActions.listLabel("Issue", null, false));
        assertEquals("Issue", TodoActions.listLabel("WorkItem", null, false));
        assertEquals("Issue", TodoActions.listLabel("Issue", "ISSUE", false));
        assertEquals("Task", TodoActions.listLabel("WorkItem", "TASK", false));
        assertEquals("Incident", TodoActions.listLabel("Issue", "INCIDENT", false));
        assertEquals("MR", TodoActions.listLabel("MergeRequest", null, false));
        assertEquals("Commit", TodoActions.listLabel("Commit", null, false));
        assertEquals("Epic", TodoActions.listLabel("WorkItem", "EPIC", true));
    }

    /** The notifications as 1.6.6's worker worded the actions it handled (#377: kept). */
    @Test
    public void notification__oneSixSixWording_forItsActions() {
        assertEquals("Jay mentioned you in #34", TodoActions.notificationLine("mentioned",
                "Jay", false, null, null, true, "Issue #34", "#34", null, null));
        assertEquals("Jay mentioned you in #34", TodoActions.notificationLine("mentioned",
                "Jay", true, null, null, true, "Issue #34", "#34", null, null));
        assertEquals("Jay mentioned you in commit 1a2b3c4d Fix the build",
                TodoActions.notificationLine("mentioned", "Jay", false, "1a2b3c4d",
                        "Fix the build", false, "Commit 1a2b3c4d", "1a2b3c4d", null, null));
        assertEquals("Jay requested your review in !3", TodoActions.notificationLine(
                "review_requested", "Jay", false, null, null, true, "Merge request !3", "!3",
                null, null));
        assertEquals("Jay build failed in !3", TodoActions.notificationLine("build_failed",
                "Jay", false, null, null, true, "Merge request !3", "!3", null, null));
        assertEquals("Jay MR cannot be merged in !3", TodoActions.notificationLine(
                "unmergeable", "Jay", false, null, null, true, "Merge request !3", "!3",
                null, null));
        assertEquals("Jay marked as todo in #3", TodoActions.notificationLine("marked", "Jay",
                false, null, null, true, "Issue #3", "#3", null, null));
        assertEquals("Someone notified you", TodoActions.notificationLine(null, "Someone",
                false, null, null, false, null, null, null, null));
        // New actions: GitLab's wording
        assertEquals("Jay approved your merge request !3", TodoActions.notificationLine(
                "review_approved", "Jay", false, null, null, true, "Merge request !3", "!3",
                null, null));
        assertEquals("Your SSH key has expired", TodoActions.notificationLine(
                "ssh_key_expired", "Jay", false, null, null, false, null, null, null, null));
    }

    @Test
    public void notificationTypeLabel__asOneSixSix() {
        assertEquals("Issue", TodoActions.notificationTypeLabel("Issue", "ISSUE"));
        assertEquals("Task", TodoActions.notificationTypeLabel("WorkItem", "TASK"));
        assertEquals("Merge request", TodoActions.notificationTypeLabel("MergeRequest", null));
        assertEquals("Key result", TodoActions.notificationTypeLabel("WorkItem", "KEY_RESULT"));
        assertEquals("Commit", TodoActions.notificationTypeLabel("Commit", null));
        assertEquals(null, TodoActions.notificationTypeLabel(null, null));
    }

    @Test
    public void unknownAction__inWords() {
        assertEquals("Jay some new action Issue #3",
                line("some_new_action", "Jay", false, "Issue #3", "#3"));
        assertEquals("notified you", line(null, null, false, null, null));
        assertEquals("Duo core access granted", TodoActions.humanize("duo_core_access_granted"));
    }
}
