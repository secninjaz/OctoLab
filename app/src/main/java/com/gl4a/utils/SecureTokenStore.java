package com.gl4a.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Map;

/**
 * Keystore-backed encrypted storage for GitLab access tokens. Kept in its own
 * SharedPreferences file, separate from the rest of the app's settings, so it can be
 * excluded from Android Auto Backup / device transfer (see data_extraction_rules.xml)
 * without losing theme/account-list prefs on restore.
 */
public class SecureTokenStore {

    private static final String FILE_NAME = "Gl4a-secure-pref";
    // This class's own original name, used by every build before the Gh4a->Gl4a naming
    // cleanup — including test builds already installed and logged into during that
    // cleanup's own testing cycle. Not just a hypothetical "pre-release" name.
    private static final String LEGACY_FILE_NAME = "Gh4a-secure-pref";
    private static final String KEY_PREFIX_TOKEN = "token_";
    private static final String KEY_PREFIX_TOKEN_TYPE = "token_type_";
    // Signed in with OAuth (#70): the token that gets a new access token, and when the
    // current one runs out (milliseconds)
    private static final String KEY_PREFIX_REFRESH_TOKEN = "refresh_token_";
    private static final String KEY_PREFIX_EXPIRES_AT = "token_expires_at_";
    // An account's custom headers (#381), secrets like its token, as CustomHeaders' text
    private static final String KEY_PREFIX_CUSTOM_HEADERS = "custom_headers_";
    // The server they're for (InstanceUrls.serverKey: scheme, host, port and path), so an
    // account signed in again on the same host at another port or path doesn't take them
    // there; given again when it's back on that exact server
    private static final String KEY_PREFIX_CUSTOM_HEADERS_SERVER = "custom_headers_server_";
    // The ones entered for a sign-in under way, and the server they're for: an OAuth sign-in
    // goes through the browser, which may outlive the app's process
    private static final String KEY_SIGN_IN_HEADERS = "sign_in_custom_headers";
    private static final String KEY_SIGN_IN_HEADERS_SERVER = "sign_in_custom_headers_server";

    private final SharedPreferences mPrefs;

    /** A store on {@code prefs} as they are, for tests. */
    @androidx.annotation.VisibleForTesting
    SecureTokenStore(SharedPreferences prefs) {
        mPrefs = prefs;
    }

