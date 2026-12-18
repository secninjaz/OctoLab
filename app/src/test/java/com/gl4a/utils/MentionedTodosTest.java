package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabTodo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The Issues Mentioned tab's one GraphQL query a page (#377), instead of 1.6.6's four REST
 * requests and one per project for label colours. Answers as GitLab 19.6.2-ee gave them on
 * 11 Dec 2026 (numbers as Moshi reads them, doubles). Plain JUnit, no Android.
 */
public class MentionedTodosTest {

    @Test
    public void query__asSentToGitLab_withFeatures() {
        String q = MentionedTodos.query(true);
        assertTrue(q.contains("todos(action: [mentioned, directly_addressed],"
                + " state: [pending, done], type: [ISSUE, WORKITEM], first: $first,"
                + " after: $after)"));
        assertTrue(q.contains("features { labels { labels { nodes { title color textColor } } }"
                + " milestone { milestone { title } }"
                + " startAndDueDate { dueDate }"
                + " notes { notes(filter: ONLY_COMMENTS) { count } } }"));
        // The rows' due date (#382)
        assertTrue(q.contains("milestone { title } dueDate labels {"));
        assertFalse(q.contains("widgets"));
        // Not GitLab's deprecated Todo.target
        assertTrue(q.contains("targetEntity {"));
        assertFalse(q.contains(" target {"));
    }

