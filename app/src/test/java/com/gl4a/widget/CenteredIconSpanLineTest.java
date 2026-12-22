package com.gl4a.widget;

import android.graphics.drawable.ColorDrawable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.style.TypefaceSpan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The rows' line of icon-and-value items (#382, #393): " · " only between items, so the issue
 * rows' number line reads as before and the release rows' line starts with its first item.
 */
@RunWith(RobolectricTestRunner.class)
public class CenteredIconSpanLineTest {

    private static CenteredIconSpan icon() {
        return new CenteredIconSpan(new ColorDrawable(), CenteredIconSpan.BOXED_ICON_SCALE);
    }

    @Test
    public void afterText_separatorThenIconThenValue_asTheIssueRows() {
        SpannableStringBuilder line = new SpannableStringBuilder("#379");
        assertTrue(CenteredIconSpan.appendIconValue(line, icon(), "1.6.7"));
        assertEquals("#379 · \uFFFC\u00A01.6.7", line.toString());
        CenteredIconSpan[] icons = line.getSpans(0, line.length(), CenteredIconSpan.class);
        assertEquals(1, icons.length);
        assertEquals(7, line.getSpanStart(icons[0]));
    }

    @Test
    public void emptyLine_noSeparatorBeforeTheFirstItem() {
        SpannableStringBuilder line = new SpannableStringBuilder();
        CenteredIconSpan.appendIconValue(line, icon(), "5babdc6d");
        CenteredIconSpan.appendIconValue(line, icon(), "v1.6.7");
        CenteredIconSpan.appendIconValue(line, null, "Assets (5)");
        assertEquals("\uFFFC\u00A05babdc6d · \uFFFC\u00A0v1.6.7 · Assets (5)",
                line.toString());
        assertEquals(2, line.getSpans(0, line.length(), CenteredIconSpan.class).length);
    }

    @Test
    public void noValue_nothingAdded() {
        SpannableStringBuilder line = new SpannableStringBuilder("#1");
        assertFalse(CenteredIconSpan.appendIconValue(line, icon(), null));
        assertFalse(CenteredIconSpan.appendIconValue(line, icon(), ""));
        assertEquals("#1", line.toString());
        assertEquals(0, line.getSpans(0, line.length(), CenteredIconSpan.class).length);
    }

    @Test
    public void valuesOwnSpansKept_fixedWidthCommitId() {
        SpannableString sha = new SpannableString("5babdc6d");
        sha.setSpan(new TypefaceSpan("monospace"), 0, sha.length(), 0);
        SpannableStringBuilder line = new SpannableStringBuilder();
        CenteredIconSpan.appendIconValue(line, icon(), sha);
        TypefaceSpan[] fonts = line.getSpans(0, line.length(), TypefaceSpan.class);
        assertEquals(1, fonts.length);
        assertEquals("monospace", fonts[0].getFamily());
        assertEquals("5babdc6d", line.subSequence(line.getSpanStart(fonts[0]),
                line.getSpanEnd(fonts[0])).toString());
    }
}
