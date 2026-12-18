package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Locale;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * OkHttp interceptor that feeds API call summaries into DebugLogger.
 * Strips auth tokens and signed links' signatures from URLs before logging.
 */
public class DebugLoggingInterceptor implements Interceptor {
    private static final String MASK = "***";

    /** Whether an address is on a signed-in account's GitLab server. */
    public interface AccountServer {
        boolean isAccountServer(HttpUrl url);
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        Response response;
        try {
            response = chain.proceed(request);
        } catch (IOException e) {
            // A request that got no answer (no connection, timeout…), with why (#277)
            DebugLogger logger = DebugLogger.get();
            if (logger.isEnabled()) {
                if (e instanceof PictureRequestGate.WaitBegan) {
                    // Not a failure: the server asked to wait while it waited its turn,
                    // and the gate answers it from there
                    logger.log("API", request.method() + " "
                            + sanitizeUrl(request.url()) + " held: waiting for the server");
                } else {
                    logger.error("API", request.method() + " "
                            + sanitizeUrl(request.url()) + " failed", e);
                }
            }
            throw e;
        }

        DebugLogger logger = DebugLogger.get();
        if (logger.isEnabled()) {
            String url = sanitizeUrl(request.url());
            long bodyLength = -1;
            if (response.body() != null) {
                bodyLength = response.body().contentLength();
            }
            logger.api(request.method(), url, response.code(), bodyLength, storeNote(response));
            // GitLab's GraphQL errors, which come with HTTP 200: in debug builds, its
            // messages and the operation, never the request's variables (#378)
            if (com.gl4a.BuildConfig.DEBUG && response.code() == 200
                    && request.url().encodedPath().endsWith("/api/graphql")) {
                String errors = null;
                try {
                    errors = GraphQLErrors.errors(response.peekBody(MAX_ERROR_ANSWER).string());
                } catch (IOException | RuntimeException e) {
                    // Not readable as it came: the answer goes on, unlogged
                }
                if (errors != null) {
                    // The request read only now, for its operation's name
                    logger.log("API", "GraphQL errors, " + GraphQLErrors.line(
                            GraphQLErrors.operation(bodyOf(request)), errors));
                }
            }
            // Which of GitLab's limits was reached, and how long it asks to wait (#350)
            if (response.code() == 429) {
                String name = response.header("RateLimit-Name");
                String retryAfter = response.header("Retry-After");
                if (name != null || retryAfter != null) {
                    logger.log("API", "429 RateLimit-Name: " + (name != null ? name : "-")
                            + ", Retry-After: " + (retryAfter != null ? retryAfter : "-"));
                }
                // In debug builds, who answered it (#378): GitLab's own limits send
                // RateLimit-* headers, a layer in front of it (a CDN) its own Server, CF-RAY or
                // Via and a page of its own
                if (com.gl4a.BuildConfig.DEBUG) {
                    logger.log("API", "429 from " + tooManyRequestsDetails(response));
                }
            }
        }

        return response;
    }

    /** The most of a "too many requests" answer's body logged (#378). */
    private static final int TOO_MANY_BODY_BYTES = 200;

