package com.gl4a.widget;

import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;

import java.util.ArrayList;
import java.util.List;

/**
 * The app's toolbar (#379). It keeps its standard height whenever its title and subtitle fit,
 * as before; when they need more (large font sizes, the lower bar in landscape) it grows to
 * fit them, so the subtitle is never cut, and shrinks back once they fit again. The lines keep
 * the space Android keeps above them, so accents on capitals show whole. The bar's style
 * (Widget.OctoLab.Toolbar) leaves them no margin above and below and centres the buttons in a
 * taller bar.
 */
public class AppToolbar extends Toolbar {
    // Toolbar keeps its title and subtitle views to itself: they're the text views it adds
    // when they're first set, told apart that way even when both say the same
    private TextView mTitleView;
    private TextView mSubtitleView;

    public AppToolbar(Context context) {
        super(context);
    }

    public AppToolbar(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public AppToolbar(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void setTitle(CharSequence title) {
        List<View> before = children();
        super.setTitle(title);
        if (mTitleView == null) mTitleView = addedTextView(before);
    }

    @Override
    public void setSubtitle(CharSequence subtitle) {
        List<View> before = children();
        super.setSubtitle(subtitle);
        if (mSubtitleView == null) mSubtitleView = addedTextView(before);
    }

    /**
     * The title's text view, once a title was set; null before. For what a screen adds to its
     * title, such as a long press (#398).
     */
    @Nullable
    public TextView titleView() {
        return mTitleView;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        // Measured anew each time, so the bar is back at its height once the lines fit
        int needed = linesHeight();
        if (needed > getMeasuredHeight()
                && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            super.onMeasure(widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(needed, MeasureSpec.EXACTLY));
        }
    }

    /** The height the shown title and subtitle need, without the space below the last line. */
    private int linesHeight() {
        boolean title = isShown(mTitleView);
        boolean subtitle = isShown(mSubtitleView);
        if (!title && !subtitle) return 0;
        int height = getPaddingTop() + getPaddingBottom()
                + getTitleMarginTop() + getTitleMarginBottom();
        if (title) height += lineHeight(mTitleView, !subtitle);
        if (subtitle) height += lineHeight(mSubtitleView, true);
        return height;
    }

    private boolean isShown(@Nullable TextView view) {
        return view != null && view.getParent() == this && view.getVisibility() != GONE;
    }

    private static int lineHeight(TextView view, boolean last) {
        Layout layout = view.getLayout();
        if (layout == null) return view.getMeasuredHeight();
        int height = layout.getHeight() + view.getCompoundPaddingTop()
                + view.getCompoundPaddingBottom();
        // Below the last line, only the space for its descenders is needed
        return last ? height - layout.getBottomPadding() : height;
    }

    private List<View> children() {
        List<View> children = new ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) children.add(getChildAt(i));
        return children;
    }

    @Nullable
    private TextView addedTextView(List<View> before) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof TextView && !before.contains(child)) return (TextView) child;
        }
        return null;
    }
}
