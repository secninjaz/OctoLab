package com.gl4a.widget;

import android.view.MotionEvent;
import android.view.View;

import com.gl4a.BuildConfig;
import com.gl4a.utils.DebugLogger;

/**
 * THE rule for a view showing GitLab content that a touch can select text in (#378): app text
 * (LinkHandlingTextView) or a web page of GitLab's HTML (GitLabWebView). While the touch that
 * starts working with it is under way, and until the frame after it is drawn (at most a
 * second after the touch ends), what the view asks its parents to scroll to isn't scrolled to,
 * and the lists and scroll views around it (TouchFocusLayoutManager, TouchFocusNestedScrollView)
 * scroll neither for a focus a touch gives nor for any rectangle anyone asks them to show
 * ({@link #anyHolding}): the first long press or tap leaves the page where it is. Later
 * touches, e.g. dragging a selection handle to the edge of the screen, a keyboard (not in
 * touch mode) and the user's own scrolls ({@link #userScroll}) scroll as before.
 * <p>
 * Touches, focus and scroll requests go to the debug log, in debug builds only, without any of
 * the text ({@link #log}): every blocked request, and allowed ones around a touch.
 */
public final class TouchScrollGuard {
    /** What the view is, for the debug log. */
    public static final String APP_TEXT = "app text";
    public static final String WEB_PAGE = "web page";

    private final View mView;
    private final String mKind;
    private boolean mTouching;
    private boolean mHolding;
    private boolean mReleaseAfterDraw;

    public TouchScrollGuard(View view, String kind) {
        mView = view;
        mKind = kind;
    }

