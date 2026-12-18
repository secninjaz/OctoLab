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

/** A group's own work item read for the epic page (#377). Plain JUnit, no Android. */
public class GroupWorkItemsTest {

    private static Map<String, Object> map(Object... keyValues) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) m.put((String) keyValues[i], keyValues[i + 1]);
        return m;
    }

    private static Map<String, Object> user() {
        return map("id", "gid://gitlab/User/7", "username", "someone", "name", "Some One",
                "avatarUrl", "/uploads/a.png", "webUrl", "https://gitlab.example.org/someone");
    }

    private static Map<String, Object> groupIssue() {
        Map<String, Object> features = new HashMap<>();
        features.put("description", map("description", "Text"));
        features.put("labels", map("labels", map("nodes", Collections.singletonList(
                map("title", "bug", "color", "#ff0000", "textColor", "#FFFFFF")))));
        features.put("assignees", map("assignees", map("nodes",
                Collections.singletonList(user()))));
        features.put("startAndDueDate", map("startDate", "2026-12-01", "dueDate", null));
        return map("id", "gid://gitlab/WorkItem/191902694", "iid", "22257", "title", "T",
                "state", "OPEN", "confidential", false, "createdAt", "2026-06-05T21:15:17Z",
                "webUrl", "https://gitlab.example.org/groups/g/-/work_items/22257",
                "reference", "#22257",
                "workItemType", map("name", "Issue", "iconName", "work-item-issue"),
                "author", user(), "userPermissions", map("createNote", true),
                "features", features);
    }

    @Test
    public void issueJson__restShape() {
        Map<String, Object> json = GroupWorkItems.toIssueJson(groupIssue());
        assertEquals(191902694L, json.get("id"));
        assertEquals(191902694L, json.get("work_item_id"));
        assertEquals(22257, json.get("iid"));
        assertEquals("opened", json.get("state"));
        assertEquals("Text", json.get("description"));
        assertEquals("2026-12-01", json.get("start_date"));
        assertNull(json.get("due_date"));
        assertEquals("someone", ((Map<?, ?>) json.get("author")).get("username"));
        assertEquals(1, ((List<?>) json.get("labels")).size());
        assertEquals("#ff0000", ((Map<?, ?>) ((List<?>) json.get("labels")).get(0)).get("color"));
        assertEquals(1, ((List<?>) json.get("assignees")).size());
    }

    @Test
    public void closed__closedState() {
        Map<String, Object> item = groupIssue();
        item.put("state", "CLOSED");
        assertEquals("closed", GroupWorkItems.toIssueJson(item).get("state"));
    }

    @Test
    public void titleAndPermissions__gitLabsOwn() {
        assertEquals("#22257", GroupWorkItems.reference(groupIssue()));
        assertEquals("Issue", GroupWorkItems.typeName(groupIssue()));
        assertTrue(GroupWorkItems.canComment(groupIssue()));
        Map<String, Object> item = groupIssue();
        item.put("userPermissions", map("createNote", false));
        assertFalse(GroupWorkItems.canComment(item));
        item.remove("reference");
        assertEquals("#22257", GroupWorkItems.reference(item));
    }

    private static Map<String, Object> edge(String cursor, String id, boolean more,
            Map<String, Object>... notes) {
        return map("cursor", cursor, "node", map("id", "gid://gitlab/Discussion/" + id,
                "notes", map("pageInfo", map("hasNextPage", more, "endCursor", more ? "n" + id
                        : null), "nodes", Arrays.asList(notes))));
    }

    private static Map<String, Object> note(int id) {
        return map("id", "gid://gitlab/Note/" + id, "body", "b" + id, "system", false,
                "createdAt", "t" + id, "author", user());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void discussions__threadsAndSingleNotes() {
        List<Object> edges = new ArrayList<>();
        edges.add(edge("c1", "abc", false, note(1)));
        edges.add(edge("c2", "def", false, note(2), note(3)));
        Map<String, Object> item = map("features", map("notes", map("discussions",
                map("pageInfo", map("hasNextPage", true, "endCursor", "c2"),
                        "edges", edges))));
        List<GroupWorkItems.Thread> threads = GroupWorkItems.threads(item, null);
        List<Map<String, Object>> json = GroupWorkItems.toDiscussionsJson(threads);
        assertEquals(2, json.size());
        assertEquals("abc", json.get(0).get("id"));
        assertEquals(true, json.get(0).get("individual_note"));
        assertEquals(false, json.get(1).get("individual_note"));
        Map<?, ?> first = (Map<?, ?>) ((List<?>) json.get(1).get("notes")).get(0);
        assertEquals(2L, first.get("id"));
        assertEquals("DiscussionNote", first.get("type"));
        assertEquals("c2", GroupWorkItems.nextCursor(item));
        assertNull(threads.get(0).cursorBefore);
        assertEquals("c1", threads.get(1).cursorBefore);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void longThread__restAskedAloneAndAdded() {
        Map<String, Object> page = map("features", map("notes", map("discussions",
                map("pageInfo", map("hasNextPage", false), "edges",
                        Arrays.asList(edge("c1", "abc", false, note(1)),
                                edge("c2", "def", true, note(2)))))));
        List<GroupWorkItems.Thread> threads = GroupWorkItems.threads(page, "c0");
        GroupWorkItems.Thread longOne = threads.get(1);
        assertEquals("ndef", longOne.notesAfter);
        assertEquals("c1", longOne.cursorBefore);
        Map<String, Object> alone = map("features", map("notes", map("discussions",
                map("edges", Collections.singletonList(edge("c2", "def", false, note(4)))))));
        GroupWorkItems.addMoreNotes(longOne, alone);
        assertEquals(2, longOne.notes.size());
        assertNull(longOne.notesAfter);
        assertEquals("c0", threads.get(0).cursorBefore);
    }

    @Test
    public void lastPage__noCursor() {
        Map<String, Object> item = map("widgets", Collections.singletonList(map("type", "NOTES",
                "discussions", map("pageInfo", map("hasNextPage", false, "endCursor", "x"),
                        "edges", new ArrayList<>()))));
        assertNull(GroupWorkItems.nextCursor(item));
        assertTrue(GroupWorkItems.threads(item, null).isEmpty());
    }

    @Test
    public void queries__bothWaysAndEveryLevel() {
        for (boolean features : new boolean[] { true, false }) {
            String full = GroupWorkItems.itemQuery(features, GroupWorkItems.LEVEL_FULL);
            assertTrue(full.contains("userPermissions { createNote }"));
            assertTrue(full.contains("healthStatus"));
            String free = GroupWorkItems.itemQuery(features, GroupWorkItems.LEVEL_FREE);
            assertTrue(free.contains("reference(full: false)"));
            assertFalse(free.contains("healthStatus"));
            String basic = GroupWorkItems.itemQuery(features, GroupWorkItems.LEVEL_BASIC);
            assertFalse(basic.contains("userPermissions"));
            assertTrue(basic.contains("title"));
            String where = GroupWorkItems.itemQuery(features, GroupWorkItems.LEVEL_WHERE);
            assertTrue(where.contains("project { fullPath }"));
            assertFalse(where.contains("title"));
            assertTrue(GroupWorkItems.notesQuery(features).contains("notes(first: 100, after: $notesAfter)"));
        }
        assertTrue(GroupWorkItems.itemQuery(true, GroupWorkItems.LEVEL_FULL).contains("features {"));
        assertTrue(GroupWorkItems.itemQuery(false, GroupWorkItems.LEVEL_FULL)
                .contains("... on WorkItemWidgetLabels"));
    }

    @Test
    public void reactions__fromTheAnswer_eitherWay() {
        for (boolean features : new boolean[] { true, false }) {
            assertTrue(GroupWorkItems.itemQuery(features, GroupWorkItems.LEVEL_FREE)
                    .contains("awardEmoji(first: 100) { pageInfo { hasNextPage endCursor }"
                            + " nodes { name user { username } } }"));
            assertTrue(GroupWorkItems.awardEmojiQuery(features)
                    .contains("awardEmoji(first: 100, after: $after) {"));
            assertFalse(GroupWorkItems.itemQuery(features, GroupWorkItems.LEVEL_BASIC)
                    .contains("awardEmoji"));
        }
        assertTrue(GroupWorkItems.itemQuery(false, GroupWorkItems.LEVEL_FULL)
                .contains("... on WorkItemWidgetAwardEmoji"));
        Map<String, Object> item = groupIssue();
        assertTrue(GroupWorkItems.awardEmojiJson(item).isEmpty());
        @SuppressWarnings("unchecked")
        Map<String, Object> features = (Map<String, Object>) item.get("features");
        features.put("awardEmoji", map("awardEmoji", map("nodes", Arrays.asList(
                map("name", "thumbsup", "user", map("username", "someone")),
                map("name", null)))));
        List<Map<String, Object>> json = GroupWorkItems.awardEmojiJson(item);
        assertEquals(1, json.size());
        assertEquals("thumbsup", json.get(0).get("name"));
        assertEquals("someone", ((Map<?, ?>) json.get(0).get("user")).get("username"));
    }

    @Test
    public void moreThan100Reactions__restAddedUntilTheLast() {
        Map<String, Object> connection = map("pageInfo", map("hasNextPage", true,
                "endCursor", "c1"), "nodes", new ArrayList<>(Collections.singletonList(
                map("name", "thumbsup"))));
        assertEquals("c1", GroupWorkItems.endCursor(connection));
        GroupWorkItems.addAwardEmoji(connection, map("pageInfo", map("hasNextPage", false,
                "endCursor", "c2"), "nodes", Arrays.asList(map("name", "heart"),
                map("name", "eyes"))));
        assertEquals(3, ((List<?>) connection.get("nodes")).size());
        assertNull(GroupWorkItems.endCursor(connection));
        // The connection read is GitLab's own, so what's added is in the answer
        Map<String, Object> item = groupIssue();
        @SuppressWarnings("unchecked")
        Map<String, Object> features = (Map<String, Object>) item.get("features");
        features.put("awardEmoji", map("awardEmoji", connection));
        assertTrue(GroupWorkItems.awardEmojiConnection(item) == connection);
        assertEquals(3, GroupWorkItems.awardEmojiJson(item).size());
    }

    @Test
    public void threadsPerPage__withinTheLimit_signedInAndOut() {
        // 228 at 80 and 273 at 100 signed in, 213 at 80 signed out, on gitlab.com (#378)
        assertEquals(228, GroupWorkItems.complexity(80, true), 0.5);
        assertEquals(273, GroupWorkItems.complexity(100, true), 0.5);
        assertEquals(213, GroupWorkItems.complexity(80, false), 0.5);
        assertTrue(GroupWorkItems.complexity(GroupWorkItems.threadsPerPage(true), true)
                <= GraphQLLimits.limit(true) - 10);
        assertTrue(GroupWorkItems.complexity(GroupWorkItems.threadsPerPage(false), false)
                <= GraphQLLimits.limit(false) - 5);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void notePermissions__askedSignedIn_readAsGitLabSays() {
        for (boolean features : new boolean[] { true, false }) {
            assertTrue(GroupWorkItems.notesQuery(features, true)
                    .contains("userPermissions { adminNote resolveNote }"));
            assertFalse(GroupWorkItems.notesQuery(features, false).contains("userPermissions"));
            assertEquals(GroupWorkItems.notesQuery(features),
                    GroupWorkItems.notesQuery(features, false));
        }
        Map<String, Object> mine = note(1);
        mine.put("userPermissions", map("adminNote", true));
        Map<String, Object> theirs = note(2);
        theirs.put("userPermissions", map("adminNote", false));
        List<Object> edges = new ArrayList<>();
        edges.add(edge("c1", "abc", false, mine, theirs, note(3)));
        Map<String, Object> item = map("features", map("notes", map("discussions",
                map("pageInfo", map("hasNextPage", false), "edges", edges))));
        List<Map<String, Object>> json = GroupWorkItems.toDiscussionsJson(
                GroupWorkItems.threads(item, null));
        List<Map<String, Object>> notes = (List<Map<String, Object>>) json.get(0).get("notes");
        assertEquals(Boolean.TRUE, notes.get(0).get("user_can_admin"));
        assertEquals(Boolean.FALSE, notes.get(1).get("user_can_admin"));
        assertFalse(notes.get(2).containsKey("user_can_admin"));
    }

    @Test
    public void olderServer__commentsAllowedUnlessSaid() {
        Map<String, Object> item = groupIssue();
        item.remove("userPermissions");
        assertTrue(GroupWorkItems.canComment(item));
        assertTrue(GroupWorkItems.canShow(item));
        assertFalse(GroupWorkItems.canShow(map("webUrl", "u")));
    }

    @Test
    public void rememberedLevel__askedFirst_forGood() {
        assertEquals(GroupWorkItems.LEVEL_FULL, GroupWorkItems.startLevel(null));
        String basic = String.valueOf(GroupWorkItems.LEVEL_BASIC);
        assertEquals(GroupWorkItems.LEVEL_BASIC, GroupWorkItems.startLevel(basic));
        assertEquals(GroupWorkItems.LEVEL_FULL, GroupWorkItems.startLevel("junk"));
        assertEquals(GroupWorkItems.LEVEL_WHERE, GroupWorkItems.startLevel("-4"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void resolvedThread__onEachNote_asTheIssuePageHasIt() {
        Map<String, Object> first = note(1);
        first.put("userPermissions", map("adminNote", true, "resolveNote", true));
        Map<String, Object> reply = note(2);
        reply.put("userPermissions", map("adminNote", false, "resolveNote", false));
        Map<String, Object> e = edge("c1", "abc", false, first, reply);
        Map<String, Object> node = (Map<String, Object>) e.get("node");
        node.put("resolvable", true);
        node.put("resolved", true);
        node.put("resolvedAt", "2026-12-15T10:00:00Z");
        node.put("resolvedBy", map("username", "someone", "name", "Some One"));
        Map<String, Object> item = map("features", map("notes", map("discussions",
                map("pageInfo", map("hasNextPage", false), "edges",
                        Collections.singletonList(e)))));
        List<Map<String, Object>> json = GroupWorkItems.toDiscussionsJson(
                GroupWorkItems.threads(item, null));
        List<?> notes = (List<?>) json.get(0).get("notes");
        Map<?, ?> a = (Map<?, ?>) notes.get(0);
        Map<?, ?> b = (Map<?, ?>) notes.get(1);
        assertEquals(true, a.get("resolvable"));
        assertEquals(true, b.get("resolved"));
        assertEquals("2026-12-15T10:00:00Z", a.get("resolved_at"));
        assertEquals("someone", ((Map<?, ?>) a.get("resolved_by")).get("username"));
        assertEquals(true, a.get("user_can_resolve"));
        assertEquals(false, b.get("user_can_resolve"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void openThread__noResolvedBy() {
        Map<String, Object> e = edge("c1", "abc", false, note(1), note(2));
        ((Map<String, Object>) e.get("node")).put("resolvable", true);
        Map<String, Object> item = map("features", map("notes", map("discussions",
                map("pageInfo", map("hasNextPage", false), "edges",
                        Collections.singletonList(e)))));
        Map<?, ?> a = (Map<?, ?>) ((List<?>) GroupWorkItems.toDiscussionsJson(
                GroupWorkItems.threads(item, null)).get(0).get("notes")).get(0);
        assertEquals(true, a.get("resolvable"));
        assertEquals(false, a.get("resolved"));
        assertFalse(a.containsKey("resolved_by"));
        // Signed out, no permissions asked: not said, as REST
        assertFalse(a.containsKey("user_can_resolve"));
    }

    @Test
    public void notesQuery__asksEachThreadsState() {
        String q = GroupWorkItems.notesQuery(true, true);
        assertTrue(q.contains("resolvable resolved resolvedAt resolvedBy { username name }"));
        assertTrue(q.contains("userPermissions { adminNote resolveNote }"));
    }
}
