package com.gl4a.adapter;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.text.style.TypefaceSpan;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabRelease;
import com.gl4a.utils.AppFonts;
import com.gl4a.utils.RowMeta;
import com.gl4a.widget.BadgePillSpan;
import com.gl4a.widget.CenteredIconSpan;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * A Verified commit's short ID in list rows is drawn as GitLab's Verified badge (#398): the
 * badge's rounded background and text colour around the fixed-width ID, after the commit
 * icon, through the shared row element (RowMeta) in commit and release rows alike, read out
 * as "Commit signature verified"; the row's separate badge then gone, the tags right after
 * the ID. Unverified and unsigned commits are as before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class VerifiedCommitIdTest {

    @Before
    public void giveApp() throws Exception {
        CommitRowLayoutTest.setApp(true);
    }

    @After
    public void forgetApp() throws Exception {
        CommitRowLayoutTest.setApp(false);
    }

    private static View row(String signature) {
        return CommitRowLayoutTest.row(CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), signature));
    }

    private static BadgePillSpan[] pills(CharSequence text) {
        return ((Spanned) text).getSpans(0, text.length(), BadgePillSpan.class);
    }

    private static int dp(View view, int dp) {
        return Math.round(dp * view.getResources().getDisplayMetrics().density);
    }

    /** The span drawing as the real one, recording its size and where it's drawn. */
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

    /** {@code text} with its pill and icon spans recording, in order. */
    private static SpannableStringBuilder recording(CharSequence text, List<Recorder> pills,
            List<Recorder> icons) {
        SpannableStringBuilder copy = new SpannableStringBuilder(text);
        for (ReplacementSpan span : copy.getSpans(0, copy.length(), ReplacementSpan.class)) {
            int start = copy.getSpanStart(span);
            int end = copy.getSpanEnd(span);
            int flags = copy.getSpanFlags(span);
            copy.removeSpan(span);
            Recorder recorder = new Recorder(span);
            copy.setSpan(recorder, start, end, flags);
            (span instanceof BadgePillSpan ? pills : icons).add(recorder);
        }
        icons.sort((a, b) -> copy.getSpanStart(a) - copy.getSpanStart(b));
        return copy;
    }

    private static Bitmap draw(TextView view, CharSequence text, int width) {
        view.setText(text);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(view.getMeasuredWidth(),
                Math.max(1, view.getMeasuredHeight()), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static int count(Bitmap bitmap, int color) {
        int n = 0;
        for (int x = 0; x < bitmap.getWidth(); x++) {
            for (int y = 0; y < bitmap.getHeight(); y++) {
                if (bitmap.getPixel(x, y) == color) n++;
            }
        }
        return n;
    }

    @Test
    public void verifiedRow_idIsTheBadge_noSeparateBadge_tagRightAfterIt() {
        View plain = row(null);
        View row = row("VERIFIED");
        TextView sha = row.findViewById(R.id.tv_sha);
        View badge = row.findViewById(R.id.tv_signature);
        TextView tags = row.findViewById(R.id.tags);
        CharSequence id = sha.getText();

        // The commit icon first, then the ID in the pill, over the fixed-width ID only
        assertTrue(id.toString().endsWith("9e245abc"));
        assertEquals(1, ((Spanned) id).getSpans(0, id.length(), CenteredIconSpan.class).length);
        BadgePillSpan[] pills = pills(id);
        assertEquals(1, pills.length);
        Spanned spanned = (Spanned) id;
        assertEquals("9e245abc", id.subSequence(spanned.getSpanStart(pills[0]),
                spanned.getSpanEnd(pills[0])).toString());
        TypefaceSpan[] mono = spanned.getSpans(0, id.length(), TypefaceSpan.class);
        assertEquals(1, mono.length);
        assertEquals(spanned.getSpanStart(mono[0]), spanned.getSpanStart(pills[0]));
        assertEquals(spanned.getSpanEnd(mono[0]), spanned.getSpanEnd(pills[0]));
        // GitLab's Verified badge's colours (CiStatus.bindBadge's success variant)
        assertEquals(ContextCompat.getColor(sha.getContext(), R.color.ci_success_bg),
                pills[0].backgroundColor());
        assertEquals(ContextCompat.getColor(sha.getContext(), R.color.ci_success_text),
                pills[0].textColor());
        int size = pills[0].getSize(sha.getPaint(), id, spanned.getSpanStart(pills[0]),
                spanned.getSpanEnd(pills[0]), null);
        assertTrue("the pill has a width", size > 0);

        // No separate badge; the tag right after the ID, which has a width
        assertEquals(View.GONE, badge.getVisibility());
        assertTrue(sha.getWidth() > 0);
        assertEquals(sha.getRight(), tags.getLeft());
        assertTrue("the tag keeps a width", tags.getWidth() > 0);
        // The ID is wider by the badge's padding; nothing else moves, the height the same
        View plainSha = plain.findViewById(R.id.tv_sha);
        assertTrue(sha.getWidth() > plainSha.getWidth());
        assertEquals(plainSha.getLeft(), sha.getLeft());
        assertEquals(plainSha.getTop(), sha.getTop());
        assertEquals(plainSha.getHeight(), sha.getHeight());
        assertEquals(plain.getHeight(), row.getHeight());
        View status = row.findViewById(R.id.iv_pipeline_status);
        View plainStatus = plain.findViewById(R.id.iv_pipeline_status);
        assertEquals(plainStatus.getLeft(), status.getLeft());
        assertEquals(plainStatus.getTop(), status.getTop());

        // Drawn: the badge's background around the ID
        Bitmap bitmap = draw(sha, id, sha.getWidth());
        assertTrue("the badge's background is drawn",
                count(bitmap, pills[0].backgroundColor()) > 0);

        // Read out with what the badge said
        CharSequence spoken = sha.getContentDescription();
        assertEquals("9e245abc, Commit signature verified", String.valueOf(spoken));
    }

    @Test
    public void verifiedPill_measuredAndDrawnAlike_atFullWidth() {
        TextView sha = row("VERIFIED").findViewById(R.id.tv_sha);
        List<Recorder> pills = new ArrayList<>();
        List<Recorder> icons = new ArrayList<>();
        SpannableStringBuilder text = recording(sha.getText(), pills, icons);
        draw(sha, text, sha.getWidth());
        assertEquals(1, pills.size());
        Recorder pill = pills.get(0);
        assertEquals("drawn once", 1, pill.draws.size());
        Layout layout = sha.getLayout();
        int start = text.getSpanStart(pill);
        int end = text.getSpanEnd(pill);
        // Drawn where it was measured, as wide as it was measured
        assertEquals(layout.getPrimaryHorizontal(start), pill.draws.get(0)[0], 0.5f);
        assertEquals(pill.size, layout.getLineRight(0) - layout.getPrimaryHorizontal(start),
                0.5f);
        assertEquals(layout.getLineBaseline(0), pill.draws.get(0)[1], 0.5f);
        // The ID at the badge's size and at full width (#379b), though the row's text is
        // narrower, plus the badge's padding on each side
        assertEquals(0.92f, sha.getTextScaleX(), 0f);
        TextPaint mono = new TextPaint(sha.getPaint());
        AppFonts.monospaceSpan().updateMeasureState(mono);
        assertEquals(1f, mono.getTextScaleX(), 0f);
        mono.setTextSize(((BadgePillSpan) pill.inner).textSize());
        assertEquals(Math.round(mono.measureText("9e245abc") + 2 * dp(sha, 8)), pill.size);
        assertEquals(1, layout.getLineCount());
        assertTrue(end == text.length());
    }

    @Test
    public void verifiedPill_looksAsTheUnverifiedBadge_onTheRowsAround() {
        View unverified = row("UNVERIFIED");
        TextView badge = unverified.findViewById(R.id.tv_signature);
        TextView unverifiedSha = unverified.findViewById(R.id.tv_sha);
        View row = row("VERIFIED");
        TextView sha = row.findViewById(R.id.tv_sha);
        BadgePillSpan pill = pills(sha.getText())[0];
        // The badge's text size (TextAppearance.VerySmall), smaller than the row's
        assertEquals(badge.getTextSize(), pill.textSize(), 0f);
        assertTrue(pill.textSize() < sha.getTextSize());
        // Drawn as tall as the badge, in the same place on the line
        draw(sha, sha.getText(), sha.getWidth());
        android.graphics.RectF drawn = pill.drawnBackground();
        assertTrue(drawn.height() > 0);
        assertEquals(badge.getHeight(), drawn.height(), 0.5f);
        assertEquals(badge.getTop() - unverifiedSha.getTop(), drawn.top, 0.5f);
        // At least the badge's 2dp above and below its text where the line has room, and
        // the line's height unchanged
        TextPaint text = new TextPaint(sha.getPaint());
        AppFonts.monospaceSpan().updateMeasureState(text);
        text.setTextSize(pill.textSize());
        android.graphics.Paint.FontMetricsInt fm = text.getFontMetricsInt();
        float natural = fm.bottom - fm.top + 2 * dp(sha, 2);
        assertEquals(Math.min(natural, sha.getHeight()), drawn.height(), 0.5f);
        assertEquals(unverifiedSha.getHeight(), sha.getHeight());
        assertEquals(unverified.getHeight(), row.getHeight());
    }

    @Test
    @Config(qualifiers = "+night")
    public void verifiedPill_dark_takesTheBadgesDarkColours() {
        TextView sha = row("VERIFIED").findViewById(R.id.tv_sha);
        BadgePillSpan pill = pills(sha.getText())[0];
        assertEquals(0xFF35B597, pill.backgroundColor());
        assertEquals(0xFF003C36, pill.textColor());
    }

    @Test
    public void verifiedPill_light_takesTheBadgesLightColours() {
        TextView sha = row("VERIFIED").findViewById(R.id.tv_sha);
        BadgePillSpan pill = pills(sha.getText())[0];
        assertEquals(0xFFBEE6D0, pill.backgroundColor());
        assertEquals(0xFF0B645A, pill.textColor());
    }

    @Test
    public void unverifiedRow_unchanged_badgeShown_idPlain() {
        for (String status : new String[] { "UNVERIFIED", "UNVERIFIED_AUTHOR_EMAIL",
                "EXPIRED_KEY" }) {
            View row = row(status);
            TextView sha = row.findViewById(R.id.tv_sha);
            TextView badge = row.findViewById(R.id.tv_signature);
            assertEquals(status, 0, pills(sha.getText()).length);
            assertNull(status, sha.getContentDescription());
            assertEquals(status, View.VISIBLE, badge.getVisibility());
            assertTrue(status, badge.getWidth() > 0);
            assertTrue(status, badge.getRight() <= row.findViewById(R.id.tags).getLeft());
            // The ID as an unsigned commit's
            TextView plainSha = row(null).findViewById(R.id.tv_sha);
            assertEquals(status, plainSha.getText().toString(), sha.getText().toString());
            assertEquals(status, plainSha.getWidth(), sha.getWidth());
        }
        assertEquals("Unverified", ((TextView) row("UNVERIFIED")
                .findViewById(R.id.tv_signature)).getText().toString());
    }

    @Test
    public void unverifiedEmailRow_theUnverifiedBadge_noGreenId() {
        // A valid signature whose committer email isn't verified (#398, the user's decision)
        View row = row("UNVERIFIED_AUTHOR_EMAIL");
        View unverified = row("UNVERIFIED");
        TextView sha = row.findViewById(R.id.tv_sha);
        TextView badge = row.findViewById(R.id.tv_signature);
        TextView unverifiedBadge = unverified.findViewById(R.id.tv_signature);
        // No pill on the ID, nothing spoken for it
        assertEquals(0, pills(sha.getText()).length);
        assertNull(sha.getContentDescription());
        // The Unverified badge, in its colours, read out as it
        assertEquals(View.VISIBLE, badge.getVisibility());
        assertEquals("Unverified", badge.getText().toString());
        assertEquals(unverifiedBadge.getCurrentTextColor(), badge.getCurrentTextColor());
        assertEquals(ContextCompat.getColor(badge.getContext(), R.color.ci_neutral_text),
                badge.getCurrentTextColor());
        assertEquals(((android.graphics.drawable.GradientDrawable) unverifiedBadge
                        .getBackground()).getColor().getDefaultColor(),
                ((android.graphics.drawable.GradientDrawable) badge.getBackground())
                        .getColor().getDefaultColor());
        assertEquals("Commit signature unverified",
                String.valueOf(badge.getContentDescription()));
        assertEquals(unverifiedBadge.getWidth(), badge.getWidth());
    }

    @Test
    public void unverifiedEmailReleaseRow_noGreenId() {
        TextView details = releaseDetails(release("UNVERIFIED_AUTHOR_EMAIL"));
        TextView unsigned = releaseDetails(release(null));
        assertEquals(0, pills(details.getText()).length);
        assertNull(details.getContentDescription());
        assertEquals(unsigned.getText().toString(), details.getText().toString());
    }

    @Test
    public void unsignedRow_unchanged() {
        View row = row(null);
        TextView sha = row.findViewById(R.id.tv_sha);
        assertEquals(0, pills(sha.getText()).length);
        assertNull(sha.getContentDescription());
        assertEquals(View.GONE, row.findViewById(R.id.tv_signature).getVisibility());
        assertEquals(sha.getRight(), row.findViewById(R.id.tags).getLeft());
        // And the helper without a status, as before
        RowMeta meta = new RowMeta(sha.getContext());
        SpannableStringBuilder line = new SpannableStringBuilder();
        meta.appendCommitId(line, "9e245abc");
        assertEquals(0, pills(line).length);
        assertNull(RowMeta.contentDescription(line));
    }

    private static GitLabRelease release(String signature) {
        GitLabRelease release = new GitLabRelease();
        release.tagName = "v1.6.7";
        release.name = "1.6.7";
        GitLabCommit commit = new GitLabCommit();
        commit.id = CommitRowLayoutTest.SHA;
        commit.shortId = "9e245abc";
        commit.signatureStatus = signature;
        release.commit = commit;
        return release;
    }

    private static TextView releaseDetails(GitLabRelease release) {
        ReleaseAdapter adapter = new ReleaseAdapter(new CommitRowLayoutTest.Screen());
        adapter.add(release);
        FrameLayout parent = new FrameLayout(adapter.mContext);
        RecyclerView.ViewHolder holder = adapter.onCreateViewHolder(parent,
                adapter.getItemViewType(0));
        adapter.onBindViewHolder(holder, 0);
        View row = holder.itemView;
        row.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        return row.findViewById(R.id.tv_details);
    }

    /** Each span's kind, place and, for a pill, colours. */
    private static List<String> describe(CharSequence text, int from) {
        Spanned spanned = (Spanned) text;
        List<String> out = new ArrayList<>();
        for (Object span : spanned.getSpans(0, text.length(), Object.class)) {
            String detail = span.getClass().getName();
            if (span instanceof BadgePillSpan) {
                detail += ":" + Integer.toHexString(((BadgePillSpan) span).backgroundColor())
                        + "/" + Integer.toHexString(((BadgePillSpan) span).textColor())
                        + "/" + ((BadgePillSpan) span).description();
            }
            int start = spanned.getSpanStart(span);
            if (start < from) continue;
            out.add(detail + "@" + (start - from) + "-" + (spanned.getSpanEnd(span) - from));
        }
        Collections.sort(out);
        return out;
    }

    @Test
    public void commitAndReleaseRows_sameSpanThroughTheHelper() {
        TextView details = releaseDetails(release("VERIFIED"));
        CharSequence line = details.getText();
        CharSequence id = ((TextView) row("VERIFIED").findViewById(R.id.tv_sha)).getText();
        // The release row's line begins with the commit row's ID, spans and all
        assertTrue(line.toString().startsWith(id.toString()));
        SpannableStringBuilder releaseId = new SpannableStringBuilder(line, 0, id.length());
        assertEquals(describe(id, 0), describe(releaseId, 0));
        assertEquals(1, pills(line).length);
        // The helper's own
        RowMeta meta = new RowMeta(details.getContext());
        SpannableStringBuilder shared = new SpannableStringBuilder();
        meta.appendCommitId(shared, "9e245abc", "VERIFIED");
        assertEquals(describe(shared, 0), describe(id, 0));
        // Read out with it
        assertEquals("9e245abc, Commit signature verified · v1.6.7",
                String.valueOf(details.getContentDescription()));
        // A release whose commit's signature the list doesn't know is as before
        TextView unknown = releaseDetails(release(null));
        assertEquals(0, pills(unknown.getText()).length);
        assertNull(unknown.getContentDescription());
    }

    @Test
    public void wrap_pillStaysWithItsIcon() {
        TextView details = releaseDetails(release("VERIFIED"));
        CharSequence line = details.getText();
        Spanned spanned = (Spanned) line;
        BadgePillSpan pill = pills(line)[0];
        int pillStart = spanned.getSpanStart(pill);
        int pillEnd = spanned.getSpanEnd(pill);
        int padding = details.getTotalPaddingLeft() + details.getTotalPaddingRight();
        // From just the icon and the pill up to the whole line
        int min = (int) Math.ceil(Layout.getDesiredWidth(line, 0, pillEnd, details.getPaint()))
                + padding + 1;
        int max = (int) Math.ceil(Layout.getDesiredWidth(line, details.getPaint())) + padding;
        boolean wrapped = false;
        for (int width = min; width <= max + 2; width += 3) {
            List<Recorder> pills = new ArrayList<>();
            List<Recorder> icons = new ArrayList<>();
            SpannableStringBuilder text = recording(line, pills, icons);
            draw(details, text, width);
            Layout layout = details.getLayout();
            String what = "at " + width + "px";
            int iconAt = text.getSpanStart(icons.get(0));
            assertEquals(what, 0, iconAt);
            // The commit icon and the pill on one line, the pill drawn once, right after it
            assertEquals(what, layout.getLineForOffset(iconAt),
                    layout.getLineForOffset(pillStart));
            assertEquals(what, 1, pills.get(0).draws.size());
            assertEquals(what, layout.getPrimaryHorizontal(pillStart),
                    pills.get(0).draws.get(0)[0], 0.5f);
            assertEquals(what, 1, icons.get(0).draws.size());
            assertTrue(what, pills.get(0).draws.get(0)[0] + pills.get(0).size
                    <= layout.getWidth() + 0.5f);
            wrapped |= layout.getLineCount() > 1;
        }
        assertTrue("some widths wrap", wrapped);
    }

    /** A commit adapter and one holder, bound to its first commit. */
    private static final class Bound {
        final CommitAdapter adapter = new CommitAdapter(new CommitRowLayoutTest.Screen());
        final RecyclerView.ViewHolder holder;

        Bound(GitLabCommit... commits) {
            for (GitLabCommit commit : commits) adapter.add(commit);
            holder = adapter.onCreateViewHolder(new FrameLayout(adapter.mContext),
                    adapter.getItemViewType(0));
            bind(0);
        }

        void bind(int position) {
            adapter.onBindViewHolder(holder, position);
            layOut();
        }

        /** The statuses that came after the rows were shown (CommitPipelines). */
        void pipelinePayload() {
            Object payload = pipelinePayloadObject();
            adapter.onBindViewHolder(holder, 0, Collections.singletonList(payload));
            layOut();
        }

        private void layOut() {
            View row = holder.itemView;
            row.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        }

        TextView view(int id) {
            return holder.itemView.findViewById(id);
        }
    }

    private static Object pipelinePayloadObject() {
        try {
            java.lang.reflect.Field field =
                    CommitAdapter.class.getDeclaredField("PAYLOAD_PIPELINE");
            field.setAccessible(true);
            return field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void pipelinePayload_rebuildsTheId_onlyWhenTheSignatureChanged() {
        GitLabCommit commit = CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), "VERIFIED");
        Bound bound = new Bound(commit);
        CharSequence before = bound.view(R.id.tv_sha).getText();
        assertEquals(1, pills(before).length);
        // The same status: the ID as it was
        bound.pipelinePayload();
        assertSame(before, bound.view(R.id.tv_sha).getText());
        assertEquals(1, pills(bound.view(R.id.tv_sha).getText()).length);
        assertEquals(View.GONE, bound.view(R.id.tv_signature).getVisibility());

        // A status that came later: built again
        GitLabCommit later = CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), null);
        Bound unsigned = new Bound(later);
        CharSequence plain = unsigned.view(R.id.tv_sha).getText();
        assertEquals(0, pills(plain).length);
        later.signatureStatus = "VERIFIED";
        unsigned.pipelinePayload();
        CharSequence now = unsigned.view(R.id.tv_sha).getText();
        assertNotSame(plain, now);
        assertEquals(1, pills(now).length);
        assertEquals(View.GONE, unsigned.view(R.id.tv_signature).getVisibility());
        assertEquals("9e245abc, Commit signature verified",
                String.valueOf(unsigned.view(R.id.tv_sha).getContentDescription()));
    }

    @Test
    public void reusedHolder_verifiedThenUnverified_resetsSpanBadgeAndDescription() {
        GitLabCommit verified = CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), "VERIFIED");
        GitLabCommit unverified = CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), "UNVERIFIED");
        GitLabCommit unsigned = CommitRowLayoutTest.commit(
                Collections.singletonList("v1.6.7"), null);
        Bound bound = new Bound(verified, unverified, unsigned);
        TextView sha = bound.view(R.id.tv_sha);
        TextView badge = bound.view(R.id.tv_signature);
        assertEquals(1, pills(sha.getText()).length);
        assertEquals(View.GONE, badge.getVisibility());
        assertEquals("9e245abc, Commit signature verified",
                String.valueOf(sha.getContentDescription()));

        // The same holder, now an unverified commit's row: as a fresh one
        bound.bind(1);
        assertEquals(0, pills(sha.getText()).length);
        assertNull(sha.getContentDescription());
        assertEquals(View.VISIBLE, badge.getVisibility());
        assertEquals("Unverified", badge.getText().toString());
        assertTrue(badge.getWidth() > 0);
        assertTrue(badge.getRight() <= bound.view(R.id.tags).getLeft());
        TextView fresh = row("UNVERIFIED").findViewById(R.id.tv_sha);
        assertEquals(fresh.getText().toString(), sha.getText().toString());
        assertEquals(fresh.getWidth(), sha.getWidth());

        // Then an unsigned one's: no badge, no pill, the tag right after the ID
        bound.bind(2);
        assertEquals(0, pills(sha.getText()).length);
        assertNull(sha.getContentDescription());
        assertEquals(View.GONE, badge.getVisibility());
        assertEquals(sha.getRight(), bound.view(R.id.tags).getLeft());

        // And Verified again
        bound.bind(0);
        assertEquals(1, pills(sha.getText()).length);
        assertEquals(View.GONE, badge.getVisibility());
        assertEquals(sha.getRight(), bound.view(R.id.tags).getLeft());
    }
}
