package com.gl4a.utils;

import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * THE way a request carries an account's token (#70): a token entered by hand goes in the
 * PRIVATE-TOKEN header, one from signing in with OAuth as "Authorization: Bearer". Every client
 * and every hand-built request uses it, so both kinds of account work everywhere. The app's
 * own clients use {@link #grant}, so the token only ever goes to the account's server (#378).
 *
 * An OAuth access token lasts two hours. On a background thread, {@link #accessToken} renews it
 * shortly before then with its refresh token, and {@link #refreshAfterRejection} renews it when
 * GitLab rejects it sooner. If renewing fails (access revoked on GitLab), the token stays as it
 * is, GitLab answers 401, and the app asks to log in again as for any expired token (#311).
 */
public final class AccountAuth {
    private static final String TAG = Gl4Application.LOG_TAG;
    // Renewed this long before it runs out, so a request never leaves with a dying token
    private static final long RENEW_BEFORE_MS = 5 * 60 * 1000L;
    private static final Map<String, Object> sLocks = new HashMap<>();
    private static OkHttpClient sClient;

    private AccountAuth() {
    }

    public static boolean isOAuth(@Nullable String login) {
        return login != null && Gl4Application.TOKEN_TYPE_OAUTH.equals(
                Gl4Application.get().getTokenTypeForLogin(login));
    }

    /** THE header a personal or project access token goes in. */
    public static final String TOKEN_HEADER = "PRIVATE-TOKEN";
    /** THE header an OAuth token goes in ("Bearer …"). */
    public static final String OAUTH_HEADER = "Authorization";

    /** The header a token goes in, by its kind. */
    public static String headerName(String tokenType) {
        return Gl4Application.TOKEN_TYPE_OAUTH.equals(tokenType)
                ? OAUTH_HEADER : TOKEN_HEADER;
    }

    public static String headerValue(String token, String tokenType) {
        return Gl4Application.TOKEN_TYPE_OAUTH.equals(tokenType) ? "Bearer " + token : token;
    }

    /** Sets {@code token}'s header on a request, by its kind. */
    public static Request.Builder apply(Request.Builder builder, @Nullable String token,
            String tokenType) {
        if (token != null) {
            builder.header(headerName(tokenType), headerValue(token, tokenType));
        }
        return builder;
    }

    /**
     * {@code token}'s header for a request through the app's clients, sent only to
     * {@code server}, the account's own GitLab server (#378): added hop by hop by
     * {@link TokenScope#PER_HOP}, never on a redirect elsewhere.
     */
    public static Request.Builder grant(Request.Builder builder, @Nullable String server,
            @Nullable String token, String tokenType) {
        return grant(builder, server, token, tokenType, CustomHeaders.EMPTY);
    }

    /**
     * {@link #grant(Request.Builder, String, String, String)} with the account's custom headers
     * (#381), sent with the token and exactly where it is: only on hops to {@code server}.
     */
    public static Request.Builder grant(Request.Builder builder, @Nullable String server,
            @Nullable String token, String tokenType, @Nullable CustomHeaders custom) {
        return TokenScope.grant(builder, server, headerName(tokenType),
                token != null ? headerValue(token, tokenType) : null, custom);
    }

    /** {@code login}'s custom headers (#381); none without an account. */
    public static CustomHeaders customHeaders(@Nullable String login) {
        return login != null && !AccountScope.isNone(login)
                ? Gl4Application.get().getCustomHeadersForLogin(login) : CustomHeaders.EMPTY;
    }

    /** Whether {@code login} has custom headers to send (#381). */
    public static boolean hasCustomHeaders(@Nullable String login) {
        return !customHeaders(login).isEmpty();
    }

    /**
     * {@code login}'s header as a map, for players and downloads that take one (#378), with its
     * custom headers (#381). Only for an address on its server: the callers check.
     */
    public static Map<String, String> storedHeaders(@Nullable String login) {
        Map<String, String> headers = new HashMap<>();
        Gl4Application app = Gl4Application.get();
        String token = login != null ? app.getTokenForLogin(login) : null;
        if (token != null) {
            String type = app.getTokenTypeForLogin(login);
            headers.put(headerName(type), headerValue(token, type));
        }
        headers.putAll(customHeaders(login).asMap());
        return headers;
    }

    /**
     * The account's token for a request: an OAuth one renewed first if it runs out within a few
     * minutes. Blocks while renewing; never call on the main thread.
     */
    @WorkerThread
    @Nullable
    public static String accessToken(String login) {
        Gl4Application app = Gl4Application.get();
        if (isOAuth(login)) {
            long expiresAt = app.getTokenExpiresAtForLogin(login);
            if (expiresAt > 0 && System.currentTimeMillis() > expiresAt - RENEW_BEFORE_MS) {
                renew(login, app.getTokenForLogin(login));
            }
        }
        return app.getTokenForLogin(login);
    }

    /**
     * After GitLab rejected {@code rejectedToken} (401): renews the account's OAuth token,
     * unless another request already did. Returns the token to retry with, or null when there's
     * nothing to retry (not OAuth, or renewing failed).
     */
    @WorkerThread
    @Nullable
    public static String refreshAfterRejection(String login, String rejectedToken) {
        if (!isOAuth(login)) return null;
        String renewed = renew(login, rejectedToken);
        return renewed != null && !renewed.equals(rejectedToken) ? renewed : null;
    }

    private static Object lockFor(String login) {
        synchronized (sLocks) {
            Object lock = sLocks.get(login);
            if (lock == null) {
                lock = new Object();
                sLocks.put(login, lock);
            }
            return lock;
        }
    }

    /**
     * Swaps the refresh token for new tokens, once per expiry: requests that waited on the lock
     * find the token already changed and use it. Returns the current token, or null if it
     * failed.
     */
    @Nullable
    private static String renew(String login, @Nullable String staleToken) {
        synchronized (lockFor(login)) {
            Gl4Application app = Gl4Application.get();
            String current = app.getTokenForLogin(login);
            if (current != null && !current.equals(staleToken)) {
                return current;
            }
            String refreshToken = app.getRefreshTokenForLogin(login);
            if (refreshToken == null) return null;
            String instance = app.getInstanceUrlForLogin(login);
            String clientId = OAuthLogin.clientIdFor(instance);
            if (clientId == null) return null;
            FormBody form = new FormBody.Builder()
                    .add("client_id", clientId)
                    .add("grant_type", "refresh_token")
                    .add("refresh_token", refreshToken)
                    .add("redirect_uri", OAuthLogin.redirectUri())
                    .build();
            try {
                Tokens tokens = postTokenRequest(instance, form, customHeaders(login));
                app.putOAuthTokens(login, tokens.accessToken,
                        tokens.refreshToken != null ? tokens.refreshToken : refreshToken,
                        tokens.expiresAt);
                ServiceFactory.invalidateCache();
                Log.d(TAG, "Renewed the OAuth token of an account");
                return tokens.accessToken;
            } catch (IOException | JSONException e) {
                Log.d(TAG, "Renewing an OAuth token failed", e);
                return null;
            }
        }
    }

    /** What GitLab's /oauth/token answers: the new tokens and when the access token ends. */
    public static final class Tokens {
        public final String accessToken;
        @Nullable public final String refreshToken;
        public final long expiresAt;

        Tokens(String accessToken, @Nullable String refreshToken, long expiresAt) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.expiresAt = expiresAt;
        }
    }

    /**
     * Posts a form to {instance}/oauth/token and reads the tokens. Plain OkHttp without the
     * app's interceptors: they would add the account's own header to this request.
     */
    @WorkerThread
    public static Tokens postTokenRequest(String instanceUrl, FormBody form)
            throws IOException, JSONException {
        return postTokenRequest(instanceUrl, form, CustomHeaders.EMPTY);
    }

    /**
     * {@link #postTokenRequest(String, FormBody)} with the account's custom headers (#381),
     * on its server only, as for every other request: a proxy in front of it needs them here
     * too.
     */
    @WorkerThread
    public static Tokens postTokenRequest(String instanceUrl, FormBody form,
            @Nullable CustomHeaders custom) throws IOException, JSONException {
        Request request = TokenScope.grant(new Request.Builder()
                .url(trimSlash(instanceUrl) + "/oauth/token")
                .post(form), trimSlash(instanceUrl), null, null, custom)
                .build();
        try (Response response = client().newCall(request).execute()) {
            String text = response.body() != null ? response.body().string() : "";
            if (!response.isSuccessful()) {
                throw new IOException("OAuth token request failed: HTTP " + response.code());
            }
            JSONObject json = new JSONObject(text);
            String access = json.getString("access_token");
            String refresh = json.optString("refresh_token", null);
            long createdAt = json.optLong("created_at", System.currentTimeMillis() / 1000);
            long expiresIn = json.optLong("expires_in", 0);
            long expiresAt = expiresIn > 0 ? (createdAt + expiresIn) * 1000L : 0;
            return new Tokens(access, refresh, expiresAt);
        }
    }

    /**
     * Revokes an OAuth account's tokens on GitLab when it's removed from the app, so they stop
     * working at once. Best effort, in the background; removing never waits for it.
     */
    public static void revokeInBackground(String instanceUrl, @Nullable String accessToken,
            @Nullable String refreshToken, @Nullable CustomHeaders custom) {
        String clientId = OAuthLogin.clientIdFor(instanceUrl);
        if (clientId == null) return;
        new Thread(() -> {
            for (String token : new String[] { refreshToken, accessToken }) {
                if (token == null) continue;
                FormBody form = new FormBody.Builder()
                        .add("client_id", clientId)
                        .add("token", token)
                        .build();
                // With the account's custom headers, on its server only (#381)
                Request request = TokenScope.grant(new Request.Builder()
                        .url(trimSlash(instanceUrl) + "/oauth/revoke")
                        .post(form), trimSlash(instanceUrl), null, null, custom)
                        .build();
                try (Response response = client().newCall(request).execute()) {
                    Log.d(TAG, "Revoking an OAuth token: HTTP " + response.code());
                } catch (IOException e) {
                    Log.d(TAG, "Revoking an OAuth token failed", e);
                }
            }
        }, "OAuthRevoke").start();
    }

    private static synchronized OkHttpClient client() {
        if (sClient == null) {
            // Renewing holds the account's lock, so it may never wait without end (#325)
            sClient = ServiceFactory.getHttpClientBuilder().cache(null)
                    .callTimeout(ServiceFactory.CALL_TIMEOUT_SECONDS,
                            java.util.concurrent.TimeUnit.SECONDS)
                    // Tokens are only posted to the server itself, never on to another (#378)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build();
        }
        return sClient;
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
