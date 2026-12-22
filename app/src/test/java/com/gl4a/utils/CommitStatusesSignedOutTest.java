package com.gl4a.utils;

import com.gl4a.ApiRequestException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Commit pages' statuses without a token (#398): the status query with warnings is over
 * gitlab.com's limit of 200 without one (204 for 25 commits; 211 with the tags, 216 with
 * their signatures, measured 19 Dec 2026), without them it fits (179; 186, 191). A request
 * refused as too complex with warnings is asked once more without them, and the account's
 * later pages are asked without them; signed in (limit 250) nothing changes.
 */
@RunWith(RobolectricTestRunner.class)
public class CommitStatusesSignedOutTest {

    private static final String REFUSED =
            "Query has complexity of 211, which exceeds max complexity of 200";

    @Test
    public void tooComplex__gitLabsReason() {
        assertTrue(GraphQLLimits.isTooComplex(REFUSED));
        assertFalse(GraphQLLimits.isTooComplex("Field 'tags' doesn't exist on type 'Commit'"));
        assertFalse(GraphQLLimits.isTooComplex(null));
        assertTrue(Pipelines.refusedAsTooComplex(new ApiRequestException(REFUSED)));
        // A failure to reach GitLab isn't GitLab's refusal
        assertFalse(Pipelines.refusedAsTooComplex(new java.io.IOException(REFUSED)));
        // Milestones' check is the shared one
        assertTrue(Milestones.isTooComplex(REFUSED));
    }

    /**
     * The pipeline queries' optional part (#390): asked again without it for a field the
     * server lacks (remembered for the server) and, as these statuses, for a refusal as too
     * complex (remembered for the account).
     */
    @Test
    public void withoutOptionalKey__missingFieldForTheServer_tooComplexForTheAccount() {
        assertEquals("server", Pipelines.withoutOptionalKey(new ApiRequestException(
                "Field 'name' doesn't exist on type 'Pipeline'"), "server", "account"));
        assertEquals("account", Pipelines.withoutOptionalKey(new ApiRequestException(REFUSED),
                "server", "account"));
        // Anything else isn't asked again
        assertEquals(null, Pipelines.withoutOptionalKey(new ApiRequestException(
                "Internal server error"), "server", "account"));
        assertEquals(null, Pipelines.withoutOptionalKey(new java.io.IOException(REFUSED),
                "server", "account"));
    }

    @Test
    public void statusQuery__warningsOnlyWhenAsked() {
        assertTrue(Pipelines.commitStatusesQuery(25, true).contains("path status warnings"));
        assertFalse(Pipelines.commitStatusesQuery(25, false).contains("warnings"));
    }

    private static final class FakeGitLab implements CommitPages.Seams {
        final List<Single<Map<String, Object>>> answers = new ArrayList<>();
        final List<String> queries = new ArrayList<>();
        boolean signedIn = true;
        int statusRequests;

        @Override
        public Single<Map<String, Object>> graphQL(String query, Map<String, Object> v) {
            queries.add(query);
            return answers.remove(0);
        }

        @Override
        public Single<Map<String, Pipelines.Summary>> statuses(String projectPath,
                List<String> shas) {
            statusRequests++;
            return Single.just(new HashMap<>());
        }

        @Override
        public boolean withoutTags() {
            return false;
        }

        @Override
        public void rememberWithoutTags() {
        }

        @Override
        public void log(String line) {
        }

        @Override
        public boolean signedIn() {
            return signedIn;
        }

        @Override
        public void rememberWithoutWarnings() {
            signedIn = false;
        }
    }

    @Test
    public void refusedAsTooComplex__askedAgainWithoutWarnings_thenRemembered() {
        FakeGitLab gitLab = new FakeGitLab();
        gitLab.answers.add(Single.error(new ApiRequestException(REFUSED)));
        gitLab.answers.add(Single.just(new HashMap<>()));
        CommitPages.load("g/p", Arrays.asList("a"), "main", null, "x", true, gitLab)
                .blockingGet();
        assertEquals(2, gitLab.queries.size());
        assertTrue(gitLab.queries.get(0).contains("status warnings"));
        assertFalse(gitLab.queries.get(1).contains("warnings"));
        assertTrue(gitLab.queries.get(1).contains("commits(ref:"));
        assertEquals(0, gitLab.statusRequests);

        // The next page: one request, without warnings
        gitLab.answers.add(Single.just(new HashMap<>()));
        CommitPages.load("g/p", Arrays.asList("b"), "main", null, "a", true, gitLab)
                .blockingGet();
        assertEquals(3, gitLab.queries.size());
        assertFalse(gitLab.queries.get(2).contains("warnings"));
    }

    @Test
    public void signedIn__oneRequestWithWarningsAsBefore() {
        FakeGitLab gitLab = new FakeGitLab();
        gitLab.answers.add(Single.just(new HashMap<>()));
        CommitPages.load("g/p", Arrays.asList("a"), "main", null, "x", true, gitLab)
                .blockingGet();
        assertEquals(1, gitLab.queries.size());
        assertTrue(gitLab.queries.get(0).contains("status warnings"));
        assertTrue(gitLab.signedIn);
    }
}
