package com.gl4a.utils;

import android.os.Bundle;

import androidx.annotation.Nullable;

import com.gl4a.Gl4Application;

/**
 * The account a screen was opened with: its key and its server (#378). Opening a link for
 * another server can make another account the active one while earlier screens are still
 * open; each screen's requests must keep going to its own server, as its own account.
 *
 * The services a request is made with are bound to the account active when they're made
 * (ServiceFactory), so each screen holds its account as the active one while it's shown:
 * when created, kept across a re-creation, and again when it's shown after another
 * account became active. A screen whose account was removed, or now is on another server,
 * closes instead of loading as someone else.
 */
public final class ScreenAccount {
    private static final String STATE_LOGIN = "screen_account_login";
    private static final String STATE_SERVER = "screen_account_server";

    /** What a screen does about the active account before it loads. */
    public enum Action {
        /** Its account is the active one, or it has none (signed out). */
        KEEP,
        /** Another account is active: its own is made the active one again. */
        SWITCH,
        /** Its account was removed, or the key now is on another server: it closes. */
        CLOSE
    }

    /** A screen that keeps its account (BaseActivity). */
    public interface Holder {
        /** The account the screen's requests are made as; {@link AccountScope#NONE} if gone. */
        @Nullable
        String screenLogin();
    }

    /**
     * The account of the screen {@code context} belongs to, for what's shown or asked for on
     * it (#378); the active one where the context is no such screen's.
     */
    @Nullable
    public static String loginOf(@Nullable android.content.Context context) {
        while (context != null) {
            if (context instanceof Holder) return ((Holder) context).screenLogin();
            if (!(context instanceof android.content.ContextWrapper)) break;
            android.content.Context base =
                    ((android.content.ContextWrapper) context).getBaseContext();
            if (base == context) break;
            context = base;
        }
        return Gl4Application.get().getAuthLogin();
    }

    /**
     * THE server of a screen's account (#378), for every address built on it: a request, a
     * download, a picture, a browser link, a bookmark. The rule, the same everywhere:
     * <ul>
     * <li>a screen's account: that account's own server, whichever is active;</li>
     * <li>a screen whose account is gone ({@link AccountScope#NONE}): none (null), so nothing
     * is built or sent on another account's server while it closes;</li>
     * <li>no account (no screen's, or signed out): the active one's, where the app is.</li>
     * </ul>
     */
    @Nullable
    public static String serverFor(@Nullable String login) {
        if (AccountScope.isNone(login)) return null;
        return login != null ? com.gl4a.ServiceFactory.serverOf(login)
                : Gl4Application.get().getInstanceUrl();
    }

    /**
     * {@link #serverFor} the screen {@code context} belongs to; for a context that's no
     * screen's, the active account's. Null for a screen whose account is gone.
     */
    @Nullable
    public static String serverOf(@Nullable android.content.Context context) {
        return serverFor(loginOf(context));
    }

    /**
     * Nothing made on the main thread for the rest of this step (a screen's start whose
     * account is gone, its subclass's part included) is sent, nor what it schedules (#378).
     * Only this step: the reset runs first after it, before the next drawing or another
     * window's work (split screen), which must not be refused.
     */
    public static void sendNothingForThisStep() {
        AccountScope.set(AccountScope.NONE);
        new android.os.Handler(android.os.Looper.getMainLooper())
                .postAtFrontOfQueue(AccountScope::clear);
    }

    @Nullable
    private String mLogin;
    @Nullable
    private String mServer;

    private ScreenAccount(@Nullable String login, @Nullable String server) {
        mLogin = login;
        mServer = server;
    }

    /**
     * The screen's account: the one it had before it was re-created (rotation, or after the
     * system closed it in the background), else the active one, which a new screen is
     * opened with.
     */
    public static ScreenAccount of(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_LOGIN)) {
            return new ScreenAccount(savedInstanceState.getString(STATE_LOGIN),
                    savedInstanceState.getString(STATE_SERVER));
        }
        ScreenAccount account = new ScreenAccount(null, null);
        account.adoptActive();
        return account;
    }

    /** Kept for a re-creation of the screen. */
    public void save(Bundle outState) {
        outState.putString(STATE_LOGIN, mLogin);
        outState.putString(STATE_SERVER, mServer);
    }

    /** The screen now belongs to the active account: the home screen's own account switch. */
    public void adoptActive() {
        Gl4Application app = Gl4Application.get();
        mLogin = app.getAuthLogin();
        // Its own setting, never the sign-in screen's (#378)
        mServer = mLogin != null ? app.getInstanceUrlForLogin(mLogin) : null;
    }

    /** The screen's account key, or null when it was opened signed out. */
    @Nullable
    public String login() {
        return mLogin;
    }

    /**
     * Makes the screen's account the active one again if another one became active meanwhile.
     * Returns false when the screen can't keep its account and should close.
     */
    public boolean hold() {
        Gl4Application app = Gl4Application.get();
        String serverNow = mLogin != null && app.getAllLogins().contains(mLogin)
                ? app.getInstanceUrlForLogin(mLogin) : null;
        switch (decide(mLogin, mServer, app.getAuthLogin(), serverNow)) {
            case SWITCH:
                app.setActiveLogin(mLogin);
                return true;
            case CLOSE:
                return false;
            default:
                return true;
        }
    }

    /**
     * What a screen opened as {@code screenLogin} on {@code screenServer} does, with
     * {@code activeLogin} active, and its account now on {@code serverNow} (null when it was
     * removed).
     */
    static Action decide(@Nullable String screenLogin, @Nullable String screenServer,
            @Nullable String activeLogin, @Nullable String serverNow) {
        if (screenLogin == null) return Action.KEEP;
        if (serverNow == null) return Action.CLOSE;
        if (screenServer != null && !sameServer(screenServer, serverNow)) return Action.CLOSE;
        return screenLogin.equals(activeLogin) ? Action.KEEP : Action.SWITCH;
    }

    private static boolean sameServer(String a, String b) {
        return trimSlashes(a).equalsIgnoreCase(trimSlashes(b));
    }

    private static String trimSlashes(String url) {
        String s = url.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }
}
