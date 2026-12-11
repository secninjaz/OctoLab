package com.gl4a.resolver;

import java.util.List;

/**
 * Where a GitLab /dashboard/... link opens. GitLab web's dashboard issues and merge requests
 * are the signed-in user's (its "Your work" Issues, linked as /dashboard/work_items?
 * assignee_username=me, /dashboard/issues redirecting there, and Merge requests, with its
 * /merged and /search pages), as the app's My issues and My merge requests; the rest of the
 * dashboard (activity, projects, groups, to-dos…) opens the news feed, as before. Plain Java,
 * so it's tested on its own (LinkParserTest).
 */
public final class DashboardLinks {
    public static final int NEWS_FEED = 0;
    public static final int MY_ISSUES = 1;
    public static final int MY_MERGE_REQUESTS = 2;

    private DashboardLinks() {
    }

    /** The screen for the link's path segments, ["dashboard", …]. */
    public static int screen(List<String> parts) {
        if (parts.size() < 2 || !"dashboard".equals(parts.get(0))) return NEWS_FEED;
        switch (parts.get(1)) {
            case "issues":
            case "work_items":
                return parts.size() == 2 ? MY_ISSUES : NEWS_FEED;
            case "merge_requests":
                // Also its /search, /merged and /following pages
                return parts.size() <= 3 ? MY_MERGE_REQUESTS : NEWS_FEED;
            default:
                return NEWS_FEED;
        }
    }

    /**
     * The query the list is opened with (ListLinkParams): the link's, with GitLab's Merged
     * page (/dashboard/merge_requests/merged) as state=merged; null when there's none.
     */
    public static String listQuery(List<String> parts, String encodedQuery) {
        String query = encodedQuery == null || encodedQuery.isEmpty() ? null : encodedQuery;
        if (screen(parts) == MY_MERGE_REQUESTS && parts.size() == 3
                && "merged".equals(parts.get(2))
                && ListLinkParams.parse(query).state == null) {
            return query == null ? "state=merged" : "state=merged&" + query;
        }
        return query;
    }
}
