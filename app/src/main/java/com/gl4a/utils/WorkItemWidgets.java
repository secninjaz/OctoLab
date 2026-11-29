package com.gl4a.utils;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.gl4a.ApiRequestException;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.service.GitLabGraphQLService;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.reactivex.Single;

/**
 * THE work item fields GitLab shows beside an issue (#344, #348): status, parent, weight,
 * iteration, dates and health status, as GitLab's work item widgets have them. One query and
 * its reading for the issue page and the issue edit screen, and what an issue may have for
 * the edit screen's rows. REST has none of status, parent, iteration, start date or health.
 * <p>
 * A widget type GitLab doesn't know (GitLab Free, older versions) fails the whole query, so
 * it's asked once more without the paid tiers' widgets: parent and dates still come.
 */
public final class WorkItemWidgets {
    // Widget types, as GitLab names them in a work item's widgets and an item type's definition
    public static final String STATUS = "STATUS";
    public static final String HIERARCHY = "HIERARCHY";
    public static final String WEIGHT = "WEIGHT";
    public static final String ITERATION = "ITERATION";
    public static final String START_AND_DUE_DATE = "START_AND_DUE_DATE";
    public static final String HEALTH_STATUS = "HEALTH_STATUS";
    public static final String TIME_TRACKING = "TIME_TRACKING";

    // Health status as GitLab's GraphQL has it
    public static final String HEALTH_ON_TRACK = "onTrack";
    public static final String HEALTH_NEEDS_ATTENTION = "needsAttention";
    public static final String HEALTH_AT_RISK = "atRisk";

    private WorkItemWidgets() {
    }

    // %s: the work item's container, "project", or "group" for epics (#312), read as project
    private static final String QUERY =
            "query($path: ID!, $iid: String!) { project: %s(fullPath: $path) {"
            + " workItems(iid: $iid) { nodes { id widgets { type"
            + " ... on WorkItemWidgetStatus { status { id name } }"
            + " ... on WorkItemWidgetHierarchy { parent { id title webUrl } }"
            + " ... on WorkItemWidgetWeight { weight }"
            + " ... on WorkItemWidgetIteration { iteration { id title startDate dueDate } }"
            + " ... on WorkItemWidgetStartAndDueDate { startDate dueDate }"
            + " ... on WorkItemWidgetHealthStatus { healthStatus }"
            + " } } } } }";

    // The same, without the paid tiers' widgets: when GitLab doesn't know one of those
    // (GitLab Free, older versions), parent and dates still show
    private static final String FREE_QUERY =
            "query($path: ID!, $iid: String!) { project: %s(fullPath: $path) {"
            + " workItems(iid: $iid) { nodes { id widgets { type"
            + " ... on WorkItemWidgetHierarchy { parent { id title webUrl } }"
            + " ... on WorkItemWidgetStartAndDueDate { startDate dueDate }"
            + " } } } } }";

    /** A work item's fields as GitLab answered; null fields weren't set or weren't answered. */
    public static class Fields {
        /** The work item's global ID, for changing it. */
        public String workItemId;
        /** The widget types it has, e.g. {@link #STATUS}. */
        public final Set<String> types = new HashSet<>();
        public String statusId;
        public String status;
        public String parentId;
        public String parentTitle;
        public String parentUrl;
        public Integer weight;
        public String iterationId;
        /** The iteration's title, or its dates when it has none. */
        public String iteration;
        public String startDate;
        public String dueDate;
        public String healthStatus;
    }

    /**
     * The fields of work item {@code iid} in {@code container} ("project" or "group")
     * {@code path}, with GitLab's paid widgets where it has them.
     */
    public static Single<Fields> load(String container, String path, int iid) {
        return query(String.format(QUERY, container), path, iid)
                // GitLab answered with errors and no data: a widget it doesn't have; once more
                // without the paid tiers' ones
                .flatMap(response -> {
                    if (response.get("errors") != null) {
                        DebugLogger.get().log("API", "Work item query: GitLab answered with"
                                + " errors: " + response.get("errors"));
                    }
                    return response.get("data") == null
                            ? query(String.format(FREE_QUERY, container), path, iid)
                            : Single.just(response);
                })
                .map(WorkItemWidgets::fieldsOf);
    }

