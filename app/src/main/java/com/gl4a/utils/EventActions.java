package com.gl4a.utils;

import androidx.annotation.Nullable;

/**
 * THE reading of the action_name GitLab sends with an activity event (#377). Every screen asks
 * here instead of comparing with GitLab's words itself.
 *
 * GitLab's full list (app/models/event.rb #action_name, master and older): "pushed to",
 * "pushed new", "deleted" (pushes, with push_data); "opened" (an issue, merge request or
 * milestone created or updated); "created" (a project or wiki page); "imported" (a project);
 * "added", "updated", "removed" (designs); "updated" (wiki pages); "closed"; "reopened";
 * "accepted" (a merge; "merged" kept as well); "approved"; "commented on" ("commented" kept as
 * well); "joined"; "left"; "removed due to membership expiration from" ("expired" kept as well);
 * "destroyed"; "transferred". Anything else reads as GitLab sends it, in sentence case.
 */
public final class EventActions {

    public enum Kind {
        OPENED, CREATED, IMPORTED, UPDATED, CLOSED, REOPENED, MERGED, APPROVED, COMMENTED,
        PUSHED, JOINED, LEFT, EXPIRED, DESTROYED, TRANSFERRED, OTHER
    }

    private EventActions() {
    }

    public static Kind kind(@Nullable String action) {
        if (action == null) return Kind.OTHER;
        switch (action) {
            case "opened": return Kind.OPENED;
            case "created":
            case "added": return Kind.CREATED;
            case "imported": return Kind.IMPORTED;
            case "updated": return Kind.UPDATED;
            case "closed": return Kind.CLOSED;
            case "reopened": return Kind.REOPENED;
            case "accepted":
            case "merged": return Kind.MERGED;
            case "approved": return Kind.APPROVED;
            case "commented on":
            case "commented": return Kind.COMMENTED;
            case "pushed to":
            case "pushed new":
            case "pushed": return Kind.PUSHED;
            case "joined": return Kind.JOINED;
            case "left": return Kind.LEFT;
            case "removed due to membership expiration from":
            case "expired": return Kind.EXPIRED;
            case "destroyed":
            case "deleted":
            case "removed": return Kind.DESTROYED;
            case "transferred": return Kind.TRANSFERRED;
            default: return Kind.OTHER;
        }
    }

    public static boolean isMerged(@Nullable String action) {
        return kind(action) == Kind.MERGED;
    }

    public static boolean isDestroyed(@Nullable String action) {
        return kind(action) == Kind.DESTROYED;
    }

    /**
     * A push's push_data.action (GitLab's PushEventPayload): "created" a branch or tag (#377).
     */
    public static boolean isRefCreated(@Nullable String pushAction) {
        return "created".equals(pushAction);
    }

    /**
     * A push's push_data.action: "removed" a branch or tag, as GitLab sends it (its event's
     * action_name is "deleted", which is also kept) (#377).
     */
    public static boolean isRefRemoved(@Nullable String pushAction) {
        return "removed".equals(pushAction) || "deleted".equals(pushAction);
    }

    /** As GitLab sends it, readable: "pushed_to" or "commented on" → "Commented on"; "" for none. */
    public static String sentence(@Nullable String action) {
        if (action == null || action.trim().isEmpty()) return "";
        String spaced = action.replace('_', ' ').trim();
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
