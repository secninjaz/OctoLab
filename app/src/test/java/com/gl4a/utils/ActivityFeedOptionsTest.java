package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabEvent;
import com.gl4a.gitlab.model.GitLabPage;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The Activity Issues filter kept on the device (#377): GitLab's target_type=issue leaves out
 * what it sends as "WorkItem", so each page GitLab sends (one request, as before) keeps its
 * issues here, with GitLab's own paging. Plain JUnit, no Android.
 */
public class ActivityFeedOptionsTest {

    private static GitLabEvent event(long id, String targetType) {
        GitLabEvent e = new GitLabEvent();
        e.id = id;
        e.targetType = targetType;
        return e;
    }

    @Test
    public void issuesFilter__keepsIssuesAndWorkItems() {
        assertTrue(ActivityFeedOptions.keeps(ActivityFeedOptions.FILTER_ISSUES, "Issue"));
        assertTrue(ActivityFeedOptions.keeps(ActivityFeedOptions.FILTER_ISSUES, "WorkItem"));
        assertFalse(ActivityFeedOptions.keeps(ActivityFeedOptions.FILTER_ISSUES, "Note"));
        assertFalse(ActivityFeedOptions.keeps(ActivityFeedOptions.FILTER_ISSUES, null));
        assertTrue(ActivityFeedOptions.keeps(ActivityFeedOptions.FILTER_ALL, "Note"));
        assertTrue(ActivityFeedOptions.filtersOnDevice(ActivityFeedOptions.FILTER_ISSUES));
        assertFalse(ActivityFeedOptions.filtersOnDevice(ActivityFeedOptions.FILTER_COMMENTS));
    }

    @Test
    public void kept__onlyIssuesInGitLabsOrder() {
        List<GitLabEvent> events = Arrays.asList(event(1, "MergeRequest"), event(2, "WorkItem"),
                event(3, "DiffNote"), event(4, "Issue"), event(5, null));
        List<GitLabEvent> kept = ActivityFeedOptions.kept(ActivityFeedOptions.FILTER_ISSUES,
                events);
        assertEquals(2, kept.size());
        assertEquals(2, kept.get(0).id);
        assertEquals(4, kept.get(1).id);
        assertEquals(5, ActivityFeedOptions.kept(ActivityFeedOptions.FILTER_ALL, events).size());
        assertTrue(ActivityFeedOptions.kept(ActivityFeedOptions.FILTER_ISSUES, null).isEmpty());
    }

    @Test
    public void keptPage__keepsGitLabsPaging_evenWhenNothingStays() {
        List<GitLabEvent> events = new ArrayList<>();
        for (int i = 0; i < 25; i++) events.add(event(i, "MergeRequest"));
        GitLabPage<GitLabEvent> page = new GitLabPage<>(events, 3, 4, 9, 220);
        GitLabPage<GitLabEvent> kept =
                ActivityFeedOptions.keptPage(ActivityFeedOptions.FILTER_ISSUES, page);
        // Nothing stays, but the list still has GitLab's next page to load on scroll
        assertTrue(kept.items().isEmpty());
        assertEquals(3, kept.currentPage());
        assertEquals(Integer.valueOf(4), kept.next());
        // The last page stays the last
        GitLabPage<GitLabEvent> last = ActivityFeedOptions.keptPage(
                ActivityFeedOptions.FILTER_ISSUES, new GitLabPage<>(events, 9, 0, 9, 220));
        assertNull(last.next());
    }

    @Test
    public void keptPage__otherFiltersUnchanged() {
        GitLabPage<GitLabEvent> page = new GitLabPage<>(
                Arrays.asList(event(1, "MergeRequest")), 1, 2, 2, 30);
        assertSame(page, ActivityFeedOptions.keptPage(ActivityFeedOptions.FILTER_ALL, page));
        assertSame(page,
                ActivityFeedOptions.keptPage(ActivityFeedOptions.FILTER_MERGE_REQUESTS, page));
    }
}
