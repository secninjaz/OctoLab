package com.gl4a.resolver;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A GitLab list link's query as the app's lists take it (ListLinkParams): state tab, sort,
 * the side panel's filters and search. Plain JUnit, no Android.
 */
public class ListLinkParamsTest {

    private static final String[] MR_TABS = {
        ListLinkParams.STATE_OPENED, ListLinkParams.STATE_CLOSED, ListLinkParams.STATE_MERGED
    };
    private static final String[] ISSUE_TABS = {
        ListLinkParams.STATE_OPENED, ListLinkParams.STATE_CLOSED
    };
    private static final String[] ALL_TABS = {
        ListLinkParams.STATE_OPENED, ListLinkParams.STATE_CLOSED, ListLinkParams.STATE_ALL
    };

    @Test
    public void maintainersExample__mergedTabSortedByCreatedDate() {
        ListLinkParams p = ListLinkParams.parse(
                "sort=created_date&state=merged&first_page_size=100");
        assertEquals(2, p.tabIndex(MR_TABS));
        assertEquals("created_at", p.sortMode);
        assertEquals("desc", p.sortOrder);
        assertFalse(p.hasFilter());
        assertNull(p.search);
    }

    @Test
    public void noQuery__nothingApplied() {
        for (String query : new String[] { null, "", "&", "first_page_size=20" }) {
            ListLinkParams p = ListLinkParams.parse(query);
            assertNull(p.state);
            assertEquals(-1, p.tabIndex(MR_TABS));
            assertNull(p.sortMode);
            assertNull(p.sortOrder);
            assertNull(p.milestoneSort);
            assertNull(p.label);
            assertNull(p.milestone);
            assertNull(p.assignee);
            assertNull(p.search);
            assertFalse(p.hasFilter());
        }
    }

    @Test
    public void states__toTheListsTabs() {
        assertEquals(0, ListLinkParams.parse("state=opened").tabIndex(MR_TABS));
        assertEquals(1, ListLinkParams.parse("state=closed").tabIndex(MR_TABS));
        assertEquals(2, ListLinkParams.parse("state=merged").tabIndex(MR_TABS));
        assertEquals(1, ListLinkParams.parse("state=closed").tabIndex(ISSUE_TABS));
        assertEquals(2, ListLinkParams.parse("state=all").tabIndex(ALL_TABS));
        // A list without such a tab opens on its first, as before
        assertEquals(-1, ListLinkParams.parse("state=all").tabIndex(ISSUE_TABS));
        assertEquals(-1, ListLinkParams.parse("state=merged").tabIndex(ISSUE_TABS));
        assertEquals(-1, ListLinkParams.parse("state=locked").tabIndex(MR_TABS));
    }

    @Test
    public void sorts__gitLabWebValuesToTheAppsSorts() {
        assertSort("created_date", "created_at", "desc");
        assertSort("created_asc", "created_at", "asc");
        assertSort("updated_desc", "updated_at", "desc");
        assertSort("updated_asc", "updated_at", "asc");
        assertSort("popularity", "popularity", "desc");
        assertSort("popularity_asc", "popularity", "asc");
        // Older Rails values and the GraphQL names GitLab's list also reads
        assertSort("created_desc", "created_at", "desc");
        assertSort("CREATED_DESC", "created_at", "desc");
        assertSort("CREATED_ASC", "created_at", "asc");
        assertSort("UPDATED_DESC", "updated_at", "desc");
        assertSort("POPULARITY_DESC", "popularity", "desc");
        assertSort("upvotes_desc", "popularity", "desc");
    }

    @Test
    public void sorts__theAppCantShow__ignored() {
        for (String sort : new String[] { "priority", "label_priority", "milestone",
                "due_date", "title_asc", "weight", "merged_at_desc", "closed_at",
                "relative_position", "nonsense" }) {
            ListLinkParams p = ListLinkParams.parse("sort=" + sort + "&state=opened");
            assertNull(sort, p.sortMode);
            assertNull(sort, p.sortOrder);
            // The rest still applies
            assertEquals(0, p.tabIndex(MR_TABS));
        }
    }

