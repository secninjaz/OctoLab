package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabCommit;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Later pages' and file history's tags (#398): in the page's status query, after the previous
 * page's last commit by GitLab's own cursor; alone where the role may not see pipelines; a
 * server without the tags part remembered and asked as before. Measured on GitLab 19.6 and
 * gitlab.com on 19 Dec 2026: 211 signed in, 186 signed out for 25 commits; page 2 of REST and
 * of the cursor were the same commits, with and without a path.
 */
public class CommitPagesTest {

    @Test
    public void onePageIsOneStatusQuery() {
        // REST's page, the status query's batch and the overview's first page are one size,
        // so a page's statuses and tags are one request
        assertEquals(com.gl4a.fragment.CommitListFragment.PER_PAGE,
                Pipelines.COMMIT_STATUS_BATCH);
        assertEquals(com.gl4a.fragment.CommitListFragment.PER_PAGE, ProjectOverview.COMMITS);
    }

    @Test
    public void cursorAfter__gitLabsOwn() {
        // As GitLab 19.6 answered endCursor after commit 1820e629…
        assertEquals("ZXlKamIyMXRhWFJmYVdRaU9pSXhPREl3WlRZeU9UUmpNbVpsTldNellqWTNPVEkxTURn"
                + "d1pqSTVZV1l3WmpabE16TXdNRGs0SW4wPQ==",
                CommitPages.cursorAfter("1820e6294c2fe5c3b67925080f29af0f6e330098"));
    }

    @Test
    public void combinedQuery__statusesThenTheBranchsCommits() {
        String query = CommitPages.combinedQuery(2, true, false);
        assertEquals("query($path: ID!, $ref: String!, $after: String, $s0: String!,"
                + " $s1: String!) { project(fullPath: $path) {"
                + " c0: pipelines(sha: $s0, first: 1) { nodes { path status warnings } }"
                + " c1: pipelines(sha: $s1, first: 1) { nodes { path status warnings } }"
                + " repository { commits(ref: $ref, first: 2, after: $after)"
                + " { nodes { sha tags } } } } }", query);
        // A file's history: its path too
        assertTrue(CommitPages.combinedQuery(2, false, true).contains(
                "commits(ref: $ref, path: $file, first: 2, after: $after)"));
        assertTrue(CommitPages.combinedQuery(2, false, true).contains("$file: String"));
    }

    @Test
    public void tagsOnlyQuery__forARoleWithoutPipelines() {
        assertEquals("query($path: ID!, $ref: String!, $after: String) {"
                + " project(fullPath: $path) { repository { commits(ref: $ref, first: 25,"
                + " after: $after) { nodes { sha tags } } } } }",
                CommitPages.tagsOnlyQuery(25, false));
    }

    @Test
    public void variables__cursorOfThePreviousPagesLastCommit() {
        Map<String, Object> v = CommitPages.variables("g/p", Arrays.asList("a", "b"), "main",
                null, "1820e6294c2fe5c3b67925080f29af0f6e330098");
        assertEquals("main", v.get("ref"));
        assertEquals("a", v.get("s0"));
        assertFalse(v.containsKey("file"));
        assertEquals(CommitPages.cursorAfter("1820e6294c2fe5c3b67925080f29af0f6e330098"),
                v.get("after"));
        // The first page of a file's history: no cursor
        v = CommitPages.variables("g/p", null, "main", "README.md", null);
        assertNull(v.get("after"));
        assertEquals("README.md", v.get("file"));
        assertFalse(v.containsKey("s0"));
    }

    @Test
    public void tagsFrom__onlyThePagesCommits() {
        Map<String, Object> response = answer(
                node("a", Arrays.asList("v1.6.7")), node("b", Collections.emptyList()),
                node("z", Arrays.asList("elsewhere")));
        Map<String, List<String>> tags = CommitPages.tagsFrom(response, Arrays.asList("a", "b"));
        assertEquals(Arrays.asList("v1.6.7"), tags.get("a"));
        assertTrue(tags.get("b").isEmpty());
        assertFalse(tags.containsKey("z"));
        assertTrue(CommitPages.tagsFrom(null, Arrays.asList("a")).isEmpty());
    }

    // ---------------------------------------------------------------------------------------
    // One request, a role without pipelines, a server without the tags part
    // ---------------------------------------------------------------------------------------

    private static final class FakeGitLab implements CommitPages.Seams {
        Single<Map<String, Object>> graphQL = Single.just(new HashMap<>());
        final List<String> queries = new ArrayList<>();
        int statusRequests;
        boolean withoutTags;

        @Override
        public Single<Map<String, Object>> graphQL(String query, Map<String, Object> v) {
            queries.add(query);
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

        final List<String> logged = new ArrayList<>();

        @Override
        public void log(String line) {
            logged.add(line);
        }

        @Override
        public boolean signedIn() {
            return true;
        }
    }

    private final FakeGitLab mGitLab = new FakeGitLab();

    @Test
    public void load__oneRequestForStatusesAndTags() {
        mGitLab.graphQL = Single.just(answer(node("a", Arrays.asList("v1.6.7"))));
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", true, mGitLab).blockingGet();
        assertEquals(1, mGitLab.queries.size());
        assertTrue(mGitLab.queries.get(0).contains("pipelines(sha:"));
        assertTrue(mGitLab.queries.get(0).contains("commits(ref:"));
        assertEquals(0, mGitLab.statusRequests);
        assertEquals(Arrays.asList("v1.6.7"), answer.tags.get("a"));
    }

    @Test
    public void load_roleWithoutPipelines__tagsAlone() {
        mGitLab.graphQL = Single.just(answer(node("a", Arrays.asList("v1.6.7"))));
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", false, mGitLab).blockingGet();
        assertFalse(mGitLab.queries.get(0).contains("pipelines(sha:"));
        assertTrue(answer.statuses.isEmpty());
        assertEquals(Arrays.asList("v1.6.7"), answer.tags.get("a"));
    }

    @Test
    public void load_serverWithoutIt__rememberedAndStatusesAsBefore() {
        mGitLab.graphQL = Single.error(new RuntimeException(
                "Field 'commits' doesn't exist on type 'Repository'"));
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", true, mGitLab).blockingGet();
        assertTrue(mGitLab.withoutTags);
        assertEquals(1, mGitLab.statusRequests);
        assertNull(answer.tags);

        // Remembered: the statuses alone, as before, one request
        mGitLab.queries.clear();
        CommitPages.load("g/p", Arrays.asList("a"), "main", null, "x", true, mGitLab)
                .blockingGet();
        assertTrue(mGitLab.queries.isEmpty());
        assertEquals(2, mGitLab.statusRequests);
    }

    @Test
    public void load_otherPartRefused__thisPageOnlyNothingRemembered() {
        mGitLab.graphQL = Single.error(new RuntimeException(
                "Field 'warnings' doesn't exist on type 'Pipeline'"));
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", true, mGitLab).blockingGet();
        assertFalse(mGitLab.withoutTags);
        assertEquals(1, mGitLab.statusRequests);
        assertNull(answer.tags);
        // The next page asks with the tags again
        mGitLab.graphQL = Single.just(answer(node("b", Arrays.asList("v2"))));
        CommitPages.load("g/p", Arrays.asList("b"), "main", null, "a", true, mGitLab)
                .blockingGet();
        assertEquals(2, mGitLab.queries.size());
    }

    @Test
    public void load_answerWithoutCommits__logged() {
        Map<String, Object> project = new HashMap<>();
        project.put("repository", new HashMap<>());
        Map<String, Object> data = new HashMap<>();
        data.put("project", project);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        mGitLab.graphQL = Single.just(response);
        CommitPages.Answer answer = CommitPages.load("g/p", Arrays.asList("a"), "main", null,
                "x", true, mGitLab).blockingGet();
        assertEquals(1, mGitLab.logged.size());
        assertTrue(answer.tags.isEmpty());
        // With the commits: nothing logged
        mGitLab.graphQL = Single.just(answer(node("a", Arrays.asList("v1"))));
        CommitPages.load("g/p", Arrays.asList("a"), "main", null, "x", true, mGitLab)
                .blockingGet();
        assertEquals(1, mGitLab.logged.size());
        assertFalse(CommitPages.commitsMissing(null));
    }

    @Test
    public void refusedForTags__onlyTheTagsPart() {
        assertTrue(CommitPages.refusedForTags(
                "Field 'commits' doesn't exist on type 'Repository'"));
        assertTrue(CommitPages.refusedForTags("Field 'tags' doesn't exist on type 'Commit'"));
        assertTrue(CommitPages.refusedForTags(
                "Field 'commits' doesn't accept argument 'path'"));
        assertFalse(CommitPages.refusedForTags(
                "Field 'path' doesn't exist on type 'Pipeline'"));
        assertFalse(CommitPages.refusedForTags(
                "Field 'warnings' doesn't exist on type 'Pipeline'"));
        assertFalse(CommitPages.refusedForTags(null));
    }

    @Test
    public void load_noBranchOrTooMany__statusesAsBefore() {
        CommitPages.load("g/p", Arrays.asList("a"), null, null, null, true, mGitLab)
                .blockingGet();
        assertTrue(mGitLab.queries.isEmpty());
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 26; i++) many.add("c" + i);
        CommitPages.load("g/p", many, "main", null, null, true, mGitLab).blockingGet();
        assertTrue(mGitLab.queries.isEmpty());
        assertEquals(2, mGitLab.statusRequests);
    }

    @Test
    public void load_otherFailure__notRemembered() {
        mGitLab.graphQL = Single.error(new RuntimeException("Timeout"));
        CommitPages.load("g/p", Arrays.asList("a"), "main", null, "x", true, mGitLab)
                .onErrorReturnItem(new CommitPages.Answer(new HashMap<>(), null))
                .blockingGet();
        assertFalse(mGitLab.withoutTags);
    }

    // ---------------------------------------------------------------------------------------
    // The rows: told when their statuses or tags come
    // ---------------------------------------------------------------------------------------

    @Test
    public void fillPage__rowsWithTagsOrAStatusAreBoundAgain() {
        CommitPipelines pipelines = new CommitPipelines(path -> Single.just(true),
                Schedulers.trampoline(), Schedulers.trampoline());
        Map<String, Pipelines.Summary> statuses = new HashMap<>();
        Pipelines.Summary pipeline = new Pipelines.Summary();
        pipeline.id = 12;
        statuses.put("b", pipeline);
        Map<String, List<String>> tags = new HashMap<>();
        tags.put("a", Arrays.asList("v1.6.7"));
        tags.put("c", Collections.emptyList());
        List<Object[]> asked = new ArrayList<>();
        pipelines.setPageLoader((path, shas, ref, file, afterSha, withStatuses) -> {
            asked.add(new Object[] { ref, file, afterSha, withStatuses });
            return Single.just(new CommitPages.Answer(statuses, tags));
        });
        GitLabCommit a = commit("a"), b = commit("b"), c = commit("c");
        List<List<GitLabCommit>> told = new ArrayList<>();
        pipelines.fillPage("g/p", "main", null, "prev", Arrays.asList(a, b, c), told::add);

        assertEquals(1, asked.size());
        assertEquals("prev", asked.get(0)[2]);
        assertEquals(Boolean.TRUE, asked.get(0)[3]);
        assertEquals(Arrays.asList(a, b), told.get(0));
        assertEquals(Arrays.asList("v1.6.7"), a.tags);
        assertEquals(12, b.pipeline.id);
        assertNull(c.tags);
        // Asked once
        pipelines.fillPage("g/p", "main", null, "prev", Arrays.asList(a, b, c), told::add);
        assertEquals(1, asked.size());
    }

    private static GitLabCommit commit(String sha) {
        GitLabCommit commit = new GitLabCommit();
        commit.id = sha;
        return commit;
    }

    private static Map<String, Object> node(String sha, List<?> tags) {
        Map<String, Object> node = new HashMap<>();
        node.put("sha", sha);
        node.put("tags", tags);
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
