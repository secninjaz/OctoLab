package com.gl4a.utils;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.MotionEvent;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.gl4a.R;

/**
 * THE app's small light pills for names, such as a commit's branches and tags (#273, #386):
 * a plain label on the shortcut pill's shape, not a Material chip, and, where one opens
 * something, the grey ripple of the app's rows in the pill's own rounded shape.
 */
public final class Pills {
    private Pills() {
    }

    /**
     * A branch or tag opened from its pill: the repository at it, as the commit page's pills
     * open theirs (#386) and the commit rows' tags (#398).
     */
    public static void openRef(Context context, String owner, String repo, String ref) {
        context.startActivity(com.gl4a.activities.RepositoryActivity.makeIntent(context, owner,
                repo, ref));
    }

    /**
     * A pill with GitLab's icon before {@code text} (e.g. ci_tag_small), tinted as the commit
     * page's details' icons, so it shows in both themes (#398).
     */
    public static TextView labelWithIcon(Context context, String text, int icon) {
        return withIcon(context, label(context, text), icon);
    }

    private static TextView withIcon(Context context, TextView pill, int icon) {
        Drawable drawable = androidx.core.content.ContextCompat.getDrawable(context, icon);
        if (drawable != null) {
            drawable = drawable.mutate();
            int size = Math.round(pill.getTextSize());
            drawable.setBounds(0, 0, size, size);
            drawable.setTint(UiUtils.resolveColor(context, android.R.attr.textColorSecondary));
            pill.setCompoundDrawablesRelative(drawable, null, null, null);
            pill.setCompoundDrawablePadding(Math.round(4
                    * context.getResources().getDisplayMetrics().density));
        }
        return pill;
    }

    /** A pill showing {@code text}, in GitLab Sans (#379). */
    public static TextView label(Context context, String text) {
        float density = context.getResources().getDisplayMetrics().density;
        TextView pill = new TextView(context);
        pill.setText(text);
        AppFonts.setTextAppearance(pill, android.R.style.TextAppearance_Small);
        pill.setTextColor(UiUtils.resolveColor(context, android.R.attr.textColorPrimary));
        pill.setBackgroundResource(R.drawable.shortcut_pill);
        int horizontal = Math.round(10 * density), vertical = Math.round(3 * density);
        pill.setPadding(horizontal, vertical, horizontal, vertical);
        return pill;
    }

    /**
     * A group of pills that open something: a tap in its gaps or padding is taken by the
     * group and does nothing, not passed on to the row around it (which, on a commit's page,
     * closed the list) (#386). The group itself isn't read out; its pills are. Each pill can
     * also be tapped a little above or below it ({@link TallerTargets}).
     */
    public static void holdTaps(ViewGroup group) {
        group.setClickable(true);
        group.setFocusable(false);
        group.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // Each pill's touch area at least this tall, the pills looking as they did (#386)
        group.setTouchDelegate(new TallerTargets(group,
                Math.round(MIN_TOUCH_DP * group.getResources().getDisplayMetrics().density)));
    }

    /** A pill's touch area's height at least (the pills themselves are about 24dp). */
    private static final float MIN_TOUCH_DP = 44;

    /**
     * Taps near a pill, above or below it within {@link #MIN_TOUCH_DP} around its middle, go
     * to that pill, as if on it, so its ripple and tap work; between two pills, the nearer
     * one. Elsewhere nothing, and {@link #holdTaps} keeps them.
     */
    private static final class TallerTargets extends TouchDelegate {
        private final ViewGroup mGroup;
        private final int mMinHeight;
        private View mTarget;

        TallerTargets(ViewGroup group, int minHeight) {
            super(new Rect(), group);
            mGroup = group;
            mMinHeight = minHeight;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                mTarget = pillAt(event.getX(), event.getY());
            }
            View target = mTarget;
            if (target == null) return false;
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mTarget = null;
            }
            // Within the pill, so it stays pressed and the tap counts
            MotionEvent inPill = MotionEvent.obtain(event);
            inPill.setLocation(
                    clamp(event.getX() - target.getLeft(), target.getWidth()),
                    clamp(event.getY() - target.getTop(), target.getHeight()));
            boolean handled = target.dispatchTouchEvent(inPill);
            inPill.recycle();
            return handled;
        }

        private View pillAt(float x, float y) {
            View nearest = null;
            float nearestDistance = Float.MAX_VALUE;
            for (int i = 0; i < mGroup.getChildCount(); i++) {
                View pill = mGroup.getChildAt(i);
                if (pill.getVisibility() != View.VISIBLE || !pill.isClickable()) continue;
                int extra = Math.max(0, (mMinHeight - pill.getHeight()) / 2);
                if (x < pill.getLeft() || x >= pill.getRight()
                        || y < pill.getTop() - extra || y >= pill.getBottom() + extra) {
                    continue;
                }
                float distance = Math.abs(y - (pill.getTop() + pill.getBottom()) / 2f);
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearest = pill;
                }
            }
            return nearest;
        }

        private static float clamp(float value, int size) {
            return Math.max(0, Math.min(value, size - 1));
        }
    }

    /** The pill's corner radius, as shortcut_pill's. */
    private static final float CORNER_DP = 16;

    /**
     * The grey ripple of the app's rows, in a pill's rounded shape. Its mask is opaque: only
     * its shape counts, and the pill's own see-through fill as the mask made the ripple
     * barely visible (#386).
     */
    public static Drawable ripple(Context context) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(CORNER_DP * context.getResources().getDisplayMetrics().density);
        return new RippleDrawable(ColorStateList.valueOf(UiUtils.resolveColor(context,
                android.R.attr.colorControlHighlight)), null, mask);
    }
}
