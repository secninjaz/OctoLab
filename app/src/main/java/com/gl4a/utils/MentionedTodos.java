package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.model.GitLabTodo;
import com.gl4a.gitlab.model.GitLabUser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * THE Issues "Mentioned" tab's request (#377): the to-dos where you were mentioned or
 * addressed, pending and done, about issues GitLab sends either way (ISSUE or WORKITEM), with
 * what the rows show (number, title, state, author, labels with their colours, milestone,
 * due date, comment count), in ONE GraphQL query a page. 1.6.6 asked REST's /todos four times a page
 * (each action × each state) and once more per project for the labels' colours.
 * <p>
 * A page is {@link #PAGE_SIZE} to-dos of either action and state, the most GitLab gives a
 * request; 1.6.6's first page was 4 × 50 issue to-dos. A page whose to-dos are all in the other
 * state shows nothing, so the tab goes on to the next by itself, {@link #MAX_CHAINED_REQUESTS}
 * requests at most, as many as 1.6.6's first page.
 * <p>
 * GraphQL complexity, measured on GitLab 19.6.2-ee and gitlab.com on 11 Dec 2026 with
 * {@code first: 100}: 88 asked with {@code features}, 78 with {@code widgets} (with
 * {@code first: 50}: 67 and 59). With the rows' due date (#382), re-measured on gitlab.com on
 * 13 Dec 2026, the query as built, less the 2 of the {@code queryComplexity} field used to
 * read it: 87 with {@code features} and 77 with {@code widgets} for {@code first: 100}, 65
 * and 58 for {@code first: 50}. Limits 300 (a self-hosted 19.6 server, signed in, as admin),
 * 250 (gitlab.com, signed in) and 200 (gitlab.com, anonymous).
 * <p>
 * A server whose schema can't answer it (no {@code WORKITEM} to-do type, no
 * {@code targetEntity} before GitLab 17.4) is remembered ({@link ServerCapabilities}) and asked
 * with REST from then on, as 1.6.6 did (four requests). Any other error (a timeout, GitLab's own
 * error, the query's complexity) is not remembered: that load goes on with REST, and the next
 * one asks GraphQL again. A server without {@code WorkItem.features} (before 18.9) or, one day,
 * without {@code widgets} (20.0) is asked the other way once, remembered
 * ({@link WorkItemFeatures}). Plain Java, no Android.
 */
public final class MentionedTodos {
    private MentionedTodos() {
    }

    /** The capability remembered per server: "rest" when GraphQL can't answer this. */
    public static final String CAPABILITY = "mentioned_todos";
    public static final String REST = "rest";

    /** To-dos a request asks for: the most GitLab gives (complexity 65 of 250, see above). */
    public static final int PAGE_SIZE = 50;
    /**
     * GraphQL requests a load sends by itself while it still has nothing to show: 1.6.6's first
     * page was 4 requests (#377). Past them the tab says it has nothing, as 1.6.6 did.
     */
    public static final int MAX_CHAINED_REQUESTS = 4;

    private static final String QUERY =
            "query($first: Int!, $after: String) { currentUser {"
            + " todos(action: [mentioned, directly_addressed], state: [pending, done],"
            + " type: [ISSUE, WORKITEM], first: $first, after: $after) {"
            + " pageInfo { hasNextPage endCursor }"
            + " nodes { createdAt targetType project { id } targetEntity {"
            + " ... on Issue { id iid projectId title state type webUrl createdAt userNotesCount"
            + " author { id username name avatarUrl } milestone { title } dueDate"
            + " labels { nodes { title color textColor } } }"
            + " ... on WorkItem { id iid title state webUrl createdAt"
            + " workItemType { name iconName } author { id username name avatarUrl } %s }"
            + " } } } } }";

    /**
     * The query, a work item's labels, milestone, due date and comment count asked as the
     * server takes.
     */
    public static String query(boolean features) {
        return String.format(QUERY, WorkItemFeatures.select(features, false,
                WorkItemFeatures.labels("labels { nodes { title color textColor } }"),
                WorkItemFeatures.milestone("milestone { title }"),
                // The row's due date, after its milestone (#382)
                WorkItemFeatures.startAndDueDate("dueDate"),
                WorkItemFeatures.notes("notes(filter: ONLY_COMMENTS) { count }")));
    }

    public static Map<String, Object> body(boolean features, int first, @Nullable String after) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("first", first);
        if (after != null) variables.put("after", after);
        Map<String, Object> body = new HashMap<>();
        body.put("query", query(features));
        body.put("variables", variables);
        return body;
    }

    /** A page of to-dos as GitLab answered. */
    public static final class Page {
        public final List<GitLabTodo> todos = new ArrayList<>();
        public boolean hasNextPage;
        @Nullable public String endCursor;
    }

    /** What to do with an answer. */
    public enum Outcome {
        /** GitLab answered: read it. */
        ANSWERED,
        /** Only {@code features} (or {@code widgets}) was missing: once more the other way. */
        OTHER_WIDGETS_WAY,
        /** GitLab's schema can't answer this query: REST, remembered for the server. */
        USE_REST,
        /** Any other error (a timeout, GitLab's own, complexity): REST now, not remembered. */
        REST_THIS_TIME
    }

    /**
     * {@code response}, asked {@code features} or not: answered when it has the to-dos; else,
     * when all its errors only say the widgets' way is missing, the other way; else, when an
     * error says the schema hasn't what the query asks (a field, an argument, the
     * {@code WORKITEM} type, {@link ServerCapabilities#isSchemaError}), REST remembered; else
     * (no answer, a timeout, GitLab's own error, the query's complexity, no to-dos and no
     * reason) REST this time only.
     */
    public static Outcome outcomeOf(@Nullable Map<String, Object> response, boolean features) {
        if (WorkItemWidgets.at(response, "data", "currentUser", "todos") instanceof Map) {
            return Outcome.ANSWERED;
        }
        Object errors = response != null ? response.get("errors") : null;
        if (!(errors instanceof List) || ((List<?>) errors).isEmpty()) {
            return Outcome.REST_THIS_TIME;
        }
        boolean onlyWidgets = true;
        for (Object error : (List<?>) errors) {
            if (!WorkItemFeatures.saysMissing(java.util.Collections.singletonList(error),
                    features)) {
                onlyWidgets = false;
                break;
            }
        }
        if (onlyWidgets) return Outcome.OTHER_WIDGETS_WAY;
        for (Object error : (List<?>) errors) {
            // The widgets' way alone is learnt by WorkItemFeatures, not a reason for REST
            if (WorkItemFeatures.saysMissing(java.util.Collections.singletonList(error),
                    features)) continue;
            if (ServerCapabilities.isSchemaError(error)) return Outcome.USE_REST;
        }
        return Outcome.REST_THIS_TIME;
    }

    /** The to-dos of an answered page, as REST's would read for the list. */
    @SuppressWarnings("unchecked")
    public static Page parse(@Nullable Map<String, Object> response) {
        Page page = new Page();
        Object todos = WorkItemWidgets.at(response, "data", "currentUser", "todos");
        if (!(todos instanceof Map)) return page;
        Map<String, Object> connection = (Map<String, Object>) todos;
        Object info = connection.get("pageInfo");
        if (info instanceof Map) {
            page.hasNextPage = Boolean.TRUE.equals(((Map<String, Object>) info).get("hasNextPage"));
            page.endCursor = WorkItemWidgets.stringOf(((Map<String, Object>) info).get("endCursor"));
        }
        Object nodes = connection.get("nodes");
        if (!(nodes instanceof List)) return page;
        for (Object node : (List<?>) nodes) {
            if (!(node instanceof Map)) continue;
            GitLabTodo todo = todoOf((Map<String, Object>) node);
            if (todo != null) page.todos.add(todo);
        }
        return page;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    static GitLabTodo todoOf(Map<String, Object> node) {
        Object entity = node.get("targetEntity");
        if (!(entity instanceof Map)) return null;
        Map<String, Object> target = (Map<String, Object>) entity;
        boolean workItem = TargetTypes.isGraphQlWorkItem(node.get("targetType"));
        GitLabTodo todo = new GitLabTodo();
        todo.targetType = workItem ? TargetTypes.WORK_ITEM : TargetTypes.ISSUE;
        todo.createdAt = WorkItemWidgets.stringOf(node.get("createdAt"));

        GitLabIssue issue = new GitLabIssue();
        issue.id = idOf(target.get("id"));
        issue.iid = (int) number(target.get("iid"));
        issue.title = WorkItemWidgets.stringOf(target.get("title"));
        issue.webUrl = WorkItemWidgets.stringOf(target.get("webUrl"));
        issue.createdAt = WorkItemWidgets.stringOf(target.get("createdAt"));
        issue.author = userOf(target.get("author"));
        Object project = node.get("project");
        long todoProject = project instanceof Map
                ? idOf(((Map<String, Object>) project).get("id")) : 0;
        if (workItem) {
            issue.projectId = todoProject;
            // OPEN / CLOSED, as REST's opened / closed
            issue.state = ItemStates.fromGraphQl(WorkItemWidgets.stringOf(target.get("state")));
            Object type = target.get("workItemType");
            if (type instanceof Map) {
                issue.type = WorkItemFeatures.issueTypeOf(
                        WorkItemWidgets.stringOf(((Map<String, Object>) type).get("iconName")),
                        WorkItemWidgets.stringOf(((Map<String, Object>) type).get("name")));
            }
            for (Map<String, Object> widget : WorkItemFeatures.widgetsOf(target)) {
                if (widget.get("labels") instanceof Map) {
                    issue.labelNames = labelsOf(widget.get("labels"));
                }
                if (widget.get("milestone") instanceof Map) {
                    issue.milestone = milestoneOf(widget.get("milestone"));
                }
                if (widget.containsKey("dueDate")) {
                    issue.dueDate = WorkItemWidgets.stringOf(widget.get("dueDate"));
                }
                Object notes = widget.get("notes");
                if (notes instanceof Map) {
                    issue.commentsCount = (int) number(((Map<String, Object>) notes).get("count"));
                }
            }
        } else {
            long projectId = number(target.get("projectId"));
            issue.projectId = projectId > 0 ? projectId : todoProject;
            issue.state = WorkItemWidgets.stringOf(target.get("state"));
            issue.type = WorkItemWidgets.stringOf(target.get("type"));
            issue.commentsCount = (int) number(target.get("userNotesCount"));
            issue.milestone = milestoneOf(target.get("milestone"));
            issue.dueDate = WorkItemWidgets.stringOf(target.get("dueDate"));
            issue.labelNames = labelsOf(target.get("labels"));
        }
        todo.target = issue;
        return todo;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static GitLabUser userOf(@Nullable Object value) {
        if (!(value instanceof Map)) return null;
        Map<String, Object> node = (Map<String, Object>) value;
        GitLabUser user = new GitLabUser();
        user.id = idOf(node.get("id"));
        user.username = WorkItemWidgets.stringOf(node.get("username"));
        user.name = WorkItemWidgets.stringOf(node.get("name"));
        user.avatarUrl = WorkItemWidgets.stringOf(node.get("avatarUrl"));
        return user;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static GitLabMilestone milestoneOf(@Nullable Object value) {
        if (!(value instanceof Map)) return null;
        String title = WorkItemWidgets.stringOf(((Map<String, Object>) value).get("title"));
        if (title == null) return null;
        GitLabMilestone milestone = new GitLabMilestone();
        milestone.title = title;
        return milestone;
    }

    @SuppressWarnings("unchecked")
    private static List<GitLabLabel> labelsOf(@Nullable Object connection) {
        List<GitLabLabel> labels = new ArrayList<>();
        Object nodes = connection instanceof Map
                ? ((Map<String, Object>) connection).get("nodes") : null;
        if (!(nodes instanceof List)) return labels;
        for (Object node : (List<?>) nodes) {
            if (!(node instanceof Map)) continue;
            Map<String, Object> l = (Map<String, Object>) node;
            GitLabLabel label = new GitLabLabel();
            label.name = WorkItemWidgets.stringOf(l.get("title"));
            label.color = WorkItemWidgets.stringOf(l.get("color"));
            label.textColor = WorkItemWidgets.stringOf(l.get("textColor"));
            if (label.name != null) labels.add(label);
        }
        return labels;
    }

    /** A number GitLab sent as a number or a string ("109"); 0 if neither. */
    static long number(@Nullable Object value) {
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof String) {
            try {
                return Long.parseLong((String) value);
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** The number at the end of GitLab's global ID ("gid://gitlab/Issue/10000" → 10000). */
    static long idOf(@Nullable Object gid) {
        if (!(gid instanceof String)) return 0;
        String s = (String) gid;
        return number(s.substring(s.lastIndexOf('/') + 1));
    }
}
