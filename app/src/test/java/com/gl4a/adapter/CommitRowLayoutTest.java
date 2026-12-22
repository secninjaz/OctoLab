package com.gl4a.adapter;

import android.text.Spanned;
import android.text.style.TypefaceSpan;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.Pipelines;
import com.gl4a.widget.CenteredIconSpan;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A commit row as CommitAdapter binds it (#398): its short ID and its tag are the shared row
 * elements (RowMeta), the commit and tag icons and their text, as the release rows', with a
 * width; the tag after the short ID (and the signature badge, which stays a badge), a long
 * one cut short before the pipeline status icon, which stays where it was, against the right
 * column, with or without a tag.
 */
@RunWith(RobolectricTestRunner.class)
// API 35, the lowest in the offline cache whose font loading Robolectric supports (at API 23
// ResourcesCompat.getFont fails, so the row, in GitLab Sans, can't be made); the other tests
// keep API 23 (robolectric.properties)
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
// Real text measuring, so a long tag is cut short as on a phone
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CommitRowLayoutTest {

    private static final int WIDTH = 1080;
    static final String SHA = "9e245abc3c2b1a0f9e8d7c6b5a49382716051234";

    static GitLabCommit commit(List<String> tags, String signature) {
        GitLabCommit commit = new GitLabCommit();
        commit.id = SHA;
        commit.shortId = "9e245abc";
        commit.message = "fix: a commit title";
        commit.authorName = "Author Name";
        // No email: the avatar is the initials, without the account's git author links
        commit.authorEmail = null;
        commit.webUrl = "https://gitlab.example.com/group/project/-/commit/" + SHA;
        commit.tags = tags;
        commit.signatureStatus = signature;
        Pipelines.Summary pipeline = new Pipelines.Summary();
        pipeline.detailedStatus = new CiStatus.Status("status_success", "Passed", "passed",
                "success", "SUCCESS", false);
        commit.pipeline = pipeline;
        return commit;
    }

    /**
     * A screen in the app's theme whose account is gone: its rows' avatars show initials and
     * ask for nothing (ScreenAccount, #378).
     */
    static final class Screen extends ContextThemeWrapper
            implements com.gl4a.utils.ScreenAccount.Holder {
        Screen() {
            super(RuntimeEnvironment.getApplication(), R.style.AppTheme);
        }

        @Override
        public String screenLogin() {
            return com.gl4a.utils.AccountScope.NONE;
        }
    }

    /**
     * The app's Application for the row's avatar (its initials' font), on Robolectric's
     * context, without its onCreate, as LinkParserIntentTest.
     */
    @Before
    public void giveApp() throws Exception {
        setApp(true);
    }

    @After
    public void forgetApp() throws Exception {
        setApp(false);
    }

    static void setApp(boolean on) throws Exception {
        com.gl4a.Gl4Application app = null;
        if (on) {
            app = new com.gl4a.Gl4Application();
            java.lang.reflect.Method attach = android.content.ContextWrapper.class
                    .getDeclaredMethod("attachBaseContext", android.content.Context.class);
            attach.setAccessible(true);
            attach.invoke(app, RuntimeEnvironment.getApplication());
        }
        java.lang.reflect.Field instance =
                com.gl4a.Gl4Application.class.getDeclaredField("sInstance");
        instance.setAccessible(true);
        instance.set(null, app);
    }

    /** The row as CommitAdapter makes and binds it, laid out at a phone's width. */
    static View row(GitLabCommit commit) {
        ContextThemeWrapper context = new Screen();
        CommitAdapter adapter = new CommitAdapter(context);
        adapter.add(commit);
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

    private static View row(boolean withTag) {
        return row(commit(withTag ? Collections.singletonList("v1.6.7") : null, null));
    }

    private static <T> T[] spans(CharSequence text, Class<T> kind) {
        return ((Spanned) text).getSpans(0, text.length(), kind);
    }

    @Test
    public void shortIdAndTag_areTheSharedIconAndTextElements_withAWidth() {
        View row = row(true);
        TextView sha = row.findViewById(R.id.tv_sha);
        TextView tags = row.findViewById(R.id.tags);

        // The commit icon, then the ID in the fixed-width span
        CharSequence id = sha.getText();
        assertTrue(id.toString().endsWith("9e245abc"));
        assertEquals(1, spans(id, CenteredIconSpan.class).length);
        assertEquals(0, ((Spanned) id).getSpanStart(spans(id, CenteredIconSpan.class)[0]));
        TypefaceSpan[] mono = spans(id, TypefaceSpan.class);
        assertEquals(1, mono.length);
        assertEquals("monospace", mono[0].getFamily());
        assertEquals("9e245abc", id.subSequence(((Spanned) id).getSpanStart(mono[0]),
                ((Spanned) id).getSpanEnd(mono[0])).toString());

        // " · ", the tag icon, the tag's name
        CharSequence tag = tags.getText();
        assertTrue(tag.toString().startsWith(CenteredIconSpan.SEPARATOR));
        assertTrue(tag.toString().endsWith("v1.6.7"));
        assertEquals(1, spans(tag, CenteredIconSpan.class).length);
        assertEquals(0, spans(tag, TypefaceSpan.class).length);

        assertEquals(View.VISIBLE, tags.getVisibility());
        assertTrue("the ID has a width", sha.getWidth() > 0);
        assertTrue("the tag has a width", tags.getWidth() > 0);
        assertTrue("the tag has a height", tags.getHeight() > 0);
        // The rows' narrower text (#379b); the ID's span is at full width (RowTextLayoutTest)
        assertEquals(0.92f, sha.getTextScaleX(), 0f);
        assertEquals(0.92f, tags.getTextScaleX(), 0f);
        // The short ID wraps its text: the tag follows it, ending before the status icon
        View status = row.findViewById(R.id.iv_pipeline_status);
        assertEquals(sha.getRight(), tags.getLeft());
        assertTrue("the tag ends before the status icon", tags.getRight() <= status.getLeft());
    }

    @Test
    public void statusIcon_staysAgainstTheRightColumn_withOrWithoutATag() {
        View without = row(false);
        View with = row(true);
        View statusWithout = without.findViewById(R.id.iv_pipeline_status);
        View statusWith = with.findViewById(R.id.iv_pipeline_status);
        View info = with.findViewById(R.id.info);
        assertEquals(View.VISIBLE, statusWith.getVisibility());
        assertEquals(View.GONE, without.findViewById(R.id.tags).getVisibility());
        // toLeftOf the right column, as before
        assertEquals(info.getLeft() - ((ViewGroup.MarginLayoutParams) info.getLayoutParams())
                .leftMargin, statusWith.getRight());
        assertEquals(statusWithout.getLeft(), statusWith.getLeft());
        assertEquals(statusWithout.getTop(), statusWith.getTop());
        assertEquals(statusWithout.getRight(), statusWith.getRight());
        assertEquals(statusWithout.getBottom(), statusWith.getBottom());
        // The short ID is where it was too, and the row's height the same
        View shaWithout = without.findViewById(R.id.tv_sha);
        View shaWith = with.findViewById(R.id.tv_sha);
        assertEquals(shaWithout.getLeft(), shaWith.getLeft());
        assertEquals(shaWithout.getTop(), shaWith.getTop());
        assertEquals(without.getHeight(), with.getHeight());
    }

    @Test
    public void longTag_isCutShort_neverPushingTheStatusIcon() {
        View plain = row(false);
        View row = row(commit(Collections.singletonList(
                "release-candidate-for-the-next-version-with-a-very-long-name-1.6.8-rc1"), null));
        TextView tags = row.findViewById(R.id.tags);
        View status = row.findViewById(R.id.iv_pipeline_status);
        assertTrue("the tag has a width", tags.getWidth() > 0);
        assertTrue("cut short with …", tags.getLayout().getEllipsisCount(0) > 0);
        assertEquals(1, tags.getLineCount());
        assertTrue(tags.getRight() <= status.getLeft());
        View plainStatus = plain.findViewById(R.id.iv_pipeline_status);
        assertEquals(plainStatus.getLeft(), status.getLeft());
        assertEquals(plainStatus.getTop(), status.getTop());
        assertEquals(plain.getHeight(), row.getHeight());
    }

    @Test
    public void oneTag_opensTheRepository_twoTags_areTheRows() {
        TextView one = row(true).findViewById(R.id.tags);
        assertTrue("one tag opens the repository at it", one.hasOnClickListeners());
        assertTrue(one.isClickable());

        TextView two = row(commit(Arrays.asList("v1.6.7", "latest"), null))
                .findViewById(R.id.tags);
        assertTrue(two.getText().toString().endsWith("2 tags"));
        assertEquals(1, spans(two.getText(), CenteredIconSpan.class).length);
        // A tap and a long press are the row's
        assertFalse(two.hasOnClickListeners());
        assertFalse(two.isClickable());
        assertFalse(two.isLongClickable());
    }

    /** The badge, as before; Verified is drawn on the short ID (VerifiedCommitIdTest). */
    @Test
    public void signatureBadge_hasWidth_tagAfterIt_nothingElseMoves() {
        View plain = row(true);
        View signed = row(commit(Collections.singletonList("v1.6.7"), "UNVERIFIED"));
        View badge = signed.findViewById(R.id.tv_signature);
        View sha = signed.findViewById(R.id.tv_sha);
        View tags = signed.findViewById(R.id.tags);
        View status = signed.findViewById(R.id.iv_pipeline_status);

        assertEquals(View.VISIBLE, badge.getVisibility());
        assertTrue("the badge has a width", badge.getWidth() > 0);
        assertTrue(sha.getRight() <= badge.getLeft());
        assertTrue("the tag after the badge", badge.getRight() <= tags.getLeft());
        assertTrue("the tag keeps a width", tags.getWidth() > 0);
        // On the short ID's line, at its height: the row's height doesn't change
        assertEquals(sha.getTop(), badge.getTop());
        assertEquals(sha.getBottom(), badge.getBottom());
        assertEquals(plain.getHeight(), signed.getHeight());
        View plainStatus = plain.findViewById(R.id.iv_pipeline_status);
        assertEquals(plainStatus.getLeft(), status.getLeft());
        assertEquals(plainStatus.getTop(), status.getTop());
        assertEquals(plain.findViewById(R.id.tv_sha).getLeft(), sha.getLeft());
    }

    @Test
    public void unsignedCommit_noBadge_tagRightAfterTheShortId() {
        View row = row(true);
        View badge = row.findViewById(R.id.tv_signature);
        View sha = row.findViewById(R.id.tv_sha);
        View tags = row.findViewById(R.id.tags);
        assertEquals(View.GONE, badge.getVisibility());
        // Its " · " is the space between them, as between a release row's items
        assertEquals(sha.getRight(), tags.getLeft());
    }
}
