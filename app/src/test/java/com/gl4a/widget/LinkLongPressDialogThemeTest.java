package com.gl4a.widget;

import android.graphics.Color;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.gl4a.R;
import com.gl4a.utils.CommitIds;
import com.gl4a.utils.UiUtils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The long-press menu (LinkLongPress.showMenu, CommitIds.copyOnLongPress) is in the screen's
 * theme whatever view it's opened from (#398): from the commit page's toolbar title, whose
 * context has the toolbar's light overlay, the dark theme's dialog came out white with white
 * items.
 */
@RunWith(RobolectricTestRunner.class)
// API 35, as the other layout tests: the screen's layout is in GitLab Sans
@Config(sdk = 35)
public class LinkLongPressDialogThemeTest {

    private static final String SHA = "9e24512a3c2b1a0f9e8d7c6b5a49382716051234";

    private static AppCompatActivity activity() {
        ActivityController<AppCompatActivity> controller =
                Robolectric.buildActivity(AppCompatActivity.class);
        controller.get().setTheme(R.style.AppTheme);
        return controller.create().get();
    }

    /** The toolbar's title, as the commit page's: from the app's screen layout. */
    private static TextView toolbarTitle(AppCompatActivity activity) {
        View root = activity.getLayoutInflater().inflate(R.layout.base_activity, null);
        AppToolbar toolbar = root.findViewById(R.id.toolbar);
        toolbar.setTitle("Commit 9e24512a");
        return toolbar.titleView();
    }

    private static AlertDialog showFrom(View anchor) {
        LinkLongPress.showMenu(anchor, CommitIds.copyActions(SHA, null));
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static int itemTextColor(AlertDialog dialog) {
        ListView list = dialog.getListView();
        TextView item = (TextView) list.getAdapter().getView(0, null, list);
        return item.getCurrentTextColor();
    }

    private static int background(AlertDialog dialog) {
        // The dialog's background: its theme's colorBackground (abc_dialog_material_background
        // is tinted with it)
        return UiUtils.resolveColor(dialog.getContext(), android.R.attr.colorBackground);
    }

    private static double luminance(int color) {
        double[] c = { Color.red(color) / 255.0, Color.green(color) / 255.0,
                Color.blue(color) / 255.0 };
        for (int i = 0; i < 3; i++) {
            c[i] = c[i] <= 0.03928 ? c[i] / 12.92 : Math.pow((c[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static void assertReadableAndInTheScreensTheme() {
        AppCompatActivity activity = activity();
        TextView title = toolbarTitle(activity);
        // The title's context does carry the toolbar's overlay
        assertTrue(title.getContext() != activity);

        AlertDialog fromScreen = showFrom(new TextView(activity));
        int screenBackground = background(fromScreen);
        int screenText = itemTextColor(fromScreen);
        fromScreen.dismiss();

        AlertDialog fromTitle = showFrom(title);
        assertSame(activity, LinkLongPress.screenContext(title));
        assertEquals("the screen's dialog background",
                Integer.toHexString(screenBackground), Integer.toHexString(background(fromTitle)));
        assertEquals(Integer.toHexString(screenText),
                Integer.toHexString(itemTextColor(fromTitle)));
        double ratio = contrast(itemTextColor(fromTitle), background(fromTitle));
        assertTrue("items readable on the background: " + ratio, ratio >= 4.5);
        fromTitle.dismiss();
    }

    @Test
    @Config(qualifiers = "night")
    public void fromToolbarTitle_darkTheme_itemsReadable() {
        assertReadableAndInTheScreensTheme();
    }

    @Test
    @Config(qualifiers = "notnight")
    public void fromToolbarTitle_lightTheme_itemsReadable() {
        assertReadableAndInTheScreensTheme();
    }

    @Test
    public void viewWithoutAnActivity_keepsItsOwnContext() {
        TextView view = new TextView(org.robolectric.RuntimeEnvironment.getApplication());
        assertSame(view.getContext(), LinkLongPress.screenContext(view));
    }
}
