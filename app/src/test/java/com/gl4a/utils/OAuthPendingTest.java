package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * An OAuth sign-in in the browser counts as under way for 15 minutes only (#381), so an
 * abandoned one no longer keeps its custom headers past the next app start. Plain JUnit.
 */
public class OAuthPendingTest {
    private static final long START = 1_800_000_000_000L;

    @Test
    public void underWay_forFifteenMinutes() {
        assertTrue(OAuthLogin.isPending("state", START, START));
        assertTrue(OAuthLogin.isPending("state", START,
                START + OAuthLogin.PENDING_FOR_MS - 1));
    }

    @Test
    public void abandoned_afterFifteenMinutes() {
        assertFalse(OAuthLogin.isPending("state", START, START + OAuthLogin.PENDING_FOR_MS));
        assertFalse(OAuthLogin.isPending("state", START, START + 24 * 60 * 60 * 1000L));
    }

    @Test
    public void none_orNoTime_orClockBack_notUnderWay() {
        assertFalse(OAuthLogin.isPending(null, START, START));
        // Started by a build that kept no time: not under way
        assertFalse(OAuthLogin.isPending("state", 0, START));
        assertFalse(OAuthLogin.isPending("state", START, START - 1));
    }
}
