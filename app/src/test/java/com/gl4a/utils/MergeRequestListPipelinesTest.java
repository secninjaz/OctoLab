package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabIssue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Observable;
import io.reactivex.schedulers.Schedulers;
import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * How rows of a merge request list that spans projects get their pipeline status icons (#372):
 * a page's merge requests asked in one request by their projects, their place kept while it's
 * asked, the answer put on the right rows of each project, a row without a pipeline left
 * without an icon, a failure ending the wait without asking again, and an answer after the
 * list is gone or refreshed ignored. With a fake GitLab, on the calling thread; Robolectric
 * for the rows' web addresses.
 */
@RunWith(RobolectricTestRunner.class)
public class MergeRequestListPipelinesTest {

    /** GitLab: what it was asked, and its answer. */
    private static final class FakeLoader implements MergeRequestListPipelines.Loader {
        boolean asks = true;
        final List<Map<String, List<Integer>>> asked = new ArrayList<>();
        Observable<Map<String, Pipelines.Summary>> answer = Observable.empty();

        @Override
        public boolean asks() {
            return asks;
        }

        @Override
        public Observable<Map<String, Pipelines.Summary>> load(
                Map<String, List<Integer>> iids) {
            asked.add(iids);
            return answer;
        }
    }

    private final FakeLoader mLoader = new FakeLoader();
    private final MergeRequestListPipelines mPipelines = new MergeRequestListPipelines(
            mLoader, Schedulers.trampoline(), Schedulers.trampoline());
    private final List<List<GitLabIssue>> mFound = new ArrayList<>();

    private static GitLabIssue mr(String project, int iid) {
        GitLabIssue row = new GitLabIssue();
        row.iid = iid;
        row.webUrl = "https://gitlab.example.com/" + project + "/-/merge_requests/" + iid;
        return row;
    }

    private static GitLabIssue issue(String project, int iid) {
        GitLabIssue row = new GitLabIssue();
        row.iid = iid;
        row.webUrl = "https://gitlab.example.com/" + project + "/-/issues/" + iid;
        return row;
    }

    private static Pipelines.Summary status(String name) {
        Map<String, Object> pipeline = new HashMap<>();
        pipeline.put("status", name);
        Pipelines.Summary s = new Pipelines.Summary();
        s.detailedStatus = CiStatus.Status.ofPipeline(pipeline);
        return s;
    }

    private void fill(List<?> rows) {
        mPipelines.fill(rows, mFound::add);
    }

    @Test
    public void aPage_oneRequest_groupedByProject_onlyItsMergeRequests() {
        GitLabIssue a1 = mr("group/app", 1);
        GitLabIssue a2 = mr("group/app", 2);
        GitLabIssue b1 = mr("deep/sub/lib", 1);
        PublishSubject<Map<String, Pipelines.Summary>> answer = PublishSubject.create();
        mLoader.answer = answer;
        fill(Arrays.asList(a1, issue("group/app", 3), b1, "a section", a2));

        assertEquals(1, mLoader.asked.size());
        Map<String, List<Integer>> asked = mLoader.asked.get(0);
        assertEquals(Arrays.asList("group/app", "deep/sub/lib"),
                new ArrayList<>(asked.keySet()));
        assertEquals(Arrays.asList(1, 2), asked.get("group/app"));
        assertEquals(Arrays.asList(1), asked.get("deep/sub/lib"));
        // Shown at once, keeping the icon's place
        assertTrue(a1.pipelinePending);
        assertTrue(b1.pipelinePending);
        assertTrue(mFound.isEmpty());

        // The same number in two projects: each row gets its own project's
        Map<String, Pipelines.Summary> found = new HashMap<>();
        found.put(Pipelines.mergeRequestKey("group/app", 1), status("FAILED"));
        found.put(Pipelines.mergeRequestKey("group/app", 2), null);
        found.put(Pipelines.mergeRequestKey("deep/sub/lib", 1), status("SUCCESS"));
        answer.onNext(found);
        answer.onComplete();

        assertEquals("FAILED", a1.pipelineStatus.name);
        assertEquals("SUCCESS", b1.pipelineStatus.name);
        // GitLab answered no pipeline: no icon
        assertNull(a2.pipelineStatus);
        assertFalse(a1.pipelinePending || a2.pipelinePending || b1.pipelinePending);
        assertEquals(1, mFound.size());
        assertEquals(Arrays.asList(a1, b1, a2), mFound.get(0));
    }

    @Test
    public void rowsAskedAbout_notAskedAgain_nextPageItsOwnRequest() {
        GitLabIssue a1 = mr("g/a", 1);
        fill(Arrays.asList(a1));
        // Shown again (turned): nothing asked
        fill(Arrays.asList(a1));
        assertEquals(1, mLoader.asked.size());
        // The next page
        fill(Arrays.asList(mr("g/a", 2), mr("g/b", 9)));
        assertEquals(2, mLoader.asked.size());
        assertEquals(2, mLoader.asked.get(1).size());
    }

    @Test
    public void aSplitPage_eachAnswerAsItComes() {
        GitLabIssue a = mr("g/a", 1);
        GitLabIssue b = mr("g/b", 1);
        PublishSubject<Map<String, Pipelines.Summary>> answer = PublishSubject.create();
        mLoader.answer = answer;
        fill(Arrays.asList(a, b));
        Map<String, Pipelines.Summary> first = new HashMap<>();
        first.put(Pipelines.mergeRequestKey("g/a", 1), status("RUNNING"));
        answer.onNext(first);
        assertEquals("RUNNING", a.pipelineStatus.name);
        assertFalse(a.pipelinePending);
        // Still asked in the next query
        assertTrue(b.pipelinePending);
        assertEquals(1, mPipelines.requestsInFlight());
        answer.onComplete();
        assertFalse(b.pipelinePending);
        assertNull(b.pipelineStatus);
    }

    @Test
    public void finishedPages_notKept() {
        fill(Arrays.asList(mr("g/a", 1)));
        mLoader.answer = Observable.error(new IOException("timeout"));
        fill(Arrays.asList(mr("g/a", 2)));
        PublishSubject<Map<String, Pipelines.Summary>> open = PublishSubject.create();
        mLoader.answer = open;
        fill(Arrays.asList(mr("g/a", 3)));
        // Only the page still being asked
        assertEquals(1, mPipelines.requestsInFlight());
        open.onComplete();
        assertEquals(0, mPipelines.requestsInFlight());
    }

    @Test
    public void refusedOrFailed_noIcons_noWait_notAskedAgain() {
        GitLabIssue a = mr("g/a", 1);
        mLoader.answer = Observable.error(new IOException("timeout"));
        fill(Arrays.asList(a));
        assertFalse(a.pipelinePending);
        assertNull(a.pipelineStatus);
        assertTrue("its place kept", a.pipelinePlaceKept);
        assertEquals(1, mFound.size());
        assertSame(a, mFound.get(0).get(0));
        // Shown again: not asked again until the list is refreshed
        fill(Arrays.asList(a));
        assertEquals(1, mLoader.asked.size());
    }

    @Test
    public void notAskedWhereRemembered_rowsStillKeepThePlace() {
        mLoader.asks = false;
        GitLabIssue a = mr("g/a", 1);
        fill(Arrays.asList(a));
        assertTrue(mLoader.asked.isEmpty());
        assertFalse(a.pipelinePending);
        assertFalse(a.pipelineAsked);
        // The same column as on a server that is asked
        assertTrue(a.pipelinePlaceKept);
        assertTrue(mFound.isEmpty());
    }

    @Test
    public void noPipelineOrRefused_keepThePlace() {
        GitLabIssue none = mr("g/a", 1);
        GitLabIssue refused = mr("g/a", 2);
        GitLabIssue issue = issue("g/a", 3);
        Map<String, Pipelines.Summary> found = new HashMap<>();
        // GitLab: no pipeline for 1; 2 left out of the answer (not allowed to see it)
        found.put(Pipelines.mergeRequestKey("g/a", 1), null);
        mLoader.answer = Observable.just(found);
        fill(Arrays.asList(none, refused, issue));
        assertNull(none.pipelineStatus);
        assertNull(refused.pipelineStatus);
        assertFalse(none.pipelinePending || refused.pipelinePending);
        assertTrue(none.pipelinePlaceKept);
        assertTrue(refused.pipelinePlaceKept);
        // Not a merge request: left alone
        assertFalse(issue.pipelinePlaceKept);
    }

    @Test
    public void listGoneOrRefreshed_placeStillKept() {
        GitLabIssue a = mr("g/a", 1);
        mLoader.answer = PublishSubject.create();
        fill(Arrays.asList(a));
        mPipelines.cancel();
        assertTrue(a.pipelinePlaceKept);
        GitLabIssue b = mr("g/a", 2);
        fill(Arrays.asList(b));
        mPipelines.reset();
        assertTrue(b.pipelinePlaceKept);
    }

    @Test
    public void listGone_answerIgnored_askedWhenShownAgain() {
        GitLabIssue a = mr("g/a", 1);
        PublishSubject<Map<String, Pipelines.Summary>> answer = PublishSubject.create();
        mLoader.answer = answer;
        fill(Arrays.asList(a));
        mPipelines.cancel();
        assertFalse(answer.hasObservers());
        assertFalse(a.pipelinePending);
        assertTrue(mFound.isEmpty());
        // The screen made again with the same rows asks for them
        fill(Arrays.asList(a));
        assertEquals(2, mLoader.asked.size());
    }

    @Test
    public void refresh_asksEveryRowAgain_staleAnswerIgnored() {
        GitLabIssue a = mr("g/a", 1);
        Map<String, Pipelines.Summary> found = new HashMap<>();
        found.put(Pipelines.mergeRequestKey("g/a", 1), status("SUCCESS"));
        mLoader.answer = Observable.just(found);
        fill(Arrays.asList(a));
        assertEquals("SUCCESS", a.pipelineStatus.name);

        PublishSubject<Map<String, Pipelines.Summary>> stale = PublishSubject.create();
        mLoader.answer = stale;
        GitLabIssue b = mr("g/a", 2);
        fill(Arrays.asList(b));
        mPipelines.reset();
        assertFalse(stale.hasObservers());
        // The same rows shown after the refresh are asked again
        mLoader.answer = Observable.empty();
        fill(Arrays.asList(a, b));
        assertEquals(3, mLoader.asked.size());
        assertEquals(Arrays.asList(1, 2), mLoader.asked.get(2).get("g/a"));
    }
}
