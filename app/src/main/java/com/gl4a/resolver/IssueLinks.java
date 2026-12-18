package com.gl4a.resolver;

import com.gl4a.utils.WorkItemFeatures;

import java.util.List;

/**
 * Which issue a project's issue, work item or incident link opens (#377). Incidents are
 * issues: GitLab links one as /-/issues/incident/7 (also with its /timeline, /metrics or
 * /alerts tab) and lists them at /-/incidents, which opens the project's issue list here.
 * Plain Java, so it's tested on its own (LinkParserTest).
 */
public final class IssueLinks {
    private IssueLinks() {
    }

    /**
     * The part of the link naming the issue: its number ("7"), "new", or another word, which
     * opens in the browser; null for the list itself.
     *
     * @param parts     the link's path segments
     * @param dashIndex where the project's "-" is in them
     */
    public static String issueId(List<String> parts, int dashIndex) {
        int at = dashIndex + 2;
        String id = parts.size() > at ? parts.get(at) : null;
        if ("issues".equals(parts.get(dashIndex + 1)) && "incident".equals(id)) {
            // /-/issues/incident/7: the incident's number after it
            return parts.size() > at + 1 ? parts.get(at + 1) : id;
        }
        return id;
    }

    /** Where a group's work item that isn't an epic opens: its project's issue, or its page. */
    public static final class NotAnEpic {
        /** Its project's path ("group/project"), when it's a project's; null for the group's. */
        public final String projectPath;
        /** Its page on GitLab. */
        public final String webUrl;

        NotAnEpic(String projectPath, String webUrl) {
            this.projectPath = projectPath;
            this.webUrl = webUrl;
        }
    }

    /**
     * From GroupWorkItems.itemQuery's response (a group's /-/work_items/7 link opens the epic
     * screen, which asks it when the epic isn't found): the work item when GitLab says it is no epic
     * (e.g. a group's own issue, {"workItemType":{"name":"Issue","iconName":"work-item-issue"}});
     * null for an epic (by its iconName, or its name where GitLab gave no icon), or when
     * GitLab gave no work item.
     */
    @SuppressWarnings("unchecked")
    public static NotAnEpic notAnEpic(java.util.Map<String, Object> response) {
        Object node = response != null ? response.get("data") : null;
        for (String key : new String[] { "group", "workItem" }) {
            node = node instanceof java.util.Map ? ((java.util.Map<String, Object>) node).get(key)
                    : null;
        }
        if (!(node instanceof java.util.Map)) return null;
        java.util.Map<String, Object> item = (java.util.Map<String, Object>) node;
        Object type = item.get("workItemType");
        Object typeName = type instanceof java.util.Map
                ? ((java.util.Map<String, Object>) type).get("name") : null;
        Object iconName = type instanceof java.util.Map
                ? ((java.util.Map<String, Object>) type).get("iconName") : null;
        if (!(typeName instanceof String) && !(iconName instanceof String)) return null;
        // By GitLab's icon, which stays when an instance renames its types; by name without one
        if (WorkItemFeatures.isType(iconName instanceof String ? (String) iconName : null,
                typeName instanceof String ? (String) typeName : null,
                WorkItemFeatures.ICON_EPIC, "Epic")) {
            return null;
        }
        Object project = item.get("project");
        Object projectPath = project instanceof java.util.Map
                ? ((java.util.Map<String, Object>) project).get("fullPath") : null;
        Object webUrl = item.get("webUrl");
        if (!(projectPath instanceof String) && !(webUrl instanceof String)) return null;
        return new NotAnEpic(projectPath instanceof String ? (String) projectPath : null,
                webUrl instanceof String ? (String) webUrl : null);
    }
}
