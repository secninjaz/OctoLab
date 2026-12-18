package com.gl4a.utils;

/**
 * THE wording of a to-do's action (#377), for the To-dos list and the system notifications
 * alike: GitLab's own sentence for each action_name, from its To-Do List
 * (app/assets/javascripts/todos/components/todo_item_body.vue, actions as in
 * app/models/todo.rb and its EE additions), with the to-do's target named after it where the
 * app shows it in the same line ("mentioned you in Issue #34"). An action GitLab adds later
 * reads as its name in words. Plain Java, so it's tested on its own (TodoActionsTest).
 */
public final class TodoActions {
    // GitLab's action names (todo.rb, ee/todo.rb, todos/constants.js)
    public static final String ASSIGNED = "assigned";
    public static final String MENTIONED = "mentioned";
    public static final String BUILD_FAILED = "build_failed";
    public static final String MARKED = "marked";
    public static final String APPROVAL_REQUIRED = "approval_required";
    public static final String UNMERGEABLE = "unmergeable";
    public static final String DIRECTLY_ADDRESSED = "directly_addressed";
    public static final String MERGE_TRAIN_REMOVED = "merge_train_removed";
    public static final String REVIEW_REQUESTED = "review_requested";
    public static final String MEMBER_ACCESS_REQUESTED = "member_access_requested";
    public static final String REVIEW_SUBMITTED = "review_submitted";
    public static final String OKR_CHECKIN_REQUESTED = "okr_checkin_requested";
    public static final String ADDED_APPROVER = "added_approver";
    public static final String SSH_KEY_EXPIRED = "ssh_key_expired";
    public static final String SSH_KEY_EXPIRING_SOON = "ssh_key_expiring_soon";
    public static final String DUO_PRO_ACCESS_GRANTED = "duo_pro_access_granted";
    public static final String DUO_ENTERPRISE_ACCESS_GRANTED = "duo_enterprise_access_granted";
    public static final String DUO_CORE_ACCESS_GRANTED = "duo_core_access_granted";
    public static final String DUO_WORKFLOW_INPUT_REQUIRED = "duo_workflow_input_required";
    public static final String TRANSFER_FAILED = "transfer_failed";
    public static final String ORBIT_ACCESS_GRANTED = "orbit_access_granted";
    public static final String REVIEW_APPROVED = "review_approved";
    public static final String REVIEW_CHANGES_REQUESTED = "review_changes_requested";
    /** Not GitLab's: the app's own for a comment on a participated item (#267, #280). */
    public static final String COMMENTED = "commented";

    private TodoActions() {
    }

    /** Someone asked to join the to-do's project or group (#377). */
    public static boolean isAccessRequest(String action) {
        return MEMBER_ACCESS_REQUESTED.equals(action);
    }

    /**
     * Whether GitLab names who did it before the action ("Jay mentioned you"); not for what
     * GitLab itself reports ("The pipeline failed", "Your SSH key has expired").
     */
    public static boolean byAuthor(String action) {
        if (action == null) return true;
        switch (action) {
            case BUILD_FAILED:
            case MERGE_TRAIN_REMOVED:
            case UNMERGEABLE:
            case SSH_KEY_EXPIRED:
            case SSH_KEY_EXPIRING_SOON:
            case DUO_WORKFLOW_INPUT_REQUIRED:
            case TRANSFER_FAILED:
            case DUO_PRO_ACCESS_GRANTED:
            case DUO_ENTERPRISE_ACCESS_GRANTED:
            case DUO_CORE_ACCESS_GRANTED:
            case ORBIT_ACCESS_GRANTED:
                return false;
            default:
                return true;
        }
    }

