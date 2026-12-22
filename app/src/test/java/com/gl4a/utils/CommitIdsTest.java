package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabCommit;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The one short commit ID the app shows (#398): GitLab's 8 characters. */
public class CommitIdsTest {
    private static final String SHA = "9e24512ab5162eb3d078b537c0399f130f6fc4e6";

    @Test
    public void shortId__gitLabsOwnWhenGiven() {
        assertEquals("9e24512a", CommitIds.shortId("9e24512a", SHA));
        // As GitLab gives it, even if a server abbreviated otherwise
        assertEquals("9e24512ab5", CommitIds.shortId("9e24512ab5", SHA));
    }

    @Test
    public void shortId__elseTheShaFirstEight() {
        assertEquals("9e24512a", CommitIds.shortId(SHA));
        assertEquals("9e24512a", CommitIds.shortId(null, SHA));
        assertEquals("9e24512a", CommitIds.shortId("", SHA));
        assertEquals(8, CommitIds.SHORT_LENGTH);
        // Shorter than that: as it is
        assertEquals("9e2451", CommitIds.shortId("9e2451"));
        assertNull(CommitIds.shortId((String) null));
    }

    @Test
    public void shortId_commit__restsShortIdElseItsSha() {
        GitLabCommit commit = new GitLabCommit();
        commit.id = SHA;
        assertEquals("9e24512a", CommitIds.shortId(commit));
        commit.shortId = "9e24512a";
        assertEquals("9e24512a", CommitIds.shortId(commit));
        assertNull(CommitIds.shortId((GitLabCommit) null));
    }
}
