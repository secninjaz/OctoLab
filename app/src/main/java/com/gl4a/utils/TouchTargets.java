package com.gl4a.utils;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.TouchDelegate;
import android.view.View;

/**
 * THE way a small icon that opens something gets a touch area of Android's recommended size
 * (48dp) while it looks and sits as it did (#398): its parent passes it the taps around it, by
 * a TouchDelegate kept in step with where the icon is laid out. Only while it's shown; a tap
 * there while it's hidden goes to the parent, as before. For a group of pills see
 * {@link Pills#holdTaps}.
 */
public final class TouchTargets {
    /** Android's recommended least touch area, in dp. */
    public static final float MIN_DP = 48;

    private TouchTargets() {
    }

    /**
     * Taps within {@link #MIN_DP} around {@code target}'s middle, in its parent, go to it. Call
     * once, e.g. when its row is made; {@code target}'s parent must be a view of its own with
     * no other TouchDelegate. Only taps are the icon's: a long press on it or around it is the
     * parent's, e.g. a list row's context menu, as it was before the icon was there.
     */
    public static void atLeastMinimum(View target) {
        int min = Math.round(MIN_DP * target.getResources().getDisplayMetrics().density);
        // The parent's long press, with its own feedback, not the icon's as well
        target.setHapticFeedbackEnabled(false);
        target.setOnLongClickListener(TouchTargets::longPressParent);
        target.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> {
            if (!(v.getParent() instanceof View)) return;
            int[] area = expanded(left, top, right, bottom, min);
            ((View) v.getParent()).setTouchDelegate(new Delegate(
                    new Rect(area[0], area[1], area[2], area[3]), v));
        });
    }

    /** A long press on the icon is its parent's, when the parent takes long presses. */
    private static boolean longPressParent(View target) {
        if (!(target.getParent() instanceof View)) return false;
        View parent = (View) target.getParent();
        return parent.isLongClickable() && parent.performLongClick();
    }

    /**
     * The view's bounds (left, top, right, bottom) grown evenly to at least {@code min} wide
     * and tall.
     */
    static int[] expanded(int left, int top, int right, int bottom, int min) {
        int dx = Math.max(0, (min - (right - left) + 1) / 2);
        int dy = Math.max(0, (min - (bottom - top) + 1) / 2);
        return new int[] { left - dx, top - dy, right + dx, bottom + dy };
    }

    /** Android's TouchDelegate, only while the icon is shown and can be tapped. */
    private static final class Delegate extends TouchDelegate {
        private final View mTarget;

        Delegate(Rect bounds, View target) {
            super(bounds, target);
            mTarget = target;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (mTarget.getVisibility() != View.VISIBLE || !mTarget.isEnabled()) return false;
            return super.onTouchEvent(event);
        }
    }
}
