package com.gl4a.gitlab.model;

import com.squareup.moshi.Json;

public class GitLabTodo {
    @Json(name = "id") public long id;
    @Json(name = "project") public GitLabProject project;
    @Json(name = "group") public GitLabGroup group;
    @Json(name = "author") public GitLabUser author;
    @Json(name = "action_name") public String actionName;
    @Json(name = "target_type") public String targetType;
    // Issue or MR. Null for commit to-dos, whose target is a commit (string SHA id); those
    // are split out by ServiceFactory's GitLabTodo adapter into commitSha/commitTitle (#166).
    @Json(name = "target") public GitLabIssue target;
    @Json(name = "target_url") public String targetUrl;
    @Json(name = "body") public String body;
    @Json(name = "state") public String state;
    @Json(name = "created_at") public String createdAt;
    public transient String commitSha;
    public transient String commitTitle;

    public static final String TYPE_COMMIT = "Commit";

    public long id() { return id; }
    public String title() {
        if (target != null && target.title != null) return target.title;
        if (commitTitle != null) return commitTitle;
        // To-dos without a target, e.g. GitLab's own "duo_core_access_granted": GitLab's text
        // for it, else the action in words, never the raw action name (#212)
        if (body != null && !body.trim().isEmpty()) return body.trim();
        return actionName != null ? humanize(actionName) : "";
    }

    /** "duo_core_access_granted" → "Duo core access granted". */
    public static String humanize(String actionName) {
        return com.gl4a.utils.TodoActions.humanize(actionName);
    }
    public GitLabIssue targetIssue() { return target; }
    public String url() { return targetUrl; }
    public String type() { return targetType; }
    public String reason() { return actionName; }
    public boolean isCommit() { return TYPE_COMMIT.equals(targetType); }
    /**
     * The target's reference as GitLab writes it ("#12", "!3", "&5"), from what GitLab sends
     * with the to-do; built from the type and number only when GitLab sent none (#312).
     * Empty without a numbered target.
     */
    public String reference() {
        if (target == null || target.iid <= 0) return "";
        if (target.references != null && target.references.shortRef != null
                && !target.references.shortRef.isEmpty()) {
            return target.references.shortRef;
        }
        String prefix = com.gl4a.utils.TargetTypes.referencePrefix(
                isEpic() ? com.gl4a.utils.TargetTypes.EPIC : targetType);
        return prefix + target.iid;
    }

    /**
     * About an epic (#312): GitLab names it "Epic", or, as a group's work item, links it under
     * /groups/…/-/epics/ or /-/work_items/.
     */
    public boolean isEpic() {
        if ("Epic".equals(targetType)) return true;
        // A work item whose type GitLab gives as "EPIC" (#377)
        if (target != null && com.gl4a.utils.WorkItemFeatures.isEpicType(target.type)) {
            return true;
        }
        String url = target != null && target.webUrl != null ? target.webUrl : targetUrl;
        return url != null && url.contains("/groups/")
                && (url.contains("/-/epics/") || url.contains("/-/work_items/"));
    }

    /**
     * What the to-do is about in words, the same in the To-dos list and its notifications
     * (#377): GitLab's work item type of the target ("Task", "Incident"), else its target_type
     * ("Merge request", "Alert"); null without either.
     */
    public String typeLabel() {
        return com.gl4a.utils.TargetTypes.label(targetType,
                target != null ? target.type : null, isEpic());
    }

    /**
     * The target as the action line names it: "Issue #34", "Merge request !3", "Commit
     * 1a2b3c4d"; null without a numbered target (a project, a key…).
     */
    public String targetText() {
        String label = typeLabel();
        if (label == null) return null;
        String ref = isCommit() ? shortSha() : reference();
        return ref == null || ref.isEmpty() ? null : label + " " + ref;
    }

    private String shortSha() {
        return commitSha != null ? commitSha.substring(0, Math.min(8, commitSha.length())) : null;
    }

    /** "#34", "!3", or a commit's short SHA; null without a number. */
    private String number() {
        if (isCommit()) return shortSha();
        String ref = target != null && target.iid > 0 ? reference() : null;
        return ref == null || ref.isEmpty() ? null : ref;
    }

    /**
     * The target as the To-dos list names it in its line: "Issue #34", "MR !3", "Commit
     * 1a2b3c4d" as 1.6.6, and "Task #7" where 1.6.6 said "Issue #7"; "" without a numbered
     * target (TodoActions.listLabel).
     */
    public String listTargetText() {
        String label = com.gl4a.utils.TodoActions.listLabel(targetType,
                target != null ? target.type : null, isEpic());
        String number = number();
        return label == null || label.isEmpty() || number == null ? "" : label + " " + number;
    }

    /**
     * The To-dos list's line, without the author (#377, TodoActions.listText): 1.6.6's wording
     * for the actions it handled ("mentioned you in Issue #34", "requested your review on MR
     * !3"), GitLab's for the others ("approved your merge request !3").
     */
    public String listLine(boolean byYou) {
        String label = com.gl4a.utils.TodoActions.listLabel(targetType,
                target != null ? target.type : null, isEpic());
        return com.gl4a.utils.TodoActions.listText(actionName, byYou, label, number(),
                place(), placeKind());
    }

    /**
     * The to-do's system notification line (#377, TodoActions.notificationLine): 1.6.6's for
     * the actions it handled ("Jay mentioned you in #34", "Jay mentioned you in commit
     * 1a2b3c4d Title"), GitLab's for the others.
     */
    public String notificationLine(String authorName, boolean byYou) {
        boolean commit = isCommit() && commitSha != null;
        return com.gl4a.utils.TodoActions.notificationLine(actionName, authorName, byYou,
                commit ? shortSha() : null, commit ? commitTitle : null, target != null,
                targetText(), commit ? shortSha() : reference(), place(), placeKind());
    }

    /** The type a collapsed notification names, as 1.6.6 (TodoActions). */
    public String notificationTypeLabel() {
        return com.gl4a.utils.TodoActions.notificationTypeLabel(targetType,
                target != null ? target.type : null);
    }

    /** The project or group GitLab's sentence names (access requests, Duo flows). */
    private String place() {
        if (com.gl4a.utils.TodoActions.isAccessRequest(actionName)) {
            if (com.gl4a.utils.TargetTypes.isNamespace(targetType) && group != null) {
                return group.name;
            }
            return project != null ? project.name : null;
        }
        if (project == null) return null;
        return project.nameWithNamespace != null ? project.nameWithNamespace : project.name;
    }

    private String placeKind() {
        if (!com.gl4a.utils.TodoActions.isAccessRequest(actionName)) return null;
        if (com.gl4a.utils.TargetTypes.isNamespace(targetType) && group != null) return "group";
        return project != null ? "project" : null;
    }

    public boolean isUnread() { return "pending".equals(state); }
    public GitLabProject repository() { return project; }

}
