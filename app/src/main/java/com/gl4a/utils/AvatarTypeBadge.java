package com.gl4a.utils;

import android.view.View;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;

/**
 * THE avatar with its type icon in the corner (#288): the badge of Activity's and To-dos' rows
 * (row_feed_item) and, in proportion to its picture, of a bookmark's row (#379). Its look is
 * the AvatarTypeBadge style (AvatarTypeBadge.List for a list row's list_avatar_size picture,
 * the bookmark row's), the badge after the avatar in a container styled
 * AvatarTypeBadge.Container; the avatar itself is AvatarHandler's.
 * A new row with an avatar and a type icon uses these, never a look of its own.
 */
public final class AvatarTypeBadge {
    private AvatarTypeBadge() {
    }

    /** Shows {@code icon} on the badge; 0 hides the badge. */
    public static void show(ImageView badge, @DrawableRes int icon) {
        if (icon != 0) {
            badge.setImageResource(icon);
        }
        badge.setVisibility(icon != 0 ? View.VISIBLE : View.GONE);
    }

    /** No badge: the row shows something without a type, or only its type's icon. */
    public static void hide(ImageView badge) {
        badge.setVisibility(View.GONE);
    }
}
