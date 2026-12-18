package com.gl4a.utils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;

/**
 * A video's first frame is kept at one width whichever way the phone is turned (#378), so
 * turning it never reads the frame again.
 */
@RunWith(RobolectricTestRunner.class)
public class VideoFramesSizeTest {
    @Test
    public void halfTheShorterSide_eitherWay() {
        // A 1080 by 2400 screen, upright and turned
        assertEquals(540, VideoFrames.frameWidth(1080, 2400));
        assertEquals(540, VideoFrames.frameWidth(2400, 1080));
    }

    @Test
    public void neverNothing() {
        assertEquals(1, VideoFrames.frameWidth(0, 0));
        assertEquals(1, VideoFrames.frameWidth(1, 2400));
    }
}
