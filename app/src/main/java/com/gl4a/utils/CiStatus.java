package com.gl4a.utils;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.gl4a.R;

import java.util.Map;

/**
 * THE CI status look (#171), for every screen that shows a pipeline's, stage's or job's status
 * (the pipeline and job pages; the merge request box and lists next, #351): GitLab's
 * {@code detailedStatus} as GitLab web's CiIcon draws it (ci_icon.vue, framework/icons.scss):
 * GitLab's borderless status icon on a circle, in the variant's colours, success green,
 * warning orange (also pending), danger red, info blue (running), neutral grey for the rest,
 * in both themes ({@code ci_*} colours); with its text, a pill as GitLab's badge. Also GitLab's
 * duration wording. Nothing here asks GitLab anything.
 */
public final class CiStatus {
    private CiStatus() {
    }

    /** GitLab's detailedStatus: icon ("status_success"), text ("Passed"), label, group. */
    public static final class Status {
        @Nullable public final String icon;
        @Nullable public final String text;
        @Nullable public final String label;
        @Nullable public final String group;

        public Status(@Nullable String icon, @Nullable String text, @Nullable String label,
                @Nullable String group) {
            this.icon = icon;
            this.text = text;
            this.label = label;
            this.group = group;
        }

        /** From GitLab's GraphQL answer ({@code detailedStatus { icon text label group }}). */
        @Nullable
        public static Status from(@Nullable Object detailedStatus) {
            if (!(detailedStatus instanceof Map)) return null;
            Map<?, ?> map = (Map<?, ?>) detailedStatus;
            return new Status(string(map.get("icon")), string(map.get("text")),
                    string(map.get("label")), string(map.get("group")));
        }

        /** What the status says in words, as GitLab's text ("Passed"), else its label. */
        public String displayText() {
            if (!TextUtils.isEmpty(text)) return text;
            if (!TextUtils.isEmpty(label)) return label;
            return group != null ? group : "";
        }

        private static String string(Object value) {
            return value instanceof String ? (String) value : null;
        }
    }

    /** GitLab's CiIcon variants. */
    public enum Variant { SUCCESS, WARNING, DANGER, INFO, NEUTRAL }

    /** The variant for GitLab's icon name, as ci_icon.vue picks it. */
    public static Variant variant(@Nullable String icon) {
        if (icon == null) return Variant.NEUTRAL;
        switch (icon) {
            case "status_success": return Variant.SUCCESS;
            case "status_warning":
            case "status_pending": return Variant.WARNING;
            case "status_failed": return Variant.DANGER;
            case "status_running": return Variant.INFO;
            default: return Variant.NEUTRAL;
        }
    }

    /** GitLab's borderless icon for its icon name; the "created" dot for one it doesn't name. */
    @DrawableRes
    public static int glyph(@Nullable String icon) {
        if (icon == null) return R.drawable.ci_status_created;
        switch (icon) {
            case "status_success": return R.drawable.ci_status_success;
            case "status_failed": return R.drawable.ci_status_failed;
            case "status_running": return R.drawable.ci_status_running;
            case "status_pending": return R.drawable.ci_status_pending;
            case "status_canceled": return R.drawable.ci_status_canceled;
            case "status_skipped": return R.drawable.ci_status_skipped;
            case "status_manual": return R.drawable.ci_status_manual;
            case "status_scheduled": return R.drawable.ci_status_scheduled;
            case "status_preparing": return R.drawable.ci_status_preparing;
            case "status_warning": return R.drawable.ci_status_warning;
            case "status_notfound": return R.drawable.ci_status_notfound;
            default: return R.drawable.ci_status_created;
        }
    }

    @ColorRes
    private static int badgeColor(Variant v) {
        switch (v) {
            case SUCCESS: return R.color.ci_success_bg;
            case WARNING: return R.color.ci_warning_bg;
            case DANGER: return R.color.ci_danger_bg;
            case INFO: return R.color.ci_info_bg;
            default: return R.color.ci_neutral_bg;
        }
    }

    @ColorRes
    private static int textColor(Variant v) {
        switch (v) {
            case SUCCESS: return R.color.ci_success_text;
            case WARNING: return R.color.ci_warning_text;
            case DANGER: return R.color.ci_danger_text;
            case INFO: return R.color.ci_info_text;
            default: return R.color.ci_neutral_text;
        }
    }

    @ColorRes
    private static int circleColor(Variant v) {
        switch (v) {
            case SUCCESS: return R.color.ci_success_circle;
            case WARNING: return R.color.ci_warning_circle;
            case DANGER: return R.color.ci_danger_circle;
            case INFO: return R.color.ci_info_circle;
            default: return R.color.ci_neutral_circle;
        }
    }

    @ColorRes
    private static int glyphColor(Variant v) {
        switch (v) {
            case SUCCESS: return R.color.ci_success_glyph;
            case WARNING: return R.color.ci_warning_glyph;
            case DANGER: return R.color.ci_danger_glyph;
            case INFO: return R.color.ci_info_glyph;
            default: return R.color.ci_neutral_glyph;
        }
    }