    /** At the start of the view's dispatchTouchEvent. */
    public void onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            // A new touch: nothing held from an earlier one. An earlier one that never ended
            // (no up, cancel or release) ends now, so each view counts once in sTouchesDown
            if (mTouching) touchEnded();
            mTouching = true;
            setHolding(false);
            mReleaseAfterDraw = false;
            sTouchesDown++;
            sLastTouchDown = android.os.SystemClock.uptimeMillis();
            if (BuildConfig.DEBUG) log(mKind + ": touch down");
        }
    }

    /** At the end of the view's dispatchTouchEvent. */
    public void afterTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return;
        mTouching = false;
        touchEnded();
        if (BuildConfig.DEBUG) {
            log(mKind + ": touch " + (action == MotionEvent.ACTION_UP ? "up" : "cancelled"));
        }
        if (mHolding) {
            mReleaseAfterDraw = true;
            // Drawn again for what the touch changed; if nothing did, still released
            mView.invalidate();
        }
    }

    /** Whether a touch on the view is under way. */
    public boolean isTouching() {
        return mTouching;
    }

    /**
     * Holds the view's scroll requests for the touch under way, for {@code why} (e.g. "focus
     * gained"); nothing without a touch, or not in touch mode.
     */
    public void hold(String why) {
        if (!mTouching || !mView.isInTouchMode()) return;
        if (BuildConfig.DEBUG && !mHolding) {
            log(mKind + ": " + why + ", its scroll requests held for this touch");
        }
        setHolding(true);
        mReleaseAfterDraw = false;
    }

    /** Whether a scroll request of the view from {@code source} may go to its parents. */
    public boolean allowsScroll(String source) {
        if (BuildConfig.DEBUG) {
            if (mHolding) {
                log("scroll blocked: " + source + " from " + mKind);
            } else {
                logAllowed("scroll allowed: " + source + " from " + mKind);
            }
        }
        return !mHolding;
    }

    /** At the end of the view's onDraw. */
    public void afterDraw() {
        if (!mReleaseAfterDraw) return;
        mReleaseAfterDraw = false;
        setHolding(false);
        if (BuildConfig.DEBUG) {
            log(mKind + ": drawn after the touch, scroll requests allowed again");
        }
    }

    /**
     * Lets go of a touch and its hold when the view goes away ({@code why}: it's detached, no
     * longer shown, or its window is gone), where no touch end or draw would come to release
     * them.
     */
    public void release(String why) {
        if (!mTouching && !mHolding && !mReleaseAfterDraw) return;
        if (mTouching) touchEnded();
        if (BuildConfig.DEBUG) log(mKind + ": " + why + ", touch and its hold let go");
        mTouching = false;
        setHolding(false);
        mReleaseAfterDraw = false;
    }

    // Guards holding now, of all views (main thread)
    private static int sHolds;

    private void setHolding(boolean holding) {
        if (holding == mHolding) return;
        mHolding = holding;
        sHolds = Math.max(0, sHolds + (holding ? 1 : -1));
    }

    /**
     * Whether some app text or web page holds its scroll requests for a touch: a list or page
     * that scrolls then by itself, not dragged, was moved by something else, which the debug
     * log names ({@link #logScrolledWhileHeld}).
     */
    public static boolean anyHolding() {
        // A hold whose touch ended over a second ago is stuck (its view never drawn again):
        // ignored, so nothing stays held for good
        return sHolds > 0 && !sUserScroll && recentTouch();
    }

    // A scroll the user asked for is being made (userScroll): no hold applies to it
    private static boolean sUserScroll;

    /**
     * Runs {@code scroll}, a scroll the user asked for, e.g. to a heading a tapped "#x" link
     * goes to (WebViewAnchors), past any hold: the list or page around it takes its requests
     * though a touch, the link's tap, is held. On the main thread.
     */
    public static void userScroll(Runnable scroll) {
        boolean was = sUserScroll;
        sUserScroll = true;
        try {
            scroll.run();
        } finally {
            sUserScroll = was;
        }
    }

    /**
     * Logs that {@code container} ("list", "page") scrolled by {@code dy}, not by the user's
     * drag or fling, from {@code source} ("unknown" where the app doesn't know it): while a hold
     * was on, or within a second after a touch, as a web page's selection starts after its
     * touch has ended and its hold is let go (386d's log: "selection started" 145 ms after
     * "drawn after the touch", and nothing else). The device log then shows how a jump came
     * (debug builds only, #378).
     */
    public static void logScrolledWhileHeld(String container, int dy, String source) {
        if (!BuildConfig.DEBUG || dy == 0) return;
        if (anyHolding()) {
            log(container + " scrolled " + dy + " px while held: source " + source);
        } else if (recentTouch()) {
            log(container + " scrolled " + dy + " px after a touch, not held: source " + source);
        }
    }

    /** Whether touch lines are written: a debug build with the debug log turned on. */
    public static boolean logging() {
        return BuildConfig.DEBUG && DebugLogger.get().isEnabled();
    }

    /**
     * Who asked for a scroll, for the debug log: the first calls below the list's or page's own
     * handling, as class and method names only (no text), newest first.
     */
    public static String caller() {
        // A stack walk only where its line is written
        if (!logging()) return "";
        StringBuilder out = new StringBuilder();
        int kept = 0;
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String cls = frame.getClassName();
            if (cls.startsWith("com.gl4a.widget.Touch") || cls.startsWith("java.")
                    || cls.startsWith("dalvik.")) {
                continue;
            }
            if (out.length() > 0) out.append(" < ");
            out.append(cls.substring(cls.lastIndexOf('.') + 1)).append('.')
                    .append(frame.getMethodName());
            if (++kept == 8) break;
        }
        return out.toString();
    }

    /**
     * A line in the debug log about touches and scrolling, debug builds only: what happened
     * and where (app text or a web page), never any of the text.
     */
    public static void log(String message) {
        if (!BuildConfig.DEBUG) return;
        // Written off the main thread, so logging doesn't change the timing it looks at
        DebugLogger.get().logInBackground("Touch", message);
    }

    // Touches down on GitLab content, and when the last one ended (all builds: a hold counts
    // only around a touch, anyHolding)
    private static int sTouchesDown;
    private static long sLastTouchEnd;
    private static long sLastTouchDown;
    /**
     * How long a touch is counted as down at most: longer than any long press or drag, so a
     * touch whose end never came (its view kept, no up or cancel) can't keep holds on for good.
     */
    private static final long STUCK_TOUCH_MS = 10_000;
    /**
     * How long after a touch a hold still counts, and scroll requests allowed are still logged.
     */
    private static final long RECENT_TOUCH_MS = 1000;

    private static void touchEnded() {
        sTouchesDown = Math.max(0, sTouchesDown - 1);
        sLastTouchEnd = android.os.SystemClock.uptimeMillis();
    }

    /** Whether a touch is down on GitLab content, or ended under a second ago. */
    public static boolean recentTouch() {
        long now = android.os.SystemClock.uptimeMillis();
        // A touch still counted long after its start is one whose end never came: not counted
        return (sTouchesDown > 0 && now - sLastTouchDown < STUCK_TOUCH_MS)
                || now - sLastTouchEnd < RECENT_TOUCH_MS;
    }

    /**
     * {@link #log} for a scroll request that was allowed: only around a touch, as those
     * continue while a list scrolls by itself (debug builds only).
     */
    public static void logAllowed(String message) {
        if (BuildConfig.DEBUG && recentTouch()) log(message);
    }
}
