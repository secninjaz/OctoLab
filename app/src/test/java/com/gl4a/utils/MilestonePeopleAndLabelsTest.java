package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabIssue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A milestone's Participants and Labels (#377): the summary request reads the first 20 work
 * items, later pages 100 with GitLab's cursor, up to 1,000. The queries as run against
 * gitlab.com and GitLab 19.6.2-ee on 11 Dec 2026 (summary 225 with features, 217 with
 * widgets; later page 60 and 46). Plain JUnit: only the queries' text and the state kept.
 */
public class MilestonePeopleAndLabelsTest {

    private static final String REPORT = " m: milestone(id: $id) { stats { totalIssuesCount"
            + " closedIssuesCount } report(fullPath: $rpath) { error { code message }"
            + " burnupTimeSeries { date scopeCount scopeWeight completedCount completedWeight }"
            + " } }";
    private static final String FEATURES = " count pageInfo { hasNextPage endCursor }"
            + " nodes { state features {"
            + " labels { labels { nodes { title color textColor description } } }"
            + " assignees { assignees { nodes { id username name avatarUrl webUrl } } } } }";
    private static final String WIDGETS = " count pageInfo { hasNextPage endCursor }"
            + " nodes { state widgets {"
            + " ... on WorkItemWidgetLabels { labels { nodes { title color textColor description"
            + " } } }"
            + " ... on WorkItemWidgetAssignees { assignees { nodes { id username name avatarUrl"
            + " webUrl } } } } }";

    @Test
    public void summary_project_features__first20() {
        assertEquals("query($path: ID!, $rpath: String, $title: String!, $id: MilestoneID!) {"
                + REPORT + " c: project(fullPath: $path) {"
                + " a: workItems(milestoneTitle: [$title], first: 20) {" + FEATURES + " } } }",
                Milestones.summaryQuery(new Milestones.Ref(false, "a/b"), true, true));
    }

    @Test
    public void summary_group_widgets__first20() {
        assertEquals("query($path: ID!, $rpath: String, $title: String!, $id: MilestoneID!) {"
                + REPORT + " c: group(fullPath: $path) {"
                + " a: workItems(milestoneTitle: [$title], includeDescendants: true, first: 20) {"
                + WIDGETS + " } } }",
                Milestones.summaryQuery(new Milestones.Ref(true, "a"), true, false));
    }

    @Test
    public void summary_withoutReport__first20() {
        assertEquals("query($path: ID!, $title: String!, $id: MilestoneID!) {"
                + " m: milestone(id: $id) { stats { totalIssuesCount closedIssuesCount } }"
                + " c: project(fullPath: $path) {"
                + " a: workItems(milestoneTitle: [$title], first: 20) {" + FEATURES + " } } }",
                Milestones.summaryQuery(new Milestones.Ref(false, "a/b"), false, true));
    }

    @Test
    public void laterPage_project_features__100After() {
        assertEquals("query($path: ID!, $title: String!, $after: String) {"
                + " c: project(fullPath: $path) {"
                + " a: workItems(milestoneTitle: [$title], first: 100, after: $after) {"
                + FEATURES + " } } }",
                Milestones.peopleAndLabelsPageQuery(new Milestones.Ref(false, "a/b"), 100, true));
    }

    @Test
    public void laterPage_group_widgets__100After() {
        assertEquals("query($path: ID!, $title: String!, $after: String) {"
                + " c: group(fullPath: $path) {"
                + " a: workItems(milestoneTitle: [$title], includeDescendants: true,"
                + " first: 100, after: $after) {" + WIDGETS + " } } }",
                Milestones.peopleAndLabelsPageQuery(new Milestones.Ref(true, "a"), 100, false));
    }

    private static Milestones.ItemsPage page(int items, int total, String cursor) {
        List<GitLabIssue> list = new ArrayList<>();
        for (int i = 0; i < items; i++) list.add(new GitLabIssue());
        return new Milestones.ItemsPage(list, total, null, cursor);
    }