    /**
     * GitLab's words for the action, with the target named where there is one.
     *
     * @param byYou     whether the to-do's author is the signed-in user ("mentioned yourself")
     * @param target    the target as the app names it, "Issue #34", "Merge request !3"; null
     *                  or empty without a numbered target
     * @param reference the target's reference alone, "!3", for GitLab's sentences that already
     *                  say what it is ("approved your merge request !3")
     * @param place     the project or group the to-do is about, by name, for GitLab's
     *                  sentences that name it (access requests, Duo flows); may be null
     * @param placeKind "project" or "group", as GitLab writes the access request's
     */
    public static String text(String action, boolean byYou, String target, String reference,
            String place, String placeKind) {
        boolean t = !isBlank(target);
        boolean r = !isBlank(reference);
        String a = action != null ? action : "";
        switch (a) {
            case ASSIGNED:
                if (byYou) return t ? "assigned " + target + " to yourself" : "assigned to yourself";
                return t ? "assigned you to " + target : "assigned you";
            case REVIEW_REQUESTED:
                String review = byYou ? "requested a review from yourself" : "requested a review";
                return t ? review + " on " + target : review;
            case MENTIONED:
            case DIRECTLY_ADDRESSED:
                String mentioned = byYou ? "mentioned yourself" : "mentioned you";
                return t ? mentioned + " in " + target : mentioned;
            case BUILD_FAILED:
                return t ? "The pipeline failed on " + target : "The pipeline failed";
            case MARKED:
                return t ? "added a to-do item for " + target : "added a to-do item";
            case APPROVAL_REQUIRED:
            case ADDED_APPROVER:
                return r ? "created merge request " + reference + ", which you can approve"
                        : "created a merge request you can approve";
            case UNMERGEABLE:
                return t ? "Could not merge " + target : "Could not merge";
            case MERGE_TRAIN_REMOVED:
                return t ? "Removed " + target + " from Merge Train" : "Removed from Merge Train";
            case MEMBER_ACCESS_REQUESTED:
                if (isBlank(place)) return "has requested access";
                return "has requested access to "
                        + (isBlank(placeKind) ? "" : placeKind + " ") + place;
            case REVIEW_SUBMITTED:
                return r ? "reviewed your merge request " + reference
                        : "reviewed your merge request";
            case REVIEW_APPROVED:
                return r ? "approved your merge request " + reference
                        : "approved your merge request";
            case REVIEW_CHANGES_REQUESTED:
                return r ? "requested changes to your merge request " + reference
                        : "requested changes to your merge request";
            case OKR_CHECKIN_REQUESTED:
                return t ? "requested an OKR update for " + target
                        : "requested an OKR update";
            case SSH_KEY_EXPIRED:
                return "Your SSH key has expired";
            case SSH_KEY_EXPIRING_SOON:
                return "Your SSH key is expiring soon";
            case DUO_PRO_ACCESS_GRANTED:
            case DUO_ENTERPRISE_ACCESS_GRANTED:
            case DUO_CORE_ACCESS_GRANTED:
                // GitLab's title for these; its body (the to-do's text) shows below it
                return "Getting started with GitLab Duo";
            case ORBIT_ACCESS_GRANTED:
                return "Set up GitLab Orbit";
            case DUO_WORKFLOW_INPUT_REQUIRED:
                return isBlank(place) ? "Approval needed to proceed with next step"
                        : "Approval needed to proceed with next step in " + place;
            case TRANSFER_FAILED:
                return t ? "Failed to transfer " + target : "Failed to transfer";
            case COMMENTED:
                return t ? "commented on " + target : "commented";
            default:
                // A newer action: its name in words ("some new action"), as before
                String words = a.isEmpty() ? "notified you" : a.replace('_', ' ').trim();
                return t ? words + " " + target : words;
        }
    }

    /**
     * The whole line: "Jay mentioned you in Issue #34", or GitLab's own report alone ("The
     * pipeline failed on Merge request !3"); without the author when {@code author} is empty.
     */
    public static String line(String action, String author, boolean byYou, String target,
            String reference, String place, String placeKind) {
        String text = text(action, byYou, target, reference, place, placeKind);
        if (!byAuthor(action) || isBlank(author)) return text;
        return author.trim() + " " + text;
    }

    /**
     * Whether the action is one 1.6.6 didn't word itself, so it reads in GitLab's words
     * ({@link #text}); the actions 1.6.6 handled (mentioned, assigned, review requested,
     * approval required, build failed, unmergeable, marked, merge train removed, the app's
     * commented) and any GitLab adds later keep 1.6.6's wording in the list
     * ({@link #listText}) and the notifications ({@link #notificationLine}) (#377).
     */
    public static boolean isNewSince166(String action) {
        if (action == null) return false;
        switch (action) {
            case MEMBER_ACCESS_REQUESTED:
            case REVIEW_SUBMITTED:
            case OKR_CHECKIN_REQUESTED:
            case ADDED_APPROVER:
            case SSH_KEY_EXPIRED:
            case SSH_KEY_EXPIRING_SOON:
            case DUO_PRO_ACCESS_GRANTED:
            case DUO_ENTERPRISE_ACCESS_GRANTED:
            case DUO_CORE_ACCESS_GRANTED:
            case DUO_WORKFLOW_INPUT_REQUIRED:
            case TRANSFER_FAILED:
            case ORBIT_ACCESS_GRANTED:
            case REVIEW_APPROVED:
            case REVIEW_CHANGES_REQUESTED:
                return true;
            default:
                return false;
        }
    }

    /**
     * The target's type as the To-dos list names it: "MR", "Commit" and "Epic" as 1.6.6 did;
     * the rest as {@link TargetTypes#label}, so a work item's own type ("Task #7", "Incident
     * #5"), where 1.6.6 said "Issue" for any issue or work item, and the types 1.6.6 left
     * unnamed (#377); null without any.
     */
    public static String listLabel(String targetType, String workItemType, boolean epic) {
        if (epic) return "Epic";
        if (TargetTypes.isMergeRequest(targetType)) return "MR";
        if (TargetTypes.isCommit(targetType)) return "Commit";
        return TargetTypes.label(targetType, workItemType, false);
    }

