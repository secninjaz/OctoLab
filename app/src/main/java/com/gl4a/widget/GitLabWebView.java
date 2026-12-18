package com.gl4a.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebView;

/**
 * A web page of GitLab's HTML inside a list or scroll view: a description or comment shown as a
 * web page (a table, a code block, a collapsible section; HttpImageGetter), a milestone's
 * description, a README (#378). Its first long press or tap leaves the page where it is, as
 * app text's does (LinkHandlingTextView), through the same rule ({@link TouchScrollGuard}).
 * <p>
 * A web page here takes no focus from a touch (HttpImageGetter, #251), so it isn't its focus
 * that marks the touch: a touch that starts while nothing is selected on the page (a long press
 * starting a selection, a tap, a drag) holds what the page asks its parents to scroll to until
 * it's over and the frame after it drawn. A touch while a selection is shown (dragging a
 * selection handle, which the page draws itself) scrolls as before, also to the edge of the
 * screen; so does a keyboard. The list itself doesn't scroll for a focus a touch gives
 * (TouchFocusLayoutManager).
 */
public class GitLabWebView extends WebView {
    // Null while WebView's constructor runs, which may already call the methods below
    private final TouchScrollGuard mGuard =
            new TouchScrollGuard(this, TouchScrollGuard.WEB_PAGE);
    // The page's text action modes on (it shows a selection); counted, as a new one may
    // start before the last one has ended
    private int mActionModes;

    public GitLabWebView(Context context) {
        super(context);
    }

    public GitLabWebView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public GitLabWebView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (mGuard != null) mGuard.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && mActionModes == 0) {
            if (mGuard != null) mGuard.hold("touched without a selection");
        }
        try {
            return super.dispatchTouchEvent(event);
        } finally {
            if (mGuard != null) mGuard.afterTouchEvent(event);
        }
    }

    @Override
    public boolean requestRectangleOnScreen(Rect rectangle, boolean immediate) {
        if (mGuard != null && !mGuard.allowsScroll("requestRectangleOnScreen")) return false;
        return super.requestRectangleOnScreen(rectangle, immediate);
    }

    /**
     * Logged (debug builds) around a touch: a change of the page's height, which moves the rows
     * under it or makes the list keep a row in place (StableScrollbarLayoutManager), and a
     * scroll of the page's own content, either of which may be how its first long press
     * moves the page (#378).
     */
    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (com.gl4a.BuildConfig.DEBUG && oldh > 0 && h != oldh
                && TouchScrollGuard.recentTouch()) {
            TouchScrollGuard.log(TouchScrollGuard.WEB_PAGE + ": height changed " + (h - oldh)
                    + " px around a touch");
        }
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (com.gl4a.BuildConfig.DEBUG && t != oldt && TouchScrollGuard.recentTouch()) {
            TouchScrollGuard.log(TouchScrollGuard.WEB_PAGE + ": its own content scrolled "
                    + (t - oldt) + " px around a touch");
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mGuard != null) mGuard.afterDraw();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        // No touch end or draw comes any more to release a hold (#378)
        if (mGuard != null) mGuard.release("detached");
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        // Its window is gone (another screen on top, the app left): nothing to release a hold
        if (visibility == GONE && mGuard != null) mGuard.release("window gone");
    }

    @Override
    protected void onVisibilityChanged(@androidx.annotation.NonNull View changedView,
            int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE && mGuard != null) mGuard.release("no longer shown");
    }

    /**
     * The page's text action mode (a selection's menu), counted while it's on, so a touch
     * then is taken for dragging a selection handle. View's one-argument startActionMode comes
     * here too.
     */
    @Override
    public ActionMode startActionMode(ActionMode.Callback callback, int type) {
        SelectionCallback counted = new SelectionCallback(callback);
        ActionMode mode = super.startActionMode(counted, type);
        if (mode != null) counted.started();
        if (com.gl4a.BuildConfig.DEBUG) {
            TouchScrollGuard.log(TouchScrollGuard.WEB_PAGE + ": selection "
                    + (mode != null ? "started" : "not started"));
        }
        return mode;
    }

    @Override
    public boolean performLongClick() {
        if (com.gl4a.BuildConfig.DEBUG) {
            TouchScrollGuard.log(TouchScrollGuard.WEB_PAGE + ": long press");
        }
        return super.performLongClick();
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, Rect previouslyFocusedRect) {
        if (focused && com.gl4a.BuildConfig.DEBUG) {
            TouchScrollGuard.log(TouchScrollGuard.WEB_PAGE + ": focus gained"
                    + (mGuard != null && mGuard.isTouching() ? " by touch" : ""));
        }
        super.onFocusChanged(focused, direction, previouslyFocusedRect);
    }

    /** The page's own callback, telling when its action mode has ended. */
    private final class SelectionCallback extends ActionMode.Callback2 {
        private final ActionMode.Callback mCallback;
        // Counted in mActionModes, until it ends
        private boolean mCounted;

        void started() {
            if (mCounted) return;
            mCounted = true;
            mActionModes++;
        }

        SelectionCallback(ActionMode.Callback callback) {
            mCallback = callback;
        }

        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            return mCallback.onCreateActionMode(mode, menu);
        }

        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            return mCallback.onPrepareActionMode(mode, menu);
        }

        @Override
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            return mCallback.onActionItemClicked(mode, item);
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            if (mCounted) {
                mCounted = false;
                mActionModes = Math.max(0, mActionModes - 1);
            }
            if (com.gl4a.BuildConfig.DEBUG) {
                TouchScrollGuard.log(TouchScrollGuard.WEB_PAGE + ": selection ended");
            }
            mCallback.onDestroyActionMode(mode);
        }

        @Override
        public void onGetContentRect(ActionMode mode, View view, Rect outRect) {
            if (mCallback instanceof ActionMode.Callback2) {
                ((ActionMode.Callback2) mCallback).onGetContentRect(mode, view, outRect);
            } else {
                super.onGetContentRect(mode, view, outRect);
            }
        }
    }
}
