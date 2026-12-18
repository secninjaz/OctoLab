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
import java.util.Map;
import java.util.Set;

import io.reactivex.Single;
import io.reactivex.functions.Function;

/**
 * THE work item fields GitLab shows beside an issue (#344, #348): status, parent, weight,
 * iteration, dates and health status, as GitLab's work item widgets have them. One query and
 * its reading for the issue page and the issue edit screen, and what an issue may have for
 * the edit screen's rows. REST has none of status, parent, iteration, start date or health.
 * <p>
 * A widget type GitLab doesn't know (GitLab Free, older versions) fails the whole query, so
 * it's asked once more without the paid tiers' widgets: parent and dates still come.
 * <p>
 * Also THE way to send any query that asks for a work item's widgets ({@link #withWidgets}):
 * with GitLab's {@code features} or its older {@code widgets}, as the server takes them (#377).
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

    // %1$s: the work item's container, "project", or "group" for epics (#312), read as
    // project; %2$s: its widgets' part, as the server takes it (WorkItemFeatures, #377)
    private static final String QUERY =
            "query($path: ID!, $iid: String!) { project: %1$s(fullPath: $path) {"
            + " workItems(iid: $iid) { nodes { id %2$s } } } }";

    /**
     * {@link #QUERY} for {@code container}, its widgets asked with features or widgets. Without
     * {@code paid}, without the paid tiers' widgets: when GitLab doesn't know one of those
     * (GitLab Free, older versions), parent and dates still show.
     */
    static String fieldsQuery(String container, boolean features, boolean paid) {
        String widgets = WorkItemFeatures.select(features, true, rowParts(paid));
        return String.format(QUERY, container, widgets);
    }

    /** A work item's fields as GitLab answered; null fields weren't set or weren't answered. */
    public static class Fields {
        /** The work item's global ID, for changing it. */
        public String workItemId;
        /** The widget types it has of those asked for, e.g. {@link #STATUS}. */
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
        String server = com.gl4a.ServiceFactory.currentServer();
        Single<Map<String, Object>> free = withWidgets(features -> query(
                fieldsQuery(container, features, false), path, iid),
                answer -> answer.get("errors"));
        // A server that doesn't know the paid tiers' widgets (GitLab Free, older versions):
        // asked without them from then on, not twice for every work item (#378)
        if (ServerCapabilities.is(server, PAID_WIDGETS, NONE)) {
            return free.map(WorkItemWidgets::fieldsOf);
        }
        return withWidgets(features -> query(fieldsQuery(container, features, true), path, iid),
                        response -> response.get("errors"))
                // GitLab answered with errors and no data: a widget it doesn't have; once more
                // without the paid tiers' ones
                .flatMap(response -> {
                    if (response.get("errors") != null) {
                        DebugLogger.get().log("API", "Work item query: GitLab answered with"
                                + " errors: " + response.get("errors"));
                    }
                    if (response.get("data") != null) return Single.just(response);
                    if (anySchemaError(response.get("errors"))) {
                        ServerCapabilities.put(server, PAID_WIDGETS, NONE);
                    }
                    return free;
                })
                .map(WorkItemWidgets::fieldsOf);
    }

    /** What's remembered of a server that doesn't know the paid tiers' widgets (#378). */
    static final String PAID_WIDGETS = "work_item_paid_widgets";
    static final String NONE = "none";

    /** Whether GitLab's errors say a field or type doesn't exist (ServerCapabilities). */
    static boolean anySchemaError(@Nullable Object errors) {
        if (!(errors instanceof List)) return ServerCapabilities.isSchemaError(errors);
        for (Object error : (List<?>) errors) {
            if (ServerCapabilities.isSchemaError(error)) return true;
        }
        return false;
    }

    /** The server's address, for what's remembered of it: the work's account's (#378). */
    private static String server() {
        return ServiceFactory.currentServer();
    }

    /**
     * Whether queries ask this server for a work item's widgets with {@code features} rather
     * than {@code widgets} (#377): see {@link WorkItemFeatures}.
     */
    public static boolean usesFeatures() {
        return WorkItemFeatures.usesFeatures(server());
    }

    /**
     * After an answer to a query built {@code features} or not: when GitLab said that way
     * doesn't exist (its {@code errors}, or a refusal's message), it's remembered for the
     * server and true is returned: ask once more the other way (#377).
     */
    public static boolean switchIfMissing(@Nullable Object errors, boolean features) {
        if (!WorkItemFeatures.saysMissing(errors, features)) return false;
        WorkItemFeatures.remember(server(), !features);
        DebugLogger.get().log("API", "Work items: GitLab has no "
                + (features ? "features" : "widgets") + "; asked again with "
                + (features ? "widgets" : "features"));
        return true;
    }

    /**
     * THE way to send a query that asks for a work item's widgets (#377): {@code request}
     * builds and sends it, with {@code features} or {@code widgets} as the server takes them
     * ({@link WorkItemFeatures}); when GitLab says that way doesn't exist, it's sent once more
     * the other way, remembered for the server. {@code errorsOf}: GitLab's errors in an answer.
     */
    public static <T> Single<T> withWidgets(Function<Boolean, Single<T>> request,
            Function<T, Object> errorsOf) {
        return Single.defer(() -> {
            boolean features = usesFeatures();
            Single<T> otherWay = Single.defer(() -> request.apply(!features));
            return request.apply(features)
                    .flatMap(answer -> switchIfMissing(errorsOf.apply(answer), features)
                            ? otherWay : Single.just(answer))
                    .onErrorResumeNext(error -> error instanceof ApiRequestException
                            && switchIfMissing(error.getMessage(), features)
                            ? otherWay : Single.error(error));
        });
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
        return fieldsOf((List<?>) nodes, fields);
    }

    /**
     * The fields of a work item GitLab answered for in another query, its widgets asked as in
     * {@link #fieldsQuery} (a group's own work item, #377): read the same way.
     */
    public static Fields fieldsOfWorkItem(@Nullable Map<String, Object> workItem) {
        return fieldsOf(workItem != null ? java.util.Collections.singletonList(workItem)
                : java.util.Collections.emptyList(), new Fields());
    }

    /** The widget parts of {@link #fieldsQuery}, for a query that asks them with more. */
    public static WorkItemFeatures.Part[] rowParts(boolean paid) {
        WorkItemFeatures.Part parent = WorkItemFeatures.hierarchy("parent { id title webUrl }");
        WorkItemFeatures.Part dates = WorkItemFeatures.startAndDueDate("startDate dueDate");
        return paid
                ? new WorkItemFeatures.Part[] {
                        WorkItemFeatures.status("status { id name }"),
                        parent,
                        WorkItemFeatures.weight("weight"),
                        WorkItemFeatures.iteration("iteration { id title startDate dueDate }"),
                        dates,
                        WorkItemFeatures.healthStatus("healthStatus") }
                : new WorkItemFeatures.Part[] { parent, dates };
    }

    @SuppressWarnings("unchecked")
    private static Fields fieldsOf(List<?> nodes, Fields fields) {
        for (Object node : nodes) {
            if (!(node instanceof Map)) continue;
            fields.workItemId = stringOf(((Map<String, Object>) node).get("id"));
            // Its widgets, either way GitLab was asked (#377)
            for (Map<String, Object> widget : WorkItemFeatures.widgetsOf(node)) {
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

    // The project's work item types, the issue's picked by its icon (WorkItemFeatures
    // .issueTypeNode): GitLab deprecates asking for it by name: ISSUE (19.0, #377)
    private static final String DEFINITIONS_QUERY =
            "query($path: ID!) { project(fullPath: $path) { userPermissions { adminIssue }"
            + " workItemTypes { nodes { name iconName widgetDefinitions { type"
            + " ... on WorkItemWidgetDefinitionHierarchy {"
            + " allowedParentTypes { nodes { name iconName } } }"
            + " } } } } }";

    // Older versions without the hierarchy's definition: the widgets without parents
    private static final String DEFINITIONS_PLAIN_QUERY =
            "query($path: ID!) { project(fullPath: $path) { userPermissions { adminIssue }"
            + " workItemTypes { nodes { name iconName widgetDefinitions { type } } } } }";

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
        // The issue type's, of all the project's types (#377)
        Map<String, Object> issueType = WorkItemFeatures.issueTypeNode(
                at(response, "data", "project", "workItemTypes", "nodes"));
        if (issueType != null) {
            Object widgets = issueType.get("widgetDefinitions");
            if (!(widgets instanceof List)) {
                return definitions;
            }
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
                    if (!(parent instanceof Map)) continue;
                    // As work item searches take it, by the type's icon, which stays when an
                    // instance renames its types (#377): "work-item-epic" → EPIC; by its
                    // name without one: "Key Result" → KEY_RESULT
                    String parentType = WorkItemFeatures.issueTypeOf(
                            stringOf(((Map<String, Object>) parent).get("iconName")),
                            stringOf(((Map<String, Object>) parent).get("name")));
                    if (parentType != null) {
                        definitions.parentTypes.add(parentType);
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
