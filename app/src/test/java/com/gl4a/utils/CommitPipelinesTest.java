package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabCommit;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * How commit rows get their pipeline statuses (#398), the parts that need no Android: which
 * batches of a comparison are asked for as it's scrolled (rule 25: only those in view or near
 * it, one request per 25 rows); which rows are asked about, once, and asked again after a
 * failure or a list gone before its answer; and that nothing is asked for a role that may not
 * see the project's pipelines, that rule asked once per list. With a fake project rule and
 * fake answers, on the calling thread.
 */
public class CommitPipelinesTest {

    // ---------------------------------------------------------------------------------------
    // Asking, answers, failures and the role
    // ---------------------------------------------------------------------------------------

    /** The project rule: its answer, and how often it was asked. */
    private static final class FakeAccess implements CommitPipelines.Access {
        Single<Boolean> answer = Single.just(true);
        int asked;

        @Override
        public Single<Boolean> canSeePipelines(String projectPath) {
            asked++;
            return answer;
        }
    }

    /** GitLab's answer about the rows, and how often it was asked. */
    private static final class FakeStatuses implements CommitPipelines.Statuses {
        Single<Map<String, Pipelines.Summary>> answer = Single.just(new HashMap<>());
        int asked;

        @Override
        public Single<Map<String, Pipelines.Summary>> load() {
            asked++;
            return answer;
        }
    }

    private final FakeAccess mAccess = new FakeAccess();
    private final FakeStatuses mStatuses = new FakeStatuses();
    private final List<List<GitLabCommit>> mFound = new ArrayList<>();
    private final CommitPipelines mPipelines = new CommitPipelines(mAccess,
            Schedulers.trampoline(), Schedulers.trampoline());

    private static GitLabCommit commit(String sha) {
        GitLabCommit commit = new GitLabCommit();
        commit.id = sha;
        return commit;
    }

    private static Pipelines.Summary pipeline(long id) {
        Pipelines.Summary s = new Pipelines.Summary();
        s.id = id;
        s.path = "/g/p/-/pipelines/" + id;
        return s;
    }

    private void fill(List<GitLabCommit> rows) {
        mPipelines.fill("g/p", rows, mStatuses, mFound::add);
    }

    @Test
    public void answer__onlyRowsWithAPipelineAreBoundAgain() {
        GitLabCommit a = commit("a"), b = commit("b");
        Map<String, Pipelines.Summary> answer = new HashMap<>();
        Pipelines.Summary found = pipeline(12);
        answer.put("a", found);
        mStatuses.answer = Single.just(answer);
        fill(Arrays.asList(a, b));

        assertEquals(1, mStatuses.asked);
        assertEquals(1, mFound.size());
        assertEquals(Arrays.asList(a), mFound.get(0));
        assertSame(found, a.pipeline);
        assertNull(b.pipeline);
        // Both asked about: neither is asked again when the list is shown again
        assertTrue(a.pipelineAsked);
        assertTrue(b.pipelineAsked);
        fill(Arrays.asList(a, b));
        assertEquals(1, mStatuses.asked);
    }

    @Test
    public void noneFound__nothingBoundAgain() {
        fill(Arrays.asList(commit("a")));
        assertEquals(1, mStatuses.asked);
        assertTrue(mFound.isEmpty());
    }

    @Test
    public void onlyRowsNotAskedAbout() {
        GitLabCommit a = commit("a");
        fill(Arrays.asList(a));
        GitLabCommit b = commit("b");
        fill(Arrays.asList(a, b));
        assertEquals(2, mStatuses.asked);
        // Rows without a SHA aren't asked about
        fill(Arrays.asList(commit(null)));
        assertEquals(2, mStatuses.asked);
    }

