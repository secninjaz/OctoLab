package com.gl4a.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.gl4a.R;
import com.gl4a.utils.Milestones;
import com.gl4a.utils.UiUtils;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * THE small line chart for a milestone's burndown and burnup (#157), drawn as GitLab web's
 * (ee/app/assets/javascripts/burndown_chart): from GitLab's burnup data, padded as GitLab pads
 * it (a zero day at the start date, each missing day as the one before, up to the due date or
 * today). Burndown: "Remaining" (scope minus completed) and GitLab's dashed "Guideline" from
 * the first remaining value at the start date to 0 at the due date. Burnup: "Total" (scope)
 * and "Completed". By count or by weight. GitLab's chart colours; axis text in the theme's
 * secondary text colour; the start and due dates under the ends and the highest value at the
 * top. No library.
 */
public class BurnChartView extends View {
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private final List<Milestones.BurnPoint> mPoints = new ArrayList<>();
    private long mStartDay;
    private long mDueDay;
    private String mStartLabel = "";
    private String mDueLabel = "";
    private boolean mBurnup;
    private boolean mByWeight;

    private final Paint mLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGuidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mAxisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final float mDensity;
    private final int mFirstColor;
    private final int mSecondColor;

    public BurnChartView(Context context) {
        this(context, null);
    }

    public BurnChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        mDensity = context.getResources().getDisplayMetrics().density;
        mFirstColor = androidx.core.content.ContextCompat.getColor(context,
                R.color.burn_chart_first);
        mSecondColor = androidx.core.content.ContextCompat.getColor(context,
                R.color.burn_chart_second);
        int secondary = UiUtils.resolveColor(context, android.R.attr.textColorSecondary);

