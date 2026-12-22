package com.gl4a.utils;

import androidx.annotation.Nullable;

/**
 * THE reading of the target_type / noteable_type GitLab sends with events, to-dos and
 * comments (#376, #377). Newer GitLab sends an issue as "WorkItem" in activity (and in some
 * to-dos, until its target_type cleanup), without saying which work item type it is; it is the
 * same project item as an "Issue" and opens at the same address. Every screen asks here instead
 * of comparing with GitLab's names itself.
 *
 * GitLab's full lists (#377): events (app/models/event.rb TARGET_TYPES): Issue, WorkItem,
 * Milestone, MergeRequest, Note (and its kinds DiscussionNote, DiffNote, LegacyDiffNote),
 * Project (newer GitLab; null on older for project actions), Snippet, User, WikiPage::Meta,
 * DesignManagement::Design. To-dos (doc/api/todos.md) add Commit, Epic, AlertManagement::Alert,
 * Namespace, Vulnerability, Key, ComplianceManagement::Projects::ComplianceViolation and
 * Ai::DuoWorkflows::Workflow.
 */
public final class TargetTypes {
    public static final String ISSUE = "Issue";
    public static final String WORK_ITEM = "WorkItem";
    public static final String MERGE_REQUEST = "MergeRequest";
    public static final String SNIPPET = "Snippet";
    public static final String MILESTONE = "Milestone";
    public static final String PROJECT = "Project";
    public static final String EPIC = "Epic";
    public static final String COMMIT = "Commit";
    public static final String NOTE = "Note";
    public static final String DISCUSSION_NOTE = "DiscussionNote";
    public static final String DIFF_NOTE = "DiffNote";
    public static final String LEGACY_DIFF_NOTE = "LegacyDiffNote";
    public static final String DESIGN = "DesignManagement::Design";
    public static final String WIKI_PAGE = "WikiPage::Meta";
    public static final String ALERT = "AlertManagement::Alert";
    public static final String NAMESPACE = "Namespace";
    /** GraphQL's to-do targetType for what REST sends as "WorkItem" (#377). */
    public static final String GRAPHQL_WORK_ITEM = "WORKITEM";
    public static final String VULNERABILITY = "Vulnerability";

    private TargetTypes() {
    }

    /** An issue, as GitLab names it either way: "Issue" or "WorkItem". */
    public static boolean isIssue(@Nullable String type) {
        return ISSUE.equals(type) || WORK_ITEM.equals(type);
    }

    /** Sent as a work item, so GitLab didn't say whether it is an issue, task, incident... */
    public static boolean isWorkItem(@Nullable String type) {
        return WORK_ITEM.equals(type);
    }

    /** {@link #isWorkItem} for a to-do's targetType as GitLab's GraphQL says it (#377). */
    public static boolean isGraphQlWorkItem(@Nullable Object type) {
        return GRAPHQL_WORK_ITEM.equals(type);
    }

    public static boolean isMergeRequest(@Nullable String type) {
        return MERGE_REQUEST.equals(type);
    }

    /** A comment of any kind GitLab stores: on a line of a diff too (DiffNote) (#377). */
    public static boolean isNote(@Nullable String type) {
        return NOTE.equals(type) || DISCUSSION_NOTE.equals(type) || DIFF_NOTE.equals(type)
                || LEGACY_DIFF_NOTE.equals(type);
    }

    public static boolean isMilestone(@Nullable String type) {
        return MILESTONE.equals(type);
    }

    /** A project itself: created, imported, joined, left... (newer GitLab names it) (#377). */
    public static boolean isProject(@Nullable String type) {
        return PROJECT.equals(type);
    }

    public static boolean isSnippet(@Nullable String type) {
        return SNIPPET.equals(type) || "ProjectSnippet".equals(type)
                || "PersonalSnippet".equals(type);
    }

    public static boolean isEpic(@Nullable String type) {
        return EPIC.equals(type);
    }

    public static boolean isDesign(@Nullable String type) {
        return DESIGN.equals(type);
    }

    public static boolean isWikiPage(@Nullable String type) {
        return WIKI_PAGE.equals(type);
    }

    public static boolean isAlert(@Nullable String type) {
        return ALERT.equals(type);
    }

    public static boolean isVulnerability(@Nullable String type) {
        return VULNERABILITY.equals(type);
    }

    public static boolean isCommit(@Nullable String type) {
        return COMMIT.equals(type);
    }

