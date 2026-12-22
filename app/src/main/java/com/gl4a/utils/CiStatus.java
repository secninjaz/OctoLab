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

    /**
     * What every query asks of GitLab's GraphQL detailedStatus (#377): its name ("SUCCESS",
     * GitLab 16.4 and later) and label, and, while GitLab has them, the icon, text and group it
     * deprecated in 16.4 (no removal date yet). A server that lacks some of them is asked with
     * {@link #fieldsAfter} instead.
     */
    public static final String FIELDS = "detailedStatus { name icon text label group }";
    /** {@link #FIELDS} for servers before GitLab 16.4, without the name. */
    public static final String FIELDS_WITHOUT_NAME = "detailedStatus { icon text label group }";
    /** {@link #FIELDS} for servers that removed the deprecated icon, text and group. */
    public static final String FIELDS_WITHOUT_DEPRECATED = "detailedStatus { name label }";

    /** The server capability remembering which of these a server takes (ServerCapabilities). */
    public static final String CAPABILITY = "ci_detailed_status";
    private static final String KEY_WITHOUT_NAME = "without_name";
    private static final String KEY_WITHOUT_DEPRECATED = "without_deprecated";

    /** What's remembered for {@code fields}: a short name, not the query text. */
    @Nullable
    public static String keyOf(@Nullable String fields) {
        if (FIELDS_WITHOUT_NAME.equals(fields)) return KEY_WITHOUT_NAME;
        if (FIELDS_WITHOUT_DEPRECATED.equals(fields)) return KEY_WITHOUT_DEPRECATED;
        return null;
    }

    /** The fields remembered as {@code key}; null for {@link #FIELDS} or none remembered. */
    @Nullable
    public static String fieldsOfKey(@Nullable String key) {
        if (KEY_WITHOUT_NAME.equals(key)) return FIELDS_WITHOUT_NAME;
        if (KEY_WITHOUT_DEPRECATED.equals(key)) return FIELDS_WITHOUT_DEPRECATED;
        return null;
    }

    /**
     * The detailedStatus fields to ask a server for instead of {@link #FIELDS}, after GitLab
     * refused a query with {@code message}; null when it wasn't over those fields.
     */
    @Nullable
    public static String fieldsAfter(@Nullable String message) {
        if (message == null) return null;
        if (message.contains("Field 'name' doesn't exist on type 'DetailedStatus'")) {
            return FIELDS_WITHOUT_NAME;
        }
        for (String field : new String[] { "icon", "text", "group" }) {
            if (message.contains("Field '" + field + "' doesn't exist on type 'DetailedStatus'")) {
                return FIELDS_WITHOUT_DEPRECATED;
            }
        }
        return null;
    }

    /**
     * A pipeline's status at its cheapest, for rows where GitLab's complexity limit leaves no
     * room for {@link #FIELDS} (a milestone's merge requests, #382): GitLab's Pipeline.status
     * ("SUCCESS") and whether it has warnings, neither deprecated, on every GitLab the app
     * supports, so no older way to fall back to. Read with {@link Status#ofPipeline}.
     * <p>
     * Asked 25 times in the commit pages' status query (Pipelines.commitStatusesQuery), only
     * signed in, as warnings don't fit the limit of 200 without a token (#398). Measured on
     * gitlab.com on 19 Dec 2026, for 25 commits: alone 204 with warnings, 179 without; with
     * CommitPages' tags and signatures 216 of 250 signed in, 191 of 200 signed out (without
     * warnings). A request that goes without a token while the app is signed in is refused as
     * too complex with warnings; it's asked again without them, and the account's later pages
     * too (Pipelines.commitStatusesWithWarnings). Re-measure that query before adding a field
     * here.
     */
    public static final String PIPELINE_FIELDS = "status warnings";

    /** A pipeline's or job's status as REST sends it, lower case: failed. */
    public static final String FAILED = "failed";

    /** Whether a pipeline's or job's REST status is {@link #FAILED} (#377). */
    public static boolean isFailed(@Nullable String status) {
        return FAILED.equals(status);
    }

    /**
     * GitLab's detailedStatus: name ("SUCCESS"), icon ("status_success"), text ("Passed"),
     * label, group. GitLab deprecates icon, text and group (16.4); the look is GitLab's icon
     * while it sends one, else read from the name ({@link #iconOf}).
     */
    public static final class Status {
        @Nullable public final String icon;
        @Nullable public final String text;
        @Nullable public final String label;
        @Nullable public final String group;
        /** GitLab's name for the status, e.g. "SUCCESS" (GitLab 16.4 and later; not REST). */
        @Nullable public final String name;
        /** A job allowed to fail: failed, it shows as a warning, as GitLab draws it. */
        public final boolean allowFailure;

        public Status(@Nullable String icon, @Nullable String text, @Nullable String label,
                @Nullable String group) {
            this(icon, text, label, group, null, false);
        }

        public Status(@Nullable String icon, @Nullable String text, @Nullable String label,
                @Nullable String group, @Nullable String name, boolean allowFailure) {
            this.icon = icon;
            this.text = text;
            this.label = label;
            this.group = group;
            this.name = name;
            this.allowFailure = allowFailure;
        }

        /** From GitLab's GraphQL answer ({@link #FIELDS}). */
        @Nullable
        public static Status from(@Nullable Object detailedStatus) {
            return from(detailedStatus, false);
        }

        /** A job's, with whether it may fail ({@link #allowFailure}). */
        @Nullable
        public static Status from(@Nullable Object detailedStatus, boolean allowFailure) {
            if (!(detailedStatus instanceof Map)) return null;
            Map<?, ?> map = (Map<?, ?>) detailedStatus;
            return new Status(string(map.get("icon")), string(map.get("text")),
                    string(map.get("label")), string(map.get("group")),
                    string(map.get("name")), allowFailure);
        }

        /**
         * From a pipeline's {@link #PIPELINE_FIELDS}: named as GitLab's detailedStatus names
         * it, so it looks as the merge request list's ({@link #iconOf}): a pipeline that passed
         * with warnings is SUCCESS_WITH_WARNINGS, as GitLab's detailedStatus says when it
         * passed and has warnings; with GitLab's detailedStatus text for it
         * ({@link #pipelineText}), so its description reads as the list's. Null without a
         * status.
         */
        @Nullable
        public static Status ofPipeline(@Nullable Object pipeline) {
            if (!(pipeline instanceof Map)) return null;
            Map<?, ?> map = (Map<?, ?>) pipeline;
            String status = string(map.get("status"));
            if (status == null) return null;
            String name = "SUCCESS".equals(status) && Boolean.TRUE.equals(map.get("warnings"))
                    ? "SUCCESS_WITH_WARNINGS" : status;
            return new Status(null, pipelineText(name), null, null, name, false);
        }

        /**
         * From a pipeline's REST status ("success", as a commit's last_pipeline has it, #398):
         * named as GitLab's GraphQL names it, so it looks as the lists' ({@link #iconOf}), with
         * GitLab's text ({@link #pipelineText}) and label ({@link #restLabel}). Null without one.
         */
        @Nullable
        public static Status ofRest(@Nullable String status) {
            if (status == null || status.trim().isEmpty()) return null;
            String name = status.trim().toUpperCase(java.util.Locale.ROOT);
            return new Status(null, pipelineText(name), restLabel(status), null, name, false);
        }

        /** GitLab's icon for the status ({@link #iconOf}), e.g. "status_success". */
        @Nullable
        public String iconName() {
            return iconOf(name, icon, allowFailure);
        }

        /** GitLab says it passed or failed with warnings (an allowed failure). */
        public boolean hasWarnings() {
            return "status_warning".equals(iconName())
                    || "success-with-warnings".equals(group)
                    || "SUCCESS_WITH_WARNINGS".equals(name);
        }

        /**
         * What the status says in words, as GitLab's text ("Passed"), else its label; with
         * only a name GitLab added since ({@link #ofPipeline}), the name in words.
         */
        public String displayText() {
            if (!TextUtils.isEmpty(text)) return text;
            if (!TextUtils.isEmpty(label)) return label;
            if (group != null) return group;
            return name != null
                    ? name.toLowerCase(java.util.Locale.ROOT).replace('_', ' ') : "";
        }

        private static String string(Object value) {
            return value instanceof String ? (String) value : null;
        }
    }

    /**
     * GitLab's icon for a status: the icon GitLab sent, while it sends one (it says more than
     * the name: a failed job allowed to fail is "FAILED" with the warning icon); else from its
     * name, as GitLab's statuses draw them; null for neither or a name GitLab added since.
     */
    @Nullable
    public static String iconOf(@Nullable String name, @Nullable String icon,
            boolean allowFailure) {
        if (icon != null && !icon.isEmpty()) return icon;
        if (name == null) return null;
        switch (name) {
            case "SUCCESS": return "status_success";
            case "SUCCESS_WITH_WARNINGS": return "status_warning";
            case "FAILED": return allowFailure ? "status_warning" : "status_failed";
            case "RUNNING": return "status_running";
            case "PENDING":
            case "WAITING_FOR_RESOURCE":
            case "WAITING_FOR_CALLBACK": return "status_pending";
            case "PREPARING": return "status_preparing";
            case "CREATED": return "status_created";
            case "CANCELED":
            case "CANCELING": return "status_canceled";
            case "SKIPPED": return "status_skipped";
            case "MANUAL": return "status_manual";
            case "SCHEDULED": return "status_scheduled";
            default: return null;
        }
    }

    /**
     * GitLab's detailedStatus text for a pipeline's status name, as GitLab's pipeline statuses
     * write it (lib/gitlab/ci/status: each status's {@code text}, and the pipeline's own
     * extended statuses: Delayed for a scheduled pipeline, Blocked for one waiting for a
     * manual action, Warning for one that passed with warnings): all of PipelineStatusEnum's
     * names and SUCCESS_WITH_WARNINGS (#382). In GitLab's words, as the merge request list's
     * rows get them from GitLab. Null for a name GitLab added since (the description then
     * says the name in words, {@link Status#displayText}).
     */
    @Nullable
    public static String pipelineText(@Nullable String name) {
        if (name == null) return null;
        switch (name) {
            case "SUCCESS": return "Passed";
            case "SUCCESS_WITH_WARNINGS": return "Warning";
            case "FAILED": return "Failed";
            case "RUNNING": return "Running";
            case "PENDING": return "Pending";
            case "WAITING_FOR_RESOURCE":
            case "WAITING_FOR_CALLBACK": return "Waiting";
            case "PREPARING": return "Preparing";
            case "CREATED": return "Created";
            case "CANCELED": return "Canceled";
            case "CANCELING": return "Canceling";
            case "SKIPPED": return "Skipped";
            case "MANUAL": return "Blocked";
            case "SCHEDULED": return "Delayed";
            default: return null;
        }
    }

    /**
     * GitLab's label for a pipeline's REST status, as its ci_label_for_status writes it
     * (app/helpers/ci/status_helper.rb, #398): "passed", "waiting for manual action", "waiting
     * for delayed job", else the status itself, in words. Null for none.
     */
    @Nullable
    public static String restLabel(@Nullable String status) {
        if (status == null || status.trim().isEmpty()) return null;
        String s = status.trim().toLowerCase(java.util.Locale.ROOT);
        switch (s) {
            case "success": return "passed";
            case "success_with_warnings":
            case "success-with-warnings": return "passed with warnings";
            case "manual": return "waiting for manual action";
            case "scheduled": return "waiting for delayed job";
            default: return s.replace('_', ' ').replace('-', ' ');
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
        view.setImageDrawable(icon(context, status != null ? status.iconName() : null, size));
        view.setContentDescription(status != null
                ? context.getString(R.string.ci_status_description, status.displayText())
                : null);
    }

    /**
     * GitLab's mini graph: a status icon per stage, in GitLab's order, added to {@code row}
     * (a horizontal row), each described as "build: Passed". The merge request's pipeline box
     * (#351) and a project's pipelines list (#372) alike.
     */
    public static void addStageIcons(android.view.ViewGroup row,
            java.util.List<Pipelines.Stage> stages) {
        Context context = row.getContext();
        Resources res = context.getResources();
        int size = res.getDimensionPixelSize(R.dimen.pipeline_stage_icon_size);
        int gap = Math.round(4 * res.getDisplayMetrics().density);
        for (Pipelines.Stage stage : stages) {
            ImageView icon = new ImageView(context);
            android.widget.LinearLayout.LayoutParams params =
                    new android.widget.LinearLayout.LayoutParams(size, size);
            params.rightMargin = gap;
            icon.setLayoutParams(params);
            bindIcon(icon, stage.detailedStatus);
            icon.setContentDescription(context.getString(R.string.mr_pipeline_stage_description,
                    stage.name != null ? stage.name : "",
                    stage.detailedStatus != null ? stage.detailedStatus.displayText() : ""));
            row.addView(icon);
        }
    }

    /**
     * The status with its text as GitLab's badge (CiIcon with show-status-text): a pill in the
     * variant's colours with the icon first. The pill's shape as the app's other status badges
     * (Milestones.bindStatusBadge); filled, as GitLab's.
     */
    public static void bindPill(TextView view, @Nullable Status status) {
        Context context = view.getContext();
        Variant v = variant(status != null ? status.iconName() : null);
        view.setText(status != null ? status.displayText() : "");
        view.setTextColor(ContextCompat.getColor(context, textColor(v)));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(context, 10));
        pill.setColor(ContextCompat.getColor(context, badgeColor(v)));
        view.setBackground(pill);
        int size = Math.round(view.getTextSize() * 1.35f);
        Drawable icon = icon(context, status != null ? status.iconName() : null, size);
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
        pill.setCornerRadius(dp(context, BADGE_RADIUS_DP));
        pill.setColor(ContextCompat.getColor(context, badgeColor(variant)));
        view.setBackground(pill);
        view.setPaddingRelative(dp(context, BADGE_PADDING_X_DP), dp(context, BADGE_PADDING_Y_DP),
                dp(context, BADGE_PADDING_X_DP), dp(context, BADGE_PADDING_Y_DP));
    }

    // The badge's corner radius and padding (bindBadge), also its span's (badgeSpan)
    private static final int BADGE_RADIUS_DP = 10;
    private static final int BADGE_PADDING_X_DP = 8;
    private static final int BADGE_PADDING_Y_DP = 2;

    /**
     * {@link #bindBadge}'s badge as a span around text inside a line (#398): its colours in the
     * variant, the text size of the badges in rows (TextAppearance.VerySmall), its padding and
     * corner radius, read out with {@code description}.
     */
    public static com.gl4a.widget.BadgePillSpan badgeSpan(Context context, Variant variant,
            @Nullable CharSequence description) {
        android.content.res.TypedArray a = context.obtainStyledAttributes(
                R.style.TextAppearance_VerySmall, new int[] { android.R.attr.textSize });
        float textSize = a.getDimension(0, 0f);
        a.recycle();
        return new com.gl4a.widget.BadgePillSpan(
                ContextCompat.getColor(context, badgeColor(variant)),
                ContextCompat.getColor(context, textColor(variant)), textSize,
                dp(context, BADGE_PADDING_X_DP), dp(context, BADGE_PADDING_Y_DP),
                dp(context, BADGE_RADIUS_DP), description);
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
