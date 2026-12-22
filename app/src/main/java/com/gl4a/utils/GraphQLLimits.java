package com.gl4a.utils;

/**
 * THE sizes of GraphQL queries that ask for many things at once (#378): aliased fields
 * ({@code g0: group(…) g1: group(…) …}) and pages of a connection. GitLab refuses a query
 * whose complexity is over its limit as a whole, 250 signed in and 200 signed out, so a batch
 * too large for it got nothing at all, silently. Each batch is sized from what one alias
 * costs, measured on gitlab.com with {@code queryComplexity}, so it always fits, and is split
 * only where it would otherwise be refused. Plain Java, no Android.
 */
public final class GraphQLLimits {
    private GraphQLLimits() {
    }

    /** GitLab's limit for a signed-in request. */
    public static final int SIGNED_IN = 250;
    /**
     * GitLab's limit for a request without sign-in. The tightest use: the commit pages' query
     * (CommitPages.combinedQuery, 25 commits' statuses, tags and signatures) costs 191 of it
     * (216 of {@link #SIGNED_IN} with warnings), measured on gitlab.com on 19 Dec 2026, so a
     * field added there per commit must be re-measured (CommitPageQueryCostTest pins it).
     */
    public static final int SIGNED_OUT = 200;

    /** Whether the work on this thread is made as an account, so its requests are signed in. */
    public static boolean signedIn() {
        String login = AccountScope.current();
        return login != null && !AccountScope.isNone(login);
    }

    /** The limit for the work on this thread. */
    public static int limit() {
        return limit(signedIn());
    }

    public static int limit(boolean signedIn) {
        return signedIn ? SIGNED_IN : SIGNED_OUT;
    }

    /**
     * How many aliased fields costing {@code costEach} fit in one query after {@code base}
     * (the rest of the query), within the limit for the work on this thread; at least one.
     */
    public static int aliasesPerQuery(int costEach, int base) {
        return aliasesPerQuery(costEach, base, signedIn());
    }

    public static int aliasesPerQuery(int costEach, int base, boolean signedIn) {
        return Math.max(1, (limit(signedIn) - base) / costEach);
    }

    /**
     * Whether GitLab refused a query over its complexity, by its reasons ("Query has
     * complexity of 204, which exceeds max complexity of 200").
     */
    public static boolean isTooComplex(@androidx.annotation.Nullable String errors) {
        return errors != null && errors.contains("Query has complexity of");
    }
}
