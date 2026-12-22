package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.io.IOException;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Sign-in details only go to the account's own GitLab server (#378). A request sent as an
 * account carries a {@link Grant} (set by {@link AccountAuth#grant}) instead of the header
 * itself; {@link #PER_HOP}, a network interceptor on every client, puts the header on each
 * hop that goes to that server, and takes PRIVATE-TOKEN and Authorization off every other
 * hop: a redirect to another address (a file store, another site) gets neither. OkHttp only
 * dropped Authorization on such a redirect, never PRIVATE-TOKEN.
 * <p>
 * An account's custom headers (#381, {@link CustomHeaders}: a proxy's own sign-in, such as
 * Cloudflare Access) go with the grant, and are added and taken off exactly like the token.
 * <p>
 * Plain Java (OkHttp only), so it's tested without a phone.
 */
public final class TokenScope {
    private TokenScope() {
    }

    /** The headers to send, and the only server they may go to. */
    public static final class Grant {
        final String server;
        @Nullable final String name;
        @Nullable final String value;
        // The account's custom headers (#381), with the token or without one
        final CustomHeaders custom;

        Grant(String server, @Nullable String name, @Nullable String value,
                CustomHeaders custom) {
            this.server = server;
            this.name = name;
            this.value = value;
            this.custom = custom;
        }
    }

    /** {@code builder} sent with header {@code name}: {@code value}, to {@code server} only. */
    public static Request.Builder grant(Request.Builder builder, @Nullable String server,
            String name, @Nullable String value) {
        return grant(builder, server, name, value, CustomHeaders.EMPTY);
    }

    /**
     * {@code builder} sent with header {@code name}: {@code value} (if any) and the account's
     * custom headers (#381), all to {@code server} only. Without custom headers, exactly
     * {@link #grant(Request.Builder, String, String, String)}.
     */
    public static Request.Builder grant(Request.Builder builder, @Nullable String server,
            @Nullable String name, @Nullable String value, @Nullable CustomHeaders custom) {
        CustomHeaders headers = custom != null ? custom : CustomHeaders.EMPTY;
        if (server == null || ((name == null || value == null) && headers.isEmpty())) {
            return builder.tag(Grant.class, null);
        }
        return builder.tag(Grant.class, new Grant(server, name, value, headers));
    }

    /**
     * Whether {@code url} is on {@code server} (an account's address, e.g.
     * "https://gitlab.example.com" or "https://example.org/gitlab"): the same scheme, host and
     * port, and under the server's path, part by part ("/gitlab" covers "/gitlab" and
     * "/gitlab/…", never "/gitlabx" or "/minio/…"; a server at the root covers its whole
     * host). The same host over https on its usual port also counts for a server entered as
     * http on its usual port, as GitLab sends such a server's requests on to https.
     */
    public static boolean isOnServer(@Nullable HttpUrl url, @Nullable String server) {
        if (url == null || server == null) return false;
        HttpUrl base = HttpUrl.parse(server.trim());
        if (base == null || !base.host().equalsIgnoreCase(url.host())) return false;
        if (!isUnderPath(url.encodedPath(), base.encodedPath())) return false;
        if (base.scheme().equals(url.scheme()) && base.port() == url.port()) return true;
        return "http".equals(base.scheme()) && base.port() == 80
                && "https".equals(url.scheme()) && url.port() == 443;
    }

    /** Whether {@code path} is {@code basePath} or below it, part by part. */
    static boolean isUnderPath(String path, String basePath) {
        String base = basePath;
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        // A server at the root: everything on its host
        if (base.isEmpty()) return true;
        return path.equals(base) || path.startsWith(base + "/");
    }

    /** {@link #isOnServer(HttpUrl, String)} for an address as text. */
    public static boolean isOnServer(@Nullable String url, @Nullable String server) {
        return url != null && isOnServer(HttpUrl.parse(url), server);
    }

    /** The request as it may go on this hop: the granted header on its server, none elsewhere. */
    static Request forHop(Request request) {
        Grant grant = request.tag(Grant.class);
        Request.Builder builder = request.newBuilder()
                .removeHeader(AccountAuth.TOKEN_HEADER)
                .removeHeader(AccountAuth.OAUTH_HEADER);
        // The custom headers too (#381): a redirect's hop starts from the previous hop's
        // headers, so they're taken off every hop and added back only on the server
        if (grant != null) grant.custom.removeFrom(builder);
        if (grant != null && isOnServer(request.url(), grant.server)) {
            if (grant.name != null && grant.value != null) {
                builder.header(grant.name, grant.value);
            }
            grant.custom.setOn(builder);
        }
        return builder.build();
    }

    /**
     * The server (as an account's address) an API base address belongs to:
     * "https://example.org/gitlab/api/v4/" → "https://example.org/gitlab". The token goes
     * to the whole server, as for a signed-in account, not only below its API's path.
     */
    public static String serverOfApiBase(String apiBase) {
        String server = apiBase.trim();
        while (server.endsWith("/")) server = server.substring(0, server.length() - 1);
        if (server.endsWith("/api/v4")) {
            server = server.substring(0, server.length() - "/api/v4".length());
        } else if (server.endsWith("/api")) {
            server = server.substring(0, server.length() - "/api".length());
        }
        return server;
    }

    /** THE network interceptor adding an account's header, hop by hop (see the class). */
    public static final Interceptor PER_HOP = new Interceptor() {
        @Override
        public Response intercept(Chain chain) throws IOException {
            return chain.proceed(forHop(chain.request()));
        }
    };
}
