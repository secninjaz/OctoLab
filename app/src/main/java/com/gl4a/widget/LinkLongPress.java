package com.gl4a.widget;

import android.text.Layout;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.gl4a.utils.CommitIds;

import java.util.Collections;
import java.util.List;

/**
 * THE long press on a link inside text (#398): what a long press on a link offers, by the
 * link's kind, the same in every text that shows links (LinkHandlingTextView). A link's tap
 * is untouched; a long press on a link of a kind listed in {@link #KINDS} shows that kind's
 * actions instead of selecting text, and a long press anywhere else does what it did before.
 * <p>
 * To give another kind of link a long-press action, add a {@link Kind} to {@link #KINDS}.
 * Commit links are the first kind ({@link CommitIds#LINK_KIND}): "Copy short ID" / "Copy full
 * ID", as a standalone commit ID offers (CommitIds.copyOnLongPress).
 */
public final class LinkLongPress {
    private LinkLongPress() {
    }

    /** One choice a long press on a link offers. */
    public interface Action {
        @StringRes
        int label();

        /** Does it, with {@code anchor} the text the link is in (e.g. for a message). */
        void run(@NonNull View anchor);
    }

    /** A kind of link with long-press actions. */
    public interface Kind {
        /**
         * The actions for a long press on {@code span}, whose target is {@code target} (its
         * address, null for a link without one); empty for a link not of this kind.
         */
        @NonNull
        List<Action> actionsFor(@NonNull ClickableSpan span, @Nullable String target);
    }

    /** Every kind of link with long-press actions, first match wins. */
    private static final Kind[] KINDS = { CommitIds.LINK_KIND };

    /** A link's address: a LinkSpan's or a URLSpan's; null for other links. */
    @Nullable
    public static String targetOf(@Nullable ClickableSpan span) {
        if (span instanceof LinkSpan) return ((LinkSpan) span).getUrl();
        if (span instanceof URLSpan) return ((URLSpan) span).getURL();
        return null;
    }

    /** What a long press on {@code span} offers; empty for a link without any. */
    @NonNull
    public static List<Action> actionsFor(@Nullable ClickableSpan span) {
        if (span == null) return Collections.emptyList();
        String target = targetOf(span);
        for (Kind kind : KINDS) {
            List<Action> actions = kind.actionsFor(span, target);
            if (!actions.isEmpty()) return actions;
        }
        return Collections.emptyList();
    }

    /**
     * The links of {@code text} under the point ({@code x}, {@code y}) of its {@code layout}
     * (layout coordinates: the view's minus its padding, plus its scroll); none past the end of
     * a line or below the last one, where the finger is on no character.
     */
    @NonNull
    public static ClickableSpan[] linksAt(@Nullable Layout layout, @Nullable Spanned text,
            int x, int y) {
        if (layout == null || text == null || y < 0 || y > layout.getHeight()) {
            return new ClickableSpan[0];
        }
        int line = layout.getLineForVertical(y);
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) {
            return new ClickableSpan[0];
        }
        int offset = layout.getOffsetForHorizontal(line, x);
        return text.getSpans(offset, offset, ClickableSpan.class);
    }

    /**
     * The actions of the link under ({@code x}, {@code y}) of {@code view} (view coordinates,
     * e.g. a touch's), the first link there that has any; empty for none.
     */
    @NonNull
    public static List<Action> actionsAt(@NonNull TextView view, float x, float y) {
        CharSequence text = view.getText();
        if (!(text instanceof Spanned)) return Collections.emptyList();
        int lx = (int) x - view.getTotalPaddingLeft() + view.getScrollX();
        int ly = (int) y - view.getTotalPaddingTop() + view.getScrollY();
        for (ClickableSpan span : linksAt(view.getLayout(), (Spanned) text, lx, ly)) {
            List<Action> actions = actionsFor(span);
            if (!actions.isEmpty()) return actions;
        }
        return Collections.emptyList();
    }

    /**
     * Shows the actions of the link under ({@code x}, {@code y}) of {@code view}; false, with
     * nothing shown, where there is no such link.
     */
    public static boolean showAt(@NonNull TextView view, float x, float y) {
        List<Action> actions = actionsAt(view, x, y);
        if (actions.isEmpty()) return false;
        showMenu(view, actions);
        return true;
    }

    /**
     * The menu of {@code actions}, each run with {@code anchor} when chosen. In the screen's
     * own theme ({@link #screenContext}), whatever view it was opened from.
     */
    public static void showMenu(@NonNull View anchor, @NonNull List<Action> actions) {
        if (actions.isEmpty()) return;
        android.content.Context context = screenContext(anchor);
        CharSequence[] choices = new CharSequence[actions.size()];
        for (int i = 0; i < choices.length; i++) {
            choices[i] = context.getString(actions.get(i).label());
        }
        new androidx.appcompat.app.AlertDialog.Builder(context)
                .setItems(choices, (dialog, which) -> actions.get(which).run(anchor))
                .show();
    }

    /**
     * The context a dialog opened from {@code anchor} is built with: its screen's (the
     * activity's), not the view's own. A view can carry a theme overlay: the toolbar's title
     * (AppToolbar.titleView) has the toolbar's light overlay (AppTheme.ToolbarOverlay), and in
     * the dark theme a dialog built from it got that overlay's white background under the
     * dark theme's white text, so its items couldn't be seen (#398). The view's own context
     * where it has no activity.
     */
    @NonNull
    public static android.content.Context screenContext(@NonNull View anchor) {
        android.content.Context activity =
                com.gl4a.utils.IntentUtils.findActivity(anchor.getContext());
        return activity != null ? activity : anchor.getContext();
    }
}
