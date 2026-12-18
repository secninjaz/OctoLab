package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * THE way every query asks for a work item's widgets, and reads them (#377). GitLab 19.7
 * deprecates {@code WorkItem.widgets} (a list of widgets, read with {@code ... on
 * WorkItemWidgetLabels { … }}) and removes it in GitLab 20.0; its replacement, {@code features}
 * (GitLab 18.9 and later), has one field per widget, e.g. {@code features { labels { … } }}, null
 * for a widget the item's type doesn't have. Older servers only have {@code widgets}.
 * <p>
 * Each query builds its widgets' part here, from {@link Part}s, either way; and reads the
 * answer here as a list of widgets, either way, so the screens read both alike. Which way a
 * server takes is remembered per server, for good ({@link #usesFeatures}, ServerCapabilities):
 * {@code features} until GitLab says it doesn't exist (before 18.9), then {@code widgets}
 * until GitLab says that doesn't exist (20.0 and later, e.g. after an upgrade). Plain Java,
 * no Android.
 */
public final class WorkItemFeatures {
    private WorkItemFeatures() {
    }

    /** One widget a query asks for: its field under features, its type under widgets. */
    public static final class Part {
        /** Its field under {@code features}, e.g. "labels". */
        public final String feature;
        /** Its type under {@code widgets}, e.g. "WorkItemWidgetLabels". */
        public final String type;
        /** The fields asked of it, e.g. "labels { nodes { title } }". */
        public final String fields;

        Part(String feature, String type, String fields) {
            this.feature = feature;
            this.type = type;
            this.fields = fields;
        }
    }

    /**
     * A widget asked for with {@code fields}, e.g.
     * {@code part("labels", "WorkItemWidgetLabels", "labels { nodes { title } }")}.
     */
    public static Part part(String feature, String type, String fields) {
        return new Part(feature, type, fields);
    }

    // The widgets the app asks for, by their field under features and their type under widgets
    public static Part assignees(String fields) {
        return part("assignees", "WorkItemWidgetAssignees", fields);
    }

    public static Part awardEmoji(String fields) {
        return part("awardEmoji", "WorkItemWidgetAwardEmoji", fields);
    }

    public static Part description(String fields) {
        return part("description", "WorkItemWidgetDescription", fields);
    }

    public static Part healthStatus(String fields) {
        return part("healthStatus", "WorkItemWidgetHealthStatus", fields);
    }

    public static Part hierarchy(String fields) {
        return part("hierarchy", "WorkItemWidgetHierarchy", fields);
    }

    public static Part iteration(String fields) {
        return part("iteration", "WorkItemWidgetIteration", fields);
    }

    public static Part labels(String fields) {
        return part("labels", "WorkItemWidgetLabels", fields);
    }

    public static Part milestone(String fields) {
        return part("milestone", "WorkItemWidgetMilestone", fields);
    }

    public static Part notes(String fields) {
        return part("notes", "WorkItemWidgetNotes", fields);
    }

    public static Part notifications(String fields) {
        return part("notifications", "WorkItemWidgetNotifications", fields);
    }

    public static Part startAndDueDate(String fields) {
        return part("startAndDueDate", "WorkItemWidgetStartAndDueDate", fields);
    }

    public static Part status(String fields) {
        return part("status", "WorkItemWidgetStatus", fields);
    }

    public static Part weight(String fields) {
        return part("weight", "WorkItemWidgetWeight", fields);
    }

    /**
     * The widgets' part of a work item's fields: {@code features { labels { … } … }}, or
     * {@code widgets { [type] ... on WorkItemWidgetLabels { … } … }}. {@code withType}: under
     * widgets, each widget's type too (under features, a field's name says it, {@link #typeOf}).
     */
    public static String select(boolean features, boolean withType, Part... parts) {
        StringBuilder s = new StringBuilder(features ? "features {" : "widgets {");
        if (!features && withType) s.append(" type");
        for (Part part : parts) {
            if (features) {
                s.append(' ').append(part.feature);
            } else {
                s.append(" ... on ").append(part.type);
            }
            s.append(" { ").append(part.fields).append(" }");
        }
        return s.append(" }").toString();
    }

    /**
     * A work item's widgets from GitLab's answer for it, either way it was asked: its
     * {@code widgets}, or its {@code features}' non-null fields, each with its "type" as
     * under widgets (e.g. "START_AND_DUE_DATE"). Empty when it has neither.
     */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> widgetsOf(@Nullable Object workItem) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!(workItem instanceof Map)) return result;
        Map<String, Object> node = (Map<String, Object>) workItem;
        Object features = node.get("features");
        if (features instanceof Map) {
            for (Map.Entry<String, Object> entry
                    : ((Map<String, Object>) features).entrySet()) {
                if (!(entry.getValue() instanceof Map)) continue;
                Map<String, Object> widget =
                        new LinkedHashMap<>((Map<String, Object>) entry.getValue());
                if (!(widget.get("type") instanceof String)) {
                    widget.put("type", typeOf(entry.getKey()));
                }
                result.add(widget);
            }
            return result;
        }
        Object widgets = node.get("widgets");
        if (widgets instanceof List) {
            for (Object widget : (List<?>) widgets) {
                if (widget instanceof Map) result.add((Map<String, Object>) widget);
            }
        }
        return result;
    }

    /**
     * {@link #widgetsOf} for an answer read into classes: {@code widgets} if GitLab answered
     * with them, else the {@code features}' non-null fields; null with neither.
     */
    @Nullable
    @SafeVarargs
    public static <T> List<T> widgetList(@Nullable List<T> widgets, T... features) {
        if (widgets != null) return widgets;
        List<T> result = null;
        for (T feature : features) {
            if (feature == null) continue;
            if (result == null) result = new ArrayList<>();
            result.add(feature);
        }
        return result;
    }

    /**
     * A widget's type, as under widgets, from its field under features: "startAndDueDate" →
     * "START_AND_DUE_DATE".
     */
    public static String typeOf(String feature) {
        StringBuilder type = new StringBuilder();
        for (int i = 0; i < feature.length(); i++) {
            char c = feature.charAt(i);
            if (Character.isUpperCase(c) && i > 0) type.append('_');
            type.append(Character.toUpperCase(c));
        }
        return type.toString();
    }

    // ---------------------------------------------------------------------------------------
    // Which way a server takes, remembered
    // ---------------------------------------------------------------------------------------

    /** Which way a server takes, kept for good (ServerCapabilities): true for features. */
    static final String CAPABILITY = "workitem_features";

    /** Whether {@code server} is asked with features: unless it said it hasn't them. */
    public static boolean usesFeatures(String server) {
        return ServerCapabilities.getBoolean(server, CAPABILITY, true);
    }

    /** Remembered for good, until that way fails too (e.g. after an upgrade). */
    public static void remember(String server, boolean features) {
        ServerCapabilities.putBoolean(server, CAPABILITY, features);
    }

    /** For tests. */
    static void forgetAll() {
        ServerCapabilities.useMemoryStore();
    }

    /**
     * Whether GitLab's errors (its answer's "errors", or a message) say the way the query was
     * asked doesn't exist: "Field 'features' doesn't exist on type 'WorkItem'" (before GitLab
     * 18.9), "Field 'widgets' doesn't exist on type 'WorkItem'" (GitLab 20.0 and later).
     */
    public static boolean saysMissing(@Nullable Object errors, boolean features) {
        String field = features ? "features" : "widgets";
        for (String message : messagesOf(errors)) {
            if (message.contains("Field '" + field + "' doesn't exist on type 'WorkItem'")) {
                return true;
            }
        }
        if (errors instanceof List) {
            for (Object error : (List<?>) errors) {
                Object extensions = error instanceof Map ? ((Map<?, ?>) error).get("extensions")
                        : null;
                if (extensions instanceof Map
                        && "undefinedField".equals(((Map<?, ?>) extensions).get("code"))
                        && "WorkItem".equals(((Map<?, ?>) extensions).get("typeName"))
                        && field.equals(((Map<?, ?>) extensions).get("fieldName"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> messagesOf(@Nullable Object errors) {
        if (errors instanceof String) return Collections.singletonList((String) errors);
        List<String> messages = new ArrayList<>();
        if (errors instanceof List) {
            for (Object error : (List<?>) errors) {
                Object message = error instanceof Map ? ((Map<?, ?>) error).get("message") : error;
                if (message instanceof String) messages.add((String) message);
            }
        }
        return messages;
    }

    // ---------------------------------------------------------------------------------------
    // Work item types, by what they are rather than their (configurable) names (#377)
    // ---------------------------------------------------------------------------------------

    public static final String ICON_EPIC = "work-item-epic";
    public static final String ICON_ISSUE = "work-item-issue";
    /** GitLab's IssueType of an epic, as an issue's or work item's "type" gives it (#377). */
    public static final String TYPE_EPIC = "EPIC";

    /** Whether an issue's or work item's "type" is an epic's, in any case (#377). */
    public static boolean isEpicType(@Nullable String type) {
        return TYPE_EPIC.equalsIgnoreCase(type);
    }

    /**
     * Whether a work item type is the one GitLab draws with {@code icon} (e.g.
     * {@link #ICON_ISSUE}): by its iconName, which stays when an instance renames its types;
     * by its name ({@code name}, e.g. "Issue") only where GitLab gave no icon.
     */
    public static boolean isType(@Nullable String iconName, @Nullable String typeName,
            String icon, String name) {
        if (iconName != null && !iconName.isEmpty()) return icon.equals(iconName);
        return name.equals(typeName);
    }

    /**
     * The issue type among a project's {@code workItemTypes { nodes { name iconName … } }}
     * (GitLab deprecates asking for it by {@code name: ISSUE}, 19.0): the one with GitLab's
     * issue icon, or, where GitLab gave no icons, the one named "Issue"; null if none.
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public static Map<String, Object> issueTypeNode(@Nullable Object typeNodes) {
        if (!(typeNodes instanceof List)) return null;
        for (Object node : (List<?>) typeNodes) {
            if (!(node instanceof Map)) continue;
            Map<String, Object> type = (Map<String, Object>) node;
            Object icon = type.get("iconName");
            Object name = type.get("name");
            if (isType(icon instanceof String ? (String) icon : null,
                    name instanceof String ? (String) name : null, ICON_ISSUE, "Issue")) {
                return type;
            }
        }
        return null;
    }

    /** GitLab's IssueType values, which a {@code types:} filter takes. */
    private static final List<String> ISSUE_TYPES = java.util.Arrays.asList("ISSUE",
            "INCIDENT", "TEST_CASE", "REQUIREMENT", "TASK", "TICKET", "OBJECTIVE", "KEY_RESULT",
            TYPE_EPIC);

    /**
     * GitLab's IssueType (for a {@code types:} filter) of a work item type: from its iconName
     * when that names one ("work-item-epic" → EPIC, "work-item-test-case" → TEST_CASE), which
     * stays when an instance renames its types; else from its name, as before ("Key Result" →
     * KEY_RESULT). Null with neither.
     */
    @Nullable
    public static String issueTypeOf(@Nullable String iconName, @Nullable String typeName) {
        String prefix = "work-item-";
        if (iconName != null && iconName.startsWith(prefix)) {
            String fromIcon = enumName(iconName.substring(prefix.length()));
            if ("KEYRESULT".equals(fromIcon)) fromIcon = "KEY_RESULT";
            if (ISSUE_TYPES.contains(fromIcon)) return fromIcon;
        }
        if (typeName == null || typeName.trim().isEmpty()) return null;
        return enumName(typeName);
    }

    private static String enumName(String name) {
        return name.trim().toUpperCase(Locale.US).replace(' ', '_').replace('-', '_');
    }
}
