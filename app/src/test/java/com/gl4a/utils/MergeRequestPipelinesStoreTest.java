package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabCommit;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A merge request's one pipelines store for its Pipelines and Commits tabs (#390): whichever
 * loads first fills it and the other asks GitLab only for what's missing. The Commits tab's
 * requests are counted through its seam (CommitPipelines.MergeRequestStatuses), with a fake
 * clock and account. Plain JUnit: no Android.
 */
public class MergeRequestPipelinesStoreTest {

    private static final String PATH = "g/p";
    private static final int IID = 7;

    private long mNow = 1_000;
    private String mAccount = "https://gitlab.example|jo";
    private final MergeRequestPipelinesStore mStore =
            new MergeRequestPipelinesStore(() -> mNow, () -> mAccount);

    /** The Commits tab's request, counted, with what it was asked. */
    private final class FakeMergeRequest implements CommitPipelines.MergeRequestStatuses {
        int asked;
        String path;
        int iid;
        boolean force;
        Pipelines.MergeRequestPipelines answer = new Pipelines.MergeRequestPipelines();

        @Override
        public Single<Pipelines.MergeRequestPipelines> load(String projectPath, int iid,
                boolean force) {
            asked++;
            this.path = projectPath;
            this.iid = iid;
            this.force = force;
            return Single.just(answer);
        }
    }

    private static final class FakeAccess implements CommitPipelines.Access {
        int asked;

        @Override
        public Single<Boolean> canSeePipelines(String projectPath) {
            asked++;
            return Single.just(true);
        }
    }

    private final FakeMergeRequest mGitLab = new FakeMergeRequest();
    private final FakeAccess mAccess = new FakeAccess();
    private final List<List<GitLabCommit>> mFound = new ArrayList<>();

    private CommitPipelines commitsTab() {
        CommitPipelines pipelines = new CommitPipelines(mAccess, Schedulers.trampoline(),
                Schedulers.trampoline());
        pipelines.setMergeRequest(mGitLab, mStore);
        return pipelines;
    }

    private static Pipelines.ListItem item(long id, String sha, String status) {
        Pipelines.ListItem item = new Pipelines.ListItem();
        item.id = id;
        item.sha = sha;
        item.path = "/g/p/-/pipelines/" + id;
        item.detailedStatus = new CiStatus.Status("status_" + status, status, status, null,
                status.toUpperCase(java.util.Locale.ROOT), false);
        return item;
    }

    private static Pipelines.ListItem withStage(Pipelines.ListItem item) {
        Pipelines.Stage stage = new Pipelines.Stage();
        stage.name = "test";
        item.stages.add(stage);
        return item;
    }

    private static Pipelines.ProjectPipelinesPage page(boolean more, String cursor,
            Pipelines.ListItem... items) {
        Pipelines.ProjectPipelinesPage page = new Pipelines.ProjectPipelinesPage();
        page.items.addAll(Arrays.asList(items));
        page.hasNextPage = more;
        page.endCursor = cursor;
        return page;
    }

    private static GitLabCommit commit(String sha) {
        GitLabCommit commit = new GitLabCommit();
        commit.id = sha;
        return commit;
    }

    private void pipelinesTabLoads(String after, Pipelines.ProjectPipelinesPage page) {
        mStore.putPage(mStore.ticket(PATH, IID), after, page);
    }

    // ---------------------------------------------------------------------------------------
    // Pipelines tab first, then Commits
    // ---------------------------------------------------------------------------------------

    @Test
    public void pipelinesThenCommits__wholeList__noRequest() {
        // The tab reached its last page: the merge request's whole list
        pipelinesTabLoads(null, page(true, "c1", withStage(item(3, "a", "failed"))));
        pipelinesTabLoads("c1", page(false, null, withStage(item(2, "b", "success"))));
        GitLabCommit a = commit("a"), b = commit("b"), none = commit("z");

        commitsTab().fillMergeRequest(PATH, IID, Arrays.asList(a, b, none), false,
                mFound::add);

        assertEquals(0, mGitLab.asked);
        // Nor the role: GitLab already gave this account these pipelines
        assertEquals(0, mAccess.asked);
        assertEquals(3, a.pipeline.id);
        assertEquals(2, b.pipeline.id);
        // Not in the whole list: no pipeline, as GitLab's answer would have it
        assertNull(none.pipeline);
        assertTrue(none.pipelineAsked);
        assertEquals(Arrays.asList(a, b), mFound.get(0));
    }

