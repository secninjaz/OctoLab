package com.gl4a.widget;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.gl4a.R;
import com.gl4a.utils.Pipelines;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/**
 * The merge request page's pipeline widget shows its failed jobs in the pipeline list's row
 * layout, but as the page's own text: at full width, as before, while the list's rows are
 * narrower (#379).
 */
@RunWith(RobolectricTestRunner.class)
// API 35, as the other layout tests (CommitRowLayoutTest): the rows are in GitLab Sans
@Config(sdk = 35)
public class CommitStatusBoxRowTextTest {

    private static final int[] TEXTS = { R.id.tv_name, R.id.tv_extra, R.id.tv_duration };

    private static Context context() {
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);
    }

    @Test
    public void widgetsJobRowsAreFullWidth() {
        Pipelines.Job job = new Pipelines.Job();
        job.name = "test";
        job.status = "FAILED";
        job.stage = "test";
        View row = new CommitStatusBox(context()).makeJobRow(job);
        for (int id : TEXTS) {
            assertEquals(1f, ((TextView) row.findViewById(id)).getTextScaleX(), 0f);
        }
    }

    /**
     * The widget's job rows are the page's content: their sizes stay as before (#379), while
     * the pipeline lists' rows take the lists' title and info line.
     */
    @Test
    public void widgetsJobRowsKeepTheirSizes() {
        Pipelines.Job job = new Pipelines.Job();
        job.name = "test";
        job.status = "FAILED";
        job.stage = "test";
        View row = new CommitStatusBox(context()).makeJobRow(job);
        float sp = row.getResources().getDisplayMetrics().scaledDensity;
        // The name in Small (14sp), the line under it in VerySmall (12sp), as before
        assertEquals(14f * sp, ((TextView) row.findViewById(R.id.tv_name)).getTextSize(),
                0.01f);
        assertEquals(12f * sp, ((TextView) row.findViewById(R.id.tv_extra)).getTextSize(),
                0.01f);
        assertEquals(12f * sp, ((TextView) row.findViewById(R.id.tv_duration)).getTextSize(),
                0.01f);
    }

    @Test
    public void listsJobRowsStayNarrow() {
        Context context = context();
        View row = LayoutInflater.from(context)
                .inflate(R.layout.row_ci_job, new FrameLayout(context), false);
        for (int id : TEXTS) {
            assertEquals(0.92f, ((TextView) row.findViewById(id)).getTextScaleX(), 0f);
        }
    }
}
