package com.gl4a.widget;

import android.view.View;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A line of parts that wraps at its separators and never cuts (#390). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PartsTextViewTest {

    @Test
    public void whole__noBreakInsideAPart() {
        assertEquals("fix\u2060/\u2060issue\u2060-\u20608892",
                PartsTextView.whole("fix/issue-8892").toString());
        assertEquals("Merge\u00a0Request", PartsTextView.whole("Merge Request").toString());
        assertEquals("main", PartsTextView.whole("main").toString());
        // Punctuation and symbols in any script, as ASCII's
        assertEquals("fix\u2060\u2013\u2060x", PartsTextView.whole("fix\u2013x").toString());
        assertEquals("\u00ab\u2060x\u2060\u00bb", PartsTextView.whole("\u00abx\u00bb").toString());
        assertEquals("a\u2060+\u2060b", PartsTextView.whole("a+b").toString());
        // Never before a combining mark: the mark stays with its character
        assertEquals("a\u2060-\u0301\u2060b", PartsTextView.whole("a-\u0301b").toString());
        assertEquals("e\u0301", PartsTextView.whole("e\u0301").toString());
        // Letters of other scripts as they are
        assertEquals("\u4fee\u6b63", PartsTextView.whole("\u4fee\u6b63").toString());
    }

    @Test
    public void setParts__readAsGivenTheSeparatorKeptWithThePartBefore() {
        PartsTextView view = new PartsTextView(RuntimeEnvironment.getApplication());
        view.setParts(Arrays.asList("#12", "main", "Merge Request"), " · ");
        assertEquals("#12 · main · Merge Request", view.getContentDescription().toString());
        assertEquals("#12 · main · Merge Request", view.getPartsText());
        assertEquals("#\u206012\u00a0· main\u00a0· Merge\u00a0Request",
                view.getText().toString());
    }

    /** Too narrow for a part: that part wraps inside itself; the line is all still there. */
    @Test
    public void partWiderThanTheLine__wrapsInsideItNothingCut() {
        PartsTextView view = new PartsTextView(RuntimeEnvironment.getApplication());
        String branch = "fix/issue-8892-skip-telemetry-job-token";
        view.setParts(Arrays.asList("#12", branch, "Push"), " · ");
        view.setLayoutParams(new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        int width = (int) (view.getPaint().measureText(branch) / 2);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        // The branch left breakable, the others kept whole
        assertEquals("#\u206012\u00a0· " + branch + "\u00a0· Push",
                view.getText().toString());
        assertTrue(view.getLineCount() >= 3);
        for (int line = 0; line < view.getLineCount(); line++) {
            assertEquals(0, view.getLayout().getEllipsisCount(line));
        }
        assertEquals(view.getText().length(),
                view.getLayout().getLineEnd(view.getLineCount() - 1));
        // Wide enough again: the branch whole once more
        view.measure(View.MeasureSpec.makeMeasureSpec(width * 4, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        assertEquals("#\u206012\u00a0· " + PartsTextView.whole(branch) + "\u00a0· Push",
                ((TextView) view).getText().toString());
        // Two lines either way: broken at a " · ", not inside the branch
        view.measure(View.MeasureSpec.makeMeasureSpec(
                        (int) view.getPaint().measureText(branch + "\u00a0· Push") + 2,
                        View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        assertEquals("#\u206012\u00a0· " + PartsTextView.whole(branch) + "\u00a0· Push",
                view.getText().toString());
    }

    /**
     * A recycled row's line, laid out already: new parts are built straight for its width,
     * and measuring again at that width keeps the text as it is.
     */
    @Test
    public void recycled__builtForItsWidthAtOnce() {
        PartsTextView view = new PartsTextView(RuntimeEnvironment.getApplication());
        view.setLayoutParams(new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        String branch = "fix/issue-8892-skip-telemetry-job-token";
        view.setParts(Arrays.asList("#12", "main", "Push"), " · ");
        int width = (int) (view.getPaint().measureText(branch) / 2);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        // Bound again: the branch, too long for the line, already left to wrap
        view.setParts(Arrays.asList("#12", branch, "Push"), " · ");
        assertEquals("#\u206012\u00a0· " + branch + "\u00a0· Push",
                view.getText().toString());
        CharSequence text = view.getText();
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        assertTrue(text == view.getText());
    }

    /** A part's look (a span, as a shared row element's) kept on its characters. */
    @Test
    public void setParts__spansKept() {
        PartsTextView view = new PartsTextView(RuntimeEnvironment.getApplication());
        android.text.SpannableString id = new android.text.SpannableString("2fb62102");
        Object look = new android.text.style.ForegroundColorSpan(0xff1f75cb);
        id.setSpan(look, 0, id.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setParts(Arrays.asList("#12", "fix/x", id), " · ");
        android.text.Spanned text = (android.text.Spanned) view.getText();
        Object[] spans = text.getSpans(0, text.length(),
                android.text.style.ForegroundColorSpan.class);
        assertEquals(1, spans.length);
        assertEquals("2fb62102", text.subSequence(text.getSpanStart(spans[0]),
                text.getSpanEnd(spans[0])).toString());
        assertEquals("#12 · fix/x · 2fb62102", view.getContentDescription().toString());
    }
}