    /**
     * Which layer answered "too many requests" (#378): the headers saying so (Server, CF-RAY,
     * Via, Content-Type, RateLimit-*, Retry-After), as sent, and the start of its body, as
     * {@link GraphQLErrors#loggable}: what it quotes and paths masked.
     */
    static String tooManyRequestsDetails(Response response) {
        StringBuilder details = new StringBuilder();
        // In the order they came
        okhttp3.Headers headers = response.headers();
        for (int i = 0; i < headers.size(); i++) {
            String name = headers.name(i);
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("server") || lower.equals("cf-ray") || lower.equals("via")
                    || lower.equals("content-type") || lower.equals("retry-after")
                    || lower.startsWith("ratelimit-")) {
                if (details.length() > 0) details.append(", ");
                details.append(name).append(": ").append(headers.value(i));
            }
        }
        if (details.length() == 0) details.append("no such headers");
        String body;
        try {
            body = response.peekBody(TOO_MANY_BODY_BYTES).string();
        } catch (IOException | RuntimeException e) {
            body = null;
        }
        if (body != null && !body.trim().isEmpty()) {
            details.append("; body: ")
                    .append(GraphQLErrors.loggable(body.replaceAll("\\s+", " ").trim()));
        }
        return details.toString();
    }

    /**
     * Where an answer's body came from, for the log (#378): " (not modified)" when the server
     * was asked and said "not modified" (304), the copy on the phone shown; " (kept)" when the
     * phone's copy was shown without asking; "" when the server sent it. The answer's code and
     * size are the same in all three, so a check looked like a whole download.
     */
    static String storeNote(Response response) {
        Response network = response.networkResponse();
        if (network != null) return network.code() == 304 ? " (not modified)" : "";
        return response.cacheResponse() != null ? " (kept)" : "";
    }

    /** The most of a GraphQL answer read for its errors (#378). */
    private static final long MAX_ERROR_ANSWER = 256 * 1024;

    /** A request's body as text, or null; it stays readable for the request (#378). */
    @androidx.annotation.Nullable
    private static String bodyOf(Request request) {
        if (request.body() == null) return null;
        try {
            okio.Buffer buffer = new okio.Buffer();
            request.body().writeTo(buffer);
            return buffer.readUtf8();
        } catch (IOException e) {
            return null;
        }
    }

    /** {@link #sanitizeUrl(HttpUrl, AccountServer)} against the signed-in accounts' servers. */
    private static String sanitizeUrl(HttpUrl url) {
        return sanitizeUrl(url, DebugLoggingInterceptor::isSignedInServer);
    }

    /**
     * THE address as the debug log shows it (#378): every query value masked for an address
     * not on a signed-in account's server (a file store's signed link: its signature lets
     * anyone download the file); on the server, tokens and signatures masked. Names are kept.
     */
    static String sanitizeUrl(HttpUrl url, AccountServer accountServer) {
        String query = url.encodedQuery();
        if (query == null) return url.toString();
        boolean onServer = accountServer.isAccountServer(url);
        StringBuilder masked = new StringBuilder();
        for (String param : query.split("&", -1)) {
            if (masked.length() > 0) masked.append('&');
            int eq = param.indexOf('=');
            String name = eq >= 0 ? param.substring(0, eq) : param;
            if (eq < 0) {
                masked.append(onServer ? param : (param.isEmpty() ? "" : MASK));
            } else if (!onServer || isSecret(name)) {
                masked.append(name).append('=').append(MASK);
            } else {
                masked.append(param);
            }
        }
        return url.newBuilder().encodedQuery(null).build() + "?" + masked;
    }

    /** A query parameter holding a token or a signed link's signature or terms. */
    static boolean isSecret(String encodedName) {
        String name = encodedName.toLowerCase(Locale.ROOT);
        return name.equals("private_token") || name.equals("access_token")
                || name.equals("token") || name.equals("signature") || name.equals("expires")
                || name.equals("policy") || name.equals("key-pair-id") || name.equals("sig")
                || name.equals("se") || name.equals("sp") || name.equals("sv")
                || name.equals("awsaccesskeyid")
                || name.startsWith("x-amz-") || name.startsWith("x-goog-");
    }

    /** Whether {@code url} is on a signed-in account's server (TokenScope's rule). */
    private static boolean isSignedInServer(HttpUrl url) {
        com.gl4a.Gl4Application app = com.gl4a.Gl4Application.get();
        if (app == null) return false;
        if (TokenScope.isOnServer(url, app.getInstanceUrl())) return true;
        for (String login : app.getAllLogins()) {
            if (TokenScope.isOnServer(url, serverOf(app, login))) return true;
        }
        return false;
    }

    @Nullable
    private static String serverOf(com.gl4a.Gl4Application app, String login) {
        try {
            return app.getInstanceUrlForLogin(login);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
