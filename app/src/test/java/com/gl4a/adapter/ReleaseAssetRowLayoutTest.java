package com.gl4a.adapter;

import android.content.Context;
import android.text.Spanned;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabRelease;
import com.gl4a.widget.CenteredIconSpan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.recyclerview.widget.RecyclerView;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The release page's asset rows look like its evidence rows (#393): the evidence's link blue,
 * a step bigger than the evidence's name but smaller than before; a link's external-content
 * mark at the row's far right with a long name wrapping before it; source code keeps its
 * download mark right after the name. Measured at 1080px, as a phone.
 */
@RunWith(RobolectricTestRunner.class)
// API 35: real text measuring (NATIVE graphics) needs 26 or later, and 35 is the lowest
// such level already downloaded; the other tests run at 23 (robolectric.properties)
@Config(sdk = 35, qualifiers = "xxhdpi")
// Real text measuring, so a long name wraps as on a phone
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReleaseAssetRowLayoutTest {

    private static final int WIDTH = 1080;

    private static Context context() {
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);
    }

    private static View row(Context context, GitLabRelease.Asset asset) {
        ReleaseAssetAdapter adapter = new ReleaseAssetAdapter(context);
        adapter.add(asset);
        FrameLayout parent = new FrameLayout(context);
        RecyclerView.ViewHolder holder =
                adapter.onCreateViewHolder(parent, adapter.getItemViewType(0));
        adapter.onBindViewHolder(holder, 0);
        return measure(holder.itemView);
    }

    private static View measure(View view) {
        view.setLayoutParams(new ViewGroup.LayoutParams(WIDTH,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        view.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, WIDTH, view.getMeasuredHeight());
        return view;
    }

    private static GitLabRelease.Asset link(String name) {
        GitLabRelease.Asset asset = new GitLabRelease.Asset();
        asset.name = name;
        asset.url = "https://example.com/" + name;
        asset.linkType = "package";
        return asset;
    }

    /** Left of a child in the row's coordinates. */
    private static int leftInRow(View child, View row) {
        int left = 0;
        for (View v = child; v != row; v = (View) v.getParent()) left += v.getLeft();
        return left;
    }

    private static int topInRow(View child, View row) {
        int top = 0;
        for (View v = child; v != row; v = (View) v.getParent()) top += v.getTop();
        return top;
    }

    @Test
    public void link_externalMarkAtFarRight_longNameWrapsBeforeIt() {
        Context context = context();
        StringBuilder name = new StringBuilder("octolab");
        for (int i = 0; i < 12; i++) name.append("-community-release-arm64");
        name.append(".apk");
        View row = row(context, link(name.toString()));

        View external = row.findViewById(R.id.iv_external);
        TextView title = row.findViewById(R.id.tv_title);
        assertEquals(View.VISIBLE, external.getVisibility());
        // At the row's far right, inside its padding
        assertEquals(WIDTH - row.getPaddingRight(),
                leftInRow(external, row) + external.getWidth());
        // The name wraps on the left, before the mark
        assertTrue("name wraps: " + title.getLineCount(), title.getLineCount() > 1);
        assertTrue(leftInRow(title, row) + title.getWidth() <= leftInRow(external, row));
        // The mark is with the name's first line, not on a line of its own
        int firstLineBottom = topInRow(title, row) + title.getLayout().getLineBottom(0);
        assertTrue(topInRow(external, row) < firstLineBottom);
        // Both icons centred on the 16sp first line (#379): its text, without the extra
        // spacing a wrapped line gets below it, within a pixel
        float lineCentre = topInRow(title, row) + (title.getLayout().getLineTop(0)
                + title.getLayout().getLineBottom(0) - title.getLineSpacingExtra()) / 2f;
        for (View icon : new View[] { external, row.findViewById(R.id.iv_kind) }) {
            float iconCentre = topInRow(icon, row) + icon.getHeight() / 2f;
            assertEquals("icon centre " + iconCentre + " line centre " + lineCentre,
                    lineCentre, iconCentre, 1f);
        }
        assertTrue(row.getMeasuredHeight() >= topInRow(title, row) + title.getHeight());
        // No mark in the name itself any more
        assertEquals(name.toString(), title.getText().toString());
    }

    @Test
    @Config(fontScale = 1.3f)
    public void largerFont_externalMarkStaysWithinTheFirstLine() {
        Context context = context();
        assertEquals(1.3f, context.getResources().getConfiguration().fontScale, 0.001f);
        StringBuilder name = new StringBuilder("octolab");
        for (int i = 0; i < 12; i++) name.append("-community-release-arm64");
        name.append(".apk");
        View row = row(context, link(name.toString()));

        View external = row.findViewById(R.id.iv_external);
        TextView title = row.findViewById(R.id.tv_title);
        assertTrue("name wraps: " + title.getLineCount(), title.getLineCount() > 1);
        int titleTop = topInRow(title, row);
        int firstLineBottom = titleTop + title.getLayout().getLineBottom(0);
        int externalTop = topInRow(external, row);
        assertTrue("mark top " + externalTop + " title top " + titleTop,
                externalTop >= titleTop);
        assertTrue("mark bottom " + (externalTop + external.getHeight()) + " first line "
                + firstLineBottom, externalTop + external.getHeight() <= firstLineBottom);
        assertEquals(WIDTH - row.getPaddingRight(),
                leftInRow(external, row) + external.getWidth());
    }

    @Test
    public void sourceCode_downloadMarkRightAfterTheName_noFarRightMark() {
        GitLabRelease.Asset source = new GitLabRelease.Asset();
        source.name = "Source code (zip)";
        source.url = "https://example.com/archive.zip";
        source.source = true;
        View row = row(context(), source);

        assertEquals(View.GONE, row.findViewById(R.id.iv_external).getVisibility());
        TextView title = row.findViewById(R.id.tv_title);
        CharSequence text = title.getText();
        assertTrue(text.toString().startsWith("Source code (zip)"));
        CenteredIconSpan[] marks = ((Spanned) text).getSpans(0, text.length(),
                CenteredIconSpan.class);
        assertEquals(1, marks.length);
        assertTrue(((Spanned) text).getSpanStart(marks[0]) > "Source code (zip)".length() - 1);
    }

    @Test
    public void lookOfTheEvidenceRows_aStepBigger_smallerThanBefore() {
        Context context = context();
        View row = row(context, link("app.apk"));
        TextView title = row.findViewById(R.id.tv_title);
        View evidenceRow = measure(LayoutInflater.from(context)
                .inflate(R.layout.row_release_evidence, new FrameLayout(context), false));
        TextView evidence = evidenceRow.findViewById(R.id.tv_evidence);

        // The evidence's link blue
        assertEquals(evidence.getCurrentTextColor(), title.getCurrentTextColor());
        // A step bigger than the evidence's name, smaller than the 18sp the rows had
        float density = context.getResources().getDisplayMetrics().scaledDensity;
        assertTrue(title.getTextSize() > evidence.getTextSize());
        assertTrue(title.getTextSize() < 18 * density);
        // 16sp (#379), from 15sp (#393b)
        assertEquals(16 * density, title.getTextSize(), 0.01f);
        // A little more room between a long name's lines than the evidence's, no extra factor
        assertTrue(title.getLineSpacingExtra() > evidence.getLineSpacingExtra());
        assertEquals(1f, title.getLineSpacingMultiplier(), 0f);
        // In proportion to the size: 2dp at 15sp, so 2dp x 16/15 at 16sp (#379), in whole
        // pixels as Android reads it
        assertEquals(Math.round(2f * 16f / 15f
                        * context.getResources().getDisplayMetrics().density),
                title.getLineSpacingExtra(), 0f);
        // The evidence rows' padding, no longer at least a list row (48dp) tall
        assertEquals(evidenceRow.getPaddingTop(), row.getPaddingTop());
        assertEquals(evidenceRow.getPaddingBottom(), row.getPaddingBottom());
        assertEquals(0, row.getMinimumHeight());
        assertTrue("row height " + row.getMeasuredHeight(),
                row.getMeasuredHeight() < 48 * context.getResources()
                        .getDisplayMetrics().density);
    }
}
