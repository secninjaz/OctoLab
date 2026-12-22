package com.gl4a.adapter;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.TextView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabRelease;
import com.gl4a.utils.RowMeta;
import com.gl4a.widget.CenteredIconSpan;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Commit rows and release rows build their commit ID and tag through the same shared helper
 * (RowMeta, #398): the same text and the same spans, in the same places, so they look the
 * same in both lists.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RowMetaRowsTest {

    @Before
    public void giveApp() throws Exception {
        CommitRowLayoutTest.setApp(true);
    }

    @After
    public void forgetApp() throws Exception {
        CommitRowLayoutTest.setApp(false);
    }

    /** Each span's kind and place, with the icon span's scale and the typeface's family. */
    private static List<String> describe(CharSequence text) {
        Spanned spanned = (Spanned) text;
        List<String> out = new ArrayList<>();
        for (Object span : spanned.getSpans(0, text.length(), Object.class)) {
            String detail = span.getClass().getName();
            if (span instanceof android.text.style.TypefaceSpan) {
                detail += ":" + ((android.text.style.TypefaceSpan) span).getFamily();
            }
            out.add(detail + "@" + spanned.getSpanStart(span) + "-" + spanned.getSpanEnd(span));
        }
        Collections.sort(out);
        return out;
    }

    private static GitLabRelease release() {
        GitLabRelease release = new GitLabRelease();
        release.tagName = "v1.6.7";
        release.name = "1.6.7";
        GitLabCommit commit = new GitLabCommit();
        commit.id = CommitRowLayoutTest.SHA;
        commit.shortId = "9e245abc";
        release.commit = commit;
        return release;
    }

    @Test
    public void commitAndReleaseRows_buildIdAndTagThroughTheSameHelper() {
        ContextThemeWrapper context = new ContextThemeWrapper(
                RuntimeEnvironment.getApplication(), R.style.AppTheme);
        CharSequence details = new ReleaseAdapter(context).detailsLine(release());
        // Each item's icon on its placeholder, a no-break space before its value (#379)
        assertTrue(details.toString(), details.toString().matches(
                "\\uFFFC\\u00A09e245abc" + java.util.regex.Pattern.quote(CenteredIconSpan.SEPARATOR)
                        + "\\uFFFC\\u00A0v1\\.6\\.7"));

        View row = CommitRowLayoutTest.row(CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), null));
        CharSequence id = ((TextView) row.findViewById(R.id.tv_sha)).getText();
        CharSequence tag = ((TextView) row.findViewById(R.id.tags)).getText();
        // The commit row's two views, side by side, read as the release row's line
        SpannableStringBuilder commitLine = new SpannableStringBuilder(id).append(tag);
        assertEquals(details.toString(), commitLine.toString());
        assertEquals(describe(details), describe(commitLine));

        // And both are RowMeta's
        RowMeta meta = new RowMeta(context);
        SpannableStringBuilder shared = new SpannableStringBuilder();
        meta.appendCommitId(shared, "9e245abc");
        meta.appendTag(shared, "v1.6.7");
        assertEquals(shared.toString(), details.toString());
        assertEquals(describe(shared), describe(details));
        // An icon at the rows' milestone size before each
        // Two icons, and the ID's fixed-width span over the ID only
        assertEquals(2, shared.getSpans(0, shared.length(), CenteredIconSpan.class).length);
        android.text.style.TypefaceSpan[] mono = shared.getSpans(0, shared.length(),
                android.text.style.TypefaceSpan.class);
        assertEquals(1, mono.length);
        assertEquals("9e245abc", shared.subSequence(shared.getSpanStart(mono[0]),
                shared.getSpanEnd(mono[0])).toString());
    }

    @Test
    public void icons_areAtTheBoxedIconScale_inBoth() throws Exception {
        ContextThemeWrapper context = new ContextThemeWrapper(
                RuntimeEnvironment.getApplication(), R.style.AppTheme);
        CharSequence details = new ReleaseAdapter(context).detailsLine(release());
        java.lang.reflect.Field scale = CenteredIconSpan.class.getDeclaredField("mScale");
        scale.setAccessible(true);
        for (CenteredIconSpan span : ((Spanned) details).getSpans(0, details.length(),
                CenteredIconSpan.class)) {
            assertEquals(CenteredIconSpan.BOXED_ICON_SCALE, scale.getFloat(span), 0f);
        }
        View row = CommitRowLayoutTest.row(CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), null));
        for (int id : new int[] { R.id.tv_sha, R.id.tags }) {
            CharSequence text = ((TextView) row.findViewById(id)).getText();
            CenteredIconSpan[] icons = ((Spanned) text).getSpans(0, text.length(),
                    CenteredIconSpan.class);
            assertEquals(1, icons.length);
            assertEquals(CenteredIconSpan.BOXED_ICON_SCALE, scale.getFloat(icons[0]), 0f);
        }
    }
}