    @Test
    public void query__olderServers_withWidgets() {
        String q = MentionedTodos.query(false);
        assertTrue(q.contains("widgets { ... on WorkItemWidgetLabels {"));
        assertTrue(q.contains("... on WorkItemWidgetNotes { notes(filter: ONLY_COMMENTS)"));
        assertTrue(q.contains("... on WorkItemWidgetStartAndDueDate { dueDate }"));
        assertFalse(q.contains("features"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void body__firstAndCursor() {
        Map<String, Object> body = MentionedTodos.body(true, 50, null);
        Map<String, Object> variables = (Map<String, Object>) body.get("variables");
        assertEquals(50, variables.get("first"));
        assertFalse(variables.containsKey("after"));
        variables = (Map<String, Object>) MentionedTodos.body(false, 50, "abc").get("variables");
        assertEquals("abc", variables.get("after"));
    }

    private static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }

    private static Map<String, Object> answer(List<Object> nodes, boolean next) {
        return map("data", map("currentUser", map("todos", map(
                "pageInfo", map("hasNextPage", next, "endCursor", next ? "eyJpZCI6IjE4MDk1In0" : null),
                "nodes", nodes))));
    }

    @Test
    public void parse__issueAsTheRowsShowIt() {
        Map<String, Object> issue = map("createdAt", "2026-12-10T12:16:33Z",
                "targetType", "ISSUE",
                "project", map("id", "gid://gitlab/Project/159"),
                "targetEntity", map("id", "gid://gitlab/Issue/10000", "iid", "109",
                        "projectId", 159.0, "title", "Planning Review", "state", "closed",
                        "type", "ISSUE",
                        "webUrl", "https://gitlab.example.com/group/project/-/work_items/109",
                        "createdAt", "2026-12-10T12:12:00Z", "userNotesCount", 4.0,
                        "author", map("id", "gid://gitlab/User/225", "username", "jay",
                                "name", "Jay", "avatarUrl", "/uploads/a.png"),
                        "milestone", map("title", "M1"), "dueDate", "2026-12-20T00:00:00Z",
                        "labels", map("nodes", Collections.singletonList(
                                map("title", "test", "color", "#6699cc",
                                        "textColor", "#FFFFFF")))));
        MentionedTodos.Page page = MentionedTodos.parse(
                answer(Collections.<Object>singletonList(issue), true));
        assertTrue(page.hasNextPage);
        assertEquals("eyJpZCI6IjE4MDk1In0", page.endCursor);
        assertEquals(1, page.todos.size());
        GitLabTodo todo = page.todos.get(0);
        assertEquals("Issue", todo.targetType);
        assertEquals("2026-12-10T12:16:33Z", todo.createdAt);
        GitLabIssue target = todo.targetIssue();
        assertEquals(10000, target.id);
        assertEquals(109, target.iid);
        assertEquals(159, target.projectId);
        assertEquals("closed", target.state);
        assertEquals(4, target.commentsCount);
        assertEquals("jay", target.author.username);
        assertEquals(225, target.author.id);
        assertEquals("M1", target.milestone.title);
        assertEquals("2026-12-20T00:00:00Z", target.dueDate);
        assertEquals("test", target.labelNames.get(0).name);
        assertEquals("#6699cc", target.labelNames.get(0).color);
        assertFalse(todo.isEpic());
    }

    @Test
    public void parse__groupEpicSentAsIssue_isAnEpicWithoutProject() {
        Map<String, Object> epic = map("createdAt", "2026-11-27T10:37:32Z",
                "targetType", "ISSUE", "project", null,
                "targetEntity", map("id", "gid://gitlab/Issue/9422", "iid", "11",
                        "projectId", null, "title", "MVP scope", "state", "closed",
                        "type", "EPIC", "webUrl",
                        "https://gitlab.example.com/groups/group/sub/-/work_items/11"));
        GitLabTodo todo = MentionedTodos.parse(answer(
                Collections.<Object>singletonList(epic), false)).todos.get(0);
        assertTrue(todo.isEpic());
        assertEquals(0, todo.targetIssue().projectId);
    }

    @Test
    public void parse__workItem_eitherWay() {
        for (boolean features : new boolean[] { true, false }) {
            Map<String, Object> labels = map("labels", map("nodes", Collections.singletonList(
                    map("title", "bug", "color", "#ff0000", "textColor", "#FFFFFF"))));
            Map<String, Object> milestone = map("milestone", map("title", "M2"));
            Map<String, Object> notes = map("notes", map("count", 3.0));
            Map<String, Object> dates = map("dueDate", "2026-12-20");
            Map<String, Object> entity = map("id", "gid://gitlab/WorkItem/77", "iid", "5",
                    "title", "Task", "state", "OPEN", "webUrl", "https://x/a/b/-/work_items/5",
                    "workItemType", map("name", "Task", "iconName", "work-item-task"),
                    "author", map("id", "gid://gitlab/User/1", "username", "a"));
            if (features) {
                entity.put("features", map("labels", labels, "milestone", milestone,
                        "startAndDueDate", dates, "notes", notes, "status", null));
            } else {
                entity.put("widgets", Arrays.asList(labels, map(), milestone, dates, notes));
            }
            Map<String, Object> node = map("createdAt", "2026-12-01T00:00:00Z",
                    "targetType", "WORKITEM", "project", map("id", "gid://gitlab/Project/9"),
                    "targetEntity", entity);
            GitLabTodo todo = MentionedTodos.parse(answer(
                    Collections.<Object>singletonList(node), false)).todos.get(0);
            assertEquals("WorkItem", todo.targetType);
            assertTrue(TargetTypes.isIssue(todo.targetType));
            GitLabIssue target = todo.targetIssue();
            assertEquals(77, target.id);
            assertEquals(9, target.projectId);
            assertEquals("opened", target.state);
            assertEquals("TASK", target.type);
            assertEquals("bug", target.labelNames.get(0).name);
            assertEquals("M2", target.milestone.title);
            assertEquals("2026-12-20", target.dueDate);
            assertEquals(3, target.commentsCount);
        }
    }

    @Test
    public void parse__noTargetOrNoData_nothing() {
        Map<String, Object> noTarget = map("targetType", "ISSUE", "targetEntity", null);
        assertTrue(MentionedTodos.parse(answer(
                Collections.<Object>singletonList(noTarget), false)).todos.isEmpty());
        assertTrue(MentionedTodos.parse(null).todos.isEmpty());
        MentionedTodos.Page signedOut = MentionedTodos.parse(map("data", map("currentUser", null)));
        assertTrue(signedOut.todos.isEmpty());
        assertFalse(signedOut.hasNextPage);
        assertNull(signedOut.endCursor);
    }

    private static Map<String, Object> error(String message, String code, String type,
            String field) {
        Map<String, Object> extensions = new HashMap<>();
        extensions.put("code", code);
        extensions.put("typeName", type);
        extensions.put("fieldName", field);
        return map("message", message, "extensions", extensions);
    }

    @Test
    public void outcome__answered_otherWidgetsWay_orRest() {
        assertEquals(MentionedTodos.Outcome.ANSWERED, MentionedTodos.outcomeOf(
                answer(new ArrayList<>(), false), true));
        // Before GitLab 18.9: only features missing → once more with widgets
        Map<String, Object> noFeatures = map("errors", Collections.singletonList(error(
                "Field 'features' doesn't exist on type 'WorkItem'", "undefinedField",
                "WorkItem", "features")));
        assertEquals(MentionedTodos.Outcome.OTHER_WIDGETS_WAY,
                MentionedTodos.outcomeOf(noFeatures, true));
        // As GitLab answered an unknown to-do type (19.6.2, measured with WORKITEMX)
        Map<String, Object> noWorkItemType = map("errors", Arrays.asList(
                error("Field 'features' doesn't exist on type 'WorkItem'", "undefinedField",
                        "WorkItem", "features"),
                map("message", "Argument 'type' on Field 'todos' has an invalid value"
                        + " ([ISSUE, WORKITEM]). Expected type '[TodoTargetEnum!]'.")));
        assertEquals(MentionedTodos.Outcome.USE_REST,
                MentionedTodos.outcomeOf(noWorkItemType, true));
        // Before GitLab 17.4, no targetEntity
        assertEquals(MentionedTodos.Outcome.USE_REST, MentionedTodos.outcomeOf(
                map("errors", Collections.singletonList(error(
                        "Field 'targetEntity' doesn't exist on type 'Todo'", "undefinedField",
                        "Todo", "targetEntity"))), false));
        // An argument the server doesn't take, as GitLab 19.6.2 answered one
        assertEquals(MentionedTodos.Outcome.USE_REST, MentionedTodos.outcomeOf(
                map("errors", Collections.singletonList(map(
                        "message", "Field 'todos' doesn't accept argument 'nope'",
                        "extensions", map("code", "argumentNotAccepted",
                                "argumentName", "nope")))), true));
        // The WORKITEM type unknown, with GitLab's code
        assertEquals(MentionedTodos.Outcome.USE_REST, MentionedTodos.outcomeOf(
                map("errors", Collections.singletonList(map(
                        "message", "Argument 'type' on Field 'todos' has an invalid value"
                                + " ([ISSUE, WORKITEM]). Expected type '[TodoTargetEnum!]'.",
                        "extensions", map("code", "argumentLiteralsIncompatible",
                                "argumentName", "type")))), true));
    }

    @Test
    public void outcome__otherErrors_restThisTimeOnly() {
        // No answer at all (a timeout, no network): not remembered
        assertEquals(MentionedTodos.Outcome.REST_THIS_TIME, MentionedTodos.outcomeOf(null, true));
        assertEquals(MentionedTodos.Outcome.REST_THIS_TIME,
                MentionedTodos.outcomeOf(new HashMap<>(), true));
        // GitLab's own timeout
        assertEquals(MentionedTodos.Outcome.REST_THIS_TIME, MentionedTodos.outcomeOf(
                map("errors", Collections.singletonList(map("message",
                        "Request timed out. Please try a less complex query or a smaller"
                                + " date range."))), true));
        // The query's complexity
        assertEquals(MentionedTodos.Outcome.REST_THIS_TIME, MentionedTodos.outcomeOf(
                map("errors", Collections.singletonList(map("message",
                        "Query has complexity of 301, which exceeds max complexity of 250"))),
                true));
        // Internal error, the to-dos null in its data
        assertEquals(MentionedTodos.Outcome.REST_THIS_TIME, MentionedTodos.outcomeOf(
                map("data", map("currentUser", map("todos", null)),
                        "errors", Collections.singletonList(map("message",
                                "Internal server error"))), true));
        assertEquals(MentionedTodos.Outcome.REST_THIS_TIME, MentionedTodos.outcomeOf(
                map("data", map("currentUser", null)), true));
        // An HTTP failure, as the tab passes it on
        assertEquals(MentionedTodos.Outcome.REST_THIS_TIME, MentionedTodos.outcomeOf(
                map("errors", Collections.singletonList("HTTP 502 Bad Gateway")), true));
    }

    @Test
    public void pageSize__theMostGitLabGives_capAsOneSixSixFirstPage() {
        assertEquals(50, MentionedTodos.PAGE_SIZE);
        assertEquals(4, MentionedTodos.MAX_CHAINED_REQUESTS);
    }
}
