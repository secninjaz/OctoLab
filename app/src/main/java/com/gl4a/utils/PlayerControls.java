package com.gl4a.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.MediaController;

/**
 * THE video player's playback controls (MediaController) and how a tap shows or hides them
 * (#395).
 * <p>
 * The controls are a small window of their own over the screen's. Android's MediaController
 * makes it a window that takes the keys and the focus while it's shown, so Back went to it
 * and only hid the controls: one more press to leave the player, besides the one leaving
 * full screen. The controls keep the focus and their other keys, as before; Back is handed
 * on to the screen ({@link #backToScreen}).
 * <p>
 * {@link Controls} keeps the focus on the shown controls and times their hiding itself.
 * <p>
 * A touch shows or hides them only when it's a tap ({@link #tapToggles}): any lifted finger
 * did before, so a swipe (such as the one bringing the system bars back in full screen), a
 * drag or a long press toggled them too.
 */
public final class PlayerControls {
    private PlayerControls() {
    }

    /**
     * Handles a key that reached the shown controls ({@code controls}): Back goes to the
     * screen ({@code back}, the screen's own Back: leaving full screen, else closing the
     * player) when released, with the controls hidden; true then, and for its press, which
     * the controls only used to hide themselves. Any other key: false, for the controls.
     * <p>
     * Relies on Back arriving as a KeyEvent, which holds while the app doesn't opt in to
     * Android's back callbacks (enableOnBackInvokedCallback off, targetSdk 35 or lower). With
     * them, MediaController hides itself through its own OnBackInvokedCallback and this never
     * sees Back: the controls then need an OnBackInvokedCallback of their own, at
     * PRIORITY_OVERLAY, hiding them and going back.
     */
    public static boolean backToScreen(MediaController controls, KeyEvent event,
            Runnable back) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BACK) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            controls.hide();
            back.run();
        }
        return true;
    }

    /**
     * The video player's controls: Android's MediaController with Back handed to the screen
     * ({@link #backToScreen}), the focus kept on them while they're shown, and their hiding
     * timed here (#395).
     * <p>
     * Focus: Back reaches the controls only through the focused view of their window. The
     * video view disables the controls while the video loads, which takes the focus from
     * them, and in touch mode Android's own show() can't give it to the pause button, so
     * Back was dropped and the controls stayed. Now showing them, or enabling them while
     * shown, focuses them when nothing in them has the focus; a button the D-pad focused
     * keeps it.
     * <p>
     * Hiding: Android's MediaController never cancels the hiding a show() timed once it's
     * hidden, and each showing is a new window, so a hiding from an earlier showing could hide
     * the controls too soon. The time is now kept here, restarted by every show() and
     * cancelled by hide(); show(0) cancels it too. With TalkBack's touch exploration on they
     * still stay until hidden, as Android does.
     */
    public static class Controls extends MediaController {
        private final Handler fadeHandler = new Handler(Looper.getMainLooper());
        private final Runnable fade = this::hide;
        private final Runnable back;
        private final AccessibilityManager accessibility;

        /** Controls whose Back, while shown, runs {@code back} (the screen's own Back). */
        public Controls(Context context, Runnable back) {
            super(context);
            this.back = back;
            accessibility = context.getSystemService(AccessibilityManager.class);
        }

        @Override
        public void show(int timeout) {
            // Android's own hiding is never timed: 0 keeps them until hidden
            super.show(0);
            fadeHandler.removeCallbacks(fade);
            if (timeout != 0 && (accessibility == null
                    || !accessibility.isTouchExplorationEnabled())) {
                fadeHandler.postDelayed(fade, timeout);
            }
            if (!hasFocus()) requestFocus();
        }

        @Override
        public void hide() {
            fadeHandler.removeCallbacks(fade);
            super.hide();
        }

        @Override
        public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            // Disabling took the focus; enabled again while shown, they take it back
            if (enabled && isShowing() && !hasFocus()) requestFocus();
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            // Back while the controls are shown goes on to the screen: it closes the player,
            // or leaves full screen, in one press, not first hiding the controls
            return backToScreen(this, event, back) || super.dispatchKeyEvent(event);
        }
    }

    /**
     * A touch listener that clicks its view (whose click shows or hides the controls) on a
     * tap only, not when a swipe, drag or long press ends. Takes the whole touch, as before.
     * One per view.
     */
    @SuppressLint("ClickableViewAccessibility")
    public static View.OnTouchListener tapToggles(View view) {
        GestureDetector taps = new GestureDetector(view.getContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        return true;
                    }

                    @Override
                    public boolean onSingleTapUp(MotionEvent e) {
                        view.performClick();
                        return true;
                    }
                });
        return (v, event) -> {
            taps.onTouchEvent(event);
            return true;
        };
    }
}
