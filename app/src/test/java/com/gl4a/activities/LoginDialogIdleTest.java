package com.gl4a.activities;

import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;

import com.gl4a.R;
import com.gl4a.fragment.LoginModeChooserFragment;
import com.google.android.material.textfield.TextInputLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The welcome screen's login dialog (#438, GitHub #11): opening it neither shows
 * "Authenticating…" behind it nor an error on the empty token field; every way of closing it
 * without signing in leaves the welcome screen idle; a submitted sign-in shows the progress as
 * before; the empty-field error shows once the field was edited, or on submit, and the Login
 * button stays disabled while the token is empty. Back from the browser without OAuth's
 * answer, the welcome screen is idle again; with an answer, also one arriving after the app
 * was gone, its progress stays until the code exchange ends, which fails as before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LoginDialogIdleTest {

    // Nothing listens there: a submitted token check fails at once, without the network
    private static final String NO_SERVER = "http://127.0.0.1:1";
    private static final String VALID_TOKEN = "fake-token-abcdefghijklmnop";

    private ActivityController<GitLabLoginActivity> mController;
    private final java.util.List<Runnable> mBackground = new java.util.ArrayList<>();
    // The server the sign-in's custom headers were last kept for, null when dropped (#381)
    private static String sSignInServer = "unset";

    @Before
    public void giveApp() throws Exception {
        setApp(true);
        sSignInServer = "unset";
        // The code exchange's background work runs only when a test says so
        mBackground.clear();
        io.reactivex.plugins.RxJavaPlugins.setIoSchedulerHandler(scheduler ->
                io.reactivex.schedulers.Schedulers.from(mBackground::add));
        mController = Robolectric.buildActivity(GitLabLoginActivity.class).setup();
    }

    @After
    public void forgetApp() throws Exception {
        io.reactivex.plugins.RxJavaPlugins.reset();
        setApp(false);
    }

    /**
     * The app's Application, as CommitRowLayoutTest gives it (the tests run without it); its
     * encrypted store isn't made outside the app, so the sign-in's custom headers (#381) are
     * only noted.
     */
    private static void setApp(boolean on) throws Exception {
        com.gl4a.Gl4Application app = null;
        if (on) {
            app = new com.gl4a.Gl4Application() {
                @Override
                public void setSignInHeaders(String server,
                        com.gl4a.utils.CustomHeaders headers) {
                    sSignInServer = server;
                }

                @Override
                public com.gl4a.utils.CustomHeaders getSignInHeaders(String server) {
                    return com.gl4a.utils.CustomHeaders.fromStored(null);
                }
            };
            java.lang.reflect.Method attach = android.content.ContextWrapper.class
                    .getDeclaredMethod("attachBaseContext", android.content.Context.class);
            attach.setAccessible(true);
            attach.invoke(app, RuntimeEnvironment.getApplication());
        }
        java.lang.reflect.Field instance =
                com.gl4a.Gl4Application.class.getDeclaredField("sInstance");
        instance.setAccessible(true);
        instance.set(null, app);
    }

    private GitLabLoginActivity activity() {
        return mController.get();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private boolean progressShown() {
        View progress = activity().findViewById(R.id.login_progress_container);
        View welcome = activity().findViewById(R.id.welcome_container);
        boolean shown = progress.getVisibility() == View.VISIBLE;
        // Either one or the other
        assertEquals(shown, welcome.getVisibility() != View.VISIBLE);
        return shown;
    }

    private LoginModeChooserFragment fragment() {
        return (LoginModeChooserFragment) activity().getSupportFragmentManager()
                .findFragmentByTag("login");
    }

    private AlertDialog open() {
        activity().findViewById(R.id.login_button).performClick();
        idle();
        LoginModeChooserFragment fragment = fragment();
        assertNotNull(fragment);
        AlertDialog dialog = (AlertDialog) fragment.getDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        return dialog;
    }

    private static TextInputLayout tokenWrapper(AlertDialog dialog) {
        return dialog.findViewById(R.id.token_wrapper);
    }

    private static EditText tokenField(AlertDialog dialog) {
        return dialog.findViewById(R.id.token);
    }

    private static Button okButton(AlertDialog dialog) {
        return dialog.getButton(DialogInterface.BUTTON_POSITIVE);
    }

    private static void assertNoTokenError(AlertDialog dialog) {
        TextInputLayout wrapper = tokenWrapper(dialog);
        assertFalse(wrapper.isErrorEnabled());
        assertNull(wrapper.getError());
    }

    private static void setServer(AlertDialog dialog, String server) {
        EditText url = dialog.findViewById(R.id.instance_url);
        url.setText(server);
    }

    private void assertClosedAndIdle(AlertDialog dialog) {
        idle();
        assertFalse(dialog.isShowing());
        assertNull(fragment());
        assertFalse(progressShown());
        // Nothing of the sign-in is kept, as before (#381)
        assertNull(sSignInServer);
    }

    @Test
    public void opening_showsNoProgressAndNoError() {
        assertFalse(progressShown());
        AlertDialog dialog = open();
        assertFalse(progressShown());
        // Token login is the mode it opens in, its field empty and without an error
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.token_container).getVisibility());
        assertEquals("", tokenField(dialog).getText().toString());
        assertNoTokenError(dialog);
        // The Login button stays disabled while the token is empty, as before
        assertFalse(okButton(dialog).isEnabled());
    }

    @Test
    public void cancelButton_leavesWelcomeIdle() {
        AlertDialog dialog = open();
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        assertClosedAndIdle(dialog);
    }

    @Test
    public void back_leavesWelcomeIdle() {
        AlertDialog dialog = open();
        dialog.onBackPressed();
        assertClosedAndIdle(dialog);
    }

    @Test
    public void tapOutside_leavesWelcomeIdle() {
        AlertDialog dialog = open();
        MotionEvent outside = MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, -50, -50, 0);
        assertTrue(dialog.onTouchEvent(outside));
        outside.recycle();
        assertClosedAndIdle(dialog);
    }

    @Test
    public void turned_leavesWelcomeIdle_andCancelAfterwardsToo() {
        open();
        mController.recreate();
        idle();
        assertFalse(progressShown());
        AlertDialog dialog = (AlertDialog) fragment().getDialog();
        assertNotNull(dialog);
        assertNoTokenError(dialog);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        assertClosedAndIdle(dialog);
    }

    @Test
    public void restoredAfterProcessDeath_leavesWelcomeIdle() {
        open();
        Bundle state = new Bundle();
        mController.saveInstanceState(state).pause().stop().destroy();
        mController = Robolectric.buildActivity(GitLabLoginActivity.class).setup(state);
        idle();
        assertFalse(progressShown());
        AlertDialog dialog = (AlertDialog) fragment().getDialog();
        assertNotNull(dialog);
        assertNoTokenError(dialog);
        dialog.onBackPressed();
        assertClosedAndIdle(dialog);
    }

    @Test
    public void submittedToken_showsProgress() throws Exception {
        AlertDialog dialog = open();
        setServer(dialog, NO_SERVER);
        tokenField(dialog).setText(VALID_TOKEN);
        assertNoTokenError(dialog);
        // The app's HTTP client, as its onCreate makes it, for the token check
        java.lang.reflect.Method init = com.gl4a.ServiceFactory.class
                .getDeclaredMethod("initClient", android.content.Context.class);
        init.setAccessible(true);
        init.invoke(null, com.gl4a.Gl4Application.get());
        assertTrue(okButton(dialog).isEnabled());
        okButton(dialog).performClick();
        // As before: the welcome screen says "Authenticating…", the dialog shows its spinner
        assertTrue(progressShown());
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.progress_container).getVisibility());
    }

    @Test
    public void failedTokenCheck_saysWhy_andWelcomeIsIdle_untilSubmittedAgain()
            throws Exception {
        AlertDialog dialog = open();
        setServer(dialog, NO_SERVER);
        tokenField(dialog).setText(VALID_TOKEN);
        java.lang.reflect.Method init = com.gl4a.ServiceFactory.class
                .getDeclaredMethod("initClient", android.content.Context.class);
        init.setAccessible(true);
        init.invoke(null, com.gl4a.Gl4Application.get());
        okButton(dialog).performClick();
        assertTrue(progressShown());
        // Nothing listens there: the check fails
        finishExchange();
        // The dialog as before: open, its form back, the error on the token field, the
        // sign-in's custom headers dropped (#381)
        assertTrue(dialog.isShowing());
        assertEquals(View.GONE, dialog.findViewById(R.id.progress_container).getVisibility());
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.token_container).getVisibility());
        assertEquals(activity().getString(R.string.login_error_unreachable, "127.0.0.1"),
                String.valueOf(tokenWrapper(dialog).getError()));
        assertFalse(okButton(dialog).isEnabled());
        assertNull(sSignInServer);
        // Nothing is being checked: the welcome screen is idle
        assertFalse(progressShown());
        // Edited and submitted again: checked again
        tokenField(dialog).setText(VALID_TOKEN + "x");
        assertTrue(okButton(dialog).isEnabled());
        okButton(dialog).performClick();
        assertTrue(progressShown());
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.progress_container).getVisibility());
    }

    @Test
    public void startedOauth_showsProgress() {
        startOauth();
        // To the browser: the dialog is gone, the welcome screen waits as before
        assertNull(fragment());
        assertTrue(progressShown());
    }

    private void startOauth() {
        AlertDialog dialog = open();
        setServer(dialog, "https://gitlab.com");
        org.junit.Assume.assumeTrue(dialog.findViewById(R.id.oauth_button).isEnabled());
        ((android.widget.RadioGroup) dialog.findViewById(R.id.login_mode))
                .check(R.id.oauth_button);
        okButton(dialog).performClick();
        idle();
        assertTrue(progressShown());
    }

    private static Intent callback() {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(com.gl4a.BuildConfig.APPLICATION_ID
                + "://oauth?code=abc&state=not-this-sign-ins"));
    }

    /** Runs the code exchange's background work, then what it posts back. */
    private void finishExchange() {
        while (!mBackground.isEmpty()) {
            mBackground.remove(0).run();
        }
        idle();
    }

    private void assertExchangeFailedAsBefore() {
        // As before: the welcome screen back, with the screen's load error, the sign-in's
        // custom headers dropped (#381)
        assertFalse(progressShown());
        assertEquals(View.VISIBLE, activity().findViewById(R.id.error).getVisibility());
        assertEquals(View.GONE, activity().findViewById(R.id.content).getVisibility());
        assertNull(sSignInServer);
    }

    @Test
    public void backFromBrowserWithoutAnswer_goesIdle() {
        startOauth();
        // Off to the browser, and back without signing in
        mController.pause().stop();
        assertTrue(progressShown());
        mController.restart().start().resume();
        assertFalse(progressShown());
        // The sign-in itself is kept for an answer that comes later (#381)
        assertEquals("https://gitlab.com", sSignInServer);
    }

    @Test
    public void answerWhileAway_keepsProgressUntilItEnds_thenFailsAsBefore() {
        startOauth();
        mController.pause().stop();
        // The answer comes in while the screen is away, before it resumes
        mController.newIntent(callback());
        mController.restart().start().resume();
        assertTrue(progressShown());
        // Resuming again while the exchange runs doesn't stop it either
        mController.pause().resume();
        assertTrue(progressShown());
        finishExchange();
        assertExchangeFailedAsBefore();
    }

    @Test
    public void answerAfterProcessDeath_keepsProgressUntilItEnds_thenFailsAsBefore() {
        mController.pause().stop().destroy();
        mController = Robolectric.buildActivity(GitLabLoginActivity.class, callback()).setup();
        assertTrue(progressShown());
        mController.pause().resume();
        assertTrue(progressShown());
        finishExchange();
        assertExchangeFailedAsBefore();
    }

    @Test
    public void editedThenCleared_showsEmptyError() {
        AlertDialog dialog = open();
        tokenField(dialog).setText("g");
        assertEquals(activity().getString(R.string.credentials_error_invalid_token),
                String.valueOf(tokenWrapper(dialog).getError()));
        tokenField(dialog).setText("");
        assertEquals(activity().getString(R.string.credentials_error_empty),
                String.valueOf(tokenWrapper(dialog).getError()));
        assertFalse(okButton(dialog).isEnabled());
        assertFalse(progressShown());
    }

    @Test
    public void submitWithEmptyToken_showsEmptyErrorAndNoProgress() {
        AlertDialog dialog = open();
        // As a submit by other means than the (disabled) button would
        fragment().onClick(okButton(dialog));
        assertEquals(activity().getString(R.string.credentials_error_empty),
                String.valueOf(tokenWrapper(dialog).getError()));
        assertFalse(progressShown());
        assertTrue(dialog.isShowing());
    }

    @Test
    public void serverField_neverShowsAnError() {
        AlertDialog dialog = open();
        setServer(dialog, "");
        TextInputLayout url = dialog.findViewById(R.id.instance_url_wrapper);
        assertFalse(url.isErrorEnabled());
        assertNoTokenError(dialog);
    }
}
