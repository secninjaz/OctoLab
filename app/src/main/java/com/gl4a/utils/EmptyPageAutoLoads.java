package com.gl4a.utils;

/**
 * THE limit on what a list loads by itself (#377, approved 12 Dec 2026): a list asks for its
 * next page by itself while its end is in view, so with a filter kept on the device (Activity's
 * Issues) pages that show little or nothing could add up to many requests. Every page loaded
 * without your scroll counts, whatever it showed: at most {@link #MAX} since your last scroll
 * or a new load, then the list waits for your scroll. Your scroll that reaches the end loads
 * one page, and up to {@link #MAX} more by themselves after it. Nothing here pauses (Your
 * projects' rounds keep their own pause from 1.6.6, #339).
 * <p>
 * The Work items screen's Mentioned tab counts its requests here too, {@code
 * MentionedTodos.MAX_CHAINED_REQUESTS} while it has nothing to show (#377). One per list;
 * kept when the phone turns ({@link #state}, {@link #restore}). Plain Java.
 */
public final class EmptyPageAutoLoads {
    /** Pages a list loads by itself, at most, since your last scroll. */
    public static final int MAX = 3;

    private final int mMax;
    // Loads counted since your last scroll or a new load
    private volatile int mLoads;
    // You scrolled since the last page loaded: the next is yours, not counted
    private volatile boolean mScrolled;

    public EmptyPageAutoLoads() {
        this(MAX);
    }

    public EmptyPageAutoLoads(int max) {
        mMax = max;
    }

    /** A new load (its first page, or pull to refresh): nothing counted. */
    public void reset() {
        mLoads = 0;
        mScrolled = false;
    }

    /** You scrolled the list. */
    public void scrolled() {
        mScrolled = true;
    }

    /** Whether you scrolled since the last page loaded. */
    public boolean hasScrolled() {
        return mScrolled;
    }

    /**
     * The end of the list is in view: whether its next page loads now, counted if it's one
     * loaded by itself. After your scroll it always loads, and the count starts again.
     */
    public boolean mayLoad() {
        if (mScrolled) {
            mScrolled = false;
            mLoads = 0;
            return true;
        }
        if (mLoads >= mMax) return false;
        mLoads++;
        return true;
    }

    /** A request sent by itself, counted (the Mentioned tab's). */
    public void count() {
        mLoads++;
    }

    /** Whether more may still be sent by itself. */
    public boolean canLoadMore() {
        return mLoads < mMax;
    }

    /** What to keep when the phone turns: the count, and whether you scrolled. */
    public int[] state() {
        return new int[] { mLoads, mScrolled ? 1 : 0 };
    }

    public void restore(int[] state) {
        if (state == null || state.length < 2) return;
        mLoads = state[0];
        mScrolled = state[1] != 0;
    }
}
