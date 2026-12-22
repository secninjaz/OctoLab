package com.gl4a.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.style.ReplacementSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * THE way to put an icon inside a line of text (#312): drawn at the text's size and centred on
 * its middle, on every Android version. ImageSpan's ALIGN_BOTTOM sits it below the letters,
 * and its ALIGN_CENTER needs Android 10. The icon keeps its own (theme) colours.
 */
public class CenteredIconSpan extends ReplacementSpan {
    private final Drawable mIcon;
    // The icon's own size, never more than the text's (#383); 0 for the text's size
    private final int mMaxSize;
    private final float mScale;

    public CenteredIconSpan(@NonNull Drawable icon) {
        this(icon, false, 1f);
    }

    /** @param ownSize at the icon's own size where the text is bigger, as a small icon */
    public CenteredIconSpan(@NonNull Drawable icon, boolean ownSize) {
        this(icon, ownSize, 1f);
    }

    /**
     * {@code scale} times the text's size: for icons whose shape fills less of their box, so
     * icons side by side look the same size (#382).
     */
    public CenteredIconSpan(@NonNull Drawable icon, float scale) {
        this(icon, false, scale);
    }

    private CenteredIconSpan(@NonNull Drawable icon, boolean ownSize, float scale) {
        mIcon = icon.mutate();
        mMaxSize = ownSize ? icon.getIntrinsicHeight() : 0;
        mScale = scale;
    }

    /**
     * The scale for GitLab's 16-unit icons drawn in a 20-unit box (milestone_small,
     * ci_tag_small, ci_commit_small): their shape fills 64% of the box, the due icon's 83%
     * (20 in 24); drawn this much larger they look the same size (#382). The rows' milestone
     * size.
     */
    public static final float BOXED_ICON_SCALE = 0.83f / 0.64f;

    /** What goes between two items of a row's line of icon-and-value items. */
    public static final String SEPARATOR = " · ";

    /**
     * An item's icon and the space after it (#379): the icon on U+FFFC, the object
     * replacement character, then a no-break space, so a wrap comes only before the icon (at
     * " · ") and the icon starts the line with its value. On a thin space, as before, a wrap
     * could come after the icon, which then ended the line, and Android leaves a line's end
     * spaces out when it draws (Layout draws to getLineVisibleEnd): the icon was gone. On one
     * line, the same width, places and pixels as before.
     */
    private static final String ICON_AND_SPACE = "\uFFFC\u00A0";

    /**
     * THE way to add an item to a row's line of icon-and-value items (#382, #393): " · "
     * between items (none before the first), the icon centred on the text, and the value, its
     * own spans kept (a fixed-width commit ID); the icon and its value never split by a wrap
     * (#379). Nothing without a value.
     *
     * @return whether the item was added
     */
    public static boolean appendIconValue(@NonNull SpannableStringBuilder line,
            @Nullable CenteredIconSpan icon, @Nullable CharSequence value) {
        if (value == null || value.length() == 0) return false;
        if (line.length() > 0) line.append(SEPARATOR);
        if (icon != null) {
            int at = line.length();
            line.append(ICON_AND_SPACE);
            line.setSpan(icon, at, at + 1, 0);
        }
        line.append(value);
        return true;
    }

    private int size(Paint paint) {
        int size = Math.round(paint.getTextSize() * mScale);
        return mMaxSize > 0 ? Math.min(size, mMaxSize) : size;
    }

    @Override
    public int getSize(@NonNull Paint paint, CharSequence text, int start, int end,
            @Nullable Paint.FontMetricsInt fm) {
        if (fm != null) {
            // The line's own height, as the text around it has
            Paint.FontMetricsInt metrics = paint.getFontMetricsInt();
            fm.ascent = metrics.ascent;
            fm.descent = metrics.descent;
            fm.top = metrics.top;
            fm.bottom = metrics.bottom;
        }
        return size(paint);
    }

    @Override
    public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x,
            int top, int y, int bottom, @NonNull Paint paint) {
        int size = size(paint);
        Paint.FontMetricsInt metrics = paint.getFontMetricsInt();
        // The middle of the letters: halfway between their top and bottom around the baseline
        float middle = y + (metrics.ascent + metrics.descent) / 2f;
        mIcon.setBounds(0, 0, size, size);
        canvas.save();
        canvas.translate(x, middle - size / 2f);
        mIcon.draw(canvas);
        canvas.restore();
    }
}