    @Test
    public void failure__rowsAsTheyAreAndAskedAgainLater() {
        GitLabCommit a = commit("a");
        mStatuses.answer = Single.error(new RuntimeException("GitLab said no"));
        fill(Arrays.asList(a));
        assertTrue(mFound.isEmpty());
        assertNull(a.pipeline);
        assertFalse(a.pipelineAsked);

        mStatuses.answer = Single.just(new HashMap<>());
        fill(Arrays.asList(a));
        assertEquals(2, mStatuses.asked);
    }

    @Test
    public void listGoneBeforeTheAnswer__askedAgainWhenShownAgain() {
        GitLabCommit a = commit("a");
        mStatuses.answer = Single.never();
        fill(Arrays.asList(a));
        assertTrue(a.pipelineAsked);

        mPipelines.cancel();
        assertFalse(a.pipelineAsked);
        assertTrue(mFound.isEmpty());
        fill(Arrays.asList(a));
        assertEquals(2, mStatuses.asked);
    }

    @Test
    public void answeredRowsStayAskedWhenTheListGoes() {
        GitLabCommit a = commit("a");
        Map<String, Pipelines.Summary> answer = new HashMap<>();
        answer.put("a", pipeline(12));
        mStatuses.answer = Single.just(answer);
        fill(Arrays.asList(a));
        mPipelines.cancel();
        assertTrue(a.pipelineAsked);
    }

    @Test
    public void roleMayNotSeePipelines__nothingAsked() {
        mAccess.answer = Single.just(false);
        GitLabCommit a = commit("a");
        fill(Arrays.asList(a));
        assertEquals(0, mStatuses.asked);
        assertTrue(mFound.isEmpty());
        // The rule, once per list
        fill(Arrays.asList(commit("b")));
        assertEquals(1, mAccess.asked);
        assertEquals(0, mStatuses.asked);
    }

    @Test
    public void ruleAskedOncePerList_andAgainAfterARefresh() {
        fill(Arrays.asList(commit("a")));
        fill(Arrays.asList(commit("b")));
        assertEquals(1, mAccess.asked);
        assertEquals(2, mStatuses.asked);
        // Pull to refresh: the role may have changed
        mPipelines.reset();
        fill(Arrays.asList(commit("c")));
        assertEquals(2, mAccess.asked);
    }

    @Test
    public void noProjectAnswer__shownAsTheOtherRules() {
        // Without the project's answer, GitLab decides: the statuses are asked for
        mAccess.answer = Single.error(new RuntimeException("no project"));
        fill(Arrays.asList(commit("a")));
        assertEquals(1, mStatuses.asked);
    }

    // ---------------------------------------------------------------------------------------
    // A branch's first page: the About tab's last commit and the Commits tab share one request
    // ---------------------------------------------------------------------------------------

    /** What GitLab was asked, by SHAs, and its answer. */
    private final List<List<String>> mAskedShas = new ArrayList<>();
    private Single<Map<String, Pipelines.Summary>> mCommitAnswer = Single.just(new HashMap<>());
    private long mNow = 1_000_000L;
    private final CommitStatusCache mCache = new CommitStatusCache(() -> mNow, () -> "acct",
            (path, shas) -> {
                mAskedShas.add(new ArrayList<>(shas));
                return mCommitAnswer;
            });
    /** The About tab's and the Commits tab's, each its own, sharing the app's kept answers. */
    private final CommitPipelines mAbout = new CommitPipelines(mAccess, Schedulers.trampoline(),
            Schedulers.trampoline(), (path, shas) -> Single.error(new AssertionError()), mCache);
    private final CommitPipelines mCommitsTab = new CommitPipelines(mAccess,
            Schedulers.trampoline(), Schedulers.trampoline(),
            (path, shas) -> Single.error(new AssertionError()), mCache);

    /** The overview's first page: the same commit objects on both tabs. */
    private final List<GitLabCommit> mPage = Arrays.asList(commit("a"), commit("b"),
            commit("c"));

