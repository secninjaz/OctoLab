package com.gl4a.utils;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.MediaController;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * One Back press with the video player's controls shown goes to the screen (#395), not
 * first to hiding the controls, which keep the focus and their other keys; and only a tap
 * shows or hides them, not a swipe, drag or long press.
 * <p>
 * The tests of {@link PlayerControls.Controls}' focus and hiding run on Android 15 (SDK
 * 35): on Robolectric's default here, Android 6, disabling a view kept its focus and a hide
 * cancelled the earlier showing's, so neither bug showed.
 */
@RunWith(RobolectricTestRunner.class)
public class PlayerControlsTest {
    /** A player holding still, for showing the controls. */
    private static final class StillPlayer implements MediaController.MediaPlayerControl {
        @Override public void start() { }
        @Override public void pause() { }
        @Override public int getDuration() { return 45_300; }
        @Override public int getCurrentPosition() { return 0; }
        @Override public void seekTo(int pos) { }
        @Override public boolean isPlaying() { return false; }
        @Override public int getBufferPercentage() { return 0; }
        @Override public boolean canPause() { return true; }
        @Override public boolean canSeekBackward() { return true; }
        @Override public boolean canSeekForward() { return true; }
        @Override public int getAudioSessionId() { return 0; }
    }

    /**
     * View's and ViewRootImpl's "always assign focus", as before the test changed them; null
     * if it didn't.
     */
    private Boolean viewAlwaysAssignFocus, rootAlwaysAssignFocus;

    private static Class<?> viewRootImpl() {
        try {
            return Class.forName("android.view.ViewRootImpl");
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    @After
    public void leaveTouchMode() {
        new Instrumentation().setInTouchMode(false);
        if (viewAlwaysAssignFocus != null) {
            ReflectionHelpers.setStaticField(View.class, "sAlwaysAssignFocus",
                    viewAlwaysAssignFocus);
            ReflectionHelpers.setStaticField(viewRootImpl(), "sAlwaysAssignFocus",
                    rootAlwaysAssignFocus);
        }
    }

    /**
     * Focus as at the app's targetSdk (35). Robolectric runs without the merged manifest, so
     * at targetSdk 23, where Android gives the focus to any view that can take it, even in
     * touch mode (when a view is enabled, or a window is first laid out); from Android 9's
     * targetSdk on it doesn't. Call after the activity is built.
     */
    private void focusAsAtTargetSdk35() {
        viewAlwaysAssignFocus = ReflectionHelpers.getStaticField(View.class,
                "sAlwaysAssignFocus");
        rootAlwaysAssignFocus = ReflectionHelpers.getStaticField(viewRootImpl(),
                "sAlwaysAssignFocus");
        ReflectionHelpers.setStaticField(View.class, "sAlwaysAssignFocus", false);
        ReflectionHelpers.setStaticField(viewRootImpl(), "sAlwaysAssignFocus", false);
    }

    /** The app's controls, shown over a screen of {@code activity}, their Back counted. */
    private static PlayerControls.Controls controls(Activity activity, int[] backs) {
        PlayerControls.Controls controls = new PlayerControls.Controls(activity,
                () -> backs[0]++);
        FrameLayout screen = new FrameLayout(activity);
        activity.setContentView(screen);
        controls.setMediaPlayer(new StillPlayer());
        controls.setAnchorView(screen);
        return controls;
    }

    private static void sendKey(View root, int action, int keyCode) {
        root.dispatchKeyEvent(new KeyEvent(action, keyCode));
    }

    @Test
    @Config(sdk = 35)
    public void back_inTouchMode_afterTheVideoViewDisabledThem_goesBackOnce() {
        // As on the phone: a finger's touch put the screen in touch mode, and the video view
        // disables the controls while it loads, which takes their focus. Back reaches them
        // only through their window's focused view
        new Instrumentation().setInTouchMode(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        focusAsAtTargetSdk35();
        int[] backs = new int[1];
        PlayerControls.Controls controls = controls(activity, backs);
        controls.setEnabled(false);
        controls.setEnabled(true);
        controls.show();
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(controls.isShowing());
        assertTrue(controls.isInTouchMode());
        View root = controls.getRootView();
        sendKey(root, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
        sendKey(root, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        assertEquals(1, backs[0]);
        assertFalse(controls.isShowing());
    }

    @Test
    @Config(sdk = 35)
    public void back_inTouchMode_afterBeingDisabledWhileShown_goesBackOnce() {
        // The video view disables and enables the controls while they're shown
        new Instrumentation().setInTouchMode(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        focusAsAtTargetSdk35();
        int[] backs = new int[1];
        PlayerControls.Controls controls = controls(activity, backs);
        controls.show();
        shadowOf(Looper.getMainLooper()).idle();
        controls.setEnabled(false);
        assertFalse(controls.hasFocus());
        controls.setEnabled(true);
        assertTrue(controls.hasFocus());
        View root = controls.getRootView();
        sendKey(root, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
        sendKey(root, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        assertEquals(1, backs[0]);
        assertFalse(controls.isShowing());
    }

    @Test
    @Config(sdk = 35)
    public void hide_cancelsAnEarlierShowsHiding() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PlayerControls.Controls controls = controls(activity, new int[1]);
        controls.show(3000);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        controls.hide();
        assertFalse(controls.isShowing());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        controls.show(3000);
        // The first showing's hiding, due at 3 s, no longer hides the second
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500));
        assertTrue(controls.isShowing());
        // The second's own, at 5 s, does
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500));
        assertFalse(controls.isShowing());
    }

    @Test
    @Config(sdk = 35)
    public void showZero_staysUntilHidden() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PlayerControls.Controls controls = controls(activity, new int[1]);
        controls.show(3000);
        controls.show(0);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
        assertTrue(controls.isShowing());
        controls.hide();
    }

    private static ImageButton lastFocusableButton(ViewGroup group) {
        ImageButton found = null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof ImageButton && child.isFocusable()
                    && child.getVisibility() == View.VISIBLE) {
                found = (ImageButton) child;
            } else if (child instanceof ViewGroup) {
                ImageButton inner = lastFocusableButton((ViewGroup) child);
                if (inner != null) found = inner;
            }
        }
        return found;
    }

