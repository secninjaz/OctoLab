package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabTodo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * The comparisons and references that #389 moved onto the shared helpers (rule 24) give exactly
 * what the hand-written code they replace gave, for every value: the old expression is kept here
 * and compared with the helper. Plain JUnit, no Android.
 */
public class SharedValueHelpersTest {
    /** Values GitLab sends, and some it doesn't, in either case and none. */
    private static final String[] VALUES = { null, "", "Epic", "epic", "EPIC", "MergeRequest",
            "mergerequest", "MERGE_REQUEST", "Issue", "WorkItem", "Note", "DiffNote",
            "OPEN", "CLOSED", "opened", "closed", "merged", "MERGED", "Closed", "locked", "all",
            "x" };

    @Test
    public void isEpic__asTheEpicComparisonOfGitLabTodo() {
        for (String value : VALUES) {
            assertEquals(value, "Epic".equals(value), TargetTypes.isEpic(value));
        }
    }

    @Test
    public void todoIsEpic__byItsTargetTypeAsBefore() {
        for (String value : VALUES) {
            GitLabTodo todo = new GitLabTodo();
            todo.targetType = value;
            assertEquals(value, "Epic".equals(value), todo.isEpic());
        }
    }

    @Test
    public void isMergeRequest__asTheComparisonsOfParticipationAndFeedItemActions() {
        for (String value : VALUES) {
            assertEquals(value, "MergeRequest".equals(value), TargetTypes.isMergeRequest(value));
        }
    }

    @Test
    public void forRow__asTheMilestoneRowsStateBefore() {
        for (Object value : new Object[] { null, 1, Boolean.TRUE }) {
            assertEquals(String.valueOf(value), oldMilestoneRowState(value),
                    ItemStates.forRow(value));
        }
        for (String value : VALUES) {
            assertEquals(value, oldMilestoneRowState(value), ItemStates.forRow(value));
        }
        assertEquals("closed", ItemStates.forRow("CLOSED"));
        assertEquals("closed", ItemStates.forRow("closed"));
        assertEquals("merged", ItemStates.forRow("merged"));
        assertEquals("opened", ItemStates.forRow("OPEN"));
        assertEquals("opened", ItemStates.forRow("MERGED"));
        assertEquals("opened", ItemStates.forRow(null));
    }

    /** Milestones.toIssue's state before #389. */
    private static String oldMilestoneRowState(Object state) {
        return "CLOSED".equals(state) || "closed".equals(state) ? "closed"
                : "merged".equals(state) ? "merged" : "opened";
    }

    @Test
    public void mergeRequestReference__asCommitFragmentAndPullRequestActivityWroteIt() {
        for (int iid : new int[] { 0, 1, 7, 12, 4716, Integer.MAX_VALUE, -1 }) {
            // CommitFragment's related merge requests row
            assertEquals("!" + iid, TargetTypes.mergeRequestReference(iid));
            // PullRequestActivity's subscription message
            assertEquals("MR !" + iid, "MR " + TargetTypes.mergeRequestReference(iid));
        }
        assertEquals("!12 Fix the build",
                TargetTypes.mergeRequestReference(12) + " " + "Fix the build");
    }
}
