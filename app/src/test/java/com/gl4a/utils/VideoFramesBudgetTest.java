package com.gl4a.utils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * How many video first frames are kept for the app's run (#378): enough for an issue's
 * videos to be scrolled back to without reading them from the server again.
 */
@RunWith(RobolectricTestRunner.class)
public class VideoFramesBudgetTest {
    private static final long MB = 1024 * 1024;

    @Test
    public void anEighthOfTheAppsMemory_between8And64Mb() {
        // A phone giving the app 256 MB: 32 MB
        assertEquals(32 * MB, VideoFrames.framesBudget(256 * MB));
        // Never less than before
        assertEquals(8 * MB, VideoFrames.framesBudget(32 * MB));
        // Never more than 64 MB
        assertEquals(64 * MB, VideoFrames.framesBudget(4096 * MB));
    }

    @Test
    public void phoneLowOnMemory_halfKept_critical_noneKept() {
        int budget = 32 * 1024 * 1024;
        assertEquals(budget, VideoFrames.keptAfterTrim(
                android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, budget));
        assertEquals(budget / 2, VideoFrames.keptAfterTrim(
                android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, budget));
        assertEquals(budget / 2, VideoFrames.keptAfterTrim(
                android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, budget));
        // Leaving the app keeps every frame
        assertEquals(budget, VideoFrames.keptAfterTrim(
                android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, budget));
        assertEquals(0, VideoFrames.keptAfterTrim(
                android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, budget));
        assertEquals(0, VideoFrames.keptAfterTrim(
                android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE, budget));
        // And trimming works on the app's own kept frames, without failing
        VideoFrames.trimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
    }

    @Test
    public void typicalPhone_keepsAnIssuesFrames() {
        // A 4:5 frame at half a 1080-pixel screen: 540 by 675, 4 bytes a pixel
        long frame = 540L * 675 * 4;
        assertTrue(VideoFrames.framesBudget(256 * MB) / frame >= 20);
        assertTrue(VideoFrames.framesBudget(512 * MB) / frame >= 40);
    }
}
