package com.gl4a.adapter;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.gl4a.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/**
 * A milestone row's info line under its title ("group / project") is in the size of work
 * item and merge request rows' info line, through the one shared RowInfoText style (#379).
 * The lines further down (dates, counts) and the milestone page stay as they were.
 */
@RunWith(RobolectricTestRunner.class)
// API 35, as the other layout tests (CommitRowLayoutTest): the rows are in GitLab Sans
@Config(sdk = 35)
public class MilestoneRowLayoutTest {

    private static Context context() {
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);
    }

    private static View inflate(int layout) {
        Context context = context();
        return LayoutInflater.from(context).inflate(layout, new FrameLayout(context), false);
    }

    @Test
    public void containerLine_isTheIssueRowsInfoLine() {
        Context context = context();
        View row = new MilestoneAdapter(context, true)
                .onCreateViewHolder(new FrameLayout(context), 2).itemView;
        TextView container = row.findViewById(R.id.tv_container);
        TextView info = inflate(R.layout.row_issue).findViewById(R.id.tv_number);

        assertEquals(info.getTextSize(), container.getTextSize(), 0f);
        // Small (14sp), no longer VerySmall (12sp)
        float sp = container.getResources().getDisplayMetrics().scaledDensity;
        assertEquals(14f * sp, container.getTextSize(), 0.01f);
        assertEquals(0.92f, container.getTextScaleX(), 0f);
        // Still in the secondary colour, as before
        TextView dates = row.findViewById(R.id.tv_dates);
        assertEquals(dates.getCurrentTextColor(), container.getCurrentTextColor());
    }

    @Test
    public void otherLinesAndThePage_unchanged() {
        View row = inflate(R.layout.row_milestone);
        float sp = row.getResources().getDisplayMetrics().scaledDensity;
        for (int id : new int[] { R.id.tv_dates, R.id.tv_counts }) {
            assertEquals(12f * sp, ((TextView) row.findViewById(id)).getTextSize(), 0.01f);
        }
        // The page's own dates, in Small (14sp) and at full width, as before
        TextView pageDates = inflate(R.layout.milestone_summary).findViewById(R.id.tv_dates);
        assertEquals(14f * sp, pageDates.getTextSize(), 0.01f);
        assertEquals(1f, pageDates.getTextScaleX(), 0f);
    }
}
