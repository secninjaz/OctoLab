package com.gl4a.utils;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Batches sized to GitLab's query complexity limit, signed in and out (#378). */
public class GraphQLLimitsTest {
    @After
    public void tearDown() {
        AccountScope.setActive(() -> null);
        AccountScope.clear();
    }

    // Costs measured on gitlab.com with queryComplexity, 14 Dec 2026: {cost, base}
    private static final int[][] MEASURED = { { 15, 2 }, { 8, 4 }, { 11, 2 }, { 6, 2 },
            { 13, 3 } };

    @Test
    public void everyBatch__fitsTheLimit_bothWays() {
        for (int[] m : MEASURED) {
            for (boolean signedIn : new boolean[] { true, false }) {
                int n = GraphQLLimits.aliasesPerQuery(m[0], m[1], signedIn);
                int limit = GraphQLLimits.limit(signedIn);
                assertTrue(m[0] * n + m[1] <= limit);
                assertTrue(m[0] * (n + 1) + m[1] > limit);
            }
        }
    }

    @Test
    public void measuredSizes() {
        assertEquals(16, GraphQLLimits.aliasesPerQuery(15, 2, true));
        assertEquals(13, GraphQLLimits.aliasesPerQuery(15, 2, false));
        assertEquals(30, GraphQLLimits.aliasesPerQuery(8, 4, true));
        assertEquals(24, GraphQLLimits.aliasesPerQuery(8, 4, false));
        assertEquals(18, GraphQLLimits.aliasesPerQuery(11, 2, false));
        assertEquals(41, GraphQLLimits.aliasesPerQuery(6, 2, true));
        assertEquals(19, NoteReactionsLoader.notesPerQuery(true));
        assertEquals(15, NoteReactionsLoader.notesPerQuery(false));
        assertEquals(1, GraphQLLimits.aliasesPerQuery(500, 2, true));
    }

    @Test
    public void signedIn__fromTheWorksAccount() {
        AccountScope.setActive(() -> null);
        assertFalse(GraphQLLimits.signedIn());
        assertEquals(200, GraphQLLimits.limit());
        AccountScope.setActive(() -> "me");
        assertTrue(GraphQLLimits.signedIn());
        assertEquals(250, GraphQLLimits.limit());
        AccountScope.run(AccountScope.NONE, () -> assertFalse(GraphQLLimits.signedIn()));
    }
}