    @Test
    public void pipelinesThenCommits__everyCommitSeen__noRequest_newestTaken() {
        // Newest first: "a"'s first pipeline in the list is its newest
        pipelinesTabLoads(null, page(true, "c1", withStage(item(9, "a", "running")),
                withStage(item(8, "b", "success")), withStage(item(5, "a", "failed"))));
        GitLabCommit a = commit("a"), b = commit("b");

        commitsTab().fillMergeRequest(PATH, IID, Arrays.asList(a, b), false, mFound::add);

        assertEquals(0, mGitLab.asked);
        assertEquals(9, a.pipeline.id);
        assertEquals("RUNNING", a.pipeline.detailedStatus.name);
        assertEquals("/g/p/-/pipelines/9", a.pipeline.path);
        assertEquals(8, b.pipeline.id);
    }

    @Test
    public void pipelinesThenCommits__aCommitNotSeen__asksExactlyAsBefore() {
        pipelinesTabLoads(null, page(true, "c1", withStage(item(9, "a", "running"))));
        GitLabCommit a = commit("a"), c = commit("c");
        Pipelines.MergeRequestPipelines answer = new Pipelines.MergeRequestPipelines();
        answer.items.add(item(9, "a", "running"));
        answer.items.add(item(4, "c", "success"));
        answer.count = 2;
        mGitLab.answer = answer;

        commitsTab().fillMergeRequest(PATH, IID, Arrays.asList(a, c), true, mFound::add);

        // One request, the same as before: the merge request's own query, as asked
        assertEquals(1, mGitLab.asked);
        assertEquals(PATH, mGitLab.path);
        assertEquals(IID, mGitLab.iid);
        assertTrue(mGitLab.force);
        assertEquals(1, mAccess.asked);
        assertEquals(9, a.pipeline.id);
        assertEquals(4, c.pipeline.id);
    }

    @Test
    public void nothingKept__asksAsBefore() {
        commitsTab().fillMergeRequest(PATH, IID, Arrays.asList(commit("a")), false,
                mFound::add);
        assertEquals(1, mGitLab.asked);
        assertFalse(mGitLab.force);
    }

    @Test
    public void laterPage__onlyRightAfterThePageBefore() {
        pipelinesTabLoads(null, page(true, "c1", item(9, "a", "running")));
        // Not the page after the first: left out, so the list has no gap
        pipelinesTabLoads("other", page(false, null, item(2, "b", "success")));
        assertNull(mStore.statuses(PATH, IID, Arrays.asList("a", "b")));
        pipelinesTabLoads("c1", page(false, null, item(2, "b", "success")));
        assertNotNull(mStore.statuses(PATH, IID, Arrays.asList("a", "b", "z")));
    }

    // ---------------------------------------------------------------------------------------
    // Commits tab first, then Pipelines
    // ---------------------------------------------------------------------------------------

    @Test
    public void commitsThenPipelines__firstRowsAtOnce_withoutStages_thenTheTabsOwn() {
        Pipelines.MergeRequestPipelines answer = new Pipelines.MergeRequestPipelines();
        for (int i = 30; i > 0; i--) answer.items.add(item(i, "s" + i, "success"));
        answer.count = 30;
        mStore.putCommitsAnswer(mStore.ticket(PATH, IID), answer, mNow);

        List<Pipelines.ListItem> first = mStore.firstPage(PATH, IID, true);
        // The tab's first page's rows, newest first, without stages, keeping their place
        assertEquals(Pipelines.PROJECT_PIPELINES_PAGE, first.size());
        assertEquals(30, first.get(0).id);
        assertTrue(first.get(0).stages.isEmpty());
        assertTrue(first.get(0).stagesPending);
        // Copies: what's kept isn't changed by the rows
        assertFalse(answer.items.get(0).stagesPending);

        // Its own page comes (one request, as before): its rows have their stages
        pipelinesTabLoads(null, page(true, "c1", withStage(item(30, "s30", "success"))));
        first = mStore.firstPage(PATH, IID, true);
        assertEquals(1, first.size());
        assertFalse(first.get(0).stagesPending);
        assertEquals(1, first.get(0).stages.size());
    }

