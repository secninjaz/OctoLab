package com.gl4a.utils;

import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;

import com.gl4a.R;
import com.gl4a.widget.CenteredIconSpan;

/**
 * THE visibility of a project or group (#383): GitLab's icon for it (earth for public, shield
 * for internal, lock for private) and its name, as GitLab web shows them after the name. Every
 * screen that shows a visibility takes them from here.
 */
public final class VisibilityLevels {
    private VisibilityLevels() {
    }

    /** GitLab's icon for a visibility GitLab sent ("public", "internal", "private"); 0 for none. */
    @DrawableRes
    public static int icon(@Nullable String visibility) {
        if ("public".equals(visibility)) return R.drawable.public_small;
        if ("internal".equals(visibility)) return R.drawable.internal_small;
        if ("private".equals(visibility)) return R.drawable.private_small;
        return 0;
    }

    /** The visibility's name (Public, Internal, Private); 0 for none. */
    @StringRes
    public static int label(@Nullable String visibility) {
        if ("public".equals(visibility)) return R.string.repo_type_public;
        if ("internal".equals(visibility)) return R.string.repo_type_internal;
        if ("private".equals(visibility)) return R.string.repo_type_private;
        return 0;
    }

    /**
     * Shows the visibility's icon and name in a small label (project lists, snippets); none when
     * GitLab sent none, nor for public where a list only marks what isn't (snippets).
     */
    public static void bindLabel(TextView view, @Nullable String visibility,
            boolean showPublic) {
        int label = label(visibility);
        boolean shown = label != 0 && (showPublic || !"public".equals(visibility));
        view.setVisibility(shown ? View.VISIBLE : View.GONE);
        if (shown) {
            view.setText(label);
            view.setCompoundDrawablesWithIntrinsicBounds(icon(visibility), 0, 0, 0);
        }
    }

    /**
     * Shows a name with the visibility's icon right after its last word, as GitLab web does,
     * also when the name wraps; screen readers read the name and the visibility.
     */
    public static void bindAfterName(TextView view, CharSequence name,
            @Nullable String visibility) {
        int icon = icon(visibility);
        Drawable drawable = icon != 0 ? ContextCompat.getDrawable(view.getContext(), icon) : null;
        if (drawable == null) {
            view.setText(name);
            view.setContentDescription(null);
            return;
        }
        SpannableStringBuilder text = new SpannableStringBuilder(name);
        // A no-break space, so the icon never starts a line by itself
        text.append(" ￼");
        text.setSpan(new CenteredIconSpan(drawable, true), text.length() - 1, text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
        view.setContentDescription(name + ", "
                + view.getContext().getString(label(visibility)));
    }

    /** Shows the visibility's icon, its name read out by screen readers; none when GitLab sent none. */
    public static void bind(ImageView view, @Nullable String visibility) {
        int icon = icon(visibility);
        view.setVisibility(icon != 0 ? View.VISIBLE : View.GONE);
        if (icon != 0) {
            view.setImageResource(icon);
            view.setContentDescription(view.getContext().getString(label(visibility)));
        }
    }
}
