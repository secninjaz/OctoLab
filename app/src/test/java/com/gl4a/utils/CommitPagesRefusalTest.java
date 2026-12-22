package com.gl4a.utils;

import com.gl4a.ApiRequestException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A commit page's status and tags query refused by GitLab for another reason than its schema
 * (#398): the page keeps its pipeline statuses, asked as before, and nothing is remembered; a
 * failure to reach GitLab still fails. With Robolectric, as ApiRequestException's message
 * reads Android's TextUtils.
 */
@RunWith(RobolectricTestRunner.class)
public class CommitPagesRefusalTest {

    private static final class FakeGitLab implements CommitPages.Seams {
        Single<Map<String, Object>> graphQL;
        int statusRequests;
        boolean withoutTags;

        @Override
        public Single<Map<String, Object>> graphQL(String query, Map<String, Object> v) {
            return graphQL;
        }

        @Override
        public Single<Map<String, Pipelines.Summary>> statuses(String projectPath,
                List<String> shas) {
            statusRequests++;
            return Single.just(new HashMap<>());
        }

        @Override
        public boolean withoutTags() {
            return withoutTags;
        }

        @Override
        public void rememberWithoutTags() {
            withoutTags = true;
        }

        @Override
        public void log(String line) {
        }

        @Override
        public boolean signedIn() {
            return true;
        }
    }

    @Test
    public void graphQLRefusal__statusesAsBeforeNothingRemembered() {
        FakeGitLab gitLab = new FakeGitLab();
        gitLab.graphQL = Single.error(new ApiRequestException("Timeout on validation of query"));
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", true, gitLab).blockingGet();
        assertEquals(1, gitLab.statusRequests);
        assertFalse(gitLab.withoutTags);
        assertNull(answer.tags);
    }

    @Test
    public void graphQLRefusal_roleWithoutPipelines__nothing() {
        FakeGitLab gitLab = new FakeGitLab();
        gitLab.graphQL = Single.error(new ApiRequestException("Internal server error"));
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", false, gitLab).blockingGet();
        assertEquals(0, gitLab.statusRequests);
        assertTrue(answer.statuses.isEmpty());
    }

    @Test
    public void transportFailure__failsAsBefore() {
        FakeGitLab gitLab = new FakeGitLab();
        gitLab.graphQL = Single.error(new java.io.IOException("offline"));
        try {
            CommitPages.load("g/p", Arrays.asList("a"), "main", null, "x", true, gitLab)
                    .blockingGet();
            throw new AssertionError("expected the failure");
        } catch (RuntimeException e) {
            assertTrue(e.getCause() instanceof java.io.IOException);
        }
        assertEquals(0, gitLab.statusRequests);
    }
}
