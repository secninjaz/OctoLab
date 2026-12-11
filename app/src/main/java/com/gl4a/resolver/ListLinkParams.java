package com.gl4a.resolver;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * THE one reading of a GitLab list link's query (…/-/merge_requests?state=merged&sort=
 * created_date, …/-/issues?label_name[]=bug, …/-/milestones?state=closed), for every list the
 * app opens from a link: its state tab, sort and the filters the app's side panel has (label,
 * milestone, assignee) and its search. GitLab web's own values (its work items and merge
 * request lists' urlSortParams and filter URL params, and the Rails milestones page's), so
 * a link opens the list as GitLab shows it. Anything the app can't show (other sorts, author,
 * reviewer, reaction, draft, branch filters, "not"/"or" operators, more than one label or
 * assignee…) is left out and the list still opens. The home screen's My issues and My merge
 * requests take a dashboard link's state and, from its own-username filter, their tab
 * (myScope). Plain Java, so it's tested on its own (ListLinkParamsTest).
 */
public final class ListLinkParams {
    /** The link's query, raw (Uri.getEncodedQuery), passed to the list in its intent. */
    public static final String EXTRA_QUERY = "list_link_query";

    public static final String STATE_OPENED = "opened";
    public static final String STATE_CLOSED = "closed";
    public static final String STATE_MERGED = "merged";
    public static final String STATE_ALL = "all";

    /** The app's sort modes (IssueListFragment.SortDrawerHelper's) and orders. */
    public static final String SORT_CREATED = "created_at";
    public static final String SORT_UPDATED = "updated_at";
    public static final String SORT_POPULARITY = "popularity";
    public static final String ORDER_ASC = "asc";
    public static final String ORDER_DESC = "desc";

    /** The My issues / My merge requests tabs' scopes (IssueListFactory's). */
    public static final String SCOPE_ASSIGNED = "assigned_to_me";
    public static final String SCOPE_CREATED = "created_by_me";
    public static final String SCOPE_REVIEWS = "reviews_for_me";

    /** The milestone list's sorts, GitLab's milestones page's values (as the app's list). */
    private static final String[] MILESTONE_SORTS = {
        "due_date_asc", "due_date_desc", "start_date_asc", "start_date_desc",
        "name_asc", "name_desc"
    };

    /** opened, closed, merged or all; null when the link has none (or another). */
    public final String state;
    /** The app's sort mode (created_at, updated_at, popularity) and order; null if none. */
    public final String sortMode;
    public final String sortOrder;
    /** The milestone list's sort (due_date_asc…), null if the link's isn't one of them. */
    public final String milestoneSort;
    /** As the list's filters: null for "Any" (no filter), "" for "None", else the value. */
    public final String label;
    public final String milestone;
    /** A username; "" for "None" (assignee_id=None). */
    public final String assignee;
    /** The search text (search, or the milestones page's search_title); null if none. */
    public final String search;
    /** One author's / reviewer's username, for the My lists' tab only (myScope); else null. */
    private final String author;
    private final String reviewer;
    /** The API's / older dashboard's scope (assigned_to_me, created_by_me…); null if none. */
    private final String scope;

    private ListLinkParams(Map<String, List<String>> q) {
        state = state(first(q, "state"));
        String[] sort = sort(first(q, "sort"));
        sortMode = sort != null ? sort[0] : null;
        sortOrder = sort != null ? sort[1] : null;
        milestoneSort = milestoneSort(first(q, "sort"));
        label = label(q);
        milestone = milestone(first(q, "milestone_title"), q.containsKey("milestone_title")
                && q.get("milestone_title").size() > 1);
        assignee = assignee(q);
        String text = blankToNull(first(q, "search"));
        search = text != null ? text : blankToNull(first(q, "search_title"));
        author = person(q, "author_username");
        reviewer = person(q, "reviewer_username");
        scope = blankToNull(first(q, "scope"));
    }

    /** The link's query as the list takes it; an empty one (nothing applied) for none. */
    public static ListLinkParams parse(String encodedQuery) {
        return new ListLinkParams(decode(encodedQuery));
    }

    /** Whether the link applies a filter (label, milestone or assignee). */
    public boolean hasFilter() {
        return label != null || milestone != null || assignee != null;
    }

    /**
     * The My issues / My merge requests tab (its scope) for a dashboard link
     * (/dashboard/merge_requests/search?reviewer_username=me, /dashboard/work_items?
     * assignee_username[]=me): the one the link's filter on the signed-in user's own
     * {@code username} is, assigned (assignee), created (author) or, for merge requests,
     * reviews (reviewer); or its scope. Null when it has none, filters on someone else, or on
     * more than one of them (no tab shows that), and the screen opens as before.
     */
    public String myScope(String username, boolean mergeRequests) {
        if (scope != null) {
            switch (scope.toLowerCase(Locale.ROOT)) {
                case SCOPE_ASSIGNED:
                    return SCOPE_ASSIGNED;
                case SCOPE_CREATED:
                    return SCOPE_CREATED;
                case SCOPE_REVIEWS:
                    return mergeRequests ? SCOPE_REVIEWS : null;
                default:
                    return null;
            }
        }
        if (username == null || username.isEmpty()) return null;
        String found = null;
        int people = 0;
        if (assignee != null) {
            people++;
            if (username.equalsIgnoreCase(assignee)) found = SCOPE_ASSIGNED;
        }
        if (author != null) {
            people++;
            if (username.equalsIgnoreCase(author)) found = SCOPE_CREATED;
        }
        if (reviewer != null) {
            people++;
            if (mergeRequests && username.equalsIgnoreCase(reviewer)) found = SCOPE_REVIEWS;
        }
        return people == 1 ? found : null;
    }