    /**
     * A server already known to be asked the tab's page without its stages (a missing field
     * for the server, or refused as too complex for the account): the rows shown first keep
     * no place for stages that won't come, so they don't shrink when the page comes.
     */
    @Test
    public void serverAskedWithoutStages__rowsKeepNoPlaceForThem() {
        String what = Pipelines.MR_PIPELINES_PAGE;
        String server = Pipelines.withoutOptionalServerKey("https://old.example", what);
        String scope = Pipelines.withoutOptionalScopeKey("https://gitlab.example|jo", what);
        assertFalse(Pipelines.asksWithoutOptional(server, scope));
        try {
            Pipelines.rememberWithoutOptional(server);
            assertTrue(Pipelines.asksWithoutOptional(server, scope));
            Pipelines.forgetWithoutOptional(server);
            Pipelines.rememberWithoutOptional(scope);
            assertTrue(Pipelines.asksWithoutOptional(server, scope));
            // Another account on the same server isn't
            assertFalse(Pipelines.asksWithoutOptional(server, Pipelines.withoutOptionalScopeKey(
                    "https://gitlab.example|other", what)));
        } finally {
            Pipelines.forgetWithoutOptional(server);
            Pipelines.forgetWithoutOptional(scope);
        }

        Pipelines.MergeRequestPipelines answer = new Pipelines.MergeRequestPipelines();
        answer.items.add(item(3, "a", "failed"));
        answer.count = 1;
        mStore.putCommitsAnswer(mStore.ticket(PATH, IID), answer, mNow);
        Pipelines.ListItem row = mStore.firstPage(PATH, IID, false).get(0);
        assertFalse(row.stagesPending);
        assertTrue(row.stages.isEmpty());
        assertTrue(mStore.firstPage(PATH, IID, true).get(0).stagesPending);
    }

    @Test
    public void commitsAnswerWhole__answersCommitsTabAgain() {
        Pipelines.MergeRequestPipelines answer = new Pipelines.MergeRequestPipelines();
        answer.items.add(item(3, "a", "failed"));
        answer.count = 1;
        mStore.putCommitsAnswer(mStore.ticket(PATH, IID), answer, mNow);
        Map<String, Pipelines.Summary> found =
                mStore.statuses(PATH, IID, Arrays.asList("a", "b"));
        assertNotNull(found);
        assertEquals(3, found.get("a").id);
        assertNull(found.get("b"));
    }

    @Test
    public void commitsAnswerOfAHundredWithoutCount__notTakenAsWhole() {
        Pipelines.MergeRequestPipelines answer = new Pipelines.MergeRequestPipelines();
        for (int i = 100; i > 0; i--) answer.items.add(item(i, "s" + i, "success"));
        answer.count = 100;
        mStore.putCommitsAnswer(mStore.ticket(PATH, IID), answer, mNow);
        assertNull(mStore.statuses(PATH, IID, Arrays.asList("s1", "older")));
    }

    // ---------------------------------------------------------------------------------------
    // Accounts, refresh, expiry
    // ---------------------------------------------------------------------------------------

    @Test
    public void accountsAreKeptApart() {
        pipelinesTabLoads(null, page(false, null, withStage(item(3, "a", "failed"))));
        assertNotNull(mStore.statuses(PATH, IID, Collections.singletonList("a")));

        mAccount = "https://gitlab.example|other";
        assertNull(mStore.statuses(PATH, IID, Collections.singletonList("a")));
        assertTrue(mStore.firstPage(PATH, IID, true).isEmpty());
        GitLabCommit a = commit("a");
        commitsTab().fillMergeRequest(PATH, IID, Arrays.asList(a), false, mFound::add);
        assertEquals(1, mGitLab.asked);

        // The same user name on another server is another account too
        mAccount = "https://other.example|jo";
        assertNull(mStore.statuses(PATH, IID, Collections.singletonList("a")));
        mAccount = "https://gitlab.example|jo";
        assertNotNull(mStore.statuses(PATH, IID, Collections.singletonList("a")));
    }