    /** The status's text colour, as GitLab's badge text, e.g. for a stage's name. */
    public static int textColor(Context context, @Nullable String icon) {
        return ContextCompat.getColor(context, textColor(variant(icon)));
    }

    /**
     * GitLab's status icon at {@code sizePx}: its circle in the variant's colour, ringed with
     * the badge's colour, as GitLab's 2px border, and the borderless icon on it.
     */
    public static Drawable icon(Context context, @Nullable String icon, int sizePx) {
        Variant v = variant(icon);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(ContextCompat.getColor(context, circleColor(v)));
        // GitLab's ring is 2px of its 20px icon
        circle.setStroke(Math.max(1, Math.round(sizePx / 10f)),
                ContextCompat.getColor(context, badgeColor(v)));
        circle.setSize(sizePx, sizePx);
        Drawable glyph = ContextCompat.getDrawable(context, glyph(icon));
        if (glyph == null) return circle;
        glyph = DrawableCompat.wrap(glyph.mutate());
        DrawableCompat.setTint(glyph, ContextCompat.getColor(context, glyphColor(v)));
        LayerDrawable layers = new LayerDrawable(new Drawable[] { circle, glyph });
        // Both the icon's size, also as an ImageView measures it
        layers.setLayerSize(0, sizePx, sizePx);
        layers.setLayerSize(1, sizePx, sizePx);
        layers.setBounds(0, 0, sizePx, sizePx);
        return layers;
    }

    /** {@link #icon} in an ImageView, its description GitLab's "Status: Passed". */
    public static void bindIcon(ImageView view, @Nullable Status status) {
        Context context = view.getContext();
        int size = view.getLayoutParams() != null && view.getLayoutParams().width > 0
                ? view.getLayoutParams().width : dp(context, 20);
        view.setImageDrawable(icon(context, status != null ? status.icon : null, size));
        view.setContentDescription(status != null
                ? context.getString(R.string.ci_status_description, status.displayText())
                : null);
    }

    /**
     * The status with its text as GitLab's badge (CiIcon with show-status-text): a pill in the
     * variant's colours with the icon first. The pill's shape as the app's other status badges
     * (Milestones.bindStatusBadge); filled, as GitLab's.
     */
    public static void bindPill(TextView view, @Nullable Status status) {
        Context context = view.getContext();
        Variant v = variant(status != null ? status.icon : null);
        view.setText(status != null ? status.displayText() : "");
        view.setTextColor(ContextCompat.getColor(context, textColor(v)));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(context, 10));
        pill.setColor(ContextCompat.getColor(context, badgeColor(v)));
        view.setBackground(pill);
        int size = Math.round(view.getTextSize() * 1.35f);
        Drawable icon = icon(context, status != null ? status.icon : null, size);
        view.setCompoundDrawablesRelative(icon, null, null, null);
        view.setCompoundDrawablePadding(dp(context, 4));
        view.setPaddingRelative(dp(context, 2), dp(context, 2), dp(context, 8), dp(context, 2));
    }

    /**
     * One of GitLab's badges (gl-badge: "latest", "branch", "merge request"…) in a variant's
     * colours, the pill as {@link #bindPill}'s, without an icon.
     */
    public static void bindBadge(TextView view, CharSequence text, Variant variant) {
        Context context = view.getContext();
        view.setText(text);
        view.setTextColor(ContextCompat.getColor(context, textColor(variant)));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(context, 10));
        pill.setColor(ContextCompat.getColor(context, badgeColor(variant)));
        view.setBackground(pill);
        view.setPaddingRelative(dp(context, 8), dp(context, 2), dp(context, 8), dp(context, 2));
    }

    // ---------------------------------------------------------------------------------------
    // Durations, in GitLab web's words
    // ---------------------------------------------------------------------------------------

    /**
     * A duration as GitLab web's timeIntervalInWords: "7 minutes 55 seconds", "1 hour 2
     * minutes"; units that are 0 left out, "0 seconds" for nothing.
     */
    public static String inWords(Context context, long seconds) {
        Resources res = context.getResources();
        long abs = Math.abs(seconds);
        int days = (int) (abs / 86400);
        int hours = (int) (abs % 86400 / 3600);
        int minutes = (int) (abs % 3600 / 60);
        int secs = (int) (abs % 60);
        StringBuilder out = new StringBuilder();
        if (days > 0) append(out, res.getQuantityString(R.plurals.ci_duration_days, days, days));
        if (hours > 0) {
            append(out, res.getQuantityString(R.plurals.ci_duration_hours, hours, hours));
        }
        if (minutes > 0) {
            append(out, res.getQuantityString(R.plurals.ci_duration_minutes, minutes, minutes));
        }
        if (secs > 0 || out.length() == 0) {
            append(out, res.getQuantityString(R.plurals.ci_duration_seconds, secs, secs));
        }
        return out.toString();
    }

    private static void append(StringBuilder out, String part) {
        if (out.length() > 0) out.append(' ');
        out.append(part);
    }

    /** A duration as GitLab's job lists and log sections show it: "00:01:52", "01:52". */
    public static String clock(long seconds, boolean withHours) {
        return JobLog.clock(seconds, withHours);
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }
}
