package com.gl4a.utils;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The account list and "is this the account" rules (#374). Plain JUnit, no Android: runs with
 * javac and junit alone, as the job log test does.
 */
public class AccountKeysTest {

    @Test
    public void sameUserIdOnTwoServers__bothAccountsListed() {
        Map<String, Long> ids = new HashMap<>();
        ids.put("root", 1L);
        ids.put("root@gitlab.example.org", 1L);
        assertEquals(Arrays.asList("root", "root@gitlab.example.org"), AccountKeys.ordered(ids));
    }

    @Test
    public void keysDifferingInCase__bothAccountsListed() {
        Map<String, Long> ids = new HashMap<>();
        ids.put("jay", 7L);
        ids.put("Jay", 7L);
        assertEquals(Arrays.asList("Jay", "jay"), AccountKeys.ordered(ids));
    }

    @Test
    public void order__byUserIdAsBefore_thenByKey() {
        Map<String, Long> ids = new HashMap<>();
        ids.put("zed", 2L);
        ids.put("amy", 30L);
        ids.put("bob", 2L);
        ids.put("cat", 1L);
        assertEquals(Arrays.asList("cat", "bob", "zed", "amy"), AccountKeys.ordered(ids));
    }

    @Test
    public void keysWithoutUserId__leftOutAsBefore() {
        Map<String, Long> ids = new HashMap<>();
        ids.put("jay", 5L);
        ids.put("none", -1L);
        ids.put("zero", 0L);
        ids.put("missing", null);
        assertEquals(Arrays.asList("jay"), AccountKeys.ordered(ids));
    }

    @Test
    public void onServer__sameHost_ignoringCaseAndPath() {
        assertTrue(AccountKeys.onServer("https://GitLab.com/jay", "https://gitlab.com"));
        assertTrue(AccountKeys.onServer("https://git.example.org:8443/jay",
                "https://git.example.org"));
    }

    @Test
    public void onServer__otherHost_isAnotherServer() {
        assertFalse(AccountKeys.onServer("https://gitlab.com/jay", "https://git.example.org"));
        assertFalse(AccountKeys.onServer("https://git.example.org/jay", "https://gitlab.com/"));
    }

    @Test
    public void onServer__unknownWebAddress_takenAsTheAccountsServer() {
        assertTrue(AccountKeys.onServer(null, "https://gitlab.com"));
        assertTrue(AccountKeys.onServer("", "https://gitlab.com"));
        assertTrue(AccountKeys.onServer("not a url", "https://gitlab.com"));
        assertTrue(AccountKeys.onServer("https://gitlab.com/jay", null));
    }

    @Test
    public void host__ofUrls() {
        assertEquals("gitlab.com", AccountKeys.host("https://gitlab.com/jay"));
        assertEquals("10.0.0.5", AccountKeys.host("http://10.0.0.5:8080"));
        assertNull(AccountKeys.host("/uploads/avatar.png"));
        assertNull(AccountKeys.host(null));
    }
}