    @Test
    public void milestoneSorts() {
        assertEquals("due_date_desc",
                ListLinkParams.parse("sort=due_date_desc&state=closed").milestoneSort);
        assertEquals("name_asc", ListLinkParams.parse("sort=name_asc").milestoneSort);
        assertEquals("start_date_asc", ListLinkParams.parse("sort=start_date_asc").milestoneSort);
        assertNull(ListLinkParams.parse("sort=created_date").milestoneSort);
        // Not an issue list sort either
        assertNull(ListLinkParams.parse("sort=due_date_desc").sortMode);
    }

    @Test
    public void label__oneLabelNoneOrNothing() {
        assertEquals("bug", ListLinkParams.parse("label_name%5B%5D=bug").label);
        assertEquals("bug", ListLinkParams.parse("label_name[]=bug").label);
        assertEquals("bug", ListLinkParams.parse("label_name=bug").label);
        assertEquals("needs review",
                ListLinkParams.parse("label_name%5B%5D=needs+review").label);
        assertEquals("scope::value",
                ListLinkParams.parse("label_name%5B%5D=scope%3A%3Avalue").label);
        assertEquals("", ListLinkParams.parse("label_name%5B%5D=None").label);
        assertNull(ListLinkParams.parse("label_name%5B%5D=Any").label);
        // Several labels (all of them) or another operator: the app's filter takes one
        assertNull(ListLinkParams.parse("label_name%5B%5D=a&label_name%5B%5D=b").label);
        assertNull(ListLinkParams.parse("not%5Blabel_name%5D%5B%5D=bug").label);
        assertNull(ListLinkParams.parse("or%5Blabel_name%5D%5B%5D=bug").label);
        assertTrue(ListLinkParams.parse("label_name%5B%5D=bug").hasFilter());
    }

    @Test
    public void milestone__titleNoneOrNothing() {
        assertEquals("1.6.0", ListLinkParams.parse("milestone_title=1.6.0").milestone);
        assertEquals("Release 2", ListLinkParams.parse("milestone_title=Release%202").milestone);
        assertEquals("", ListLinkParams.parse("milestone_title=None").milestone);
        assertNull(ListLinkParams.parse("milestone_title=Any").milestone);
        assertNull(ListLinkParams.parse("milestone_title=Upcoming").milestone);
        assertNull(ListLinkParams.parse("milestone_title=Started").milestone);
        assertNull(ListLinkParams.parse("milestone_title=%23upcoming").milestone);
        assertNull(ListLinkParams.parse("not%5Bmilestone_title%5D=1.0").milestone);
    }

    @Test
    public void assignee__oneUsernameNoneOrNothing() {
        assertEquals("jay", ListLinkParams.parse("assignee_username%5B%5D=jay").assignee);
        assertEquals("jay", ListLinkParams.parse("assignee_username=jay").assignee);
        assertEquals("jay", ListLinkParams.parse("assignee_username=%40jay").assignee);
        assertEquals("", ListLinkParams.parse("assignee_id=None").assignee);
        assertNull(ListLinkParams.parse("assignee_id=Any").assignee);
        assertNull(ListLinkParams.parse(
                "assignee_username%5B%5D=a&assignee_username%5B%5D=b").assignee);
        assertNull(ListLinkParams.parse("not%5Bassignee_username%5D%5B%5D=jay").assignee);
    }

    @Test
    public void filtersTheAppHasNot__ignored() {
        ListLinkParams p = ListLinkParams.parse("state=opened&author_username=jay"
                + "&reviewer_username=bob&my_reaction_emoji=thumbsup&draft=yes"
                + "&target_branches%5B%5D=main&confidential=yes&release_tag=v1");
        assertEquals(0, p.tabIndex(MR_TABS));
        assertFalse(p.hasFilter());
        assertNull(p.search);
    }

