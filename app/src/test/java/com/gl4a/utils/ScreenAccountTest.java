package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * What a screen does about the active account before it loads (#378). Plain JUnit, no
 * Android.
 */
public class ScreenAccountTest {
    private static final String SERVER = "https://gitlab.example.org";
    private static final String OTHER_SERVER = "https://gitlab.com";

    @Test
    public void ownAccountActive__keeps() {
        assertEquals(ScreenAccount.Action.KEEP,
                ScreenAccount.decide("dev", SERVER, "dev", SERVER));
    }

    @Test
    public void otherAccountMadeActiveByALink__switchesBack() {
        assertEquals(ScreenAccount.Action.SWITCH,
                ScreenAccount.decide("dev", SERVER, "other", SERVER));
    }

    @Test
    public void accountRemoved__closes() {
        assertEquals(ScreenAccount.Action.CLOSE,
                ScreenAccount.decide("dev", SERVER, "other", null));
    }

    @Test
    public void keyNowOnAnotherServer__closes() {
        assertEquals(ScreenAccount.Action.CLOSE,
                ScreenAccount.decide("dev", SERVER, "dev", OTHER_SERVER));
    }

    @Test
    public void serverWrittenWithTrailingSlashOrOtherCase__sameServer() {
        assertEquals(ScreenAccount.Action.KEEP,
                ScreenAccount.decide("dev", SERVER + "/", "dev", "https://GitLab.example.org"));
    }

    @Test
    public void openedSignedOut__keeps() {
        assertEquals(ScreenAccount.Action.KEEP,
                ScreenAccount.decide(null, null, "dev", SERVER));
    }

    @Test
    public void serverNotKnown__switchesByKey() {
        assertEquals(ScreenAccount.Action.SWITCH,
                ScreenAccount.decide("dev", null, "other", SERVER));
    }
}
