package com.gl4a.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/**
 * Text inside a line drawn as the app's GitLab badge (CiStatus.bindBadge): its rounded
 * background and text colour, its text size, padding and corner radius, around the text in
 * the text's own font and spans (a commit ID's fixed-width span, #398), so it looks as the
 * badges on the rows around it. Measuring and drawing use one width (the text at the badge's
 * size and at full width, #379b, plus the badge's side padding); the line's height stays the
 * text's own, the background inside it, as the badge's view at the line's height. Read out
 * through {@link #description} (RowMeta.contentDescription), so its colour never carries the
 * meaning alone.
 */
public class BadgePillSpan extends ReplacementSpan {
    @ColorInt private final int mBackground;
    @ColorInt private final int mTextColor;
    private final float mTextSize;
    private final float mPaddingX;
    private final float mPaddingY;
    private final float mRadius;
    @Nullable private final CharSequence mDescription;
    private final RectF mRect = new RectF();
    // Reused for every measure and draw, set from the line's paint each time
    private final TextPaint mTextPaint = new TextPaint();
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetricsInt mMetrics = new Paint.FontMetricsInt();

    /**
     * @param textSize the badge's text size, px; 0 for the line's
     * @param paddingX the badge's side padding, px
     * @param paddingY the badge's top and bottom padding, px
     * @param radius the badge's corner radius, px
     * @param description what it's read out as, with the text, or null
     */
    public BadgePillSpan(@ColorInt int background, @ColorInt int textColor, float textSize,
            float paddingX, float paddingY, float radius, @Nullable CharSequence description) {
        mBackground = background;
        mTextColor = textColor;
        mTextSize = textSize;
        mPaddingX = paddingX;
        mPaddingY = paddingY;
        mRadius = radius;
        mDescription = description;
        mFill.setStyle(Paint.Style.FILL);
        mFill.setColor(background);
    }

    @ColorInt
    public int backgroundColor() {
        return mBackground;
    }

    @ColorInt
    public int textColor() {
        return mTextColor;
    }

    /** The badge's text size, px; 0 for the line's. */
    public float textSize() {
        return mTextSize;
    }

    /** What the badge says besides its text ("Commit signature verified"), or null. */
    @Nullable
    public CharSequence description() {
        return mDescription;
    }

    /** Where the background was last drawn. */
    @VisibleForTesting
    public RectF drawnBackground() {
        return new RectF(mRect);
    }

    /**
     * The paint the text is measured and drawn with: the line's, with its spans (the
     * fixed-width font), at the badge's size and at full width (#379b).
     */
    private TextPaint textPaint(Paint paint) {
        mTextPaint.set(paint);
        if (mTextSize > 0) mTextPaint.setTextSize(mTextSize);
        mTextPaint.setTextScaleX(1f);
        return mTextPaint;
    }

    private int width(TextPaint textPaint, CharSequence text, int start, int end) {
        return Math.round(textPaint.measureText(text, start, end) + 2 * mPaddingX);
    }

    @Override
    public int getSize(@NonNull Paint paint, CharSequence text, int start, int end,
            @Nullable Paint.FontMetricsInt fm) {
        if (fm != null) {
            // The line's own height, as the text in it has
            paint.getFontMetricsInt(mMetrics);
            fm.ascent = mMetrics.ascent;
            fm.descent = mMetrics.descent;
            fm.top = mMetrics.top;
            fm.bottom = mMetrics.bottom;
        }
        return width(textPaint(paint), text, start, end);
    }

    @Override
    public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x,
            int top, int y, int bottom, @NonNull Paint paint) {
        TextPaint textPaint = textPaint(paint);
        textPaint.getFontMetricsInt(mMetrics);
        int width = width(textPaint, text, start, end);
        // As the badge's view: its text's height and padding, centred in the line and kept
        // inside it, the text centred in it
        float height = mMetrics.bottom - mMetrics.top + 2 * mPaddingY;
        float middle = (top + bottom) / 2f;
        float pillTop = Math.max(top, middle - height / 2f);
        float pillBottom = Math.min(bottom, middle + height / 2f);
        mRect.set(x, pillTop, x + width, pillBottom);
        canvas.drawRoundRect(mRect, mRadius, mRadius, mFill);
        float baseline = (pillTop + pillBottom) / 2f - (mMetrics.top + mMetrics.bottom) / 2f;
        textPaint.setColor(mTextColor);
        canvas.drawText(text, start, end, x + mPaddingX, baseline, textPaint);
    }
}