    /**
     * The To-dos list's line, without the author (who has their own line): 1.6.6's wording for
     * the actions it handled ("mentioned you in Issue #34", "requested your review on MR !3",
     * "Build failed on MR !3", "MR !3 cannot be merged", "marked Issue #3 as a to-do", "MR !3
     * was removed from the merge train"); GitLab's ({@link #text}) for the others.
     *
     * @param label     the type as the list names it ({@link #listLabel}); null or empty without
     * @param reference "#34", "!3", a commit's short SHA; null or empty without a number
     */
    public static String listText(String action, boolean byYou, String label, String reference,
            String place, String placeKind) {
        String l = label != null ? label : "";
        String number = isBlank(reference) ? "" : " " + reference;
        if (isNewSince166(action)) {
            String target = l.isEmpty() || number.isEmpty() ? null : l + number;
            return text(action, byYou, target, reference, place, placeKind);
        }
        String a = action != null ? action : "";
        String verb;
        switch (a) {
            case MENTIONED:
            case DIRECTLY_ADDRESSED: verb = "mentioned you in"; break;
            case ASSIGNED: verb = "assigned you to"; break;
            case REVIEW_REQUESTED: verb = "requested your review on"; break;
            // A participating comment (#267, #280); GitLab's to-dos have no such action
            case COMMENTED: verb = "commented on"; break;
            case APPROVAL_REQUIRED: verb = "requested your approval on"; break;
            case BUILD_FAILED:
                return ("Build failed on " + l + number).trim();
            case UNMERGEABLE:
                return (l + number + " cannot be merged").trim();
            case MARKED:
                return ("marked " + l + number + " as a to-do").trim();
            case MERGE_TRAIN_REMOVED:
                return (l + number + " was removed from the merge train").trim();
            default:
                verb = a.replace('_', ' ');
        }
        String target = l.isEmpty() ? "" : " " + l + number;
        return (verb + target).trim();
    }

    /**
     * A to-do's system notification line, 1.6.6's for the actions it handled ("Jay mentioned
     * you in #34", "Jay mentioned you in commit 1a2b3c4d Title", "Jay build failed in !3");
     * GitLab's ({@link #line}) for the others.
     *
     * @param author      who did it ("Someone" when GitLab names nobody, as 1.6.6)
     * @param commitSha   a commit to-do's short SHA, else null
     * @param commitTitle a commit to-do's title, else null
     * @param target      the target named for GitLab's wording ("Merge request !3"), or null
     * @param reference   "#34", "!3", "&5"; null or empty without a numbered target
     */
    public static String notificationLine(String action, String author, boolean byYou,
            String commitSha, String commitTitle, boolean hasTarget, String target,
            String reference, String place, String placeKind) {
        if (isNewSince166(action)) {
            return line(action, author, byYou, target, reference, place, placeKind);
        }
        String ref = "";
        if (!isBlank(commitSha)) {
            ref = " in commit " + commitSha;
            if (!isBlank(commitTitle)) ref += " " + commitTitle;
        } else if (hasTarget) {
            ref = " in " + (reference != null ? reference : "");
        }
        return author + " " + notificationVerb(action) + ref;
    }

    /** 1.6.6's verbs for its notifications (#377: kept as they were). */
    static String notificationVerb(String action) {
        if (action == null) return "notified you";
        switch (action) {
            case MENTIONED:
            case DIRECTLY_ADDRESSED: return "mentioned you";
            case ASSIGNED: return "assigned you";
            case REVIEW_REQUESTED: return "requested your review";
            case APPROVAL_REQUIRED: return "requested your approval";
            case BUILD_FAILED: return "build failed";
            case UNMERGEABLE: return "MR cannot be merged";
            case MARKED: return "marked as todo";
            case MERGE_TRAIN_REMOVED: return "removed from merge train";
            case COMMENTED: return "commented";
            default: return action.replace('_', ' ');
        }
    }

    /**
     * The type a collapsed notification names, as 1.6.6 did: the work item type GitLab gives
     * with the target ("TASK" → "Task"), else its target_type in words ("MergeRequest" →
     * "Merge request"); null without either.
     */
    public static String notificationTypeLabel(String targetType, String workItemType) {
        String raw = workItemType != null ? workItemType : targetType;
        if (raw == null || raw.isEmpty()) return null;
        String words = raw.indexOf('_') >= 0 || raw.equals(raw.toUpperCase(java.util.Locale.ROOT))
                ? raw.replace('_', ' ')
                : raw.replaceAll("([a-z])([A-Z])", "$1 $2");
        words = words.toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /** "duo_core_access_granted" → "Duo core access granted". */
    public static String humanize(String actionName) {
        String words = actionName.replace('_', ' ').trim();
        return words.isEmpty() ? words
                : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