    @Test
    public void refreshClearsTheMergeRequest_andLateAnswersStayOut() {
        MergeRequestPipelinesStore.Ticket before = mStore.ticket(PATH, IID);
        pipelinesTabLoads(null, page(false, null, withStage(item(3, "a", "failed"))));
        pipelinesTabLoads(null, page(false, null, withStage(item(5, "x", "failed"))) );
        mStore.putPage(mStore.ticket("g/q", IID), null,
                page(false, null, item(4, "q", "success")));

        mStore.clear(PATH, IID);
        assertNull(mStore.statuses(PATH, IID, Collections.singletonList("x")));
        assertTrue(mStore.firstPage(PATH, IID, true).isEmpty());
        // Another merge request's kept as it is
        assertNotNull(mStore.statuses("g/q", IID, Collections.singletonList("q")));

        // An answer to a request made before the refresh isn't put in after it
        mStore.putPage(before, null, page(false, null, item(1, "a", "success")));
        Pipelines.MergeRequestPipelines answer = new Pipelines.MergeRequestPipelines();
        answer.items.add(item(1, "a", "success"));
        answer.count = 1;
        mStore.putCommitsAnswer(before, answer, mNow);
        assertNull(mStore.statuses(PATH, IID, Collections.singletonList("a")));

        // The refresh's own requests are
        pipelinesTabLoads(null, page(false, null, withStage(item(6, "a", "success"))));
        assertEquals(6, mStore.statuses(PATH, IID, Collections.singletonList("a"))
                .get("a").id);
    }

    /**
     * The Pipelines tab's refresh also forgets the Commits tab's kept answer, by the same key
     * it was kept under: that account's merge request only, whatever the path's case.
     */
    @Test
    public void pipelinesTabRefresh__forgetsTheCommitsTabsKeptAnswer() {
        String mine = Pipelines.mergeRequestPipelinesKey(mAccount, "G/P", 4390);
        String other = Pipelines.mergeRequestPipelinesKey("https://gitlab.example|other",
                "g/p", 4390);
        String otherMr = Pipelines.mergeRequestPipelinesKey(mAccount, "g/p", 4391);
        Single<Pipelines.MergeRequestPipelines> answer =
                Single.just(new Pipelines.MergeRequestPipelines());
        for (String key : Arrays.asList(mine, other, otherMr)) {
            Pipelines.keepMergeRequestPipelines(key, 0, answer);
        }

        Pipelines.forgetMergeRequestPipelines(
                Pipelines.mergeRequestPipelinesKey(mAccount, "g/p", 4390));

        assertFalse(Pipelines.keptMergeRequestPipelines().contains(mine));
        assertTrue(Pipelines.keptMergeRequestPipelines().contains(other));
        assertTrue(Pipelines.keptMergeRequestPipelines().contains(otherMr));
        Pipelines.forgetMergeRequestPipelines(other);
        Pipelines.forgetMergeRequestPipelines(otherMr);
    }

    @Test
    public void keptAMinute_asTheCommitsTabsAnswer() {
        pipelinesTabLoads(null, page(false, null, item(3, "a", "failed")));
        mNow += MergeRequestPipelinesStore.KEEP_MS - 1;
        assertNotNull(mStore.statuses(PATH, IID, Collections.singletonList("a")));
        mNow += 1;
        assertNull(mStore.statuses(PATH, IID, Collections.singletonList("a")));
        assertTrue(mStore.firstPage(PATH, IID, true).isEmpty());

        // The Commits tab's answer: from when it was asked
        Pipelines.MergeRequestPipelines answer = new Pipelines.MergeRequestPipelines();
        answer.items.add(item(1, "a", "success"));
        answer.count = 1;
        mStore.putCommitsAnswer(mStore.ticket(PATH, IID), answer,
                mNow - MergeRequestPipelinesStore.KEEP_MS);
        assertNull(mStore.statuses(PATH, IID, Collections.singletonList("a")));
    }

    @Test
    public void onlyTheNewestFewMergeRequests() {
        for (int i = 1; i <= MergeRequestPipelinesStore.KEEP_MERGE_REQUESTS + 3; i++) {
            mStore.putPage(mStore.ticket(PATH, i), null, page(false, null, item(i, "a", "x")));
        }
        assertEquals(MergeRequestPipelinesStore.KEEP_MERGE_REQUESTS, mStore.size());
    }
}
