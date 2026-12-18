package com.gl4a.widget;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/**
 * THE vertical LinearLayoutManager of the app's lists (LoadingListFragmentBase), comments'
 * too (StableScrollbarLayoutManager): a row that takes focus from a touch doesn't scroll the
 * list (#378).
 * <p>
 * Selectable text (a description, a comment) takes focus on its first tap or long press, and
 * RecyclerView then scrolls the focused view into view (requestChildFocus →
 * requestChildRectangleOnScreen): for a text taller than the screen, up to its top, so the
 * page jumped and the selection dragged across the text. The row is where the user touched,
 * so it is in view already. While a touch's scrolls are held (TouchScrollGuard), the list
 * also refuses any request to bring a rectangle on screen, whoever asks
 * ({@link #requestChildRectangleOnScreen}). With a keyboard or D-pad (not in touch mode) the
 * focused row is still brought into view, and TalkBack's own focus doesn't go this way; a
 * selection handle dragged later, and the user's own scrolls (TouchScrollGuard.userScroll),
 * scroll as before. {@link TouchFocusNestedScrollView} does the same for a page in a scroll
 * view.
 */
public class TouchFocusLayoutManager extends LinearLayoutManager {
    public TouchFocusLayoutManager(Context context) {
        super(context);
    }

    @Override
    public boolean onRequestChildFocus(@NonNull RecyclerView parent,
            @NonNull RecyclerView.State state, @NonNull View child, @Nullable View focused) {
        // True: handled, RecyclerView doesn't scroll to it
        boolean touch = parent.isInTouchMode();
        if (com.gl4a.BuildConfig.DEBUG) {
            if (touch) {
                TouchScrollGuard.log("scroll blocked: requestChildFocus in list (touch)");
            } else {
                TouchScrollGuard.logAllowed("scroll allowed: requestChildFocus in list"
                        + " (keyboard)");
            }
        }
        return touch || super.onRequestChildFocus(parent, state, child, focused);
    }

    // The user drags or flings the list: its scrolling is theirs, not a jump (debug log), from
    // their drag until the list stops
    private boolean mDragging;
    /** What the list's scrolling now is, where a subclass knows (debug log); else null. */
    protected String mScrollSource;

    @Override
    public void onScrollStateChanged(int state) {
        super.onScrollStateChanged(state);
        if (state == RecyclerView.SCROLL_STATE_DRAGGING) {
            mDragging = true;
        } else if (state == RecyclerView.SCROLL_STATE_IDLE) {
            mDragging = false;
        }
    }

    /** Logged (debug builds) when it scrolls while a touch's scrolls are held, not dragged. */
    @Override
    public int scrollVerticallyBy(int dy, RecyclerView.Recycler recycler,
            RecyclerView.State state) {
        int scrolled = super.scrollVerticallyBy(dy, recycler, state);
        if (com.gl4a.BuildConfig.DEBUG && !mDragging) {
            TouchScrollGuard.logScrolledWhileHeld("list", scrolled,
                    mScrollSource != null ? mScrollSource : "unknown");
        }
        return scrolled;
    }

    /**
     * Not while a touch's scrolls are held (TouchScrollGuard): whatever in the list asks for a
     * rectangle then, the list stays (#378). 386d's log, a first long press on the text of an
     * issue's description with pictures: "focus gained, its scroll requests held for this
     * touch", then "scroll allowed: requestChildRectangleOnScreen in list, scrolled" 8 ms later
     * and "list scrolled -399 px while held" and on, the list's smooth scroll of some 3000 px,
     * with no request of the text's own blocked: the request came another way than the text's
     * requestRectangleOnScreen, so the list holds it too. Its caller goes to the debug log.
     * Handles dragged later, and a keyboard, scroll as before: no hold then.
     */
    @Override
    public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent,
            @NonNull View child, @NonNull android.graphics.Rect rect, boolean immediate,
            boolean focusedChildVisible) {
        if (TouchScrollGuard.anyHolding()) {
            if (TouchScrollGuard.logging()) {
                TouchScrollGuard.log("scroll blocked: requestChildRectangleOnScreen in list"
                        + " (" + rect.height() + " px high, held for a touch) via "
                        + TouchScrollGuard.caller());
            }
            return false;
        }
        boolean scrolled = super.requestChildRectangleOnScreen(parent, child, rect, immediate,
                focusedChildVisible);
        if (TouchScrollGuard.logging()) {
            if (TouchScrollGuard.recentTouch()) {
                TouchScrollGuard.log("scroll allowed: requestChildRectangleOnScreen in list"
                        + (scrolled ? ", scrolled" : ", already in view") + " via "
                        + TouchScrollGuard.caller());
            }
        }
        return scrolled;
    }
}