    private static Single<Map<String, Object>> query(String query, String path, int iid) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", path);
        variables.put("iid", String.valueOf(iid));
        return rawQuery(query, variables);
    }

    private static Single<Map<String, Object>> rawQuery(String query,
            Map<String, Object> variables) {
        Map<String, Object> body = new HashMap<>();
        body.put("query", query);
        body.put("variables", variables);
        return ServiceFactory.getGraphQL(GitLabGraphQLService.class)
                .rawQuery(body)
                .map(ApiHelpers::throwOnFailure);
    }

    /**
     * A GraphQL query's answer, e.g. for the picker's statuses, iterations and parents (#348);
     * GitLab's errors without data, as for a field it doesn't have, throw with its reason.
     */
    public static Single<Map<String, Object>> graphQL(String query,
            Map<String, Object> variables) {
        return rawQuery(query, variables)
                .map(response -> {
                    if (response.get("data") == null) {
                        List<String> errors = new ArrayList<>();
                        addMessages(errors, response.get("errors"));
                        throw new ApiRequestException(errors.isEmpty() ? "No data"
                                : android.text.TextUtils.join(", ", errors));
                    }
                    return response;
                });
    }

    @SuppressWarnings("unchecked")
    private static Fields fieldsOf(Map<String, Object> response) {
        Fields fields = new Fields();
        Object nodes = at(response, "data", "project", "workItems", "nodes");
        if (!(nodes instanceof List)) {
            return fields;
        }
        for (Object node : (List<?>) nodes) {
            if (!(node instanceof Map)) continue;
            fields.workItemId = stringOf(((Map<String, Object>) node).get("id"));
            Object widgets = ((Map<String, Object>) node).get("widgets");
            if (!(widgets instanceof List)) continue;
            for (Object w : (List<?>) widgets) {
                if (!(w instanceof Map)) continue;
                Map<String, Object> widget = (Map<String, Object>) w;
                String type = stringOf(widget.get("type"));
                if (type != null) {
                    fields.types.add(type);
                }
                Object status = widget.get("status");
                if (status instanceof Map) {
                    fields.statusId = stringOf(((Map<String, Object>) status).get("id"));
                    fields.status = stringOf(((Map<String, Object>) status).get("name"));
                }
                Object parent = widget.get("parent");
                if (parent instanceof Map) {
                    Map<String, Object> p = (Map<String, Object>) parent;
                    fields.parentId = stringOf(p.get("id"));
                    fields.parentTitle = stringOf(p.get("title"));
                    fields.parentUrl = stringOf(p.get("webUrl"));
                }
                Object weight = widget.get("weight");
                if (weight instanceof Number) {
                    fields.weight = ((Number) weight).intValue();
                }
                Object iteration = widget.get("iteration");
                if (iteration instanceof Map) {
                    Map<String, Object> it = (Map<String, Object>) iteration;
                    fields.iterationId = stringOf(it.get("id"));
                    fields.iteration = iterationName(Gl4Application.get(),
                            stringOf(it.get("title")), stringOf(it.get("startDate")),
                            stringOf(it.get("dueDate")));
                }
                if (widget.containsKey("startDate") || widget.containsKey("dueDate")) {
                    fields.startDate = stringOf(widget.get("startDate"));
                    fields.dueDate = stringOf(widget.get("dueDate"));
                }
                String health = stringOf(widget.get("healthStatus"));
                if (health != null) {
                    fields.healthStatus = health;
                }
            }
        }
        return fields;
    }

    /** What an issue may have in a project, for the issue edit screen's rows (#348). */
    public static class Definitions {
        /** Whether the user may set an issue's status, weight, dates… (GitLab's adminIssue). */
        public boolean canSetMetadata;
        /** Whether GitLab said which widgets an issue has; if not, only REST's fields. */
        public boolean typesKnown;
        /** The widget types an issue has, e.g. {@link #STATUS}. */
        public final Set<String> types = new HashSet<>();
        /** What can be an issue's parent, as GitLab's IssueType, e.g. "EPIC". */
        public final ArrayList<String> parentTypes = new ArrayList<>();
    }

    private static final String DEFINITIONS_QUERY =
            "query($path: ID!) { project(fullPath: $path) { userPermissions { adminIssue }"
            + " workItemTypes(name: ISSUE) { nodes { widgetDefinitions { type"
            + " ... on WorkItemWidgetDefinitionHierarchy { allowedParentTypes { nodes { name } } }"
            + " } } } } }";

    // Older versions without the hierarchy's definition: the widgets without parents
    private static final String DEFINITIONS_PLAIN_QUERY =
            "query($path: ID!) { project(fullPath: $path) { userPermissions { adminIssue }"
            + " workItemTypes(name: ISSUE) { nodes { widgetDefinitions { type } } } } }";

    // Older still, without work item types: only what REST can set
    private static final String PERMISSIONS_QUERY =
            "query($path: ID!) { project(fullPath: $path) { userPermissions { adminIssue } } }";

    /**
     * What an issue may have in the project at {@code path}, as GitLab's issue type defines it
     * for that project (only what its tier offers), and whether the user may set it. For a new
     * issue too, which has no widgets yet.
     */
    public static Single<Definitions> loadDefinitions(String path) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", path);
        return rawQuery(DEFINITIONS_QUERY, variables)
                .flatMap(response -> response.get("data") == null
                        ? rawQuery(DEFINITIONS_PLAIN_QUERY, variables) : Single.just(response))
                .flatMap(response -> response.get("data") == null
                        ? rawQuery(PERMISSIONS_QUERY, variables) : Single.just(response))
                .map(WorkItemWidgets::definitionsOf);
    }

    @SuppressWarnings("unchecked")
    private static Definitions definitionsOf(Map<String, Object> response) {
        Definitions definitions = new Definitions();
        definitions.canSetMetadata = Boolean.TRUE.equals(
                at(response, "data", "project", "userPermissions", "adminIssue"));
        Object types = at(response, "data", "project", "workItemTypes", "nodes");
        if (!(types instanceof List)) {
            return definitions;
        }
        for (Object type : (List<?>) types) {
            Object widgets = type instanceof Map
                    ? ((Map<String, Object>) type).get("widgetDefinitions") : null;
            if (!(widgets instanceof List)) continue;
            definitions.typesKnown = true;
            for (Object w : (List<?>) widgets) {
                if (!(w instanceof Map)) continue;
                String name = stringOf(((Map<String, Object>) w).get("type"));
                if (name != null) {
                    definitions.types.add(name);
                }
                Object parents = at((Map<String, Object>) w, "allowedParentTypes", "nodes");
                if (!(parents instanceof List)) continue;
                for (Object parent : (List<?>) parents) {
                    String parentName = parent instanceof Map
                            ? stringOf(((Map<String, Object>) parent).get("name")) : null;
                    if (parentName != null) {
                        // "Epic" → EPIC, "Key Result" → KEY_RESULT, as work item searches take it
                        definitions.parentTypes.add(
                                parentName.trim().toUpperCase(Locale.US).replace(' ', '_'));
                    }
                }
            }
        }
        return definitions;
    }

    /**
     * Changes a work item with GitLab's workItemUpdate: {@code input} the widgets' part of its
     * input as GraphQL, e.g. {@code weightWidget: { weight: 3 }}. Inline rather than as
     * variables, as a cleared field must be sent as null, which variables would leave out.
     * A refusal throws with GitLab's reason, as REST refusals show (#156).
     */
    public static Single<Boolean> update(String workItemId, String input) {
        String mutation = "mutation { workItemUpdate(input: { id: " + literal(workItemId)
                + ", " + input + " }) { errors } }";
        return rawQuery(mutation, new HashMap<>())
                .map(response -> {
                    List<String> errors = new ArrayList<>();
                    addMessages(errors, response.get("errors"));
                    addMessages(errors, at(response, "data", "workItemUpdate", "errors"));
                    if (!errors.isEmpty()) {
                        throw new ApiRequestException(android.text.TextUtils.join(", ", errors));
                    }
                    return true;
                });
    }

    @SuppressWarnings("unchecked")
    private static void addMessages(List<String> messages, @Nullable Object errors) {
        if (!(errors instanceof List)) return;
        for (Object error : (List<?>) errors) {
            String message = error instanceof Map
                    ? stringOf(((Map<String, Object>) error).get("message")) : stringOf(error);
            if (message != null) messages.add(message);
        }
    }

    /** A string as a GraphQL literal, or null. */
    public static String literal(@Nullable String value) {
        if (value == null) return "null";
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** A work item's global ID from its issue's REST ID: an issue is its work item. */
    public static String workItemId(long issueId) {
        return "gid://gitlab/WorkItem/" + issueId;
    }

    /** "On track", "Needs attention", "At risk", or 0 for none or one GitLab added since. */
    @StringRes
    public static int healthStatusName(@Nullable String healthStatus) {
        if (HEALTH_ON_TRACK.equals(healthStatus)) {
            return R.string.issue_health_on_track;
        } else if (HEALTH_NEEDS_ATTENTION.equals(healthStatus)) {
            return R.string.issue_health_needs_attention;
        } else if (HEALTH_AT_RISK.equals(healthStatus)) {
            return R.string.issue_health_at_risk;
        }
        return 0;
    }

    /** An iteration as GitLab shows it: its title, or its dates when it has none. */
    @Nullable
    public static String iterationName(Context context, @Nullable String title,
            @Nullable String startDate, @Nullable String dueDate) {
        return title != null ? title
                : StringUtils.formatShortDateRange(context, startDate, dueDate);
    }

    /** A date such as "30 Nov 2026" from GitLab's "2026-11-30"; as it is if unreadable. */
    public static CharSequence formatDate(Context context, String date) {
        Date parsed = StringUtils.parseIsoDate(date);
        return parsed != null ? android.text.format.DateUtils.formatDateTime(context,
                parsed.getTime(), android.text.format.DateUtils.FORMAT_SHOW_DATE
                        | android.text.format.DateUtils.FORMAT_SHOW_YEAR
                        | android.text.format.DateUtils.FORMAT_UTC) : date;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    public static Object at(@Nullable Map<String, Object> map, String... keys) {
        Object value = map;
        for (String key : keys) {
            if (!(value instanceof Map)) return null;
            value = ((Map<String, Object>) value).get(key);
        }
        return value;
    }

    @Nullable
    public static String stringOf(@Nullable Object value) {
        return value instanceof String && !((String) value).isEmpty() ? (String) value : null;
    }
}