    @Test
    public void firstPage_withMore__partialAndLoadable() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(20, 57, "c1"));
        assertEquals(20, state.items.size());
        assertEquals(57, state.total());
        assertEquals("c1", state.cursor());
        assertTrue(state.partial());
        assertTrue(state.canLoadMore());
    }

    @Test
    public void lastPage__noNote() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(20, 57, "c1"));
        state.add(page(37, 57, null));
        assertEquals(57, state.items.size());
        assertNull(state.cursor());
        assertFalse(state.partial());
        assertFalse(state.canLoadMore());
    }

    @Test
    public void allInFirst__noNote() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(7, 7, null));
        assertFalse(state.partial());
        assertFalse(state.canLoadMore());
    }

    @Test
    public void laterPage_last__onlyThoseLeft() {
        assertEquals("query($path: ID!, $title: String!, $after: String) {"
                + " c: project(fullPath: $path) {"
                + " a: workItems(milestoneTitle: [$title], first: 80, after: $after) {"
                + FEATURES + " } } }",
                Milestones.peopleAndLabelsPageQuery(new Milestones.Ref(false, "a/b"), 80, true));
    }

    @Test
    public void atMost1000__thenNoMoreButStillPartial() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(20, 5000, "c"));
        for (int i = 0; i < 9; i++) {
            assertTrue(state.canLoadMore());
            assertEquals(100, state.pageSize());
            state.add(page(state.pageSize(), 5000, "c" + i));
        }
        assertEquals(920, state.items.size());
        assertTrue(state.canLoadMore());
        // The last page asks only for those left: exactly 1,000, 1.6.6's ten pages of 100
        assertEquals(80, state.pageSize());
        state.add(page(state.pageSize(), 5000, "c9"));
        assertEquals(1000, state.items.size());
        assertFalse(state.canLoadMore());
        assertFalse(state.startLoading());
        // GitLab has more: the note still says how many of them were read
        assertTrue(state.partial());
    }

    @Test
    public void total_neverFewerThanRead() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(20, 0, null));
        assertEquals(20, state.total());
    }

    @Test
    public void itemsSoFar_sharedByTabs_untilNewData() {
        Milestones.PageData data = new Milestones.PageData(null, new java.util.HashMap<>(),
                page(20, 57, "c1"), null);
        Milestones.ItemsSoFar participants = data.itemsSoFar();
        participants.add(page(37, 57, null));
        // The same data again (the phone turned, the tab's view made again): what was read
        assertTrue(participants == data.itemsSoFar());
        assertEquals(57, data.itemsSoFar().items.size());
        // A refresh's new data starts from its first
        Milestones.PageData refreshed = new Milestones.PageData(null, new java.util.HashMap<>(),
                page(20, 57, "c1"), null);
        assertEquals(20, refreshed.itemsSoFar().items.size());
    }

    @Test
    public void startLoading_oncePerPage__otherTabWaits() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(20, 57, "c1"));
        assertTrue(state.startLoading());
        // The other tab at its end meanwhile: no second request for the same page
        assertFalse(state.startLoading());
        assertTrue(state.isLoading());
        state.add(page(37, 57, null));
        assertFalse(state.isLoading());
        // All read: nothing more to ask
        assertFalse(state.startLoading());
    }

    @Test
    public void stopLoading__mayBeAskedAgain() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(20, 57, "c1"));
        assertTrue(state.startLoading());
        state.stopLoading();
        assertFalse(state.isLoading());
        assertTrue(state.startLoading());
        assertEquals("c1", state.cursor());
    }

    @Test
    public void listeners_toldOfItemsAndEnd_notOfStart() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(20, 257, "c1"));
        int[] told = new int[1];
        Milestones.ItemsSoFar.Listener participants = () -> told[0]++;
        Milestones.ItemsSoFar.Listener labels = () -> told[0]++;
        state.addListener(participants);
        state.addListener(labels);
        // Asked for while the list binds its rows: no rows change
        state.startLoading();
        assertEquals(0, told[0]);
        state.add(page(100, 257, "c2"));
        assertEquals(2, told[0]);
        state.removeListener(labels);
        state.startLoading();
        state.stopLoading();
        assertEquals(3, told[0]);
        // Not asking: nothing to tell
        state.stopLoading();
        assertEquals(3, told[0]);
    }

    @Test
    public void failedPage__notByItself_retriedFromSameCursor() {
        Milestones.ItemsSoFar state = new Milestones.ItemsSoFar(page(20, 257, "c1"));
        int[] told = new int[1];
        state.addListener(() -> told[0]++);
        assertTrue(state.startLoading());
        state.fail();
        assertEquals(1, told[0]);
        assertTrue(state.failed());
        assertFalse(state.isLoading());
        // What was read stays, more still to read ("Try again", not "No labels")
        assertEquals(20, state.items.size());
        assertTrue(state.partial());
        assertTrue(state.canLoadMore());
        // Retried: the same page, "Try again" turned to the spinner
        assertTrue(state.startLoading());
        assertEquals("c1", state.cursor());
        assertFalse(state.failed());
        assertEquals(2, told[0]);
        assertFalse(state.startLoading());
        state.add(page(100, 257, "c2"));
        assertFalse(state.failed());
        assertEquals(120, state.items.size());
        assertEquals(3, told[0]);
    }
}