    /** A group, as a to-do's target (a request to join it) (#377). */
    public static boolean isNamespace(@Nullable String type) {
        return NAMESPACE.equals(type);
    }

    /**
     * What GitLab web calls the type in its activity, lower case: "issue", "merge request",
     * "design", "wiki page" (EventPresenter#target_type_name); any other in readable words
     * ("ComplianceManagement::Projects::ComplianceViolation" → "compliance violation"); "" for
     * none.
     */
    public static String noun(@Nullable String type) {
        if (type == null || type.isEmpty()) return "";
        if (isIssue(type)) return "issue";
        if (isMergeRequest(type)) return "merge request";
        if (isNote(type)) return "comment";
        if (isSnippet(type)) return "snippet";
        if (isDesign(type)) return "design";
        if (isWikiPage(type)) return "wiki page";
        if (isAlert(type)) return "alert";
        return words(type);
    }

    /**
     * How GitLab writes a reference to an item of this type before its number: "!" for a merge
     * request, "&" for an epic, none for a design or wiki page (their iid isn't what GitLab
     * shows), "#" for issues, work items and anything else.
     */
    @Nullable
    public static String referencePrefix(@Nullable String type) {
        if (isMergeRequest(type)) return "!";
        if (isEpic(type)) return "&";
        if (isDesign(type) || isWikiPage(type)) return null;
        return "#";
    }

    /** A merge request's reference as GitLab writes it: "!12". */
    public static String mergeRequestReference(long iid) {
        return referencePrefix(MERGE_REQUEST) + iid;
    }

    /** "AlertManagement::Alert" → "alert", "KeyResult" → "key result": the last part, in words. */
    static String words(String type) {
        String last = type.substring(type.lastIndexOf(':') + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < last.length(); i++) {
            char c = last.charAt(i);
            if (c == '_') {
                sb.append(' ');
                continue;
            }
            if (Character.isUpperCase(c) && i > 0 && sb.length() > 0
                    && sb.charAt(sb.length() - 1) != ' ') {
                sb.append(' ');
            }
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    /**
     * THE name of a to-do's target in words (#377), for the To-dos list and its notifications
     * alike: GitLab's work item type when it gives one with the target ("TASK" → "Task",
     * "KEY_RESULT" → "Key result"), else its target_type ("MergeRequest" → "Merge request",
     * "AlertManagement::Alert" → "Alert"); a type GitLab adds later in words. Null without
     * either.
     *
     * @param workItemType the target's "type", as GitLab sends it with an issue or work item
     * @param epic         whether the to-do is about an epic, however GitLab names it
     */
    @Nullable
    public static String label(@Nullable String targetType, @Nullable String workItemType,
            boolean epic) {
        if (epic) return "Epic";
        if (workItemType != null && !workItemType.trim().isEmpty()) {
            return sentenceCase(workItemType.trim().replace('_', ' '));
        }
        if (targetType == null || targetType.trim().isEmpty()) return null;
        switch (targetType) {
            case ISSUE:
            case WORK_ITEM:
                return "Issue";
            case MERGE_REQUEST:
                return "Merge request";
            case SNIPPET:
                return "Snippet";
            case "Commit":
                return "Commit";
            case "Epic":
                return "Epic";
            case "AlertManagement::Alert":
                return "Alert";
            case "DesignManagement::Design":
                return "Design";
            case "WikiPage::Meta":
                return "Wiki page";
            case "Namespace":
                return "Group";
            case "Key":
                return "SSH key";
            default:
                // "Project", "Vulnerability", "User", "…::ComplianceViolation",
                // "Ai::DuoWorkflows::Workflow" → its last part in words
                String name = targetType.substring(targetType.lastIndexOf(':') + 1);
                return sentenceCase(name.replaceAll("([a-z])([A-Z])", "$1 $2"));
        }
    }

    /** "KEY RESULT" / "Compliance Violation" → "Key result" / "Compliance violation". */
    private static String sentenceCase(String words) {
        String lower = words.toLowerCase(java.util.Locale.ROOT);
        return lower.isEmpty() ? lower : Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    /**
     * The item's address below its project's ("/-/issues/96"), as GitLab web links it; null
     * for a type without one here.
     */
    @Nullable
    public static String projectPath(@Nullable String type, long iid) {
        if (type == null || iid <= 0) return null;
        if (isIssue(type)) return "/-/issues/" + iid;
        if (isMergeRequest(type)) return "/-/merge_requests/" + iid;
        if (SNIPPET.equals(type)) return "/-/snippets/" + iid;
        return null;
    }
}