    @Test
    public void search__andMilestonesSearchTitle() {
        assertEquals("crash on start", ListLinkParams.parse("search=crash+on+start").search);
        assertEquals("crash on start", ListLinkParams.parse("search=crash%20on%20start").search);
        assertEquals("1.6", ListLinkParams.parse("search_title=1.6").search);
        assertNull(ListLinkParams.parse("search=").search);
        assertNull(ListLinkParams.parse("search=+").search);
    }

    @Test
    public void malformedPart__skippedRestKept() {
        ListLinkParams p = ListLinkParams.parse("search=%E0%A4%A&state=closed&sort=updated_desc");
        assertNull(p.search);
        assertEquals(1, p.tabIndex(ISSUE_TABS));
        assertEquals("updated_at", p.sortMode);
    }

    @Test
    public void myScope__ownUsernameFilterPicksTheTab() {
        assertEquals(ListLinkParams.SCOPE_ASSIGNED, ListLinkParams.parse(
                "assignee_username%5B%5D=jay").myScope("jay", false));
        assertEquals(ListLinkParams.SCOPE_ASSIGNED, ListLinkParams.parse(
                "assignee_username=Jay&state=opened").myScope("jay", true));
        assertEquals(ListLinkParams.SCOPE_CREATED, ListLinkParams.parse(
                "author_username=jay").myScope("jay", false));
        assertEquals(ListLinkParams.SCOPE_REVIEWS, ListLinkParams.parse(
                "reviewer_username=%40jay&sort=updated_desc").myScope("jay", true));
    }

    @Test
    public void myScope__noTabForOthersSeveralOrNone() {
        assertNull(ListLinkParams.parse("").myScope("jay", true));
        assertNull(ListLinkParams.parse("state=merged").myScope("jay", true));
        assertNull(ListLinkParams.parse("assignee_username=bob").myScope("jay", false));
        // Issues have no Reviews tab
        assertNull(ListLinkParams.parse("reviewer_username=jay").myScope("jay", false));
        // Both: no one tab shows the two together
        assertNull(ListLinkParams.parse("author_username=jay&assignee_username=jay")
                .myScope("jay", true));
        assertNull(ListLinkParams.parse("author_username=jay&reviewer_username=bob")
                .myScope("jay", true));
        assertNull(ListLinkParams.parse("assignee_id=None").myScope("jay", false));
        assertNull(ListLinkParams.parse("reviewer_username=Any").myScope("jay", true));
        assertNull(ListLinkParams.parse("assignee_username=jay").myScope(null, false));
    }

    @Test
    public void myScope__scopeParameter() {
        assertEquals(ListLinkParams.SCOPE_CREATED,
                ListLinkParams.parse("scope=created_by_me").myScope("jay", false));
        assertEquals(ListLinkParams.SCOPE_ASSIGNED,
                ListLinkParams.parse("scope=assigned_to_me").myScope("jay", true));
        assertEquals(ListLinkParams.SCOPE_REVIEWS,
                ListLinkParams.parse("scope=reviews_for_me").myScope("jay", true));
        assertNull(ListLinkParams.parse("scope=reviews_for_me").myScope("jay", false));
        assertNull(ListLinkParams.parse("scope=all").myScope("jay", false));
    }

    @Test
    public void authorAndReviewer__stillNotAFilterOfTheLists() {
        ListLinkParams p = ListLinkParams.parse("author_username=jay&reviewer_username=bob");
        assertFalse(p.hasFilter());
        assertNull(p.assignee);
    }

    private static void assertSort(String gitLab, String mode, String order) {
        ListLinkParams p = ListLinkParams.parse("sort=" + gitLab);
        assertEquals(gitLab, mode, p.sortMode);
        assertEquals(gitLab, order, p.sortOrder);
    }
}
