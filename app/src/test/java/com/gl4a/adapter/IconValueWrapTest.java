package com.gl4a.adapter;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.model.GitLabRelease;
import com.gl4a.utils.RowMeta;
import com.gl4a.widget.CenteredIconSpan;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A row's icon-and-value items keep their icon when the line wraps before them (#379): the
 * release rows' tag in portrait ("⊸ 6ed53840 · ⊏ v1.6.8-test-…" lost its ⊏ on the device),
 * the issue rows' milestone and due date, the commit rows' tag. The icon used to sit on a
 * thin space, a space before its value: a wrap could come after them, the icon then ended
 * the line, and Android leaves a line's end spaces out when it draws (Layout.drawText draws
 * to getLineVisibleEnd), so the icon was never drawn. On one line nothing moves.
 */
@RunWith(RobolectricTestRunner.class)
// Real text measuring and line breaking, as the other layout tests
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconValueWrapTest {

    /** The device's tag (#379). */
    private static final String LONG_TAG = "v1.6.8-test-372-379b-392c-395c-398f";

    @Before
    public void giveApp() throws Exception {
        CommitRowLayoutTest.setApp(true);
    }

    @After
    public void forgetApp() throws Exception {
        CommitRowLayoutTest.setApp(false);
    }

    /** An icon span that records its size and where it's drawn, drawing as the real one. */
    static final class Recorder extends ReplacementSpan {
        final ReplacementSpan inner;
        int size = -1;
        final List<float[]> draws = new ArrayList<>();

        Recorder(ReplacementSpan inner) {
            this.inner = inner;
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end,
                @Nullable Paint.FontMetricsInt fm) {
            size = inner.getSize(paint, text, start, end, fm);
            return size;
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end,
                float x, int top, int y, int bottom, @NonNull Paint paint) {
            draws.add(new float[] { x, y });
            inner.draw(canvas, text, start, end, x, top, y, bottom, paint);
        }
    }

    /** {@code text} with each icon span swapped for a Recorder in its place. */
    private static SpannableStringBuilder recording(CharSequence text, List<Recorder> out) {
        SpannableStringBuilder copy = new SpannableStringBuilder(text);
        for (CenteredIconSpan icon : copy.getSpans(0, copy.length(), CenteredIconSpan.class)) {
            int start = copy.getSpanStart(icon);
            int end = copy.getSpanEnd(icon);
            int flags = copy.getSpanFlags(icon);
            copy.removeSpan(icon);
            Recorder recorder = new Recorder(icon);
            copy.setSpan(recorder, start, end, flags);
            out.add(recorder);
        }
        out.sort((a, b) -> copy.getSpanStart(a) - copy.getSpanStart(b));
        return copy;
    }

    /**
     * The text as it was before #379c, and in 1.6.7: each icon on a thin space, a space before
     * its value.
     */
    private static SpannableStringBuilder before379c(CharSequence text) {
        Spanned spanned = (Spanned) text;
        char[] chars = text.toString().toCharArray();
        for (CenteredIconSpan icon : spanned.getSpans(0, text.length(), CenteredIconSpan.class)) {
            int at = spanned.getSpanStart(icon);
            chars[at] = '\u2009';
            chars[at + 1] = ' ';
        }
        SpannableStringBuilder old = new SpannableStringBuilder(new String(chars));
        for (Object span : spanned.getSpans(0, text.length(), Object.class)) {
            old.setSpan(span, spanned.getSpanStart(span), spanned.getSpanEnd(span),
                    spanned.getSpanFlags(span));
        }
        return old;
    }

    /** {@code text} in the row's view at {@code width} px, drawn; its bitmap's pixels. */
    private static int[] draw(TextView view, CharSequence text, int width) {
        view.setText(text);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(view.getMeasuredWidth(),
                Math.max(1, view.getMeasuredHeight()), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(),
                bitmap.getHeight());
        return pixels;
    }

    /**
     * The view's widths at which its line wraps right before the {@code nth} icon's item:
     * the text before it fits and the icon doesn't; and the icon and the space after it fit,
     * its value's first letters don't (the device's case: the wrap came after the icon).
     */
    private static int[] widthsBefore(TextView view, CharSequence text, int nth) {
        CenteredIconSpan icon = icons(text)[nth];
        int at = ((Spanned) text).getSpanStart(icon);
        int padding = view.getTotalPaddingLeft() + view.getTotalPaddingRight();
        float before = Layout.getDesiredWidth(text, 0, at, view.getPaint());
        int iconSize = icon.getSize(view.getPaint(), text, at, at + 1, null);
        float withIcon = Layout.getDesiredWidth(text, 0, at + 2, view.getPaint());
        return new int[] {
                (int) Math.ceil(before) + iconSize / 2 + padding,
                (int) Math.ceil(withIcon) + 1 + padding };
    }

    private static CenteredIconSpan[] icons(CharSequence text) {
        Spanned spanned = (Spanned) text;
        CenteredIconSpan[] icons = spanned.getSpans(0, text.length(), CenteredIconSpan.class);
        Arrays.sort(icons, (a, b) -> spanned.getSpanStart(a) - spanned.getSpanStart(b));
        return icons;
    }

    /**
     * Lays the row's text out at {@code width}, and checks every icon is drawn once, at its
     * size, on its value's line, right before it; and that the {@code wrapped}th icon starts
     * a wrapped line, at its left (-1 for none).
     */
    private static void assertIconsDrawn(TextView view, CharSequence rowText, int width,
            int wrapped) {
        List<Recorder> recorders = new ArrayList<>();
        SpannableStringBuilder text = recording(rowText, recorders);
        draw(view, text, width);
        Layout layout = view.getLayout();
        assertTrue("wraps: " + layout.getLineCount(), wrapped < 0 || layout.getLineCount() > 1);
        for (int i = 0; i < recorders.size(); i++) {
            Recorder recorder = recorders.get(i);
            int at = text.getSpanStart(recorder);
            String what = "icon " + i + " of \"" + text + "\" at " + width + "px";
            assertTrue(what + " has a width", recorder.size > 0);
            assertEquals(what + " drawn once", 1, recorder.draws.size());
            float x = recorder.draws.get(0)[0];
            float y = recorder.draws.get(0)[1];
            int line = layout.getLineForOffset(at);
            // Its value, after the placeholder and the space, on the same line
            assertEquals(what + ": its value on its line", line,
                    layout.getLineForOffset(at + 2));
            assertEquals(what + ": on its line's baseline",
                    layout.getLineBaseline(line), y, 0.5f);
            assertEquals(what + ": in its place", layout.getPrimaryHorizontal(at), x, 0.5f);
            assertTrue(what + ": inside the view",
                    x + recorder.size <= layout.getWidth() + 0.5f);
            if (i == wrapped) {
                assertTrue(what + ": on a wrapped line", line > 0);
                assertEquals(what + ": starts its line", layout.getLineStart(line), at);
                assertEquals(what + ": at the line's left", layout.getLineLeft(line), x, 0.5f);
            }
        }
    }

    /**
     * On one line, nothing moves from before #379c: the same width, the icons and values in
     * the same places, the same pixels.
     */
    private static void assertSingleLineUnchanged(TextView view, CharSequence rowText,
            int width) {
        List<Recorder> nowIcons = new ArrayList<>();
        SpannableStringBuilder now = recording(rowText, nowIcons);
        int[] nowPixels = draw(view, now, width);
        Layout nowLayout = view.getLayout();
        assertEquals("one line", 1, nowLayout.getLineCount());
        float nowWidth = nowLayout.getLineWidth(0);
        float nowMax = nowLayout.getLineMax(0);
        float[] nowX = new float[now.length() + 1];
        for (int i = 0; i <= now.length(); i++) nowX[i] = nowLayout.getPrimaryHorizontal(i);
        int nowHeight = view.getMeasuredHeight();
        int nowBaseline = view.getBaseline();

        List<Recorder> oldIcons = new ArrayList<>();
        SpannableStringBuilder old = recording(before379c(rowText), oldIcons);
        int[] oldPixels = draw(view, old, width);
        Layout oldLayout = view.getLayout();
        assertEquals(1, oldLayout.getLineCount());
        assertEquals("the line's width", oldLayout.getLineWidth(0), nowWidth, 0f);
        assertEquals("the line's measure", oldLayout.getLineMax(0), nowMax, 0f);
        assertEquals("the height", view.getMeasuredHeight(), nowHeight);
        assertEquals("the baseline", view.getBaseline(), nowBaseline);
        for (int i = 0; i <= old.length(); i++) {
            assertEquals("place of " + i + " in \"" + old + "\"",
                    oldLayout.getPrimaryHorizontal(i), nowX[i], 0f);
        }
        assertEquals(oldIcons.size(), nowIcons.size());
        for (int i = 0; i < oldIcons.size(); i++) {
            assertEquals(oldIcons.get(i).size, nowIcons.get(i).size);
            assertEquals(1, nowIcons.get(i).draws.size());
            assertArrayEquals(oldIcons.get(i).draws.get(0), nowIcons.get(i).draws.get(0), 0f);
        }
        assertArrayEquals("the same pixels", oldPixels, nowPixels);
    }

    private static View row(RootAdapter<?, ?> adapter) {
        FrameLayout parent = new FrameLayout(adapter.mContext);
        RecyclerView.ViewHolder holder = adapter.onCreateViewHolder(parent,
                adapter.getItemViewType(0));
        adapter.onBindViewHolder(holder, 0);
        View row = holder.itemView;
        row.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        return row;
    }

    private static TextView releaseDetails(String tag) {
        GitLabRelease release = new GitLabRelease();
        release.tagName = tag;
        release.name = tag;
        GitLabCommit commit = new GitLabCommit();
        commit.id = CommitRowLayoutTest.SHA;
        commit.shortId = "6ed53840";
        release.commit = commit;
        release.assets = new GitLabRelease.Assets();
        release.assets.count = 5;
        release.assets.links = Collections.singletonList(new GitLabRelease.Asset());
        ReleaseAdapter adapter = new ReleaseAdapter(new CommitRowLayoutTest.Screen());
        adapter.add(release);
        return row(adapter).findViewById(R.id.tv_details);
    }

    private static TextView issueNumber() {
        GitLabIssue issue = new GitLabIssue();
        issue.iid = 379;
        issue.title = "An issue";
        issue.state = "opened";
        issue.createdAt = "2026-12-01T10:00:00.000Z";
        issue.webUrl = "https://gitlab.example.com/group/project/-/issues/379";
        issue.milestone = new GitLabMilestone();
        issue.milestone.title = "1.6.8";
        issue.dueDate = "2026-12-24";
        IssueAdapter adapter = new IssueAdapter(new CommitRowLayoutTest.Screen());
        adapter.add(issue);
        return row(adapter).findViewById(R.id.tv_number);
    }

    @Test
    public void releaseRow_deviceTagInPortrait_keepsItsIcon() {
        TextView details = releaseDetails(LONG_TAG);
        CharSequence text = details.getText();
        // As on the device: the phone's width, the tag on the second line
        assertIconsDrawn(details, text, details.getWidth(), 1);
    }

    @Test
    public void releaseRow_wrapBeforeTheTag_keepsItsIcon() {
        TextView details = releaseDetails("v1.6.8");
        CharSequence text = details.getText();
        for (int width : widthsBefore(details, text, 1)) {
            assertIconsDrawn(details, text, width, 1);
        }
    }

    @Test
    public void issueRow_wrapBeforeMilestoneOrDueDate_keepsItsIcon() {
        TextView number = issueNumber();
        CharSequence text = number.getText();
        assertEquals(2, icons(text).length);
        for (int nth = 0; nth < 2; nth++) {
            for (int width : widthsBefore(number, text, nth)) {
                assertIconsDrawn(number, text, width, nth);
            }
        }
    }

    @Test
    public void commitRowTag_wrapBeforeTheTag_keepsItsIcon() {
        // The commit row's ID and tag, RowMeta's, as one line, as the release rows'
        TextView view = releaseDetails("v1.6.8");
        RowMeta meta = new RowMeta(view.getContext());
        SpannableStringBuilder line = new SpannableStringBuilder();
        meta.appendCommitId(line, "6ed53840");
        // A tag that fits a line of its own: one longer than the whole line is broken inside
        // wherever it fills the line, as any too-long word, and may then begin right after
        // its icon
        meta.appendTag(line, "v1.6.8-test-372");
        for (int width : widthsBefore(view, line, 1)) {
            assertIconsDrawn(view, line, width, 1);
        }
        // And the commit row's own tag view: after " · ", cut short on its one line
        View row = CommitRowLayoutTest.row(CommitRowLayoutTest.commit(
                Collections.singletonList(LONG_TAG + "-and-more-to-cut-it-short"), null));
        TextView tags = row.findViewById(R.id.tags);
        assertIconsDrawn(tags, tags.getText(), tags.getWidth(), -1);
    }

    @Test
    public void oneLine_unchangedPixelForPixel() {
        TextView details = releaseDetails(LONG_TAG);
        assertSingleLineUnchanged(details, details.getText(), 2160);
        TextView shortDetails = releaseDetails("v1.6.7");
        assertSingleLineUnchanged(shortDetails, shortDetails.getText(), shortDetails.getWidth());
        TextView number = issueNumber();
        assertSingleLineUnchanged(number, number.getText(), 1080);
        View row = CommitRowLayoutTest.row(CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), null));
        for (int id : new int[] { R.id.tv_sha, R.id.tags }) {
            TextView view = row.findViewById(id);
            assertSingleLineUnchanged(view, view.getText(), view.getWidth());
        }
    }
}
