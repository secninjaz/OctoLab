package com.gl4a.adapter;

import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.Pipelines;
import com.gl4a.widget.PartsTextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The pipeline row as PipelineAdapter makes and binds it, in a merge request's Pipelines tab
 * (#390) and a project's pipelines list (#372), laid out at a phone's width with the pipeline
 * gitlab.com answered for gitlab-org/cli !4809: both show the stages' icons with a width, the
 * "where" line shows all of it, the whole branch and the whole source (or short ID), nothing
 * ellipsized, wrapping at its " · " onto another line where it's long (#390, "option B"),
 * and both modes make the same row.
 */
@RunWith(RobolectricTestRunner.class)
// API 35, as the other layout tests (CommitRowLayoutTest): the rows are in GitLab Sans
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
// Real text measuring, so a long branch wraps as on a phone
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PipelineRowLayoutTest {

    private static final int WIDTH = 1080;
    private static final String BRANCH = "fix/issue-8892-skip-telemetry-job-token";

    @Before
    public void giveApp() throws Exception {
        CommitRowLayoutTest.setApp(true);
        // The app's relative time, as its onCreate makes it, for the row's "2 hours ago"
        java.lang.reflect.Field pt = com.gl4a.Gl4Application.class.getDeclaredField("mPt");
        pt.setAccessible(true);
        pt.set(com.gl4a.Gl4Application.get(), new org.ocpsoft.prettytime.PrettyTime());
    }

    @After
    public void forgetApp() throws Exception {
        CommitRowLayoutTest.setApp(false);
    }

    private static CiStatus.Status status(String icon, String text, String name) {
        return new CiStatus.Status(icon, text, text.toLowerCase(java.util.Locale.ROOT), null,
                name, false);
    }

    private static Pipelines.Stage stage(String name, String icon, String text, String status) {
        Pipelines.Stage stage = new Pipelines.Stage();
        stage.name = name;
        stage.detailedStatus = status(icon, text, status);
        return stage;
    }

    /** gitlab.com's newest pipeline of gitlab-org/cli !4809, as read on 20 Dec 2026. */
    static Pipelines.ListItem pipeline(String ref) {
        Pipelines.ListItem item = new Pipelines.ListItem();
        item.id = 3223976092L;
        item.path = "/gitlab-org/cli/-/pipelines/3223976092";
        item.ref = ref;
        item.sha = "2fb62102aa";
        item.source = "merge_request_event";
        item.createdAt = "2026-12-19T12:29:19Z";
        item.detailedStatus = status("status_failed", "Failed", "FAILED");
        GitLabUser user = new GitLabUser();
        user.username = "someone";
        user.name = "Some One";
        item.user = user;
        item.commitShortId = "2fb62102";
        item.commitTitle = "fix(telemetry): debug-log credential kind errors";
        item.stages.add(stage("application-security-testing", "status_warning", "Warning",
                "SUCCESS"));
        item.stages.add(stage("checks", "status_failed", "Failed", "FAILED"));
        item.stages.add(stage("documentation", "status_failed", "Failed", "FAILED"));
        item.stages.add(stage("test", "status_failed", "Failed", "FAILED"));
        return item;
    }

    /** The row as PipelineAdapter makes and binds it, laid out at a phone's width. */
    static View row(Pipelines.ListItem item, boolean projectList) {
        CommitRowLayoutTest.Screen context = new CommitRowLayoutTest.Screen();
        PipelineAdapter adapter = new PipelineAdapter(context, projectList);
        adapter.add(item);
        FrameLayout parent = new FrameLayout(context);
        RecyclerView.ViewHolder holder = adapter.onCreateViewHolder(parent,
                adapter.getItemViewType(0));
        adapter.onBindViewHolder(holder, 0);
        View row = holder.itemView;
        row.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        return row;
    }

    /** The stages' icons: the last of the text column's views. */
    private static LinearLayout stages(View row) {
        ViewGroup text = (ViewGroup) row.findViewById(R.id.tv_extra).getParent();
        return (LinearLayout) text.getChildAt(text.getChildCount() - 1);
    }

    /** The "where" line, made in code (PipelineAdapter, #390). */
    private static PartsTextView where(View row) {
        return row.findViewById(R.id.tv_where);
    }

    /** What the line shows, as read: its no-break spaces as spaces, its word joiners gone. */
    private static String shown(TextView view) {
        return view.getText().toString().replace("\u2060", "").replace('\u00a0', ' ');
    }

    /**
     * All of the line laid out, nothing ellipsized on any line, with no limit on its lines,
     * and each line within the view's width.
     */
    private static void assertNothingCut(TextView view, String expected) {
        assertEquals(expected, shown(view));
        Layout layout = view.getLayout();
        assertNotNull(layout);
        assertEquals(Integer.MAX_VALUE, view.getMaxLines());
        assertEquals(view.getText().length(), layout.getLineEnd(layout.getLineCount() - 1));
        for (int line = 0; line < layout.getLineCount(); line++) {
            assertEquals(expected + " line " + line, 0, layout.getEllipsisCount(line));
            assertTrue(expected + " line " + line + " wider than the view: "
                    + layout.getLineMax(line) + " in " + view.getWidth() + " \""
                    + view.getText().subSequence(layout.getLineStart(line),
                            layout.getLineEnd(line)) + "\"",
                    layout.getLineMax(line) <= view.getWidth() - view.getTotalPaddingLeft()
                            - view.getTotalPaddingRight() + 1);
        }
        assertEquals(layout.getHeight() + view.getTotalPaddingTop()
                + view.getTotalPaddingBottom(), view.getHeight());
    }

    /** Each line after the first starts at a part: the line before ends with " · ". */
    private static void assertBrokenAtSeparators(TextView view) {
        Layout layout = view.getLayout();
        String text = view.getText().toString();
        for (int line = 1; line < layout.getLineCount(); line++) {
            String before = text.substring(0, layout.getLineStart(line));
            assertTrue(shown(view) + ": line " + line + " doesn't start at a part",
                    before.endsWith("\u00a0· "));
        }
    }

    /** The text, whole on one of the view's lines. */
    private static void assertOnOneLine(TextView view, String part) {
        String text = view.getText().toString();
        String shown = shown(view);
        int at = shown.indexOf(part);
        assertTrue(shown + " has no " + part, at >= 0);
        // The same place in the text as laid out, with its word joiners
        int start = indexInText(text, at);
        int end = indexInText(text, at + part.length() - 1);
        Layout layout = view.getLayout();
        assertEquals(part + " split in " + shown, layout.getLineForOffset(start),
                layout.getLineForOffset(end));
    }

    private static int indexInText(String text, int shownIndex) {
        int seen = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\u2060') continue;
            if (seen++ == shownIndex) return i;
        }
        throw new AssertionError(shownIndex + " not in " + text);
    }

    @Test
    public void bothModes__stageIconsDrawnWithAWidth() {
        for (boolean projectList : new boolean[] { false, true }) {
            LinearLayout stages = stages(row(pipeline(BRANCH), projectList));
            assertEquals(View.VISIBLE, stages.getVisibility());
            assertEquals(4, stages.getChildCount());
            for (int i = 0; i < stages.getChildCount(); i++) {
                View icon = stages.getChildAt(i);
                assertTrue("mode " + projectList + " icon " + i, icon.getWidth() > 0);
                assertTrue(icon.getHeight() > 0);
            }
            assertTrue(stages.getChildAt(0).getContentDescription().toString()
                    .contains("application-security-testing"));
        }
    }

    @Test
    public void noStages__noStageRow() {
        Pipelines.ListItem item = pipeline(BRANCH);
        item.stages.clear();
        assertEquals(View.GONE, stages(row(item, false)).getVisibility());
    }

    /**
     * A merge request's tab shown from its Commits tab's answer first (#390,
     * MergeRequestPipelinesStore.firstPage): the row without its stages keeps their place, and
     * bound again in the same holder with its page's stages it's the same height, so nothing
     * in the list moves and no row is made anew.
     */
    @Test
    public void shownBeforeItsStages__keepsTheirPlace_thenTheSameRowWithThem() {
        CommitRowLayoutTest.Screen context = new CommitRowLayoutTest.Screen();
        PipelineAdapter adapter = new PipelineAdapter(context, false);
        Pipelines.ListItem kept = pipeline(BRANCH);
        kept.stages.clear();
        kept.stagesPending = true;
        adapter.add(kept);
        FrameLayout parent = new FrameLayout(context);
        RecyclerView.ViewHolder holder = adapter.onCreateViewHolder(parent,
                adapter.getItemViewType(0));
        adapter.onBindViewHolder(holder, 0);
        View row = holder.itemView;
        int before = measure(row);
        LinearLayout stages = stages(row);
        assertEquals(View.INVISIBLE, stages.getVisibility());
        assertEquals(0, stages.getChildCount());

        // Its page comes: the same holder, bound again with the stages
        adapter.clear();
        adapter.add(pipeline(BRANCH));
        adapter.onBindViewHolder(holder, 0);
        int after = measure(row);
        assertEquals(View.VISIBLE, stages.getVisibility());
        assertEquals(4, stages.getChildCount());
        assertEquals(before, after);
        assertEquals(row(pipeline(BRANCH), false).getHeight(), after);
    }

    private static int measure(View row) {
        row.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        return row.getHeight();
    }

    /**
     * The approved line at a phone's width (#390, "option B"): the whole branch and the
     * whole source, nothing cut, the number and the source each on one line; who and when on
     * their own line below. In the info line's size (14sp, #379) wrapping inside the branch
     * saves no line here (12sp's two lines need three now), so it's broken at its " · " only,
     * the branch whole on its own line: the line grows by two lines.
     */
    @Test
    public void mergeRequestTab_longBranch__threeLinesBrokenAtTheSeparators() {
        View row = row(pipeline(BRANCH), false);
        PartsTextView where = where(row);
        String line = "#3223976092 · " + BRANCH + " · Merge Request";
        assertNothingCut(where, line);
        assertEquals(3, where.getLineCount());
        assertBrokenAtSeparators(where);
        assertOnOneLine(where, "#3223976092");
        assertOnOneLine(where, BRANCH);
        assertOnOneLine(where, "Merge Request");
        // Taller than with a short branch, by its two more lines only
        View shortRow = row(pipeline("main"), false);
        assertTrue(where.getHeight() > 2 * where(shortRow).getHeight());
        assertTrue(where.getHeight() < 3 * where(shortRow).getHeight());
        assertEquals(shortRow.getHeight() + where.getHeight() - where(shortRow).getHeight(),
                row.getHeight());
        // In the text column, at its width
        ViewGroup text = (ViewGroup) where.getParent();
        assertEquals(text.getWidth(), where.getWidth());
        // Who and when on their own line, below
        TextView who = row.findViewById(R.id.tv_extra);
        assertEquals("Some One · ", who.getText().toString().substring(0, 11));
        assertEquals(1, who.getLineCount());
        assertEquals(where.getBottom(), who.getTop());
    }

    /**
     * In the info line's size (14sp, #379) broken only at a " · " this would take three lines,
     * so the branch wraps inside itself: two lines, the number and the short ID whole.
     */
    @Test
    public void projectList_longBranch__allOfItAndTheShortIdWhole() {
        View row = row(pipeline(BRANCH), true);
        PartsTextView where = where(row);
        assertNothingCut(where, "#3223976092 · " + BRANCH + " · 2fb62102");
        assertEquals(2, where.getLineCount());
        assertOnOneLine(where, "#3223976092");
        assertOnOneLine(where, "2fb62102");
    }

    /** Large text (w360dp xxhdpi, the class's, at a font scale of 1.3), in both modes. */
    @Test
    @Config(fontScale = 1.3f)
    public void largeFont__theWholeBranchAndTheWholeSource() {
        for (boolean projectList : new boolean[] { false, true }) {
            View row = row(pipeline(BRANCH), projectList);
            assertEquals(1.3f, row.getResources().getConfiguration().fontScale, 0.001f);
            String source = projectList ? "2fb62102" : "Merge Request";
            PartsTextView where = where(row);
            assertNothingCut(where, "#3223976092 · " + BRANCH + " · " + source);
            assertTrue("mode " + projectList, where.getLineCount() >= 2);
            assertOnOneLine(where, "#3223976092");
            assertOnOneLine(where, source);
            TextView who = row.findViewById(R.id.tv_extra);
            assertEquals(where.getBottom(), who.getTop());
        }
    }

    /**
     * A branch longer than a whole line wraps inside itself, all of it still shown: a line
     * is never cut. At a font scale of 1.3.
     */
    @Test
    @Config(fontScale = 1.3f)
    public void branchLongerThanALine__wrapsInsideItNothingCut() {
        String branch = "feature/a-very-long-branch-name-that-is-longer-than-the-whole-line";
        for (boolean projectList : new boolean[] { false, true }) {
            View row = row(pipeline(branch), projectList);
            PartsTextView where = where(row);
            String source = projectList ? "2fb62102" : "Merge Request";
            assertNothingCut(where, "#3223976092 · " + branch + " · " + source);
            assertTrue(where.getLineCount() >= 3);
            assertOnOneLine(where, "#3223976092");
            assertOnOneLine(where, source);
        }
    }

    @Test
    public void whereLine__readAsOneItemWithTheWholeBranch() {
        for (boolean projectList : new boolean[] { false, true }) {
            View row = row(pipeline(BRANCH), projectList);
            PartsTextView where = where(row);
            String line = "#3223976092 · " + BRANCH
                    + (projectList ? " · 2fb62102" : " · Merge Request");
            assertEquals(line, where.getContentDescription().toString());
            assertEquals(line, where.getPartsText());
            assertTrue(where.isImportantForAccessibility());
        }
    }

    /** As row_ci_job's tv_extra: its text appearance, GitLab Sans, a row's narrower text. */
    @Test
    public void whereLine__looksAsTheWhoLine() {
        View row = row(pipeline(BRANCH), false);
        TextView where = where(row);
        TextView who = row.findViewById(R.id.tv_extra);
        assertEquals(0.92f, where.getTextScaleX(), 0f);
        assertEquals(who.getTextScaleX(), where.getTextScaleX(), 0f);
        assertEquals(who.getTextSize(), where.getTextSize(), 0f);
        // GitLab Sans, as wide
        String sample = "#3223976092 · " + BRANCH + " · Merge Request";
        assertEquals(who.getPaint().measureText(sample), where.getPaint().measureText(sample),
                0f);
        assertEquals(who.getPaint().getFontMetricsInt(null),
                where.getPaint().getFontMetricsInt(null));
        assertEquals(who.getTextColors(), where.getTextColors());
        assertEquals(who.getLineHeight(), where.getLineHeight());
    }

    /**
     * A short branch: one line, the source right after it. Pinned at 1080px in the lists'
     * title and info line (#379): a 57px line (49px in #390b's 12sp) and a 382px row (287px;
     * the 18sp title takes two lines here, 136px).
     */
    @Test
    public void shortBranch__oneLine() {
        for (boolean projectList : new boolean[] { false, true }) {
            View row = row(pipeline("main"), projectList);
            PartsTextView where = where(row);
            assertNothingCut(where, "#3223976092 · main · "
                    + (projectList ? "2fb62102" : "Merge Request"));
            assertEquals(1, where.getLineCount());
            assertEquals(57, where.getHeight());
            assertEquals(row.<View>findViewById(R.id.tv_extra).getHeight(), where.getHeight());
            assertEquals(136, row.<View>findViewById(R.id.tv_name).getHeight());
            assertEquals(382, row.getHeight());
        }
    }

    /**
     * At a font scale of 1.3 (#379; #390b's 63px line and 400px row): a 76px line, and a
     * 447px row in the project's list. The merge request tab's longer "Merge Request" takes a
     * second line at this size, at its " · " (142px line, 513px row).
     */
    @Test
    @Config(fontScale = 1.3f)
    public void shortBranch_largeFont__pinnedHeights() {
        View list = row(pipeline("main"), true);
        assertEquals(1, where(list).getLineCount());
        assertEquals(76, where(list).getHeight());
        assertEquals(447, list.getHeight());

        View tab = row(pipeline("main"), false);
        PartsTextView where = where(tab);
        assertNothingCut(where, "#3223976092 · main · Merge Request");
        assertEquals(2, where.getLineCount());
        assertBrokenAtSeparators(where);
        assertEquals(142, where.getHeight());
        assertEquals(513, tab.getHeight());
    }

    private static View issueRow() {
        CommitRowLayoutTest.Screen context = new CommitRowLayoutTest.Screen();
        return LayoutInflater.from(context)
                .inflate(R.layout.row_issue, new FrameLayout(context), false);
    }

    /**
     * The title as other lists' titles, the line under it as their info line (#379): sizes as
     * a work item row's, both at 0.92, in both modes. The duration stays as it was.
     */
    @Test
    public void bothModes__titleAndInfoLineAsTheIssueRows() {
        View issue = issueRow();
        TextView issueTitle = issue.findViewById(R.id.tv_desc);
        TextView issueInfo = issue.findViewById(R.id.tv_number);
        float sp = issue.getResources().getDisplayMetrics().scaledDensity;
        for (boolean projectList : new boolean[] { false, true }) {
            View row = row(pipeline(BRANCH), projectList);
            TextView title = row.findViewById(R.id.tv_name);
            assertEquals(issueTitle.getTextSize(), title.getTextSize(), 0f);
            // Medium (18sp), no longer Small (14sp)
            assertEquals(18f * sp, title.getTextSize(), 0.01f);
            assertEquals(issueTitle.getCurrentTextColor(), title.getCurrentTextColor());
            assertEquals(0.92f, title.getTextScaleX(), 0f);
            for (TextView info : new TextView[] { where(row), row.findViewById(R.id.tv_extra) }) {
                assertEquals(issueInfo.getTextSize(), info.getTextSize(), 0f);
                // Small (14sp), no longer VerySmall (12sp)
                assertEquals(14f * sp, info.getTextSize(), 0.01f);
                assertEquals(issueInfo.getCurrentTextColor(), info.getCurrentTextColor());
                assertEquals(0.92f, info.getTextScaleX(), 0f);
            }
            TextView duration = row.findViewById(R.id.tv_duration);
            assertEquals(12f * sp, duration.getTextSize(), 0.01f);
            assertEquals(0.92f, duration.getTextScaleX(), 0f);
        }
    }

    /**
     * The pipeline page's job rows (PipelineTabFragment, through the same
     * PipelineAdapter.setListRowText): the list rows' title and info line.
     */
    @Test
    public void pipelinePagesJobRow__titleAndInfoLineAsTheListRows() {
        CommitRowLayoutTest.Screen context = new CommitRowLayoutTest.Screen();
        View job = LayoutInflater.from(context)
                .inflate(R.layout.row_ci_job, new FrameLayout(context), false);
        PipelineAdapter.setListRowText(job);
        View row = row(pipeline(BRANCH), false);
        for (int id : new int[] { R.id.tv_name, R.id.tv_extra, R.id.tv_duration }) {
            TextView a = job.findViewById(id);
            TextView b = row.findViewById(id);
            assertEquals(b.getTextSize(), a.getTextSize(), 0f);
            assertEquals(b.getTextScaleX(), a.getTextScaleX(), 0f);
            assertEquals(b.getCurrentTextColor(), a.getCurrentTextColor());
            assertEquals(b.getTypeface(), a.getTypeface());
        }
        View issue = issueRow();
        assertEquals(((TextView) issue.findViewById(R.id.tv_desc)).getTextSize(),
                ((TextView) job.findViewById(R.id.tv_name)).getTextSize(), 0f);
        assertEquals(((TextView) issue.findViewById(R.id.tv_number)).getTextSize(),
                ((TextView) job.findViewById(R.id.tv_extra)).getTextSize(), 0f);
    }

    @Test
    public void mergeRequestsOwnRef__noBranchTheSourceWhole() {
        View row = row(pipeline("refs/merge-requests/4809/head"), false);
        PartsTextView where = where(row);
        assertNothingCut(where, "#3223976092 · Merge Request");
        assertEquals(1, where.getLineCount());
    }

    /** The same line bound again, in the same holder, for a shorter branch: one line again. */
    @Test
    public void reboundForAShortBranch__oneLineAgain() {
        CommitRowLayoutTest.Screen context = new CommitRowLayoutTest.Screen();
        PipelineAdapter adapter = new PipelineAdapter(context, false);
        adapter.add(pipeline(BRANCH));
        RecyclerView.ViewHolder holder = adapter.onCreateViewHolder(new FrameLayout(context),
                adapter.getItemViewType(0));
        adapter.onBindViewHolder(holder, 0);
        measure(holder.itemView);
        assertEquals(3, where(holder.itemView).getLineCount());
        adapter.clear();
        adapter.add(pipeline("main"));
        adapter.onBindViewHolder(holder, 0);
        measure(holder.itemView);
        assertNothingCut(where(holder.itemView), "#3223976092 · main · Merge Request");
        assertEquals(1, where(holder.itemView).getLineCount());
        assertEquals(row(pipeline("main"), false).getHeight(), holder.itemView.getHeight());
    }

    /**
     * Both modes make the same row; only the "where" line's last item differs. In the info
     * line's size (#379) the long branch's line takes 3 lines with the tab's "Merge Request"
     * and 2 with the list's short ID, so there the rows differ by that line's height only.
     */
    @Test
    public void bothModes__theSameRow() {
        for (String ref : new String[] { BRANCH, "main" }) {
            View tab = row(pipeline(ref), false);
            View list = row(pipeline(ref), true);
            int whereDiff = where(tab).getHeight() - where(list).getHeight();
            assertEquals(ref, tab.getHeight(), list.getHeight() + whereDiff);
            assertEquals(structure(tab), structure(list));
            for (int id : new int[] { R.id.tv_name, R.id.tv_where, R.id.tv_extra }) {
                View a = tab.findViewById(id);
                View b = list.findViewById(id);
                assertEquals(a.getTop(), b.getTop() + (id == R.id.tv_extra ? whereDiff : 0));
                if (id != R.id.tv_where) assertEquals(a.getHeight(), b.getHeight());
                assertEquals(a.getWidth(), b.getWidth());
                if (id != R.id.tv_where) {
                    assertEquals(((TextView) a).getText().toString(),
                            ((TextView) b).getText().toString());
                }
            }
            assertEquals(where(tab).getLineCount(),
                    where(list).getLineCount() + (ref.equals("main") ? 0 : 1));
            LinearLayout a = stages(tab);
            LinearLayout b = stages(list);
            assertEquals(a.getTop(), b.getTop() + whereDiff);
            assertEquals(a.getChildCount(), b.getChildCount());
            for (int i = 0; i < a.getChildCount(); i++) {
                assertEquals(a.getChildAt(i).getWidth(), b.getChildAt(i).getWidth());
                assertEquals(a.getChildAt(i).getLeft(), b.getChildAt(i).getLeft());
            }
            // Only the last item differs, as approved: the source in the tab, the short ID
            // in the project's list
            assertTrue(shown(where(tab)).endsWith(" · Merge Request"));
            assertTrue(shown(where(list)).endsWith(" · 2fb62102"));
        }
    }

    /** The row's views, by class, id and visibility, in order. */
    private static List<String> structure(View view) {
        List<String> out = new ArrayList<>();
        collect(view, out);
        return out;
    }

    private static void collect(View view, List<String> out) {
        out.add(view.getClass().getSimpleName() + "#" + view.getId() + ":"
                + view.getVisibility());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
        }
    }
}