        mLinePaint.setStyle(Paint.Style.STROKE);
        mLinePaint.setStrokeWidth(2 * mDensity);
        mLinePaint.setStrokeJoin(Paint.Join.ROUND);
        mGuidePaint.setStyle(Paint.Style.STROKE);
        mGuidePaint.setStrokeWidth(1.5f * mDensity);
        mGuidePaint.setColor(secondary);
        mGuidePaint.setAlpha(128);
        mGuidePaint.setPathEffect(new DashPathEffect(
                new float[] { 4 * mDensity, 4 * mDensity }, 0));
        mAxisPaint.setStrokeWidth(Math.max(1, mDensity));
        mAxisPaint.setColor(secondary);
        mAxisPaint.setAlpha(96);
        mTextPaint.setColor(secondary);
        mTextPaint.setTextSize(11 * context.getResources().getDisplayMetrics().scaledDensity);
        // In GitLab Sans, as the app's text (#379)
        mTextPaint.setTypeface(com.gl4a.utils.AppFonts.text(context));
    }

    /** GitLab's burnup data for a milestone from {@code start} to {@code due} ("yyyy-MM-dd"). */
    public void setData(List<Milestones.BurnPoint> points, String start, String due) {
        mStartDay = day(start);
        mDueDay = Math.max(day(due), mStartDay + 1);
        // The dates as everywhere on the milestone (Milestones' shared format)
        String startLabel = Milestones.formatFormDate(start);
        String dueLabel = Milestones.formatFormDate(due);
        mStartLabel = startLabel != null ? startLabel : "";
        mDueLabel = dueLabel != null ? dueLabel : "";
        mPoints.clear();
        mPoints.addAll(pad(points));
        updateDescription();
        invalidate();
    }

    /** Burnup or burndown, by weight or by count. */
    public void setMode(boolean burnup, boolean byWeight) {
        mBurnup = burnup;
        mByWeight = byWeight;
        updateDescription();
        invalidate();
    }

    private static long day(String date) {
        if (date == null || date.length() < 10) return 0;
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            return format.parse(date.substring(0, 10)).getTime() / DAY_MS;
        } catch (ParseException e) {
            return 0;
        }
    }

    /** Whether there's anything to draw: none when the start date is still to come. */
    public boolean hasPoints() {
        return !mPoints.isEmpty();
    }

    /**
     * As GitLab pads it: a zero point at the start date when GitLab has none, a point for each
     * day without events (the day before's values), up to the due date or today.
     */
    private List<Milestones.BurnPoint> pad(List<Milestones.BurnPoint> points) {
        List<Milestones.BurnPoint> sorted = new ArrayList<>(points);
        java.util.Collections.sort(sorted, (a, b) -> a.date.compareTo(b.date));
        List<Milestones.BurnPoint> padded = new ArrayList<>();
        // Today on the phone's calendar, as the milestone's other dates (Milestones.today)
        long today = day(Milestones.today());
        long last = Math.min(mDueDay, today);
        Milestones.BurnPoint previous = new Milestones.BurnPoint("", 0, 0, 0, 0);
        int index = 0;
        for (long d = mStartDay; d <= last; d++) {
            while (index < sorted.size() && day(sorted.get(index).date) <= d) {
                previous = sorted.get(index);
                index++;
            }
            padded.add(new Milestones.BurnPoint(String.valueOf(d), previous.scopeCount,
                    previous.scopeWeight, previous.completedCount, previous.completedWeight));
        }
        return padded;
    }

    private int scope(Milestones.BurnPoint p) {
        return mByWeight ? p.scopeWeight : p.scopeCount;
    }

    private int completed(Milestones.BurnPoint p) {
        return mByWeight ? p.completedWeight : p.completedCount;
    }

    private int remaining(Milestones.BurnPoint p) {
        return scope(p) - completed(p);
    }

    /** For screen readers: the chart's name and its latest values. */
    private void updateDescription() {
        Context context = getContext();
        String name = context.getString(mBurnup ? R.string.milestone_burnup_chart
                : R.string.milestone_burndown_chart);
        if (mPoints.isEmpty()) {
            setContentDescription(name);
            return;
        }
        Milestones.BurnPoint last = mPoints.get(mPoints.size() - 1);
        setContentDescription(mBurnup
                ? context.getString(R.string.milestone_burnup_description, name, scope(last),
                        completed(last))
                : context.getString(R.string.milestone_burndown_description, name,
                        remaining(last)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mPoints.isEmpty()) return;
        float textHeight = mTextPaint.getTextSize();
        float left = getPaddingLeft();
        float right = getWidth() - getPaddingRight();
        float top = getPaddingTop() + textHeight + 4 * mDensity;
        float bottom = getHeight() - getPaddingBottom() - textHeight - 6 * mDensity;
        if (right <= left || bottom <= top) return;

        int max = 1;
        for (Milestones.BurnPoint p : mPoints) {
            max = Math.max(max, mBurnup ? Math.max(scope(p), completed(p)) : remaining(p));
        }
        float span = mDueDay - mStartDay;

        // Axis: the base line, the highest value at the top, the dates under the ends
        canvas.drawLine(left, bottom, right, bottom, mAxisPaint);
        canvas.drawText(String.valueOf(max), left, getPaddingTop() + textHeight, mTextPaint);
        float labelY = getHeight() - getPaddingBottom() - 2 * mDensity;
        canvas.drawText(mStartLabel, left, labelY, mTextPaint);
        canvas.drawText(mDueLabel, right - mTextPaint.measureText(mDueLabel), labelY,
                mTextPaint);

        // The legend at the top right, GitLab's series names
        Context context = getContext();
        if (mBurnup) {
            float x = drawLegend(canvas, right,
                    context.getString(R.string.milestone_chart_completed), mSecondColor, false);
            drawLegend(canvas, x, context.getString(R.string.milestone_chart_total),
                    mFirstColor, false);
        } else {
            float x = drawLegend(canvas, right,
                    context.getString(R.string.milestone_chart_guideline), 0, true);
            drawLegend(canvas, x, context.getString(R.string.milestone_chart_remaining),
                    mFirstColor, false);
        }

        if (mBurnup) {
            drawSeries(canvas, true, left, right, top, bottom, max, span, mFirstColor);
            drawSeries(canvas, false, left, right, top, bottom, max, span, mSecondColor);
        } else {
            int firstNonZero = 0;
            for (Milestones.BurnPoint p : mPoints) {
                if (remaining(p) != 0) {
                    firstNonZero = remaining(p);
                    break;
                }
            }
            // GitLab's Guideline: the first remaining value at the start, 0 at the due date
            canvas.drawLine(left, y(firstNonZero, max, top, bottom), right, bottom,
                    mGuidePaint);
            drawSeries(canvas, null, left, right, top, bottom, max, span, mFirstColor);
        }
    }

    /** {@code total} true: Total; false: Completed; null: Remaining. */
    private void drawSeries(Canvas canvas, @Nullable Boolean total, float left, float right,
            float top, float bottom, int max, float span, int color) {
        mPath.reset();
        for (int i = 0; i < mPoints.size(); i++) {
            Milestones.BurnPoint p = mPoints.get(i);
            int value = total == null ? remaining(p) : total ? scope(p) : completed(p);
            float x = left + (right - left) * i / span;
            float y = y(value, max, top, bottom);
            if (i == 0) {
                mPath.moveTo(x, y);
            } else {
                mPath.lineTo(x, y);
            }
        }
        mLinePaint.setColor(color);
        if (mPoints.size() == 1) {
            // A single day: a dot, as a line needs two
            Milestones.BurnPoint p = mPoints.get(0);
            int value = total == null ? remaining(p) : total ? scope(p) : completed(p);
            mDotPaint.setColor(color);
            canvas.drawCircle(left, y(value, max, top, bottom), 3 * mDensity, mDotPaint);
            return;
        }
        canvas.drawPath(mPath, mLinePaint);
    }

    /** A legend entry ending at {@code end}: a short line in the series' look and its name. */
    private float drawLegend(Canvas canvas, float end, String name, int color, boolean dashed) {
        float baseline = getPaddingTop() + mTextPaint.getTextSize();
        float textStart = end - mTextPaint.measureText(name);
        canvas.drawText(name, textStart, baseline, mTextPaint);
        float lineEnd = textStart - 4 * mDensity;
        float lineStart = lineEnd - 12 * mDensity;
        float lineY = baseline - mTextPaint.getTextSize() / 3;
        if (dashed) {
            canvas.drawLine(lineStart, lineY, lineEnd, lineY, mGuidePaint);
        } else {
            mLinePaint.setColor(color);
            canvas.drawLine(lineStart, lineY, lineEnd, lineY, mLinePaint);
        }
        return lineStart - 10 * mDensity;
    }

    private static float y(int value, int max, float top, float bottom) {
        return bottom - (bottom - top) * Math.max(0, value) / (float) max;
    }
}
