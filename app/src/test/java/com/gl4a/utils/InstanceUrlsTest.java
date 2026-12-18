package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** An account's server is its own setting, not the sign-in screen's (#378). Plain JUnit. */
public class InstanceUrlsTest {

    @Test
    public void serverTypedForANewAccount__accountKeepsItsOwn() {
        // Add account → Token → a server typed (with a typo) while the active account loads
        assertEquals("https://gitlab.example.org",
                InstanceUrls.forAccount("https://gitlab.example.org", "https://gitlab.exmaple.org"));
    }

    @Test
    public void ownSettingWithSlash__trimmed() {
        assertEquals("https://gitlab.example.org",
                InstanceUrls.forAccount("https://gitlab.example.org/", null));
    }

    @Test
    public void accountWithoutOwnSetting__sharedAsBefore() {
        assertEquals("https://gitlab.example.org",
                InstanceUrls.forAccount(null, "https://gitlab.example.org/"));
        assertEquals("https://gitlab.example.org",
                InstanceUrls.forAccount("  ", "https://gitlab.example.org"));
    }

    @Test
    public void typedServer__asCheckedAndKept() {
        // The server a token is checked against and its account kept on, whatever another
        // window makes active meanwhile (split screen)
        assertEquals("https://gitlab.example.org", InstanceUrls.typed("gitlab.example.org/"));
        assertEquals("http://10.0.0.2:8080", InstanceUrls.typed(" http://10.0.0.2:8080 "));
        assertEquals(InstanceUrls.DEFAULT_INSTANCE, InstanceUrls.typed(""));
        assertEquals(InstanceUrls.DEFAULT_INSTANCE, InstanceUrls.typed(null));
    }

    @Test
    public void nothingSet__gitlabCom() {
        assertEquals(InstanceUrls.DEFAULT_INSTANCE, InstanceUrls.forAccount(null, null));
        assertEquals(InstanceUrls.DEFAULT_INSTANCE, InstanceUrls.orDefault(""));
    }

    @Test
    public void gitLabCom__byItsHost() {
        assertTrue(InstanceUrls.isGitLabCom("https://gitlab.com"));
        assertTrue(InstanceUrls.isGitLabCom("https://GitLab.com/"));
        assertTrue(InstanceUrls.isGitLabCom("gitlab.com"));
        assertFalse(InstanceUrls.isGitLabCom("https://gitlab.example.com"));
        assertFalse(InstanceUrls.isGitLabCom("https://notgitlab.com"));
        assertFalse(InstanceUrls.isGitLabCom(null));
        assertFalse(InstanceUrls.isGitLabCom(""));
    }
}
