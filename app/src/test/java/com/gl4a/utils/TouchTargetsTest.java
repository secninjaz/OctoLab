package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;

/** A small icon's touch area (#398): grown evenly around it to 48dp, never shrunk. */
public class TouchTargetsTest {

    @Test
    public void expanded__smallIconGrowsEvenlyAroundItsMiddle() {
        // A 14 x 19 icon (the commit row's), at 3x: 42 x 57 px, to 144 px
        assertArrayEquals(new int[] { 49, 6, 193, 151 },
                TouchTargets.expanded(100, 50, 142, 107, 144));
    }

    @Test
    public void expanded__bigEnoughStaysAsItIs() {
        assertArrayEquals(new int[] { 0, 0, 200, 150 },
                TouchTargets.expanded(0, 0, 200, 150, 144));
    }
}