    /**
     * The tab for the link's state among the list's tabs' states, in their order (e.g.
     * opened, closed, merged); -1 when it has none or the list has no such tab (an issue
     * list's "all"), and the list opens on its first tab as before.
     */
    public int tabIndex(String... tabStates) {
        if (state == null) return -1;
        for (int i = 0; i < tabStates.length; i++) {
            if (state.equals(tabStates[i])) return i;
        }
        return -1;
    }

    // --- GitLab's values → the app's

    private static String state(String value) {
        if (value == null) return null;
        switch (value.toLowerCase(Locale.ROOT)) {
            case "opened":
            case "open":
                return STATE_OPENED;
            case "closed":
                return STATE_CLOSED;
            case "merged":
                return STATE_MERGED;
            case "all":
                return STATE_ALL;
            default:
                return null;
        }
    }

    /**
     * GitLab web's sort (its urlSortParams, older Rails values and the GraphQL names it also
     * reads, e.g. CREATED_DESC) as the app's sort: Newest, Oldest, Most / Least recently
     * updated, and GitLab's popularity, which the app's "Most / Least commented" ask for.
     */
    private static String[] sort(String value) {
        if (value == null) return null;
        switch (value.toLowerCase(Locale.ROOT)) {
            case "created_date":
            case "created_desc":
            case "created_at_desc":
            case "id_desc":
                return new String[] { SORT_CREATED, ORDER_DESC };
            case "created_asc":
            case "created_at_asc":
            case "id_asc":
                return new String[] { SORT_CREATED, ORDER_ASC };
            case "updated_desc":
            case "updated_at_desc":
                return new String[] { SORT_UPDATED, ORDER_DESC };
            case "updated_asc":
            case "updated_at_asc":
                return new String[] { SORT_UPDATED, ORDER_ASC };
            case "popularity":
            case "popularity_desc":
            case "upvotes_desc":
                return new String[] { SORT_POPULARITY, ORDER_DESC };
            case "popularity_asc":
                return new String[] { SORT_POPULARITY, ORDER_ASC };
            default:
                return null;
        }
    }

    private static String milestoneSort(String value) {
        if (value == null) return null;
        String lower = value.toLowerCase(Locale.ROOT);
        for (String sort : MILESTONE_SORTS) {
            if (sort.equals(lower)) return sort;
        }
        return null;
    }

    /** label_name[] (or label_name), one label; None as "No label"; Any or several: none. */
    private static String label(Map<String, List<String>> q) {
        List<String> values = new ArrayList<>();
        addAll(values, q.get("label_name[]"));
        addAll(values, q.get("label_name"));
        if (values.size() != 1) return null;
        String value = values.get(0);
        if (isNone(value) || "no label".equalsIgnoreCase(value)) return "";
        if (isAny(value)) return null;
        return value;
    }

    /** One milestone; None as "No milestone"; Any, Upcoming and Started: none here. */
    private static String milestone(String value, boolean several) {
        if (several || blankToNull(value) == null) return null;
        if (isNone(value) || "no milestone".equalsIgnoreCase(value)) return "";
        switch (value.toLowerCase(Locale.ROOT)) {
            case "any":
            case "any milestone":
            case "upcoming":
            case "#upcoming":
            case "started":
            case "#started":
                return null;
        }
        return value;
    }

    /** assignee_username[] (or assignee_username), one person; assignee_id=None: "None". */
    private static String assignee(Map<String, List<String>> q) {
        List<String> values = new ArrayList<>();
        addAll(values, q.get("assignee_username[]"));
        addAll(values, q.get("assignee_username"));
        String id = first(q, "assignee_id");
        if (values.isEmpty()) {
            return id != null && isNone(id) ? "" : null;
        }
        if (values.size() != 1 || id != null) return null;
        String value = values.get(0);
        if (isNone(value)) return "";
        if (isAny(value)) return null;
        // As GitLab writes it in a link, with or without "@"
        return value.startsWith("@") ? blankToNull(value.substring(1)) : value;
    }

    /** One person's username (key or key[]), without "@"; null for none, Any, None, several. */
    private static String person(Map<String, List<String>> q, String key) {
        List<String> values = new ArrayList<>();
        addAll(values, q.get(key + "[]"));
        addAll(values, q.get(key));
        if (values.size() != 1) return null;
        String value = values.get(0);
        if (isNone(value) || isAny(value)) return null;
        return value.startsWith("@") ? blankToNull(value.substring(1)) : value;
    }

    private static boolean isNone(String value) {
        return "none".equalsIgnoreCase(value);
    }

    private static boolean isAny(String value) {
        return "any".equalsIgnoreCase(value);
    }

    // --- The query

    private static Map<String, List<String>> decode(String encodedQuery) {
        Map<String, List<String>> q = new LinkedHashMap<>();
        if (encodedQuery == null || encodedQuery.isEmpty()) return q;
        for (String pair : encodedQuery.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = urlDecode(eq >= 0 ? pair.substring(0, eq) : pair);
            String value = urlDecode(eq >= 0 ? pair.substring(eq + 1) : "");
            if (key == null || value == null || key.isEmpty()) continue;
            List<String> values = q.get(key);
            if (values == null) {
                values = new ArrayList<>();
                q.put(key, values);
            }
            values.add(value);
        }
        return q;
    }

    /** A query part as GitLab's form encoding writes it ("+" is a space); null if malformed. */
    private static String urlDecode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return null;
        }
    }

    private static String first(Map<String, List<String>> q, String key) {
        List<String> values = q.get(key);
        return values != null && !values.isEmpty() ? values.get(0) : null;
    }

    private static void addAll(List<String> into, List<String> values) {
        if (values == null) return;
        for (String value : values) {
            if (blankToNull(value) != null) into.add(value);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value;
    }
}
