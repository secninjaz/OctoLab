package com.gl4a.utils;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Commit rows' signature badge (#398): Commit.signature's status asked with the tags the
 * Commits tab already asks for, in the project's overview (first page: complexity 94 to 99)
 * and in a later page's or a file history's status query (186 to 191 signed out, 211 to 216
 * signed in; gitlab.com, 19 Dec 2026), so no request of its own. A server without
 * Commit.signature is asked again without it, once, and remembered, its tags and statuses as
 * before.
 */
public class CommitRowSignaturesTest {

    @Test
    public void overviewQuery__signatureStatusWithTheTags() {
        assertTrue(ProjectOverview.QUERY_WITH_TAGS_AND_SIGNATURE.contains(
                "author { id username name avatarUrl webUrl } tags"
                        + " signature { verificationStatus } }"));
        assertEquals(ProjectOverview.QUERY_WITH_TAGS_AND_SIGNATURE,
                ProjectOverview.queryFor(true, true));
        assertEquals(ProjectOverview.QUERY_WITH_TAGS, ProjectOverview.queryFor(true, false));
        // A server without the tags: as before, so without the signature too
        assertFalse(ProjectOverview.queryFor(false, true).contains(" tags"));
        assertFalse(ProjectOverview.queryFor(false, true).contains("signature"));
    }

    @Test
    public void signatureStatusOf__gitLabsValueOrNone() {
        Map<String, Object> signature = new HashMap<>();
        signature.put("verificationStatus", "VERIFIED_SYSTEM");
        Map<String, Object> commit = new HashMap<>();
        commit.put("signature", signature);
        assertEquals("VERIFIED_SYSTEM", ProjectOverview.signatureStatusOf(commit));
        commit.put("signature", null);
        assertNull(ProjectOverview.signatureStatusOf(commit));
        assertNull(ProjectOverview.signatureStatusOf(null));
    }

    @Test
    public void overviewRefusedForSignature__onlyThatSchemaError() {
        assertTrue(ProjectOverview.refusedForSignature(refused("signature")));
        assertFalse(ProjectOverview.refusedForSignature(refused("tags")));
        assertFalse(ProjectOverview.refusedForTags(refused("signature")));
    }

    @Test
    public void pageQueries__signatureWithTheTags() {
        assertTrue(CommitPages.combinedQuery(2, false, false, true).contains(
                "{ nodes { sha tags signature { verificationStatus } } }"));
        assertTrue(CommitPages.tagsOnlyQuery(25, true, true).contains(
                "{ nodes { sha tags signature { verificationStatus } } }"));
        // Without: as before
        assertEquals(CommitPages.combinedQuery(2, true, false),
                CommitPages.combinedQuery(2, true, false, false));
    }

    @Test
    public void signaturesFrom__thePagesSignedCommitsOnly() {
        Map<String, String> found = CommitPages.signaturesFrom(answer(
                node("a", "VERIFIED"), node("b", null), node("z", "UNVERIFIED")),
                Arrays.asList("a", "b"));
        assertEquals(Collections.singletonMap("a", "VERIFIED"), found);
        assertTrue(CommitPages.signaturesFrom(null, Arrays.asList("a")).isEmpty());
    }

    private static final class FakeGitLab implements CommitPages.Seams {
        final List<Single<Map<String, Object>>> answers = new ArrayList<>();
        final List<String> queries = new ArrayList<>();
        int statusRequests;
        boolean withoutSignature;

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
            return false;
        }

        @Override
        public boolean withoutSignature() {
            return withoutSignature;
        }

        @Override
        public void rememberWithoutSignature() {
            withoutSignature = true;
        }
    }

    @Test
    public void load__signaturesInThePagesOneRequest() {
        FakeGitLab gitLab = new FakeGitLab();
        gitLab.answers.add(Single.just(answer(node("a", "VERIFIED"))));
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", true, gitLab).blockingGet();
        assertEquals(1, gitLab.queries.size());
        assertTrue(gitLab.queries.get(0).contains("signature { verificationStatus }"));
        // Signed out: the statuses without warnings, as before
        assertFalse(gitLab.queries.get(0).contains("warnings"));
        assertEquals("VERIFIED", answer.signatures.get("a"));
        assertEquals(0, gitLab.statusRequests);
    }

    @Test
    public void load_serverWithoutSignature__rememberedAskedAgainWithTheTags() {
        FakeGitLab gitLab = new FakeGitLab();
        gitLab.answers.add(Single.error(new RuntimeException(
                "Field 'signature' doesn't exist on type 'Commit'")));
        gitLab.answers.add(Single.just(answer(node("a", null))));
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", true, gitLab).blockingGet();
        assertTrue(gitLab.withoutSignature);
        assertEquals(2, gitLab.queries.size());
        assertFalse(gitLab.queries.get(1).contains("signature"));
        assertEquals(Arrays.asList("v1.6.7"), answer.tags.get("a"));
        assertNull(answer.signatures);
        assertEquals(0, gitLab.statusRequests);

        // Remembered: one request, without it
        gitLab.answers.add(Single.just(answer(node("b", null))));
        CommitPages.load("g/p", Arrays.asList("b"), "main", null, "a", true, gitLab)
                .blockingGet();
        assertEquals(3, gitLab.queries.size());
        assertFalse(gitLab.queries.get(2).contains("signature"));
    }

    private static Map<String, Object> refused(String field) {
        Map<String, Object> extensions = new HashMap<>();
        extensions.put("code", "undefinedField");
        Map<String, Object> error = new HashMap<>();
        error.put("message", "Field '" + field + "' doesn't exist on type 'Commit'");
        error.put("extensions", extensions);
        Map<String, Object> response = new HashMap<>();
        response.put("errors", Collections.singletonList(error));
        return response;
    }

    private static Map<String, Object> node(String sha, String status) {
        Map<String, Object> node = new HashMap<>();
        node.put("sha", sha);
        node.put("tags", Arrays.asList("v1.6.7"));
        if (status != null) {
            Map<String, Object> signature = new HashMap<>();
            signature.put("verificationStatus", status);
            node.put("signature", signature);
        } else {
            node.put("signature", null);
        }
        return node;
    }

    @SafeVarargs
    private static Map<String, Object> answer(Map<String, Object>... nodes) {
        Map<String, Object> commits = new HashMap<>();
        commits.put("nodes", Arrays.asList(nodes));
        Map<String, Object> repository = new HashMap<>();
        repository.put("commits", commits);
        Map<String, Object> project = new HashMap<>();
        project.put("repository", repository);
        Map<String, Object> data = new HashMap<>();
        data.put("project", project);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        return response;
    }
}
