package com.gl4a.adapter;

import android.content.res.ColorStateList;
import android.database.MatrixCursor;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.db.BookmarksProvider.Columns;
import com.gl4a.utils.AvatarTypeBadge;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * THE avatar with its type icon in the corner (AvatarTypeBadge, #288, #379): Activity's and
 * To-dos' row (row_feed_item) exactly as before it was shared, and a bookmark's row with its
 * author's picture in other list rows' avatar size and the type's icon drawn in the corner,
 * in Activity's proportion, through the same style and helper; a bookmark without an author
 * keeps its type's icon, centred at its own size.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
public class AvatarTypeBadgeRowTest {

    @Before
    public void giveApp() throws Exception {
        CommitRowLayoutTest.setApp(true);
    }

    @After
    public void forgetApp() throws Exception {
        CommitRowLayoutTest.setApp(false);
    }

    private static int dp(View view, float dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
                view.getResources().getDisplayMetrics()));
    }

    private static void layOut(View row) {
        row.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
    }

    /**
     * Activity's row, the badge's every attribute as row_feed_item set them before the look
     * was shared (1.6.7): 22dp, 5dp over the avatar's bottom-right corner, 3dp padding, the
     * theme's badge and icon colour, not read out, hidden until bound; the container doesn't
     * clip it.
     */
    @Test
    public void activityRow_badgeIsAsBefore() {
        CommitRowLayoutTest.Screen context = new CommitRowLayoutTest.Screen();
        View row = LayoutInflater.from(context).inflate(R.layout.row_feed_item,
                new FrameLayout(context), false);
        ViewGroup container = row.findViewById(R.id.avatar_container);
        ImageView avatar = row.findViewById(R.id.iv_gravatar);
        ImageView badge = row.findViewById(R.id.iv_type_icon);

        assertFalse("the container doesn't clip the badge", container.getClipChildren());
        assertEquals(dp(row, 32), container.getLayoutParams().width);
        assertEquals(dp(row, 32), container.getLayoutParams().height);
        assertSame(container, badge.getParent());
        assertEquals("the badge after the avatar", 1, container.indexOfChild(badge));
        assertEquals(0, container.indexOfChild(avatar));

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) badge.getLayoutParams();
        assertEquals(dp(row, 22), lp.width);
        assertEquals(dp(row, 22), lp.height);
        assertEquals(Gravity.END | Gravity.BOTTOM, lp.gravity);
        assertEquals(-dp(row, 5), lp.bottomMargin);
        assertEquals(-dp(row, 5), lp.getMarginEnd());
        assertEquals(0, lp.topMargin);
        assertEquals(dp(row, 3), badge.getPaddingLeft());
        assertEquals(dp(row, 3), badge.getPaddingTop());
        assertEquals(dp(row, 3), badge.getPaddingRight());
        assertEquals(dp(row, 3), badge.getPaddingBottom());
        assertNotNull("the theme's badge", badge.getBackground());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, badge.getImportantForAccessibility());
        assertEquals(View.GONE, badge.getVisibility());
        TypedValue icon = new TypedValue();
        context.getTheme().resolveAttribute(androidx.appcompat.R.attr.colorControlNormal, icon,
                true);
        ColorStateList expected = icon.resourceId != 0
                ? context.getColorStateList(icon.resourceId)
                : ColorStateList.valueOf(icon.data);
        assertNotNull("in the theme's icon colour", badge.getImageTintList());
        assertEquals(expected.getDefaultColor(), badge.getImageTintList().getDefaultColor());

        // Bound as EventAdapter and NotificationAdapter bind it: shown with the icon, drawn
        AvatarTypeBadge.show(badge, R.drawable.feed_badge_issue);
        layOut(row);
        assertEquals(View.VISIBLE, badge.getVisibility());
        assertEquals(dp(row, 22), badge.getWidth());
        assertEquals("over the avatar's corner", avatar.getRight() + dp(row, 5),
                badge.getRight());
        assertEquals(avatar.getBottom() + dp(row, 5), badge.getBottom());
        AvatarTypeBadge.show(badge, 0);
        assertEquals("no icon, no badge", View.GONE, badge.getVisibility());
    }
    private static final String[] COLUMNS = {
            Columns._ID, Columns.TYPE, Columns.NAME, Columns.EXTRA, Columns.URI,
            Columns.OBJECT_ID, Columns.AVATAR_URL, Columns.AUTHOR_ID, Columns.AUTHOR_USERNAME,
            Columns.AUTHOR_NAME, Columns.AUTHOR_AVATAR_URL };

    /** The bookmark row as BookmarkAdapter makes and binds it. */
    private static View bookmarkRow(int type, String url, long authorId) {
        return bookmarkRow(type, url, authorId, authorId > 0 ? "alice" : null,
                authorId > 0 ? "Alice" : null);
    }

    /** With the author's stored username (a commit's git author: their email) and name. */
    private static View bookmarkRow(int type, String url, long authorId,
            String authorUsername, String authorName) {
        CommitRowLayoutTest.Screen context = new CommitRowLayoutTest.Screen();
        BookmarkAdapter adapter = adapter(context, row(type, url, 0L, authorId, authorUsername,
                authorName));
        RecyclerView.ViewHolder holder = adapter.onCreateViewHolder(new FrameLayout(context), 0);
        adapter.onBindViewHolder((BookmarkAdapter.ViewHolder) holder, 0);
        View row = holder.itemView;
        layOut(row);
        return row;
    }

    private static Object[] row(int type, String url, long objectId, long authorId,
            String authorUsername, String authorName) {
        return new Object[] { 1L, type, "Fix the bookmarks", "group/project#12", url, objectId,
                null, authorId, authorUsername, authorName, null };
    }

    private static BookmarkAdapter adapter(android.content.Context context, Object[]... rows) {
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        long id = 1;
        for (Object[] row : rows) {
            row[0] = id++;
            cursor.addRow(row);
        }
        BookmarkAdapter adapter = new BookmarkAdapter(context, null);
        adapter.swapCursor(cursor);
        return adapter;
    }

    private static final String ISSUE = "https://gitlab.example.com/group/project/-/issues/12";
    private static final String COMMIT =
            "https://gitlab.example.com/group/project/-/commit/0123456789abcdef";

    /** Other list rows' avatar: row_issue's, the one shared list_avatar_size. */
    private static int listAvatarSize(View row) {
        View issueAvatar = LayoutInflater.from(row.getContext()).inflate(R.layout.row_issue,
                new FrameLayout(row.getContext()), false).findViewById(R.id.iv_gravatar);
        int size = row.getResources().getDimensionPixelSize(R.dimen.list_avatar_size);
        assertEquals(size, issueAvatar.getLayoutParams().width);
        assertEquals(size, issueAvatar.getLayoutParams().height);
        return size;
    }

    /**
     * A bookmark's picture is other list rows' avatar (40dp), its badge Activity's in
     * proportion (28dp, 6dp over the corner, 4dp padding), drawn; the text starts 16dp after
     * the picture.
     */
    @Test
    public void bookmarkRow_withAuthor_drawsTheirPictureAndTheTypeInTheCorner() {
        View row = bookmarkRow(Columns.TYPE_ISSUE, ISSUE, 42);
        ImageView avatar = row.findViewById(R.id.iv_icon);
        ImageView badge = row.findViewById(R.id.iv_type_icon);
        ViewGroup container = row.findViewById(R.id.avatar_container);

        // The author's picture (initials here: the screen asks nothing), from AvatarHandler,
        // in other list rows' avatar size
        assertNotNull(avatar.getDrawable());
        assertEquals(dp(row, 40), listAvatarSize(row));
        assertEquals(listAvatarSize(row), container.getWidth());
        assertEquals(listAvatarSize(row), container.getHeight());
        assertEquals(listAvatarSize(row), avatar.getWidth());
        assertEquals(listAvatarSize(row), avatar.getHeight());
        assertEquals(ImageView.ScaleType.FIT_CENTER, avatar.getScaleType());
        // The type's icon on the shared badge, drawn, in Activity's proportion
        assertEquals(View.VISIBLE, badge.getVisibility());
        assertNotNull(badge.getDrawable());
        assertTrue("the badge has a width", badge.getWidth() > 0);
        assertTrue("the badge has a height", badge.getHeight() > 0);
        assertEquals(dp(row, 28), badge.getWidth());
        assertEquals(dp(row, 28), badge.getHeight());
        assertEquals(dp(row, 4), badge.getPaddingLeft());
        assertEquals(dp(row, 4), badge.getPaddingBottom());
        // 22 of 32 is Activity's; 28 of 40 within a dp of it
        assertEquals(22f / 32f * 40f, 28f, 1f);
        assertNotNull("the theme's badge, as Activity's", badge.getBackground());
        assertNotNull("in the theme's icon colour", badge.getImageTintList());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, badge.getImportantForAccessibility());
        assertEquals("over the picture's corner", avatar.getRight() + dp(row, 6),
                badge.getRight());
        assertEquals(avatar.getBottom() + dp(row, 6), badge.getBottom());
        assertFalse("nothing clips it", container.getClipChildren());
        assertFalse(((ViewGroup) container.getParent()).getClipChildren());
        // The badge stays inside the row's padding: nothing of it is cut
        assertTrue(badge.getBottom() + container.getTop()
                <= ((View) container.getParent()).getHeight());
        // The row's text after the 40dp picture and its 16dp margin
        View title = row.findViewById(R.id.tv_title);
        assertTrue(title.getWidth() > 0);
        assertEquals(container.getRight() + dp(row, 16),
                ((View) title.getParent()).getLeft());
        assertEquals("16dp padding, 40dp picture, 16dp margin",
                dp(row, 16) + dp(row, 40) + dp(row, 16), ((View) title.getParent()).getLeft());
        // The drag handle where it was: at the end, centred
        View handle = row.findViewById(R.id.iv_drag_handle);
        assertTrue(handle.getWidth() > 0);
        assertEquals(row.getWidth() - dp(row, 16), handle.getRight());
        assertEquals(container.getTop() + container.getHeight() / 2,
                handle.getTop() + handle.getHeight() / 2, 1);
        // The row: the picture and the 16dp padding above and below it at least
        assertTrue(row.getHeight() >= dp(row, 40 + 32));
    }

    /** A commit's author has its picture too, with the commit icon in the corner (#379). */
    @Test
    public void bookmarkRow_commitWithAuthor_drawsTheirPictureAndTheCommitIcon() {
        View row = bookmarkRow(Columns.TYPE_COMMIT, COMMIT, 42);
        ImageView badge = row.findViewById(R.id.iv_type_icon);
        assertEquals(View.VISIBLE, badge.getVisibility());
        assertEquals(dp(row, 28), badge.getWidth());
        assertEquals(listAvatarSize(row), row.findViewById(R.id.iv_icon).getWidth());

        // A git author GitLab links to no account: by name and email, as commit lists
        View git = bookmarkRow(Columns.TYPE_COMMIT, COMMIT, Columns.AUTHOR_GIT,
                "dev@example.com", "Dev Eloper");
        ImageView picture = git.findViewById(R.id.iv_icon);
        assertNotNull("their initials or picture", picture.getDrawable());
        assertEquals(ImageView.ScaleType.FIT_CENTER, picture.getScaleType());
        assertEquals(View.VISIBLE, git.findViewById(R.id.iv_type_icon).getVisibility());
        assertTrue(git.findViewById(R.id.iv_type_icon).getWidth() > 0);
    }

    /**
     * Without an author, and for kinds GitLab gives no author (a pipeline, a milestone), the
     * type's icon is 24dp as bookmark rows always showed it (list_type_icon_size), whatever
     * its own size (24, 30 or 36dp), centred in the 40dp place, with no badge.
     */
    @Test
    public void bookmarkRow_withoutAuthor_keepsTheTypeIconCentred() {
        for (long authorId : new long[] { 0, Columns.AUTHOR_NONE }) {
            assertIconCentred(bookmarkRow(Columns.TYPE_ISSUE, ISSUE, authorId));
            assertIconCentred(bookmarkRow(Columns.TYPE_COMMIT, COMMIT, authorId));
        }
        assertIconCentred(bookmarkRow(Columns.TYPE_PIPELINE,
                "https://gitlab.example.com/group/project/-/pipelines/7", 0));
        assertIconCentred(bookmarkRow(Columns.TYPE_MILESTONE,
                "https://gitlab.example.com/group/project/-/milestones/3", 0));
        assertIconCentred(bookmarkRow(Columns.TYPE_SNIPPET,
                "https://gitlab.example.com/-/snippets/3", 0));
    }

    private static void assertIconCentred(View row) {
        ImageView icon = row.findViewById(R.id.iv_icon);
        assertEquals(View.GONE, row.findViewById(R.id.iv_type_icon).getVisibility());
        assertNotNull(icon.getDrawable());
        assertEquals(listAvatarSize(row), icon.getWidth());
        android.graphics.RectF drawn = new android.graphics.RectF(
                icon.getDrawable().getBounds());
        icon.getImageMatrix().mapRect(drawn);
        assertEquals("24dp, never stretched", dp(row, 24), drawn.width(), 1f);
        assertEquals(dp(row, 24), drawn.height(), 1f);
        assertEquals("centred", icon.getWidth() / 2f, drawn.centerX(), 1f);
        assertEquals(icon.getHeight() / 2f, drawn.centerY(), 1f);
    }

    /**
     * A recycled row: an icon row's view showing a user's picture again fills the place, and
     * the other way round the icon is centred again.
     */
    @Test
    public void bookmarkRow_recycled_switchesBetweenPictureAndIcon() {
        CommitRowLayoutTest.Screen context = new CommitRowLayoutTest.Screen();
        BookmarkAdapter adapter = adapter(context,
                row(Columns.TYPE_PIPELINE, "https://gitlab.example.com/g/p/-/pipelines/7", 0L,
                        0, null, null),
                row(Columns.TYPE_USER, "https://gitlab.example.com/alice", 5L, 0, null, null),
                row(Columns.TYPE_REPO, "https://gitlab.example.com/g/p", 6L, 0, null, null));
        BookmarkAdapter.ViewHolder holder = (BookmarkAdapter.ViewHolder)
                adapter.onCreateViewHolder(new FrameLayout(context), 0);
        ImageView icon = holder.itemView.findViewById(R.id.iv_icon);

        adapter.onBindViewHolder(holder, 0);
        assertEquals(ImageView.ScaleType.CENTER_INSIDE, icon.getScaleType());
        adapter.onBindViewHolder(holder, 1);
        assertEquals("a user's picture fills it", ImageView.ScaleType.FIT_CENTER,
                icon.getScaleType());
        layOut(holder.itemView);
        assertEquals(listAvatarSize(holder.itemView), icon.getWidth());
        adapter.onBindViewHolder(holder, 2);
        assertEquals("a project's logo fills it, on its frame", ImageView.ScaleType.FIT_CENTER,
                icon.getScaleType());
        assertNotNull(icon.getBackground());
        adapter.onBindViewHolder(holder, 0);
        assertEquals(ImageView.ScaleType.CENTER_INSIDE, icon.getScaleType());
        assertEquals("no logo frame behind the type's icon", null, icon.getBackground());
    }

    /** The dark theme: the badge is the theme's, its icon in the theme's colour. */
    @Test
    @Config(qualifiers = "+night")
    public void bookmarkRow_dark_badgeIsTheThemes() {
        View row = bookmarkRow(Columns.TYPE_MERGE_REQUEST,
                "https://gitlab.example.com/group/project/-/merge_requests/3", 42);
        ImageView badge = row.findViewById(R.id.iv_type_icon);
        assertEquals(View.VISIBLE, badge.getVisibility());
        assertEquals(dp(row, 28), badge.getWidth());
        assertNotNull(badge.getBackground());
        assertNotNull(badge.getImageTintList());
        assertIconCentred(bookmarkRow(Columns.TYPE_JOB,
                "https://gitlab.example.com/group/project/-/jobs/9", 0));
    }
}
