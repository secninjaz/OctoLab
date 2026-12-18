package com.gl4a.widget;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

/**
 * A NestedScrollView for a page with selectable text (a commit's message, a release's notes, a
 * project's description): a view that takes focus from a touch doesn't scroll the page
 * (#378), as {@link TouchFocusLayoutManager} does for lists. NestedScrollView scrolls a
 * focused view into view (requestChildFocus → scrollToChild), for a text taller than the
 * screen up to its top. While a touch's scrolls are held (TouchScrollGuard), it also refuses
 * any request to bring a rectangle on screen, whoever asks, as a list does. With a keyboard or
 * D-pad (not in touch mode) it still scrolls to a focused view; a selection handle dragged
 * later, and the user's own scrolls (TouchScrollGuard.userScroll, e.g. to a heading a link
 * goes to), scroll as before.
 */
public class TouchFocusNestedScrollView extends NestedScrollView {
    /** Focus taken by touch, until the scroll NestedScrollView makes for it is done. */
    private boolean mTouchFocus;
    /**
     * A layout is pending, as NestedScrollView's own (private) mIsLayoutDirty says: set by
     * requestLayout, cleared by onLayout. While it is, NestedScrollView scrolls to a focused
     * view after that layout rather than at once. isLayoutRequested() isn't the same: a bare
     * forceLayout() sets it with no layout to come, which left the next scrolls held.
     */
    private boolean mLayoutPending;

    public TouchFocusNestedScrollView(Context context) {
        super(context);
    }

    public TouchFocusNestedScrollView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public TouchFocusNestedScrollView(Context context, @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void requestChildFocus(View child, View focused) {
        mTouchFocus = isInTouchMode();
        if (com.gl4a.BuildConfig.DEBUG) {
            if (mTouchFocus) {
                TouchScrollGuard.log("scroll blocked: requestChildFocus in page (touch)");
            } else {
                TouchScrollGuard.logAllowed("scroll allowed: requestChildFocus in page"
                        + " (keyboard)");
            }
        }
        super.requestChildFocus(child, focused);
        // While a layout is pending, NestedScrollView scrolls to it after that layout
        if (!mLayoutPending) mTouchFocus = false;
    }

    @Override
    public void requestLayout() {
        mLayoutPending = true;
        super.requestLayout();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        mLayoutPending = false;
        mTouchFocus = false;
    }

    /**
     * Refused while a touch's scrolls are held, whoever asks (TouchScrollGuard.anyHolding, as
     * TouchFocusLayoutManager does for lists). Otherwise a request is made, and a focus scroll
     * still pending after a layout stays held for just that call.
     */
    @Override
    public boolean requestChildRectangleOnScreen(View child, Rect rectangle,
            boolean immediate) {
        // As a list: not while a touch's scrolls are held, whoever asks (TouchFocusLayoutManager)
        if (TouchScrollGuard.anyHolding()) {
            if (TouchScrollGuard.logging()) {
                TouchScrollGuard.log("scroll blocked: requestChildRectangleOnScreen in page"
                        + " (held for a touch) via " + TouchScrollGuard.caller());
            }
            return false;
        }
        boolean held = mTouchFocus;
        if (TouchScrollGuard.logging() && TouchScrollGuard.recentTouch()) {
            TouchScrollGuard.log("scroll allowed: requestChildRectangleOnScreen in page via "
                    + TouchScrollGuard.caller());
        }
        mTouchFocus = false;
        try {
            return super.requestChildRectangleOnScreen(child, rectangle, immediate);
        } finally {
            mTouchFocus = held;
        }
    }

    /** Nor anything after a new touch: focus is taken at its end, never at its start. */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            mTouchFocus = false;
            // A new touch: no drag of the page's own yet (debug log)
            mDragging = false;
        }
        return super.dispatchTouchEvent(event);
    }

    // The user drags the page, or it flings after their drag, until the next touch: its
    // scrolling is theirs, not a jump (debug log)
    private boolean mDragging;

    // Its scrolling has stopped for a moment: no longer the user's drag or fling
    private final Runnable mScrollStopped = () -> mDragging = false;
    private static final long SCROLL_STOPPED_MS = 150;

    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        if (event.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) mDragging = true;
        return super.onTouchEvent(event);
    }

    /** Logged (debug builds) when it scrolls while a touch's scrolls are held, not dragged. */
    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (com.gl4a.BuildConfig.DEBUG) {
            if (!mDragging) TouchScrollGuard.logScrolledWhileHeld("page", t - oldt, "unknown");
            // Once it stops, later scrolls aren't the user's: logged again
            removeCallbacks(mScrollStopped);
            if (mDragging) postDelayed(mScrollStopped, SCROLL_STOPPED_MS);
        }
    }

    @Override
    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
        return mTouchFocus ? 0 : super.computeScrollDeltaToGetChildRectOnScreen(rect);
    }
}