    @Test
    @Config(sdk = 35)
    public void show_keepsTheFocusOnAButtonTheDpadFocused() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PlayerControls.Controls controls = controls(activity, new int[1]);
        controls.show();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(controls.isInTouchMode());
        ImageButton button = lastFocusableButton(controls);
        assertTrue(button.requestFocus());
        controls.show();
        controls.setEnabled(true);
        assertTrue(button.isFocused());
        controls.hide();
    }

    private static boolean key(MediaController controls, int action, int keyCode,
            int[] backs) {
        return PlayerControls.backToScreen(controls, new KeyEvent(action, keyCode),
                () -> backs[0]++);
    }

    @Test
    public void back_withControlsShown_goesToTheScreenOnce() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        MediaController controls = new MediaController(activity);
        android.widget.FrameLayout screen = new android.widget.FrameLayout(activity);
        activity.setContentView(screen);
        controls.setMediaPlayer(new StillPlayer());
        controls.setAnchorView(screen);
        controls.show();
        assertTrue(controls.isShowing());
        int[] backs = new int[1];
        // Its press only taken, its release handed to the screen: one Back, one step back
        assertTrue(key(controls, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, backs));
        assertEquals(0, backs[0]);
        assertTrue(controls.isShowing());
        assertTrue(key(controls, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, backs));
        assertEquals(1, backs[0]);
        assertFalse(controls.isShowing());
    }

    @Test
    public void canceledBack_goesNowhere() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        MediaController controls = new MediaController(activity);
        int[] backs = new int[1];
        KeyEvent canceled = KeyEvent.changeFlags(
                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK), KeyEvent.FLAG_CANCELED);
        assertTrue(PlayerControls.backToScreen(controls, canceled, () -> backs[0]++));
        assertEquals(0, backs[0]);
    }

    @Test
    public void otherKeys_stayTheControls() {
        // The controls keep the focus and their keys (D-pad, media keys, Menu), as before
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        MediaController controls = new MediaController(activity);
        int[] backs = new int[1];
        for (int keyCode : new int[] { KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MENU }) {
            assertFalse(key(controls, KeyEvent.ACTION_DOWN, keyCode, backs));
            assertFalse(key(controls, KeyEvent.ACTION_UP, keyCode, backs));
        }
        assertEquals(0, backs[0]);
        assertTrue(controls.isFocusable());
    }

    private static int[] clicks(View view) {
        int[] clicks = new int[1];
        view.setOnClickListener(v -> clicks[0]++);
        return clicks;
    }

    private static void touch(View.OnTouchListener listener, View view, int action, float x,
            float y, long downTime) {
        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                x, y, 0);
        listener.onTouch(view, event);
        event.recycle();
    }

    @Test
    public void tap_clicksOnce() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View video = new View(activity);
        int[] clicks = clicks(video);
        View.OnTouchListener listener = PlayerControls.tapToggles(video);
        long down = SystemClock.uptimeMillis();
        touch(listener, video, MotionEvent.ACTION_DOWN, 100, 100, down);
        touch(listener, video, MotionEvent.ACTION_UP, 100, 100, down);
        assertEquals(1, clicks[0]);
        // And again: each tap toggles
        down = SystemClock.uptimeMillis();
        touch(listener, video, MotionEvent.ACTION_DOWN, 100, 100, down);
        touch(listener, video, MotionEvent.ACTION_UP, 100, 100, down);
        assertEquals(2, clicks[0]);
    }

    @Test
    public void swipe_doesNotClick() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View video = new View(activity);
        int[] clicks = clicks(video);
        View.OnTouchListener listener = PlayerControls.tapToggles(video);
        long down = SystemClock.uptimeMillis();
        touch(listener, video, MotionEvent.ACTION_DOWN, 100, 100, down);
        touch(listener, video, MotionEvent.ACTION_MOVE, 100, 400, down);
        touch(listener, video, MotionEvent.ACTION_UP, 100, 600, down);
        assertEquals(0, clicks[0]);
    }

    @Test
    public void longPress_doesNotClick() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View video = new View(activity);
        int[] clicks = clicks(video);
        View.OnTouchListener listener = PlayerControls.tapToggles(video);
        long down = SystemClock.uptimeMillis();
        touch(listener, video, MotionEvent.ACTION_DOWN, 100, 100, down);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        touch(listener, video, MotionEvent.ACTION_UP, 100, 100, down);
        assertEquals(0, clicks[0]);
    }
}
