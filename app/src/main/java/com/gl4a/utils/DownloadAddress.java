package com.gl4a.utils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Where a download or a video the user started really comes from (#378). The system's
 * download manager and media player follow GitLab's redirects themselves, sending the same
 * headers on each, so a file kept elsewhere (object storage, a release's link to another
 * site) would get the account's token too. So the redirects are followed here first, with
 * the app's client (the token only on the account's server, {@link TokenScope}); the
 * download or player then gets the final address, and the token only if that address is on
 * the account's server. Costs one request per hop on the server, only for a download or
 * playback the user started, never for pictures in a list.
 * <p>
 * Each hop is a GET, as the download itself will be: GitLab signs a file store's address
 * for the method it was asked with, and one signed for a HEAD can't be downloaded. Its
 * answer is dropped as soon as the headers are in; no body is read.
 * <p>
 * An address on the server whose end can't be found (no answer, too many redirects) is
 * asked once more, then fails: it's never handed over without the token, which on a
 * private project could only fail later.
 */
public final class DownloadAddress {
    private static final int MAX_HOPS = 5;
    private static OkHttpClient sClient;

    /** The final address, and whether it's on the account's server. */
    public static final class Resolved {
        public final String url;
        public final boolean onServer;
        // The account it was resolved as (#378)
        @Nullable String login;
        // Whether it goes with the token, or with the custom headers only (#381)
        boolean withToken = true;

        Resolved(String url, boolean onServer) {
            this.url = url;
            this.onServer = onServer;
        }

        /**
         * The account's header and custom headers, or its custom headers only for a download
         * that never had the token (#381), if the address is on its server; else none.
         */
        public Map<String, String> headers() {
            if (!onServer || login == null) return Collections.emptyMap();
            return withToken ? AccountAuth.storedHeaders(login)
                    : AccountAuth.customHeaders(login).asMap();
        }
    }

    /** What a download sends to its address (#381). */
    public enum Sending {
        /** Nothing: another site, or a download that never had the token. */
        NOTHING,
        /** The account's token, with its custom headers if it has any. */
        TOKEN_AND_HEADERS,
        /**
         * Only the account's custom headers, never the token: a download that went without
         * the token before, from a server behind a proxy that needs the headers.
         */
        HEADERS_ONLY
    }

    /**
     * THE decision what a download sends (#381): with the token when it's asked for and the
     * address is on the account's server, as before; else only the custom headers, when the
     * account has any and the address is on its server; else nothing, as before.
     */
    public static Sending sendingFor(boolean withToken, boolean onServer,
            boolean hasCustomHeaders) {
        if (!onServer) return Sending.NOTHING;
        if (withToken) return Sending.TOKEN_AND_HEADERS;
        return hasCustomHeaders ? Sending.HEADERS_ONLY : Sending.NOTHING;
    }

    /** Sends one hop's request (the account's grant already on it); its answer's headers. */
    @VisibleForTesting
    interface HopClient {
        Call newCall(Request request);
    }

    private DownloadAddress() {
    }

    /**
     * {@code url}'s final address for {@code login}'s account, the screen's that started the
     * download or video, taken when it was started (#378). Blocks: never on the main thread.
     */
    @WorkerThread
    public static Resolved resolve(String url, @Nullable String login) throws IOException {
        return resolve(url, login, true);
    }

    /**
     * {@link #resolve(String, String)}, with the token or, for a download that never had it,
     * with the account's custom headers only (#381).
     */
    @WorkerThread
    public static Resolved resolve(String url, @Nullable String login, boolean withToken)
            throws IOException {
        if (AccountScope.isNone(login)) {
            // A screen whose account is gone: nothing is sent for it
            throw new IOException("The screen's account was removed");
        }
        if (login == null) return new Resolved(url, false);
        Gl4Application app = Gl4Application.get();
        String server = ServiceFactory.serverOf(login);
        Grant grant = builder -> AccountAuth.grant(builder, server,
                withToken ? AccountAuth.accessToken(login) : null,
                app.getTokenTypeForLogin(login),
                // Its custom headers too (#381), on its server only
                AccountAuth.customHeaders(login));
        Resolved resolved = resolve(url, server, grant, request -> client().newCall(request));
        resolved.login = login;
        resolved.withToken = withToken;
        return resolved;
    }

    /** How a hop's request is sent as the account. */
    @VisibleForTesting
    interface Grant {
        void apply(Request.Builder builder);
    }

    @VisibleForTesting
    static Resolved resolve(String url, String server, @Nullable Grant grant, HopClient client)
            throws IOException {
        try {
            return resolveOnce(url, server, grant, client);
        } catch (IOException e) {
            // Once more, then the download or playback fails
            return resolveOnce(url, server, grant, client);
        }
    }

    private static Resolved resolveOnce(String url, String server, @Nullable Grant grant,
            HopClient client) throws IOException {
        HttpUrl current = HttpUrl.parse(url);
        if (current == null) return new Resolved(url, false);
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            // Not followed further once off the server: no token goes there anyway
            if (!TokenScope.isOnServer(current, server)) {
                return new Resolved(current.toString(), false);
            }
            HttpUrl next = nextHop(current, grant, client);
            if (next == null) return new Resolved(current.toString(), true);
            current = next;
        }
        if (!TokenScope.isOnServer(current, server)) return new Resolved(current.toString(), false);
        throw new IOException("Too many redirects for " + current.encodedPath());
    }

    /** Where {@code url} sends on to, or null if it answers itself. */
    @Nullable
    private static HttpUrl nextHop(HttpUrl url, @Nullable Grant grant, HopClient client)
            throws IOException {
        Request.Builder rb = new Request.Builder().url(url);
        if (grant != null) grant.apply(rb);
        Call call = client.newCall(rb.build());
        try (Response response = call.execute()) {
            // Not read on: the connection is dropped rather than the file read to reuse it
            call.cancel();
            if (!response.isRedirect()) return null;
            String location = response.header("Location");
            HttpUrl next = location != null ? url.resolve(location) : null;
            if (next == null) throw new IOException("A redirect without a usable Location");
            return next;
        }
    }

    private static synchronized OkHttpClient client() {
        if (sClient == null) {
            sClient = ServiceFactory.getHttpClientBuilder().cache(null)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .callTimeout(ServiceFactory.CALL_TIMEOUT_SECONDS,
                            java.util.concurrent.TimeUnit.SECONDS)
                    .build();
        }
        return sClient;
    }
}