    private void answerWith(String sha, long id) {
        Map<String, Pipelines.Summary> answer = new HashMap<>();
        answer.put(sha, pipeline(id));
        mCommitAnswer = Single.just(answer);
    }

    @Test
    public void aboutFirst__commitsTabTakesItsAnswerWithoutAsking() {
        answerWith("a", 13314);
        List<List<GitLabCommit>> aboutTold = new ArrayList<>();
        mAbout.fillFirstPage("g/p", "main", mPage, false, aboutTold::add);
        assertEquals(1, mAskedShas.size());
        // The whole first page, as the Commits tab asks it
        assertEquals(Arrays.asList("a", "b", "c"), mAskedShas.get(0));
        assertEquals(1, aboutTold.size());

        // The Commits tab within the minute: its rows' statuses at once, no request
        List<GitLabCommit> rows = Arrays.asList(commit("a"), commit("b"), commit("c"));
        List<List<GitLabCommit>> tabTold = new ArrayList<>();
        mCommitsTab.fillFirstPage("G/P", "main", rows, false, tabTold::add);
        assertEquals(1, mAskedShas.size());
        assertEquals(13314, rows.get(0).pipeline.id);
        assertNull(rows.get(1).pipeline);
        assertTrue(rows.get(0).pipelineAsked);
        // Already on the rows before they're bound: nothing to bind again
        assertTrue(tabTold.isEmpty());
    }

    @Test
    public void commitsTabFirst__aboutReusesItsAnswer() {
        answerWith("a", 12);
        mCommitsTab.fillFirstPage("g/p", "main", mPage, false, found -> { });
        GitLabCommit last = commit("a");
        mAbout.fillFirstPage("g/p", "main", Arrays.asList(last), false, found -> { });
        assertEquals(1, mAskedShas.size());
        assertEquals(12, last.pipeline.id);
    }

    @Test
    public void whileTheAnswerIsOnItsWay__bothTakeTheSameRequest() {
        io.reactivex.subjects.SingleSubject<Map<String, Pipelines.Summary>> wire =
                io.reactivex.subjects.SingleSubject.create();
        mCommitAnswer = wire;
        List<List<GitLabCommit>> aboutTold = new ArrayList<>();
        List<List<GitLabCommit>> tabTold = new ArrayList<>();
        List<GitLabCommit> rows = Arrays.asList(commit("a"), commit("b"), commit("c"));
        mAbout.fillFirstPage("g/p", "main", mPage, false, aboutTold::add);
        mCommitsTab.fillFirstPage("g/p", "main", rows, false, tabTold::add);
        assertEquals(1, mAskedShas.size());

        Map<String, Pipelines.Summary> answer = new HashMap<>();
        answer.put("b", pipeline(7));
        wire.onSuccess(answer);
        // Each told of its own rows
        assertEquals(1, aboutTold.size());
        assertEquals(1, tabTold.size());
        assertEquals(7, rows.get(1).pipeline.id);
    }

    @Test
    public void afterAMinute_orAnotherBranch__askedAgain() {
        mAbout.fillFirstPage("g/p", "main", mPage, false, found -> { });
        mNow += CommitStatusCache.KEEP_MS;
        mCommitsTab.fillFirstPage("g/p", "main",
                Arrays.asList(commit("a"), commit("b"), commit("c")), false, found -> { });
        assertEquals(2, mAskedShas.size());
        mCommitsTab.fillFirstPage("g/p", "dev",
                Arrays.asList(commit("a"), commit("b"), commit("c")), false, found -> { });
        assertEquals(3, mAskedShas.size());
    }

    @Test
    public void refresh__askedAgainUnlessTheOtherTabJustDid() {
        mAbout.fillFirstPage("g/p", "main", mPage, true, found -> { });
        // The Commits tab's part of the same refresh: shared
        mCommitsTab.fillFirstPage("g/p", "main",
                Arrays.asList(commit("a"), commit("b"), commit("c")), true, found -> { });
        assertEquals(1, mAskedShas.size());
        // A later refresh asks again
        mNow += CommitStatusCache.FRESH_MS;
        mCommitsTab.fillFirstPage("g/p", "main",
                Arrays.asList(commit("a"), commit("b"), commit("c")), true, found -> { });
        assertEquals(2, mAskedShas.size());
    }

