package com.gl4a;

import android.app.Application;
import android.content.SharedPreferences;
import android.content.SharedPreferences.OnSharedPreferenceChangeListener;
import android.content.res.Configuration;
import android.os.Build;

import com.gl4a.fragment.SettingsFragment;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.utils.StringUtils;
import com.gl4a.worker.NotificationsWorker;
import com.tspoon.traceur.Traceur;

import org.ocpsoft.prettytime.PrettyTime;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;

public class Gl4Application extends Application implements
        androidx.work.Configuration.Provider,
        OnSharedPreferenceChangeListener {

    public static final String LOG_TAG = "Gl4a";
    public static final String DEFAULT_INSTANCE = "https://gitlab.com";

    private static Gl4Application sInstance;
    private PrettyTime mPt;
    private com.gl4a.utils.SecureTokenStore mTokenStore;

    private static final int THEME_DARK = 0;
    private static final int THEME_LIGHT = 1;
    private static final int THEME_SYSTEM = 2;

    // Pre-GitLab-port name, still the live file on upgrading installs. migrateLegacyPrefsIfNeeded()
    // moves everything into SettingsFragment.PREF_NAME ("Gl4a-pref") on first launch post-upgrade.
    private static final String LEGACY_PREF_NAME = "Gh4a-pref";
    private static final String KEY_VERSION = "version";
    private static final String KEY_ACTIVE_LOGIN = "active_login";
    private static final String KEY_ALL_LOGINS = "logins";
    private static final String KEY_PREFIX_USER_ID = "user_id_";

    public static final String TOKEN_TYPE_PAT = "pat";
    public static final String TOKEN_TYPE_OAUTH = "oauth";
    private static final String KEY_INSTANCE_URL = "instance_url";
    private static final String KEY_PREFIX_INSTANCE_URL = "instance_url_";
    private static final String KEY_PREFIX_AVATAR_URL   = "avatar_url_";
    private static final String KEY_PREFIX_NAME         = "name_";
    // The GitLab username of an account whose key isn't its username (#318)
    private static final String KEY_PREFIX_USERNAME     = "username_";
    // Whether GitLab says the account is an instance admin, from its "who am I" answer (#378)
    private static final String KEY_PREFIX_IS_ADMIN     = "is_admin_";
    // What GitLab refused this account for its access, not asked again until it signs in
    // again (#378)
    private static final String KEY_PREFIX_REFUSED      = "refused_";

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;

        migrateLegacyPrefsIfNeeded();

        SharedPreferences prefs = getPrefs();
        int prefsVersion = prefs.getInt(KEY_VERSION, 0);
        if (prefsVersion < 1) {
            prefs.edit().putInt(KEY_VERSION, 1).apply();
        }

        mTokenStore = new com.gl4a.utils.SecureTokenStore(this);
        for (String login : getAllLogins()) {
            mTokenStore.migrateIfNeeded(prefs, login);
        }

        prefs.registerOnSharedPreferenceChangeListener(this);
        updateTheme(prefs);
        if (BuildConfig.DEBUG) Traceur.enableLogging();

        mPt = new PrettyTime();
        com.gl4a.utils.DebugLogger.get().init(this);
        ServiceFactory.initClient(this);
        // Pre-warm account avatars from disk so the account-switcher drawer shows
        // real avatars immediately on the next app start instead of initials fallback.
        // Directly: it only queues the work on the thread that reads saved pictures, so it runs
        // before any of them is read (#378)
        com.gl4a.utils.AvatarHandler.prewarmFromDisk(this);
        // Write XML defaultValue="true" for the notifications toggle to SharedPreferences on
        // first run so updateNotificationWorker() sees the correct default without the user
        // having to open Settings first.
        androidx.preference.PreferenceManager.setDefaultValues(this, R.xml.settings, false);
        // Notifications default to enabled, so SettingsFragment's toggle listener — the only
        // other caller of createNotificationChannels() — never fires for users who don't
        // manually touch the switch. Without this, the worker posts to a channel that was
        // never registered and Android silently drops every notification (no crash, no log).
        NotificationsWorker.createNotificationChannels(this);
        // In Recent runs, so a stop by Android shows as the app starting again (#325)
        if (prefs.getBoolean(SettingsFragment.KEY_NOTIFICATIONS, false)) {
            NotificationsWorker.noteAppStart(this);
        }
        // While the app runs, a network change checks again after a missed server (#325)
        com.gl4a.worker.NetworkTriggers.watchWhileRunning(this);
        updateNotificationWorker(prefs);

        // Work RxJava schedules takes along the account it was started as, so its later steps
        // and pages are made as that account, whichever is active by then (#378)
        // Read without the preferences for every task scheduled (N4): kept as it's set
        mActiveLogin = getAuthLogin();
        com.gl4a.utils.AccountScope.setActive(() -> mActiveLogin);
        io.reactivex.plugins.RxJavaPlugins.setScheduleHandler(com.gl4a.utils.AccountScope::wrap);

        // RxJava 2: swallow UndeliverableException (error arrives after subscriber is disposed,
        // e.g. user navigated away while a network call was in flight). Re-throw real crashes.
        io.reactivex.plugins.RxJavaPlugins.setErrorHandler(error -> {
            if (error instanceof io.reactivex.exceptions.UndeliverableException) return;
            if (error instanceof InterruptedException) return;
            Thread currentThread = Thread.currentThread();
            Thread.UncaughtExceptionHandler handler = currentThread.getUncaughtExceptionHandler();
            if (handler != null) handler.uncaughtException(currentThread, error);
        });
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // The phone runs low on memory: kept video thumbnails are let go (#378)
        com.gl4a.utils.VideoFrames.trimMemory(level);
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        com.gl4a.utils.VideoFrames.trimMemory(TRIM_MEMORY_COMPLETE);
    }

    private void updateNotificationWorker(SharedPreferences prefs) {
        updateNotificationWorker(prefs, false);
    }

    /** @param newInterval the interval was changed, so a registered check takes it (#277) */
    private void updateNotificationWorker(SharedPreferences prefs, boolean newInterval) {
        if (isAuthorized() && prefs.getBoolean(SettingsFragment.KEY_NOTIFICATIONS, false)) {
            int intervalMinutes = prefs.getInt(SettingsFragment.KEY_NOTIFICATION_INTERVAL, 15);
            NotificationsWorker.schedule(this, intervalMinutes, newInterval);
        } else {
            NotificationsWorker.cancel(this);
        }
    }

    private void updateTheme(SharedPreferences prefs) {
        int theme = prefs.getInt(SettingsFragment.KEY_THEME,
                getResources().getInteger(R.integer.default_theme));
        int nightMode;
        switch (theme) {
            case THEME_DARK: nightMode = AppCompatDelegate.MODE_NIGHT_YES; break;
            case THEME_SYSTEM: nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM; break;
            default: nightMode = AppCompatDelegate.MODE_NIGHT_NO; break;
        }
        AppCompatDelegate.setDefaultNightMode(nightMode);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            mPt = new PrettyTime(newConfig.getLocales().get(0));
        } else {
            mPt = new PrettyTime(newConfig.locale);
        }
    }

    public PrettyTime getPrettyTimeInstance() { return mPt; }

    // --- Instance URL management ---

    /**
     * The active account's server: its own setting (#378); with no account, where the app
     * starts ({@link #getSignInInstanceUrl}). Nothing else changes it: a server typed at
     * sign-in is kept with its token check, not in a setting shared with the active account.
     */
    public String getInstanceUrl() {
        String login = getAuthLogin();
        if (login == null) return getSignInInstanceUrl();
        return getInstanceUrlForLogin(login);
    }

    /**
     * The server last signed in to (or that of an install from before each account had its
     * own): where the app starts when it has no account (#378).
     */
    public String getSignInInstanceUrl() {
        return com.gl4a.utils.InstanceUrls.orDefault(
                getPrefs().getString(KEY_INSTANCE_URL, DEFAULT_INSTANCE));
    }

    public String getApiBaseUrl() {
        return getInstanceUrl() + "/api/v4/";
    }

    // --- Auth ---

    public void setActiveLogin(String login) {
        Set<String> all = getPrefs().getStringSet(KEY_ALL_LOGINS, new HashSet<>());
        if (all.contains(login)) {
            // Only the account: its server is its own setting (getInstanceUrl). Writing it to the
            // shared setting too changed the server a sign-in in the other window of a split
            // screen was being checked against (#378)
            getPrefs().edit()
                    .putString(KEY_ACTIVE_LOGIN, login)
                    .apply();
            mActiveLogin = login;
            ServiceFactory.invalidateCache();
        }
    }

    /**
     * The active account, as last set, for the account every scheduled task takes along when
     * it was started as none in particular (AccountScope): read for each task, so not from the
     * preferences (#378).
     */
    private volatile String mActiveLogin;

    public String getAuthLogin() {
        return getPrefs().getString(KEY_ACTIVE_LOGIN, null);
    }

    /**
     * The account keys for the account list, ordered by user id as before, then by key. Keyed
     * by user id, accounts with the same id on two servers became one, as ids are per server
     * (#374): read each one's user id, name and picture by its key.
     */
    public java.util.List<String> getAccounts() {
        java.util.Map<String, Long> userIds = new java.util.HashMap<>();
        for (String login : getAllLogins()) {
            userIds.put(login, getPrefs().getLong(KEY_PREFIX_USER_ID + login, -1));
        }
        return com.gl4a.utils.AccountKeys.ordered(userIds);
    }

    public String getAuthToken() {
        String login = getAuthLogin();
        return login != null ? mTokenStore.getToken(login) : null;
    }

    /**
     * Adds the account on {@code instanceUrl} and makes it the active one with its server.
     * Signing in with OAuth names gitlab.com here, so the server field isn't changed while the
     * browser is open, which would send the active account's requests elsewhere (#70).
     */
    public String addAccount(GitLabUser user, String token, String tokenType,
            String instanceUrl) {
        SharedPreferences prefs = getPrefs();
        String login = com.gl4a.utils.Accounts.keyFor(user.login(), instanceUrl);
        Set<String> logins = StringUtils.getEditableStringSetFromPrefs(prefs, KEY_ALL_LOGINS);
        // Already added: it now uses this sign-in, and the home screen says so (#317)
        sReplacedAccount = logins.contains(login) ? login : null;
        logins.add(login);
        // This account's per-account server slot
        String currentUrl = instanceUrl;
        mTokenStore.putToken(login, token, tokenType);
        prefs.edit()
                .putString(KEY_INSTANCE_URL, currentUrl)
                .putString(KEY_ACTIVE_LOGIN, login)
                .putStringSet(KEY_ALL_LOGINS, logins)
                .putLong(KEY_PREFIX_USER_ID + login, user.id())
                .putString(KEY_PREFIX_INSTANCE_URL + login, currentUrl)
                .putString(KEY_PREFIX_AVATAR_URL + login, user.avatarUrl())
                .putString(KEY_PREFIX_NAME + login, user.name())
                .putString(KEY_PREFIX_USERNAME + login, user.login())
                .putBoolean(KEY_PREFIX_IS_ADMIN + login, user.isAdmin)
                // Signed in again, maybe with other access: what was refused is asked again
                .remove(KEY_PREFIX_REFUSED + login)
                .apply();
        mActiveLogin = login;
        // Its logos kept again, if it was removed earlier this run (#378)
        com.gl4a.utils.AvatarHandler.allowAccountPictures(this, login);
        // Ensure notifications are enabled by default for every new login.
        // setDefaultValues() writes the XML default only if the key is absent.
        if (!prefs.contains(SettingsFragment.KEY_NOTIFICATIONS)) {
            prefs.edit().putBoolean(SettingsFragment.KEY_NOTIFICATIONS, true).apply();
        }
        ServiceFactory.invalidateCache();
        updateNotificationWorker(prefs);
        return login;
    }

    /** Backwards-compat overload — defaults to PAT (most common). */
    /**
     * A token signed in with on the sign-in screen, as an account of {@code checkedServer}, the
     * server the token was checked against (#378): not the shared setting, which another
     * window may have changed meanwhile.
     */
    public String addAccount(GitLabUser user, String token, String checkedServer) {
        return addAccount(user, token, TOKEN_TYPE_PAT, checkedServer);
    }

    // An account that was already added and signed in again, until the home screen says so
    private static volatile String sReplacedAccount;

    /**
     * The account a sign-in just replaced the token of, once: an account signed in again with
     * a token or in the browser (#317). Null if the last sign-in added a new account.
     */
    @androidx.annotation.Nullable
    public static String takeReplacedAccount() {
        String login = sReplacedAccount;
        sReplacedAccount = null;
        return login;
    }

    /**
     * The account's GitLab username (its key, for accounts added before #318). Ask
     * {@link com.gl4a.utils.Accounts} instead: it answers both "which account" and "is this me".
     */
    public String getUsernameForLogin(String login) {
        if (login == null) return null;
        return getPrefs().getString(KEY_PREFIX_USERNAME + login, login);
    }


    public String getAuthTokenType() {
        String login = getAuthLogin();
        if (login == null) return TOKEN_TYPE_PAT;
        String type = mTokenStore.getTokenType(login);
        // If no type stored, sniff: OAuth2 tokens are longer (40+ chars), PATs have glpat- prefix
        if (type == null) {
            String token = mTokenStore.getToken(login);
            type = (token != null && (token.startsWith("glpat-") || token.startsWith("glgat-")
                    || token.startsWith("gldt-") || token.startsWith("glsoat-")))
                    ? TOKEN_TYPE_PAT : TOKEN_TYPE_OAUTH;
        }
        return type;
    }

    public GitLabUser getCurrentAccountInfoForAvatar() {
        String login = getAuthLogin();
        if (login != null) {
            long userId = getPrefs().getLong(KEY_PREFIX_USER_ID + login, -1);
            if (userId >= 0) {
                // The GitLab user: its username, not the account's key (#318)
                return GitLabUser.create(getUsernameForLogin(login), userId);
            }
        }
        return null;
    }

    /**
     * An account's own GitLab user, as its server answered, kept under the account's key
     * (#318): the account asked for, not whichever is active when the answer arrives, and
     * nothing for an account no longer added (#374). Its picture and name are kept with it, as
     * when signing in.
     */
    public void setAccountInfo(String login, GitLabUser user) {
        if (login == null || user == null || !getAllLogins().contains(login)) return;
        getPrefs().edit()
                .putLong(KEY_PREFIX_USER_ID + login, user.id())
                // As GitLab says it in the same answer: no request of its own (#378)
                .putBoolean(KEY_PREFIX_IS_ADMIN + login, user.isAdmin)
                .apply();
        updateStoredAvatarUrl(login, user.avatarUrl());
        updateStoredName(login, user.name());
    }

    /**
     * Whether GitLab said {@code login} is an instance admin, in its last "who am I" answer;
     * null when the app hasn't had one since this was kept (#378).
     */
    @androidx.annotation.Nullable
    public Boolean isAdmin(String login) {
        if (login == null || !getPrefs().contains(KEY_PREFIX_IS_ADMIN + login)) return null;
        return getPrefs().getBoolean(KEY_PREFIX_IS_ADMIN + login, false);
    }

    /** Whether GitLab refused {@code what} to {@code login} since it last signed in (#378). */
    public boolean isRefused(String login, String what) {
        return login != null && getPrefs().getStringSet(KEY_PREFIX_REFUSED + login,
                java.util.Collections.emptySet()).contains(what);
    }

    /** {@code what} was refused to {@code login}: not asked again until it signs in (#378). */
    public void rememberRefused(String login, String what) {
        if (login == null || !getAllLogins().contains(login)) return;
        Set<String> refused = new HashSet<>(getPrefs().getStringSet(KEY_PREFIX_REFUSED + login,
                java.util.Collections.emptySet()));
        if (refused.add(what)) {
            getPrefs().edit().putStringSet(KEY_PREFIX_REFUSED + login, refused).apply();
        }
    }

    public void logout() {
        String login = getAuthLogin();
        if (login == null) return;
        Set<String> logins = StringUtils.getEditableStringSetFromPrefs(getPrefs(), KEY_ALL_LOGINS);
        logins.remove(login);
        // An OAuth sign-in is also revoked on GitLab, so its tokens stop working there (#70)
        if (TOKEN_TYPE_OAUTH.equals(mTokenStore.getTokenType(login))
                && mTokenStore.getRefreshToken(login) != null) {
            com.gl4a.utils.AccountAuth.revokeInBackground(getInstanceUrlForLogin(login),
                    mTokenStore.getToken(login), mTokenStore.getRefreshToken(login));
        }
        mTokenStore.removeToken(login);
        // Its participating notifications go with it (#280)
        com.gl4a.utils.ParticipatingInbox.get(this).deleteAccount(login);
        // ...and the git authors' accounts it learnt (#322)
        com.gl4a.utils.GitAuthorLinks.deleteAccount(login);
        // ...and the logos kept for it, which can be private to it (#378)
        com.gl4a.utils.AvatarHandler.deleteAccountPictures(this, login);
        // ...and the pictures and files kept for comments and pages, which can be its private
        // ones (#378)
        ServiceFactory.clearImageCache();
        String next = logins.size() > 0 ? logins.iterator().next() : null;
        getPrefs().edit()
                .putString(KEY_ACTIVE_LOGIN, null)
                .putStringSet(KEY_ALL_LOGINS, logins)
                .remove(KEY_PREFIX_USER_ID + login)
                .remove(KEY_PREFIX_USERNAME + login)
                .remove(KEY_PREFIX_IS_ADMIN + login)
                .remove(KEY_PREFIX_REFUSED + login)
                .apply();
        mActiveLogin = null;
        // The next account the way the account switcher makes it active, with its own server:
        // it kept the removed account's, and its token went there and was rejected (#314)
        if (next != null) {
            setActiveLogin(next);
        }
        ServiceFactory.invalidateCache();
        NotificationsWorker.cancel(this);
    }


    private SharedPreferences getPrefs() {
        return getSharedPreferences(SettingsFragment.PREF_NAME, MODE_PRIVATE);
    }

    /**
     * One-time migration for installs upgrading from a version that used the old
     * "Gh4a-pref" file name. Copies every entry into the current file and clears the
     * legacy one — leaving it in place with its contents intact would re-orphan a
     * plaintext copy of the access token that SecureTokenStore's migration (below)
     * is specifically meant to get rid of.
     */
    private void migrateLegacyPrefsIfNeeded() {
        SharedPreferences newPrefs = getPrefs();
        if (newPrefs.contains(KEY_VERSION)) return;
        SharedPreferences legacyPrefs = getSharedPreferences(LEGACY_PREF_NAME, MODE_PRIVATE);
        Map<String, ?> all = legacyPrefs.getAll();
        if (all.isEmpty()) return;
        SharedPreferences.Editor editor = newPrefs.edit();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof String) {
                editor.putString(key, (String) value);
            } else if (value instanceof Boolean) {
                editor.putBoolean(key, (Boolean) value);
            } else if (value instanceof Integer) {
                editor.putInt(key, (Integer) value);
            } else if (value instanceof Long) {
                editor.putLong(key, (Long) value);
            } else if (value instanceof Float) {
                editor.putFloat(key, (Float) value);
            } else if (value instanceof Set) {
                //noinspection unchecked
                editor.putStringSet(key, (Set<String>) value);
            }
        }
        editor.apply();
        legacyPrefs.edit().clear().apply();
    }

    // --- Per-account helpers used by NotificationsWorker ---

    public java.util.Set<String> getAllLogins() {
        return new java.util.HashSet<>(getPrefs().getStringSet(KEY_ALL_LOGINS, new java.util.HashSet<>()));
    }

    public String getTokenForLogin(String login) {
        return mTokenStore.getToken(login);
    }

    /** The refresh token of an account signed in with OAuth (#70), else null. */
    public String getRefreshTokenForLogin(String login) {
        return mTokenStore.getRefreshToken(login);
    }

    /** When an OAuth account's access token runs out, in milliseconds; 0 if unknown. */
    public long getTokenExpiresAtForLogin(String login) {
        return mTokenStore.getExpiresAt(login);
    }

    /** Keeps an OAuth account's new tokens, after sign-in or a refresh (#70). */
    public void putOAuthTokens(String login, String accessToken, String refreshToken,
            long expiresAt) {
        mTokenStore.putOAuthTokens(login, accessToken, TOKEN_TYPE_OAUTH, refreshToken,
                expiresAt);
    }

    public String getTokenTypeForLogin(String login) {
        if (login == null) return TOKEN_TYPE_PAT;
        String type = mTokenStore.getTokenType(login);
        if (type == null) {
            String token = mTokenStore.getToken(login);
            type = (token != null && (token.startsWith("glpat-") || token.startsWith("glgat-")
                    || token.startsWith("gldt-") || token.startsWith("glsoat-")))
                    ? TOKEN_TYPE_PAT : TOKEN_TYPE_OAUTH;
        }
        return type;
    }

    /** {@code login}'s server, from its own setting (#378). */
    public String getInstanceUrlForLogin(String login) {
        if (login == null) return DEFAULT_INSTANCE;
        return com.gl4a.utils.InstanceUrls.forAccount(
                getPrefs().getString(KEY_PREFIX_INSTANCE_URL + login, null),
                getPrefs().getString(KEY_INSTANCE_URL, DEFAULT_INSTANCE));
    }

    public String getAvatarUrlForLogin(String login) {
        if (login == null) return null;
        return getPrefs().getString(KEY_PREFIX_AVATAR_URL + login, null);
    }

    /**
     * Returns every logged-in login whose own instance URL host matches {@code host}
     * (case-insensitive) — used to route a tapped link to the right account regardless
     * of which account is currently active, since a self-hosted URL only opens in-app
     * when it matches the active account's instance (see LinkParser).
     */
    public java.util.List<String> getLoginsForInstanceHost(String host) {
        java.util.List<String> matches = new java.util.ArrayList<>();
        if (host == null) return matches;
        for (String login : getAllLogins()) {
            String loginHost = android.net.Uri.parse(getInstanceUrlForLogin(login)).getHost();
            if (host.equalsIgnoreCase(loginHost)) {
                matches.add(login);
            }
        }
        return matches;
    }

    public long getUserIdForLogin(String login) {
        if (login == null) return 0L;
        return getPrefs().getLong(KEY_PREFIX_USER_ID + login, 0L);
    }

    public void updateStoredAvatarUrl(String login, String url) {
        if (login == null || url == null) return;
        String existing = getPrefs().getString(KEY_PREFIX_AVATAR_URL + login, null);
        if (!url.equals(existing)) {
            getPrefs().edit().putString(KEY_PREFIX_AVATAR_URL + login, url).apply();
        }
    }

    /** Display name (distinct from login/username) for an account, or null if never stored. */
    public String getNameForLogin(String login) {
        if (login == null) return null;
        return getPrefs().getString(KEY_PREFIX_NAME + login, null);
    }

    public void updateStoredName(String login, String name) {
        if (login == null || name == null) return;
        String existing = getPrefs().getString(KEY_PREFIX_NAME + login, null);
        if (!name.equals(existing)) {
            getPrefs().edit().putString(KEY_PREFIX_NAME + login, name).apply();
        }
    }

    public static Gl4Application get() { return sInstance; }

    public boolean isAuthorized() {
        return getAuthLogin() != null && getAuthToken() != null;
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (key == null) return;
        if (key.equals(SettingsFragment.KEY_THEME)) {
            updateTheme(prefs);
        } else if (key.equals(KEY_ACTIVE_LOGIN)
                || key.equals(SettingsFragment.KEY_NOTIFICATIONS)
                || key.equals(SettingsFragment.KEY_NOTIFICATION_INTERVAL)) {
            updateNotificationWorker(prefs,
                    key.equals(SettingsFragment.KEY_NOTIFICATION_INTERVAL));
        }
    }

    @NonNull
    @Override
    public androidx.work.Configuration getWorkManagerConfiguration() {
        return new androidx.work.Configuration.Builder().build();
    }
}
