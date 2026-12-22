package com.gl4a.adapter;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gl4a.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/**
 * A bookmark row's second line ("fdroid/fdroiddata!47014") is in the size of the info line
 * of work item and merge request rows ("!47014 on fdroid/fdroiddata"), through the one shared
 * RowInfoText style, and as narrow as other row text (#379). Its title and centred icons stay.
 */
@RunWith(RobolectricTestRunner.class)
// API 35, as the other layout tests (CommitRowLayoutTest): the rows are in GitLab Sans
@Config(sdk = 35)
public class BookmarkRowLayoutTest {

    private static Context context() {
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);
    }

    private static View inflate(int layout) {
        Context context = context();
        return LayoutInflater.from(context).inflate(layout, new FrameLayout(context), false);
    }

    @Test
    public void secondLine_isTheIssueRowsInfoLine() {
        TextView extra = inflate(R.layout.row_bookmark).findViewById(R.id.tv_extra);
        TextView info = inflate(R.layout.row_issue).findViewById(R.id.tv_number);

        assertEquals(info.getTextSize(), extra.getTextSize(), 0f);
        // Small (14sp), no longer VerySmall (12sp)
        float sp = extra.getResources().getDisplayMetrics().scaledDensity;
        assertEquals(14f * sp, extra.getTextSize(), 0.01f);
        assertEquals(info.getCurrentTextColor(), extra.getCurrentTextColor());
        assertEquals(0.92f, extra.getTextScaleX(), 0f);
        assertEquals(0.92f, info.getTextScaleX(), 0f);
    }

    @Test
    public void titleAndIcons_unchanged() {
        View row = inflate(R.layout.row_bookmark);
        TextView title = row.findViewById(R.id.tv_title);
        TextView issueTitle = inflate(R.layout.row_issue).findViewById(R.id.tv_desc);

        assertEquals(issueTitle.getTextSize(), title.getTextSize(), 0f);
        assertEquals(0.92f, title.getTextScaleX(), 0f);
        // The picture sits in the author badge's container since the bookmark author pictures (#379)
        assertEquals(Gravity.CENTER_VERTICAL, gravity(row.findViewById(R.id.avatar_container)));
        assertEquals(Gravity.CENTER_VERTICAL, gravity(row.findViewById(R.id.iv_drag_handle)));
        assertEquals(Gravity.CENTER_VERTICAL, gravity((View) title.getParent()));
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, row.getLayoutParams().height);
    }

    /**
     * The picture's place is other list rows' avatar (#379): the one shared list_avatar_size
     * of work item, merge request, commit, release, project and user rows, with the badge in
     * proportion (AvatarTypeBadge.List) and the text 16dp after it, as row_issue's.
     */
    @Test
    public void picture_isTheListRowsAvatarSize() {
        View row = inflate(R.layout.row_bookmark);
        View container = row.findViewById(R.id.avatar_container);
        int size = row.getResources().getDimensionPixelSize(R.dimen.list_avatar_size);
        float density = row.getResources().getDisplayMetrics().density;
        assertEquals(Math.round(40 * density), size);
        assertEquals(size, container.getLayoutParams().width);
        assertEquals(size, container.getLayoutParams().height);
        assertEquals(Math.round(16 * density),
                ((LinearLayout.LayoutParams) container.getLayoutParams()).rightMargin);
        for (int[] other : new int[][] {
                { R.layout.row_issue, R.id.iv_gravatar },
                { R.layout.row_commit, R.id.iv_gravatar },
                { R.layout.row_release, R.id.iv_gravatar },
                { R.layout.row_user, R.id.iv_gravatar },
                { R.layout.row_repo, R.id.iv_avatar } }) {
            View avatar = inflate(other[0]).findViewById(other[1]);
            assertEquals(size, avatar.getLayoutParams().width);
            assertEquals(size, avatar.getLayoutParams().height);
        }
        FrameLayout.LayoutParams badge = (FrameLayout.LayoutParams)
                row.findViewById(R.id.iv_type_icon).getLayoutParams();
        assertEquals(Math.round(28 * density), badge.width);
        assertEquals(Math.round(28 * density), badge.height);
        assertEquals(-Math.round(6 * density), badge.bottomMargin);
        assertEquals(-Math.round(6 * density), badge.getMarginEnd());
        assertEquals(Gravity.END | Gravity.BOTTOM, badge.gravity);
    }

    private static int gravity(View view) {
        return ((LinearLayout.LayoutParams) view.getLayoutParams()).gravity;
    }
}