    @Test
    public void failure__notKept() {
        mCommitAnswer = Single.error(new RuntimeException("GitLab said no"));
        mAbout.fillFirstPage("g/p", "main", mPage, false, found -> { });
        assertFalse(mPage.get(0).pipelineAsked);
        mCommitAnswer = Single.just(new HashMap<>());
        mCommitsTab.fillFirstPage("g/p", "main",
                Arrays.asList(commit("a"), commit("b"), commit("c")), false, found -> { });
        assertEquals(2, mAskedShas.size());
    }

    @Test
    public void roleMayNotSeePipelines__firstPageNotAsked() {
        mAccess.answer = Single.just(false);
        mAbout.fillFirstPage("g/p", "main", mPage, false, found -> { });
        assertTrue(mAskedShas.isEmpty());
    }

    @Test
    public void cache__keepsTheNewestBranchesOnly() {
        for (int i = 0; i < CommitStatusCache.KEEP_BRANCHES + 3; i++) {
            mCache.load("g/p", "branch" + i, Arrays.asList("a"), false).subscribe();
            mNow += 1;
        }
        assertEquals(CommitStatusCache.KEEP_BRANCHES, mCache.size());
        // A branch's answer covering fewer commits than asked: asked again
        mCache.load("g/p", "branch12", Arrays.asList("a", "b"), false).subscribe();
        assertEquals(CommitStatusCache.KEEP_BRANCHES + 4, mAskedShas.size());
    }

    // ---------------------------------------------------------------------------------------
    // A comparison's batches
    // ---------------------------------------------------------------------------------------

    private static List<Integer> rows(int count) {
        List<Integer> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) rows.add(i);
        return rows;
    }

    @Test
    public void batchesInView_firstScreen__onlyTheFirstBatch() {
        List<List<Integer>> batches = CommitPipelines.batchesInView(rows(200), 0, 9);
        assertEquals(1, batches.size());
        assertEquals(25, batches.get(0).size());
        assertEquals(Integer.valueOf(0), batches.get(0).get(0));
        // Before the list is laid out: the first batch too
        assertEquals(1, CommitPipelines.batchesInView(rows(200), 0, 0).size());
    }

    @Test
    public void batchesInView_nearTheNext__thatOneToo() {
        // Row 20 in view: row 25 is within reach, so the second batch comes with it
        List<List<Integer>> batches = CommitPipelines.batchesInView(rows(200), 11, 20);
        assertEquals(2, batches.size());
        assertEquals(Integer.valueOf(25), batches.get(1).get(0));
        // Further from it: not yet
        assertEquals(1, CommitPipelines.batchesInView(rows(200), 5, 15).size());
    }

    @Test
    public void batchesInView_scrolledDown__onlyThoseInView() {
        List<List<Integer>> batches = CommitPipelines.batchesInView(rows(200), 102, 111);
        assertEquals(1, batches.size());
        assertEquals(Integer.valueOf(100), batches.get(0).get(0));
        assertEquals(Integer.valueOf(124), batches.get(0).get(24));
    }

    @Test
    public void batchesInView_end__theLastShortBatch() {
        List<List<Integer>> batches = CommitPipelines.batchesInView(rows(60), 52, 59);
        assertEquals(1, batches.size());
        assertEquals(10, batches.get(0).size());
        assertEquals(Integer.valueOf(50), batches.get(0).get(0));
        assertTrue(CommitPipelines.batchesInView(rows(0), 0, 0).isEmpty());
        assertTrue(CommitPipelines.batchesInView(rows(10), -1, -1).isEmpty());
    }
}
