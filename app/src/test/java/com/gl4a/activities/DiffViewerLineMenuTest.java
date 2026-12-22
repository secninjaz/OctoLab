package com.gl4a.activities;

import android.app.Activity;
import android.view.ContextThemeWrapper;
import android.view.Menu;
import android.view.View;
import android.widget.PopupMenu;

import com.gl4a.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * A diff line's own menu in the file view (#392): Share only. No comment actions (Reply,
 * React, Edit, Delete: those are on a comment card's ⋯, as on the Discussion tab), and no
 * "Add comment" until the app can add one there (#399).
 */
@RunWith(RobolectricTestRunner.class)
public class DiffViewerLineMenuTest {
    @Test
    public void lineMenu_onlyShare() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ContextThemeWrapper context = new ContextThemeWrapper(activity, R.style.AppTheme);
        PopupMenu popup = new PopupMenu(context, new View(context));
        popup.getMenuInflater().inflate(R.menu.commit_comment_actions, popup.getMenu());

        DiffViewerActivity.prepareLineMenu(popup.getMenu());

        Menu menu = popup.getMenu();
        assertEquals(1, menu.size());
        assertNotNull(menu.findItem(R.id.share));
        assertNull(menu.findItem(R.id.add_comment));
        assertNull(menu.findItem(R.id.reply));
        assertNull(menu.findItem(R.id.react));
        assertNull(menu.findItem(R.id.edit));
        assertNull(menu.findItem(R.id.delete));
    }

    /** A card's tap reaches the app only right after a real touch on the page (#392). */
    @Test
    public void bridgeCalls_onlyRightAfterATouch() {
        org.junit.Assert.assertFalse(DiffViewerActivity.followsTouch(0, 5000));
        org.junit.Assert.assertTrue(DiffViewerActivity.followsTouch(5000, 5000));
        org.junit.Assert.assertTrue(DiffViewerActivity.followsTouch(5000, 5900));
        org.junit.Assert.assertFalse(DiffViewerActivity.followsTouch(5000, 6200));
        org.junit.Assert.assertFalse(DiffViewerActivity.followsTouch(5000, 4000));
    }
}
