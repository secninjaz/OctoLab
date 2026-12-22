package com.gl4a.widget;

import android.text.Layout;
import android.text.SpannableString;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.view.View;

import androidx.annotation.NonNull;

import com.gl4a.R;
import com.gl4a.utils.CommitIds;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The long press on a link inside text (#398): which link is under the finger, and what a
 * long press on it offers (a commit link: Copy short ID / Copy full ID, as a standalone ID).
 */
@RunWith(RobolectricTestRunner.class)
public class LinkLongPressTest {

    private static final String SHA = "4019fa8d3c2b1a0f9e8d7c6b5a49382716051234";
    private static final String HOST = "https://gitlab.example.com";

    // ---- the action mapping ----

    private static void assertCopies(List<LinkLongPress.Action> actions, String... texts) {
        assertEquals(texts.length, actions.size());
        int[] labels = { R.string.commit_copy_short_id, R.string.commit_copy_full_id };
        for (int i = 0; i < texts.length; i++) {
            assertEquals(labels[i], actions.get(i).label());
            assertEquals(texts[i], ((CommitIds.CopyAction) actions.get(i)).text());
        }
    }

    @Test
    public void commitPageLink_offersShortAndFullId() {
        assertCopies(LinkLongPress.actionsFor(
                new LinkSpan(HOST + "/group/sub/project/-/commit/" + SHA)), "4019fa8d", SHA);
    }

    @Test
    public void commitPageLink_withAnchorOrQueryOrSubPage() {
        String base = HOST + "/group/project/-/commit/" + SHA;
        assertCopies(LinkLongPress.actionsFor(new LinkSpan(base + "#note_12")), "4019fa8d", SHA);
        assertCopies(LinkLongPress.actionsFor(new LinkSpan(base + "?view=parallel")),
                "4019fa8d", SHA);
        assertCopies(LinkLongPress.actionsFor(new LinkSpan(base + "/pipelines")),
                "4019fa8d", SHA);
    }

    @Test
    public void olderCommitLinkWithoutDash_andAutoLinkedUrlSpan() {
        assertCopies(LinkLongPress.actionsFor(new URLSpan(HOST + "/group/project/commit/" + SHA)),
                "4019fa8d", SHA);
    }

    @Test
    public void mergeRequestCommitLink_asInAddedCommitsNotes() {
        assertCopies(LinkLongPress.actionsFor(new LinkSpan(HOST
                + "/group/project/-/merge_requests/7/diffs?commit_id=" + SHA)), "4019fa8d", SHA);
        assertCopies(LinkLongPress.actionsFor(new LinkSpan(HOST
                + "/group/project/-/merge_requests/7/diffs?view=inline&commit_id=" + SHA
                + "#abc")), "4019fa8d", SHA);
        // The other forms LinkParser opens as the commit (#398)
        assertCopies(LinkLongPress.actionsFor(new LinkSpan(HOST
                + "/group/project/-/merge_requests/7/commits?commit_id=" + SHA)), "4019fa8d", SHA);
        assertCopies(LinkLongPress.actionsFor(new LinkSpan(HOST
                + "/group/project/-/merge_requests/7?commit_id=" + SHA)), "4019fa8d", SHA);
    }

    @Test
    public void sha256CommitLink_isFull() {
        String sha256 = SHA + "0123456789abcdef01234567";
        assertEquals(64, sha256.length());
        assertCopies(LinkLongPress.actionsFor(
                new LinkSpan(HOST + "/g/p/-/commit/" + sha256)), "4019fa8d", sha256);
    }

    @Test
    public void shortIdOnlyLink_offersOnlyTheShortId() {
        assertCopies(LinkLongPress.actionsFor(
                new LinkSpan(HOST + "/group/project/-/commit/eb10d378")), "eb10d378");
        assertCopies(LinkLongPress.actionsFor(
                new LinkSpan(HOST + "/group/project/-/commit/eb10d378abcd")), "eb10d378");
    }

    @Test
    public void commitLinkWithoutAddress_givesItsSha() {
        assertCopies(LinkLongPress.actionsFor(new CommitClick(SHA)), "4019fa8d", SHA);
        assertCopies(LinkLongPress.actionsFor(new CommitClick("eb10d378")), "eb10d378");
        assertTrue(LinkLongPress.actionsFor(new CommitClick(null)).isEmpty());
    }

    @Test
    public void otherLinks_offerNothing() {
        String[] urls = {
            HOST + "/group/project/-/issues/12",
            HOST + "/group/project/-/merge_requests/7",
            HOST + "/group/project/-/merge_requests/7/diffs",
            HOST + "/group/project/-/compare/abc1234...def5678",
            HOST + "/group/project/-/commits/main",
            HOST + "/group/project/-/tree/" + SHA,
            HOST + "/group/project/-/commit/not-a-sha",
            HOST + "/group/project/-/commit/abc12",
            HOST + "/alice",
            "mailto:someone@example.com",
        };
        for (String url : urls) {
            assertTrue(url, LinkLongPress.actionsFor(new LinkSpan(url)).isEmpty());
        }
        assertTrue(LinkLongPress.actionsFor(new PlainClick()).isEmpty());
        assertTrue(LinkLongPress.actionsFor(null).isEmpty());
    }

    @Test
    public void standaloneIdActions_unchanged() {
        assertCopies(CommitIds.copyActions(SHA, null), "4019fa8d", SHA);
        assertCopies(CommitIds.copyActions(SHA, "4019fa8d"), "4019fa8d", SHA);
        assertCopies(CommitIds.copyActions(null, "4019fa8d"), "4019fa8d");
        assertTrue(CommitIds.copyActions(null, null).isEmpty());
        assertTrue(CommitIds.copyActions("", "").isEmpty());
    }

    @Test
    public void targetOf_linkAndUrlSpans() {
        assertEquals("https://a/b", LinkLongPress.targetOf(new LinkSpan("https://a/b")));
        assertEquals("https://a/c", LinkLongPress.targetOf(new URLSpan("https://a/c")));
        assertNull(LinkLongPress.targetOf(new PlainClick()));
    }

    // ---- the span under the finger ----

    private static final String TEXT = "mentioned in commit eb10d378 today";
    private static final int LINK_START = TEXT.indexOf("eb10d378");
    private static final int LINK_END = LINK_START + 8;

    /** Width of each character of {@link FixedWidthLayout}. */
    private static final int W = 10;

    /**
     * One line of text, each character {@link #W} wide: the finger's position maps to a
     * character as on a device, without the test framework's text measuring.
     */
    @SuppressWarnings("deprecation")
    private static final class FixedWidthLayout extends StaticLayout {
        FixedWidthLayout(CharSequence text) {
            super(text, new TextPaint(), 100_000, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
        }

        @Override
        public float getLineLeft(int line) {
            return 0;
        }

        @Override
        public float getLineRight(int line) {
            return W * getText().length();
        }

        @Override
        public int getOffsetForHorizontal(int line, float horiz) {
            // The nearest place between characters, as Layout's own
            return Math.max(0, Math.min(getText().length(), Math.round(horiz / W)));
        }
    }

    private static Layout layout(CharSequence text) {
        return new FixedWidthLayout(text);
    }

    /** The middle of the character at {@code index}. */
    private static int xOf(Layout layout, int index) {
        return index * W + W / 2;
    }

    private static int yOfFirstLine(Layout layout) {
        return (layout.getLineTop(0) + layout.getLineBottom(0)) / 2;
    }

    @Test
    public void spanUnderFinger_onTheLink() {
        SpannableString text = new SpannableString(TEXT);
        LinkSpan link = new LinkSpan(HOST + "/g/p/-/commit/" + SHA);
        text.setSpan(link, LINK_START, LINK_END, 0);
        Layout layout = layout(text);
        ClickableSpan[] spans = LinkLongPress.linksAt(layout, text,
                xOf(layout, LINK_START + 3), yOfFirstLine(layout));
        assertEquals(1, spans.length);
        assertSame(link, spans[0]);
        assertCopies(LinkLongPress.actionsFor(spans[0]), "4019fa8d", SHA);
    }

    @Test
    public void spanUnderFinger_offTheLink() {
        SpannableString text = new SpannableString(TEXT);
        text.setSpan(new LinkSpan(HOST + "/g/p/-/commit/" + SHA), LINK_START, LINK_END, 0);
        Layout layout = layout(text);
        int y = yOfFirstLine(layout);
        // On "mentioned": no link, the long press selects as before
        assertEquals(0, LinkLongPress.linksAt(layout, text, xOf(layout, 2), y).length);
        // On "today"
        assertEquals(0, LinkLongPress.linksAt(layout, text,
                xOf(layout, TEXT.length() - 3), y).length);
        // Past the end of the line, below the last line, above the text
        assertEquals(0, LinkLongPress.linksAt(layout, text,
                (int) layout.getLineRight(0) + 50, y).length);
        assertEquals(0, LinkLongPress.linksAt(layout, text,
                xOf(layout, LINK_START + 3), layout.getHeight() + 10).length);
        assertEquals(0, LinkLongPress.linksAt(layout, text,
                xOf(layout, LINK_START + 3), -5).length);
    }

    @Test
    public void spanUnderFinger_noLayoutOrText() {
        assertEquals(0, LinkLongPress.linksAt(null, new SpannableString(TEXT), 1, 1).length);
        assertEquals(0, LinkLongPress.linksAt(layout(TEXT), null, 1, 1).length);
    }

    private static final class PlainClick extends ClickableSpan {
        @Override
        public void onClick(@NonNull View widget) {
        }
    }

    private static final class CommitClick extends ClickableSpan
            implements CommitIds.CommitLink {
        private final String mSha;

        CommitClick(String sha) {
            mSha = sha;
        }

        @Override
        public String commitSha() {
            return mSha;
        }

        @Override
        public void onClick(@NonNull View widget) {
        }
    }
}