    public SecureTokenStore(Context context) {
        SharedPreferences prefs;
        MasterKey masterKey = null;
        try {
            masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            prefs = EncryptedSharedPreferences.create(
                    context,
                    FILE_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (GeneralSecurityException | IOException e) {
            // Keystore unavailable (corrupted keystore, OEM bug) — fall back to a plain
            // file rather than crashing on every launch. Still isolated from the main
            // prefs file and excluded from backup either way.
            prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE);
        }
        mPrefs = prefs;
        migrateLegacyFileIfNeeded(context, masterKey);
    }

    /**
     * One-time migration for installs upgrading from before this class was renamed
     * from Gh4a-secure-pref to Gl4a-secure-pref. Opens the old file with the same
     * Keystore master key (a MasterKey isn't tied to one specific file) and moves
     * every entry across.
     */
    private void migrateLegacyFileIfNeeded(Context context, MasterKey masterKey) {
        if (masterKey == null || !mPrefs.getAll().isEmpty()) return;
        // Check for legacy data with a plain (unencrypted) read first. Opening a file via
        // EncryptedSharedPreferences.create() always generates and persists a Tink keyset
        // as a side effect, even for a file name that doesn't otherwise exist — without this
        // check, every fresh install (which never had a Gh4a-secure-pref file at all) would
        // still end up with an empty one, plus a Keystore key it will never use.
        if (context.getSharedPreferences(LEGACY_FILE_NAME, Context.MODE_PRIVATE)
                .getAll().isEmpty()) {
            return;
        }
        try {
            SharedPreferences legacyPrefs = EncryptedSharedPreferences.create(
                    context,
                    LEGACY_FILE_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
            Map<String, ?> all = legacyPrefs.getAll();
            if (all.isEmpty()) return;
            SharedPreferences.Editor editor = mPrefs.edit();
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                if (entry.getValue() instanceof String) {
                    editor.putString(entry.getKey(), (String) entry.getValue());
                }
            }
            editor.apply();
            legacyPrefs.edit().clear().apply();
        } catch (GeneralSecurityException | IOException e) {
            // Legacy file inaccessible/corrupt — nothing to migrate; user re-logs in.
        }
    }

    public String getToken(String login) {
        return login != null ? mPrefs.getString(KEY_PREFIX_TOKEN + login, null) : null;
    }

    public String getTokenType(String login) {
        return login != null ? mPrefs.getString(KEY_PREFIX_TOKEN_TYPE + login, null) : null;
    }

    public void putToken(String login, String token, String tokenType) {
        mPrefs.edit()
                .putString(KEY_PREFIX_TOKEN + login, token)
                .putString(KEY_PREFIX_TOKEN_TYPE + login, tokenType)
                .apply();
    }

    public void removeToken(String login) {
        mPrefs.edit()
                .remove(KEY_PREFIX_TOKEN + login)
                .remove(KEY_PREFIX_TOKEN_TYPE + login)
                .remove(KEY_PREFIX_REFRESH_TOKEN + login)
                .remove(KEY_PREFIX_EXPIRES_AT + login)
                // Its custom headers go with it (#381)
                .remove(KEY_PREFIX_CUSTOM_HEADERS + login)
                .remove(KEY_PREFIX_CUSTOM_HEADERS_SERVER + login)
                .apply();
    }

    /**
     * {@code login}'s custom headers (#381) on {@code server}, the account's server: none if
     * it has none, or they're for another server (another scheme, port or path of the same
     * host included). Ones kept before they had a server are taken to be for this one, the
     * account's, and kept so ({@link #bindCustomHeaders}).
     */
    public CustomHeaders getCustomHeaders(String login, String server) {
        if (login == null) return CustomHeaders.EMPTY;
        String stored = mPrefs.getString(KEY_PREFIX_CUSTOM_HEADERS + login, null);
        if (stored == null) return CustomHeaders.EMPTY;
        String forServer = mPrefs.getString(KEY_PREFIX_CUSTOM_HEADERS_SERVER + login, null);
        String key = InstanceUrls.serverKey(server);
        if (forServer == null) {
            if (key == null) return CustomHeaders.EMPTY;
            mPrefs.edit().putString(KEY_PREFIX_CUSTOM_HEADERS_SERVER + login, key).apply();
        } else if (!forServer.equals(key)) {
            return CustomHeaders.EMPTY;
        }
        return CustomHeaders.fromStored(stored);
    }

    /**
     * Keeps {@code login}'s custom headers for {@code server}, applied as the token; none
     * removes them (#381).
     */
    public void putCustomHeaders(String login, String server, CustomHeaders headers) {
        SharedPreferences.Editor editor = mPrefs.edit();
        String key = InstanceUrls.serverKey(server);
        if (headers == null || headers.isEmpty() || key == null) {
            editor.remove(KEY_PREFIX_CUSTOM_HEADERS + login)
                    .remove(KEY_PREFIX_CUSTOM_HEADERS_SERVER + login);
        } else {
            editor.putString(KEY_PREFIX_CUSTOM_HEADERS + login, headers.toText())
                    .putString(KEY_PREFIX_CUSTOM_HEADERS_SERVER + login, key);
        }
        editor.apply();
    }

    /**
     * After an update (#381): {@code login}'s custom headers kept before they had a server
     * are for {@code server}, the one the account has been using with them, and only for it.
     * Nothing changes for headers that already have one, or none.
     */
    public void bindCustomHeaders(String login, String server) {
        if (login == null || !mPrefs.contains(KEY_PREFIX_CUSTOM_HEADERS + login)
                || mPrefs.contains(KEY_PREFIX_CUSTOM_HEADERS_SERVER + login)) {
            return;
        }
        String key = InstanceUrls.serverKey(server);
        if (key != null) {
            mPrefs.edit().putString(KEY_PREFIX_CUSTOM_HEADERS_SERVER + login, key).apply();
        }
    }

    /**
     * A sign-in on {@code server} made {@code login}'s account (#381): the custom headers
     * entered for it become the account's, for that server; when none were entered, the
     * account keeps the ones it has, given only on the exact server they're for. The
     * sign-in's are forgotten either way.
     */
    public void adoptSignInHeaders(String login, String server) {
        CustomHeaders entered = getSignInHeaders(server);
        if (!entered.isEmpty()) putCustomHeaders(login, server, entered);
        putSignInHeaders(null, null);
    }

    /**
     * The custom headers entered for the sign-in under way, for {@code server} only (#381);
     * none for another server, or when none were entered.
     */
    public CustomHeaders getSignInHeaders(String server) {
        String forServer = mPrefs.getString(KEY_SIGN_IN_HEADERS_SERVER, null);
        if (server == null || !server.equals(forServer)) return CustomHeaders.EMPTY;
        return CustomHeaders.fromStored(mPrefs.getString(KEY_SIGN_IN_HEADERS, null));
    }

    /** Whether headers entered for a sign-in are kept at all (#381). */
    public boolean hasPendingSignInHeaders() {
        return mPrefs.contains(KEY_SIGN_IN_HEADERS) || mPrefs.contains(KEY_SIGN_IN_HEADERS_SERVER);
    }

    /** The headers entered for the sign-in under way, whichever server: for the log (#381). */
    public CustomHeaders getPendingSignInHeaders() {
        return CustomHeaders.fromStored(mPrefs.getString(KEY_SIGN_IN_HEADERS, null));
    }

    /** Keeps the headers entered for a sign-in on {@code server}; none clears them (#381). */
    public void putSignInHeaders(String server, CustomHeaders headers) {
        SharedPreferences.Editor editor = mPrefs.edit();
        if (server == null || headers == null || headers.isEmpty()) {
            editor.remove(KEY_SIGN_IN_HEADERS).remove(KEY_SIGN_IN_HEADERS_SERVER);
        } else {
            editor.putString(KEY_SIGN_IN_HEADERS, headers.toText())
                    .putString(KEY_SIGN_IN_HEADERS_SERVER, server);
        }
        editor.apply();
    }

    public String getRefreshToken(String login) {
        return login != null ? mPrefs.getString(KEY_PREFIX_REFRESH_TOKEN + login, null) : null;
    }

    /** When the access token runs out, in milliseconds; 0 if unknown or it doesn't. */
    public long getExpiresAt(String login) {
        return login != null ? mPrefs.getLong(KEY_PREFIX_EXPIRES_AT + login, 0) : 0;
    }

    /**
     * An OAuth sign-in's tokens, written together (#70). Committed, not applied: the refresh
     * token can be used once only, so a new one must be on disk before the old one is lost.
     */
    public void putOAuthTokens(String login, String accessToken, String tokenType,
            String refreshToken, long expiresAt) {
        mPrefs.edit()
                .putString(KEY_PREFIX_TOKEN + login, accessToken)
                .putString(KEY_PREFIX_TOKEN_TYPE + login, tokenType)
                .putString(KEY_PREFIX_REFRESH_TOKEN + login, refreshToken)
                .putLong(KEY_PREFIX_EXPIRES_AT + login, expiresAt)
                .commit();
    }

    /**
     * One-time migration for installs upgrading from a version that stored tokens in
     * plaintext inside the main (backed-up) prefs file. Moves the token into the
     * encrypted store and scrubs it from the legacy location.
     */
    public void migrateIfNeeded(SharedPreferences legacyPrefs, String login) {
        if (login == null || mPrefs.contains(KEY_PREFIX_TOKEN + login)) return;
        String legacyKey = KEY_PREFIX_TOKEN + login;
        String legacyTypeKey = KEY_PREFIX_TOKEN_TYPE + login;
        String token = legacyPrefs.getString(legacyKey, null);
        if (token == null) return;
        String type = legacyPrefs.getString(legacyTypeKey, null);
        putToken(login, token, type);
        legacyPrefs.edit().remove(legacyKey).remove(legacyTypeKey).apply();
    }
}
