package com.gl4a.utils;

import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.gl4a.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The app's own "copied" message shows only where Android doesn't confirm a copy itself
 * (#398): Android 12 and older; from Android 13 the system's own preview confirms every
 * copy. The clipboard gets the text either way.
 */
@RunWith(RobolectricTestRunner.class)
public class CopyMessageTest {

    private static final String SHA = "9e24512a3c2b1a0f9e8d7c6b5a49382716051234";

    /** A view on a screen, for the message; in the library's theme, without the app's fonts. */
    private static FrameLayout screen() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
                com.google.android.material.R.style.Theme_MaterialComponents_DayNight);
        FrameLayout root = new FrameLayout(context);
        root.addView(new TextView(context));
        return root;
    }

    private static String clipboard() {
        ClipboardManager clipboard = (ClipboardManager) RuntimeEnvironment.getApplication()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        return clipboard.getPrimaryClip().getItemAt(0).getText().toString();
    }

    @Test
    @Config(sdk = 23)
    public void android12AndOlder_copiesWithTheAppsMessage() {
        assertFalse(IntentUtils.systemConfirmsCopy());
        FrameLayout root = screen();
        assertTrue(CommitIds.copy(root.getChildAt(0), SHA, R.string.release_commit_sha_copied));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(SHA, clipboard());
        // The snackbar was added to the screen
        assertEquals(2, root.getChildCount());
    }

    @Test
    @Config(sdk = 35)
    public void android13AndLater_copiesWithoutTheAppsMessage() {
        assertTrue(IntentUtils.systemConfirmsCopy());
        FrameLayout root = screen();
        assertFalse(CommitIds.copy(root.getChildAt(0), SHA, R.string.release_commit_sha_copied));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(SHA, clipboard());
        assertEquals(1, root.getChildCount());
    }

    @Test
    @Config(sdk = 35)
    public void copyActions_followTheSameCheck() {
        FrameLayout root = screen();
        // A long press's Copy full ID (CommitIds.copyOnLongPress, commit links in text)
        CommitIds.copyActions(SHA, null).get(1).run(root.getChildAt(0));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(SHA, clipboard());
        assertEquals(1, root.getChildCount());
    }

    @Test
    @Config(sdk = 35)
    public void theCheck_isAndroid13() {
        int real = Build.VERSION.SDK_INT;
        try {
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 32);
            assertFalse(IntentUtils.systemConfirmsCopy());
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 33);
            assertTrue(IntentUtils.systemConfirmsCopy());
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", real);
        }
    }
}
