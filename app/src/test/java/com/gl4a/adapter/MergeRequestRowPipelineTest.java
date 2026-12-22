package com.gl4a.adapter;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.utils.CiStatus;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A merge request row of a list that spans projects (#372): Home's tabs (RepositoryIssueAdapter)
 * and Search (SearchAdapter) draw the pipeline status icon through IssueAdapter's own binding,
 * as a project's merge request list does (#351): the same view, the same size, the same place.
 * While it's asked, the row keeps its place, so nothing moves when it comes; without a
 * pipeline, or when refused or failed, no icon but its place still kept. A project list's row
 * without a status has no place for it, as before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MergeRequestRowPipelineTest {

    @Before
    public void giveApp() throws Exception {
        CommitRowLayoutTest.setApp(true);
    }

    @After
    public void forgetApp() throws Exception {
        CommitRowLayoutTest.setApp(false);
    }

    private static GitLabIssue mergeRequest() {
        GitLabIssue mr = new GitLabIssue();
        mr.iid = 372;
        mr.title = "A merge request in another project, its title long enough to need a"
                + " second line in the row";
        mr.state = "opened";
        mr.createdAt = "2026-12-01T10:00:00.000Z";
        mr.webUrl = "https://gitlab.example.com/group/project/-/merge_requests/372";
        return mr;
    }

    private static CiStatus.Status failed() {
        Map<String, Object> pipeline = new HashMap<>();
        pipeline.put("status", "FAILED");
        pipeline.put("warnings", false);
        return CiStatus.Status.ofPipeline(pipeline);
    }

    private static RecyclerView.ViewHolder holder(RootAdapter<?, ?> adapter) {
        FrameLayout parent = new FrameLayout(adapter.mContext);
        return adapter.onCreateViewHolder(parent, adapter.getItemViewType(0));
    }

    private static View layout(View row) {
        row.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        return row;
    }

    private static View row(RootAdapter<?, ?> adapter) {
        RecyclerView.ViewHolder holder = holder(adapter);
        adapter.onBindViewHolder(holder, 0);
        return layout(holder.itemView);
    }

    @Test
    public void homeRow_drawsTheIcon_asAProjectListRow() {
        GitLabIssue home = mergeRequest();
        home.pipelineStatus = failed();
        RepositoryIssueAdapter homeAdapter =
                new RepositoryIssueAdapter(new CommitRowLayoutTest.Screen());
        homeAdapter.add(home);
        View homeRow = row(homeAdapter);

        GitLabIssue project = mergeRequest();
        project.pipelineStatus = failed();
        IssueAdapter projectAdapter = new IssueAdapter(new CommitRowLayoutTest.Screen());
        projectAdapter.add(project);
        View projectRow = row(projectAdapter);

        ImageView icon = homeRow.findViewById(R.id.iv_pipeline_status);
        ImageView projectIcon = projectRow.findViewById(R.id.iv_pipeline_status);
        assertEquals(View.VISIBLE, icon.getVisibility());
        assertNotNull(icon.getDrawable());
        assertTrue("the icon has a width", icon.getWidth() > 0);
        assertTrue("the icon has a height", icon.getHeight() > 0);
        assertEquals(projectIcon.getWidth(), icon.getWidth());
        assertEquals(projectIcon.getHeight(), icon.getHeight());
        assertEquals(projectIcon.getContentDescription(), icon.getContentDescription());
        assertEquals("status_failed", home.pipelineStatus.iconName());
    }

    @Test
    public void searchRow_whileAsked_keepsThePlace_thenTheIconComes_nothingMoves() {
        GitLabIssue mr = mergeRequest();
        mr.pipelineAsked = true;
        mr.pipelinePending = true;
        SearchAdapter adapter = new SearchAdapter(new CommitRowLayoutTest.Screen(), null);
        adapter.add(mr);
        RecyclerView.ViewHolder holder = holder(adapter);
        // The view was another row's, with its icon, before it's reused for this one
        GitLabIssue before = mergeRequest();
        before.pipelineStatus = failed();
        IssueAdapter.bindPipelineStatus((IssueAdapter.ViewHolder) holder, before);
        adapter.onBindViewHolder(holder, 0);
        View row = layout(holder.itemView);
        ImageView icon = row.findViewById(R.id.iv_pipeline_status);
        View title = row.findViewById(R.id.tv_desc);
        assertEquals(View.INVISIBLE, icon.getVisibility());
        assertTrue("its place kept", icon.getWidth() > 0);
        assertNull(icon.getDrawable());
        assertNull(icon.getContentDescription());
        int titleRight = title.getRight();
        int height = row.getHeight();

        // The answer: only the icon is bound again
        mr.pipelinePending = false;
        mr.pipelineStatus = failed();
        adapter.onBindViewHolder(holder, adapter.getAdapterPositionForIndex(0),
                Collections.singletonList(IssueAdapter.PAYLOAD_PIPELINE));
        layout(row);
        assertEquals(View.VISIBLE, icon.getVisibility());
        assertNotNull(icon.getDrawable());
        assertTrue("the icon has a width", icon.getWidth() > 0);
        assertEquals(titleRight, title.getRight());
        assertEquals(height, row.getHeight());
    }

    /**
     * A Home or Search row asked about (MergeRequestListPipelines): when the answer has no
     * pipeline, or the page's request was refused or failed (both end the wait the same way,
     * MergeRequestListPipelinesTest), the icon's place stays: the title keeps its width.
     */
    private static void noPipeline_keepsThePlace(RootAdapter<?, ?> adapter, GitLabIssue mr) {
        mr.pipelineAsked = true;
        mr.pipelinePending = true;
        mr.pipelinePlaceKept = true;
        RecyclerView.ViewHolder holder = holder(adapter);
        // The view was another row's, with its icon, before it's reused for this one
        GitLabIssue before = mergeRequest();
        before.pipelineStatus = failed();
        IssueAdapter.bindPipelineStatus((IssueAdapter.ViewHolder) holder, before);
        adapter.onBindViewHolder(holder, 0);
        View row = layout(holder.itemView);
        ImageView icon = row.findViewById(R.id.iv_pipeline_status);
        View title = row.findViewById(R.id.tv_desc);
        assertEquals(View.INVISIBLE, icon.getVisibility());
        int titleWidth = title.getWidth();
        int height = row.getHeight();

        // The answer, without a pipeline: only the icon is bound again
        mr.pipelinePending = false;
        adapter.onBindViewHolder(holder, adapter.getAdapterPositionForIndex(0),
                Collections.singletonList(IssueAdapter.PAYLOAD_PIPELINE));
        layout(row);
        assertEquals(View.INVISIBLE, icon.getVisibility());
        assertTrue("its place kept", icon.getWidth() > 0);
        assertNull(icon.getDrawable());
        assertNull(icon.getContentDescription());
        assertEquals(titleWidth, title.getWidth());
        assertEquals(height, row.getHeight());

        // Bound again in full (scrolled back to): still its place, no icon
        adapter.onBindViewHolder(holder, 0);
        layout(row);
        assertEquals(View.INVISIBLE, icon.getVisibility());
        assertNull(icon.getDrawable());
        assertNull(icon.getContentDescription());
        assertEquals(titleWidth, title.getWidth());
    }

    @Test
    public void homeRow_noPipeline_refusedOrFailed_keepsThePlace() {
        GitLabIssue mr = mergeRequest();
        RepositoryIssueAdapter adapter =
                new RepositoryIssueAdapter(new CommitRowLayoutTest.Screen());
        adapter.add(mr);
        noPipeline_keepsThePlace(adapter, mr);
    }

    @Test
    public void searchRow_noPipeline_refusedOrFailed_keepsThePlace() {
        GitLabIssue mr = mergeRequest();
        SearchAdapter adapter = new SearchAdapter(new CommitRowLayoutTest.Screen(), null);
        adapter.add(mr);
        noPipeline_keepsThePlace(adapter, mr);
    }

    @Test
    public void projectListRow_noStatus_noPlace_asBefore() {
        GitLabIssue mr = mergeRequest();
        IssueAdapter adapter = new IssueAdapter(new CommitRowLayoutTest.Screen());
        adapter.add(mr);
        RecyclerView.ViewHolder holder = holder(adapter);
        GitLabIssue before = mergeRequest();
        before.pipelineStatus = failed();
        IssueAdapter.bindPipelineStatus((IssueAdapter.ViewHolder) holder, before);
        adapter.onBindViewHolder(holder, 0);
        View row = layout(holder.itemView);
        assertEquals(View.GONE, row.findViewById(R.id.iv_pipeline_status).getVisibility());
    }

    @Test
    public void notAskedRow_spanningList_keepsThePlace() {
        // A list that spans projects on a server not asked (Pipelines.asksMergeRequestStatuses):
        // MergeRequestListPipelines still keeps the place (MergeRequestListPipelinesTest)
        GitLabIssue mr = mergeRequest();
        mr.pipelinePlaceKept = true;
        RepositoryIssueAdapter adapter =
                new RepositoryIssueAdapter(new CommitRowLayoutTest.Screen());
        adapter.add(mr);
        View row = row(adapter);
        ImageView icon = row.findViewById(R.id.iv_pipeline_status);
        assertEquals(View.INVISIBLE, icon.getVisibility());
        assertTrue("its place kept", icon.getWidth() > 0);
        assertNull(icon.getDrawable());
        assertNull(icon.getContentDescription());
    }

    @Test
    public void notInASpanningList_noPlace_asBefore() {
        // A row MergeRequestListPipelines never saw (a project list, the milestone tab)
        GitLabIssue mr = mergeRequest();
        RepositoryIssueAdapter adapter =
                new RepositoryIssueAdapter(new CommitRowLayoutTest.Screen());
        adapter.add(mr);
        View row = row(adapter);
        assertEquals(View.GONE, row.findViewById(R.id.iv_pipeline_status).getVisibility());
    }
}
