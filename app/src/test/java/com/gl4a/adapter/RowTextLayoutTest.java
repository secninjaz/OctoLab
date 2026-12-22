package com.gl4a.adapter;

import android.content.Context;
import android.graphics.Paint;
import android.text.TextPaint;
import android.text.style.TypefaceSpan;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.utils.AppFonts;
import com.gl4a.widget.IssueLabelSpan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Every text in a list row is as narrow as the titles (RowText, #379), and fixed-width text
 * and pills keep their full width. Goes through the whole inventory of row layouts: a new
 * row_ layout fails {@link #everyRowLayoutIsInTheInventory} until it's listed here, in
 * {@link #ROWS} or, with its reason, in {@link #LEFT_OUT}.
 */
@RunWith(RobolectricTestRunner.class)
// API 35, as the other layout tests (CommitRowLayoutTest): the rows are in GitLab Sans
@Config(sdk = 35)
public class RowTextLayoutTest {

    private static final float ROW = 0.92f;
    private static final float FULL = 1f;

    /**
     * The row layouts, each with its text views that keep their full width: fixed-width text
     * (made so in code with AppFonts.setMonospace, as the adapters do) and pills, badges and
     * text-less buttons. Every other text view in the row must be narrow.
     */
    private static final Map<String, Set<String>> ROWS = new HashMap<>();
    /** Of the full-width views above, those the adapters make fixed-width in code. */
    private static final Set<String> MONOSPACE = new HashSet<>(Arrays.asList(
            "row_release_evidence/tv_evidence_sha",
            "row_search_match/tv_match"));

    static {
        row("open_source_component_item");
        row("row_account_choice");
        row("row_bookmark");
        row("row_branch", "tv_default", "tv_protected");
        row("row_ci_job");
        row("row_ci_note");
        row("row_ci_section");
        row("row_code_search");
        // tv_sha: row text, its ID in the fixed-width span (RowMeta, #398)
        row("row_commit", "tv_signature");
        row("row_download");
        row("row_dropdown_user");
        row("row_feed");
        row("row_feed_item");
        row("row_file_manager");
        row("row_gist");
        row("row_gitlab_picker", "radio", "check");
        row("row_gitlab_picker_message");
        row("row_gravatar_twoline");
        row("row_group_tree_item", "tv_role");
        row("row_issue");
        row("row_issue_label");
        row("row_item_with_description");
        // tv_progress: its layout is shared with the milestone page; MilestoneAdapter
        // narrows it (milestoneRowsProgress)
        row("row_milestone", "tv_status", "tv_progress");
        row("row_milestone_more");
        row("row_notification_header");
        row("row_reaction_details");
        row("row_release");
        row("row_release_evidence", "tv_evidence_sha");
        row("row_repo", "tv_role");
        row("row_scroll_for_more");
        row("row_search_match", "tv_match");
        row("row_search_section");
        row("row_suggestion");
        row("row_suggestion_clear");
        row("row_user");
    }

    /**
     * Layouts deliberately left as they are: page content, not list rows (#379b).
     */
    private static final Set<String> LEFT_OUT = new HashSet<>(Arrays.asList(
            // The conversation of an issue, MR or commit: comments and page body
            "row_timeline_comment", "row_timeline_reply", "row_timeline_review",
            "row_timeline_review_file_details", "row_timeline_diff", "row_timeline_event",
            "row_system_note",
            // The issue page's and issue edit screen's assignees
            "row_assignee",
            // What's new: changelog text, as the About page
            "row_whats_new_section", "row_whats_new_version",
            // The pipeline page's summary above its jobs, and a commit page's changed files
            "pipeline_summary", "commit_filename",
            // The milestone page's summary above its lists
            "milestone_summary",
            // Toolbar spinners: the toolbar is unchanged
            "spinner_item", "search_type_popup", "search_type_small", "user_type_popup",
            "user_type_small",
            // The reactions popup's loading row and divider: no text
            "reaction_details_progress", "reaction_details_divider"));

    private static void row(String layout, String... fullWidth) {
        ROWS.put(layout, new HashSet<>(Arrays.asList(fullWidth)));
    }

    private static Context context() {
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);
    }

    private static int layoutId(String name) throws Exception {
        return R.layout.class.getField(name).getInt(null);
    }

    private static void collect(View view, List<TextView> out) {
        if (view instanceof TextView) out.add((TextView) view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
        }
    }

    private static String idName(View view) {
        return view.getId() == View.NO_ID ? "(no id)"
                : view.getResources().getResourceEntryName(view.getId());
    }

    @Test
    public void everyRowLayoutIsInTheInventory() {
        List<String> missing = new ArrayList<>();
        for (Field field : R.layout.class.getFields()) {
            String name = field.getName();
            if (name.startsWith("row_") && !ROWS.containsKey(name)
                    && !LEFT_OUT.contains(name)) {
                missing.add(name);
            }
        }
        Collections.sort(missing);
        assertTrue("Row layouts in neither ROWS nor LEFT_OUT: " + missing, missing.isEmpty());
    }

    /** A method's or constructor's declaration, its name in group 1. */
    private static final Pattern METHOD = Pattern.compile("\\n[ \\t]+(?:@\\w+\\s+)*"
            + "(?:(?:public|protected|private|static|final|synchronized)\\s+)*"
            + "[\\w<>\\[\\].?, ]+?\\s+(\\w+)\\s*\\([^;{]*?\\)\\s*(?:throws[^{;]*)?\\{");
    private static final Set<String> NOT_METHODS = new HashSet<>(Arrays.asList(
            "if", "for", "while", "switch", "catch", "synchronized", "else", "return", "new",
            "try", "do"));
    private static final Pattern NOT_A_DECLARATION =
            Pattern.compile("^\\s*(?:return|new|else|throw)\\b");
    private static final Pattern CLASS = Pattern.compile("\\bclass\\s+(\\w+)");
    private static final Pattern LAYOUT = Pattern.compile("R\\.layout\\.(\\w+)");
    private static final Pattern ADAPTER_CALL = Pattern.compile("Adapter\\s*(?:<[^>]*>)?\\s*\\(");
    /** Where an adapter makes an item's view. */
    private static final Set<String> ITEM_METHODS = new HashSet<>(Arrays.asList(
            "onCreateViewHolder", "getView", "getDropDownView", "newView", "bindView"));

    private static File sources() {
        for (String path : new String[] { "src/main/java", "app/src/main/java" }) {
            File dir = new File(path);
            if (dir.isDirectory()) return dir;
        }
        throw new AssertionError("app/src/main/java not found from "
                + new File(".").getAbsolutePath());
    }

    private static void javaFiles(File dir, List<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) javaFiles(file, out);
            else if (file.getName().endsWith(".java")) out.add(file);
        }
    }

    /**
     * The layouts the app's adapters and view holders make items from: a layout named in an
     * adapter's onCreateViewHolder, getView, getDropDownView, newView or bindView, in a
     * class whose name ends in Holder, or given to an adapter's constructor.
     */
    private static Map<String, String> itemLayouts() throws Exception {
        List<File> files = new ArrayList<>();
        javaFiles(sources(), files);
        Map<String, String> layouts = new HashMap<>();
        for (File file : files) {
            String source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            List<int[]> methods = new ArrayList<>();
            List<String> methodNames = new ArrayList<>();
            Matcher m = METHOD.matcher(source);
            while (m.find()) {
                if (NOT_METHODS.contains(m.group(1))
                        || NOT_A_DECLARATION.matcher(m.group()).find()) {
                    continue;
                }
                methods.add(new int[] { m.end() });
                methodNames.add(m.group(1));
            }
            List<Integer> classStarts = new ArrayList<>();
            List<String> classNames = new ArrayList<>();
            Matcher c = CLASS.matcher(source);
            while (c.find()) {
                classStarts.add(c.start());
                classNames.add(c.group(1));
            }
            Matcher layout = LAYOUT.matcher(source);
            while (layout.find()) {
                int at = layout.start();
                String method = "";
                for (int i = 0; i < methods.size() && methods.get(i)[0] <= at; i++) {
                    method = methodNames.get(i);
                }
                String cls = "";
                for (int i = 0; i < classStarts.size() && classStarts.get(i) < at; i++) {
                    cls = classNames.get(i);
                }
                String before = source.substring(0, at);
                int stmtStart = Math.max(before.lastIndexOf(';'),
                        Math.max(before.lastIndexOf('{'), before.lastIndexOf('}'))) + 1;
                String statement = before.substring(stmtStart);
                if (ITEM_METHODS.contains(method) || cls.endsWith("Holder")
                        || ADAPTER_CALL.matcher(statement).find()) {
                    layouts.put(layout.group(1), file.getName());
                }
            }
        }
        return layouts;
    }

    /**
     * An item layout not named row_ can't slip through either: every layout the adapters and
     * view holders make items from is in ROWS or LEFT_OUT.
     */
    @Test
    public void everyAdapterItemLayoutIsInTheInventory() throws Exception {
        Map<String, String> layouts = itemLayouts();
        // The scan finds the adapters at all: some known item layouts
        assertTrue(layouts.toString(), layouts.keySet().containsAll(Arrays.asList(
                "row_issue", "row_feed_item", "row_notification_header", "row_ci_job",
                "open_source_component_item", "row_suggestion", "row_account_choice")));
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, String> entry : layouts.entrySet()) {
            if (!ROWS.containsKey(entry.getKey()) && !LEFT_OUT.contains(entry.getKey())) {
                missing.add(entry.getKey() + " (" + entry.getValue() + ")");
            }
        }
        Collections.sort(missing);
        assertTrue("Item layouts in neither ROWS nor LEFT_OUT: " + missing, missing.isEmpty());
    }

    @Test
    public void rowTextIsNarrowFixedWidthAndPillsAreNot() throws Exception {
        Context context = context();
        List<String> wrong = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<String, Set<String>> entry : ROWS.entrySet()) {
            String layout = entry.getKey();
            View row = LayoutInflater.from(context)
                    .inflate(layoutId(layout), new FrameLayout(context), false);
            List<TextView> views = new ArrayList<>();
            collect(row, views);
            for (TextView view : views) {
                String id = idName(view);
                String key = layout + "/" + id;
                if (MONOSPACE.contains(key)) AppFonts.setMonospace(view);
                float expected = entry.getValue().contains(id) ? FULL : ROW;
                if (view.getTextScaleX() != expected) {
                    wrong.add(key + "=" + view.getTextScaleX() + " (expected " + expected + ")");
                }
                checked++;
            }
        }
        assertTrue("Rows' text views with the wrong width: " + wrong, wrong.isEmpty());
        assertTrue(checked > 80);
    }

    @Test
    public void milestoneRowsProgress() {
        Context context = context();
        MilestoneAdapter adapter = new MilestoneAdapter(context, false);
        View row = adapter.onCreateViewHolder(new FrameLayout(context), 2).itemView;
        assertEquals(ROW, ((TextView) row.findViewById(R.id.tv_progress)).getTextScaleX(), 0f);
        // The milestone page's own progress text, from the same layout, stays as it was
        View page = LayoutInflater.from(context)
                .inflate(R.layout.milestone_summary, new FrameLayout(context), false);
        assertEquals(FULL, ((TextView) page.findViewById(R.id.tv_progress)).getTextScaleX(), 0f);
    }

    /** A pipeline row's "where" line, made in code as the row's own (PipelineAdapter, #390). */
    @Test
    public void pipelineRowsWhere() {
        Context context = context();
        View row = new PipelineAdapter(context, false).onCreateViewHolder(
                LayoutInflater.from(context), new FrameLayout(context), 0).itemView;
        assertEquals(ROW, ((TextView) row.findViewById(R.id.tv_where)).getTextScaleX(), 0f);
    }

    @Test
    public void leftOutRowsKeepTheirWidth() throws Exception {
        Context context = context();
        for (String layout : new String[] { "row_timeline_comment", "row_system_note",
                "row_timeline_event" }) {
            View row = LayoutInflater.from(context)
                    .inflate(layoutId(layout), new FrameLayout(context), false);
            List<TextView> views = new ArrayList<>();
            collect(row, views);
            for (TextView view : views) {
                assertEquals(layout + "/" + idName(view), FULL, view.getTextScaleX(), 0f);
            }
        }
    }

    @Test
    public void setMonospaceIsFullWidthInANarrowRow() {
        TextView view = new TextView(context());
        AppFonts.setRowText(view);
        assertEquals(ROW, view.getTextScaleX(), 0f);
        AppFonts.setMonospace(view);
        assertEquals(FULL, view.getTextScaleX(), 0f);
    }

    @Test
    public void monospaceSpanIsFullWidthInANarrowRow() {
        TypefaceSpan span = AppFonts.monospaceSpan();
        TextPaint paint = new TextPaint();
        paint.setTextScaleX(ROW);
        span.updateMeasureState(paint);
        assertEquals(FULL, paint.getTextScaleX(), 0f);
        paint.setTextScaleX(ROW);
        span.updateDrawState(paint);
        assertEquals(FULL, paint.getTextScaleX(), 0f);
        assertEquals("monospace", span.getFamily());
    }

    @Test
    public void labelPillIsFullWidthInANarrowRow() {
        GitLabLabel label = GitLabLabel.builder().name("bug").color("#dc143c").build();
        IssueLabelSpan span = new IssueLabelSpan(context(), label, false);
        Paint paint = new Paint();
        paint.setTextScaleX(ROW);
        span.getSize(paint, "bug", 0, 3, null);
        assertEquals(FULL, paint.getTextScaleX(), 0f);
    }
}
