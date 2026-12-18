package com.gl4a.utils;

import androidx.annotation.DrawableRes;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabEvent;

/**
 * THE type icons on the feed rows' badges (#288): what a to-do, participating comment or
 * Your Activity event is about, from what GitLab sends with it. 0 when it isn't one of these
 * (e.g. joined a project): no badge.
 */
public final class FeedTypeIcons {
    private FeedTypeIcons() {
    }

    /** A to-do's: an epic's also when GitLab sends it as a work item (#312). */
    @DrawableRes
    public static int forTodo(com.gl4a.gitlab.model.GitLabTodo todo) {
        return forTarget(todo.isEpic() ? "Epic" : todo.type());
    }

    /** A to-do's or participating comment's target_type. */
    @DrawableRes
    public static int forTarget(String targetType) {
        if (targetType == null) return 0;
        return switch (targetType) {
            // With a margin as the other icons have (#288)
            // An issue sent as a work item too (#376)
            case TargetTypes.ISSUE, TargetTypes.WORK_ITEM -> R.drawable.feed_badge_issue;
            case TargetTypes.MERGE_REQUEST -> R.drawable.pull_request;
            case TargetTypes.EPIC -> R.drawable.epic;
            case TargetTypes.COMMIT -> R.drawable.commit;
            case "Release" -> R.drawable.release;
            case "Discussion" -> R.drawable.comments;
            // GitLab's own icons for these (gitlab-svgs): its To-do List's for designs and
            // alerts, its wiki's and its security pages' (#377)
            case TargetTypes.DESIGN -> R.drawable.feed_badge_design;
            case TargetTypes.ALERT -> R.drawable.feed_badge_alert;
            case TargetTypes.PROJECT -> R.drawable.feed_badge_project;
            case TargetTypes.WIKI_PAGE -> R.drawable.feed_badge_wiki;
            case TargetTypes.VULNERABILITY -> R.drawable.feed_badge_vulnerability;
            default -> 0;
        };
    }

    /** An event: a push, a branch or tag created or deleted, or its target_type. */
    @DrawableRes
    public static int forEvent(GitLabEvent event) {
        if (event.pushData != null) {
            if ("tag".equalsIgnoreCase(event.pushData.refType)) return R.drawable.tag;
            String action = event.pushData.action;
            // GitLab sends "removed" for a deleted branch (#377)
            return EventActions.isRefCreated(action) || EventActions.isRefRemoved(action)
                    ? R.drawable.branch : R.drawable.commit;
        }
        if (event.targetType == null) return 0;
        // Any kind of comment, a line of a diff's too (#377)
        if (TargetTypes.isNote(event.targetType)) return R.drawable.comments;
        if (TargetTypes.isMilestone(event.targetType)) return R.drawable.milestone;
        return forTarget(event.targetType);
    }
}
