package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * THE reading of the state GitLab sends with an issue, work item or merge request (#377): REST
 * says "opened", "closed" or "merged", GraphQL's work items "OPEN" or "CLOSED". Every screen
 * asks here instead of comparing with GitLab's words itself.
 */
public final class ItemStates {
    public static final String OPENED = "opened";
    public static final String CLOSED = "closed";
    public static final String MERGED = "merged";
    /** GraphQL's IssuableState for an open work item. */
    public static final String GRAPHQL_OPEN = "OPEN";
    /** GraphQL's IssuableState for a closed work item. */
    public static final String GRAPHQL_CLOSED = "CLOSED";

    private ItemStates() {
    }

    /** A merged merge request, as REST says it. */
    public static boolean isMerged(@Nullable String state) {
        return MERGED.equals(state);
    }

    /**
     * The REST state an issue row shows for a state GitLab sent either way (a work item's OPEN
     * or CLOSED, a merge request's opened, closed or merged): closed, merged, else opened.
     */
    public static String forRow(@Nullable Object state) {
        if (GRAPHQL_CLOSED.equals(state) || CLOSED.equals(state)) return CLOSED;
        return MERGED.equals(state) ? MERGED : OPENED;
    }

    /**
     * A GraphQL state as REST says it: OPEN / CLOSED as opened / closed, any other in lower
     * case; null stays null.
     */
    @Nullable
    public static String fromGraphQl(@Nullable String state) {
        if (GRAPHQL_OPEN.equals(state)) return OPENED;
        if (GRAPHQL_CLOSED.equals(state)) return CLOSED;
        return state != null ? state.toLowerCase(Locale.US) : null;
    }
}
