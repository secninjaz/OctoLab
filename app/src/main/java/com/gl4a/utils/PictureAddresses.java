package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * THE API address of a picture or attachment on a GitLab server (#378). Like every other
 * request, these go as the signed-in account, but GitLab ignores the token on the web
 * addresses (it wants a browser session there) and takes it on the API's:
 * <ul>
 * <li>a project's or group's logo, {@code /uploads/-/system/project/avatar/ID/file} →
 * {@code /api/v4/projects/ID/avatar} (GitLab 16.9 and later), and
 * {@code /uploads/-/system/group/avatar/ID/file} → {@code /api/v4/groups/ID/avatar};</li>
 * <li>a project's attachment, {@code /-/project/ID/uploads/SECRET/file} or
 * {@code /group/subgroup/project/uploads/SECRET/file} →
 * {@code /api/v4/projects/ID or group%2Fsubgroup%2Fproject/uploads/SECRET/file}, and a
 * group's, {@code /-/group/ID/uploads/…} or {@code /groups/group/sub/-/uploads/…} →
 * {@code /api/v4/groups/ID or group%2Fsub/uploads/…} (GitLab 17.4 and later);</li>
 * <li>a repository file, {@code /group/subgroup/project/-/raw/REF/path} →
 * {@code /api/v4/projects/group%2Fsubgroup%2Fproject/repository/files/path/raw?ref=REF&lfs=true},
 * the project's path being everything before the first {@code /-/}, so nested groups
 * work.</li>
 * </ul>
 * Anything else (a user's picture, which has no API address; another site) stays as it is.
 * The same one download, at another address. A server too old for an API address answers
 * {@code {"error":"404 Not Found"}}: the web address is used then, and from then on for that
 * server ({@link ServerCapabilities}). An attachment or file the API refuses (401, 403, or
 * another 404) is asked for once at its web address, as before; that isn't remembered.
 * <p>
 * Plain Java (OkHttp only), so it's tested without a phone.
 */
public final class PictureAddresses {
    /** Remembered "false" for a server without {@code /projects/:id/avatar}. */
    public static final String AVATAR_CAPABILITY = "projectAvatarApi";
    /** Remembered "false" for a server without {@code /projects/:id/uploads/:secret/:file}. */
    public static final String UPLOADS_CAPABILITY = "projectUploadsApi";
    /** Remembered "false" for a server without {@code /groups/:id/avatar}. */
    public static final String GROUP_AVATAR_CAPABILITY = "groupAvatarApi";
    /** Remembered "false" for a server without {@code /groups/:id/uploads/:secret/:file}. */
    public static final String GROUP_UPLOADS_CAPABILITY = "groupUploadsApi";

    /** How a versioned logo is kept on the phone: a week, unchanged (its address changes with it). */
    static final String LOGO_CACHE_CONTROL = "private, max-age=604800, immutable";

    private static final Pattern PROJECT_AVATAR =
            Pattern.compile("/uploads/-/system/project/avatar/(\\d+)/[^/]+");
    private static final Pattern GROUP_AVATAR =
            Pattern.compile("/uploads/-/system/group/avatar/(\\d+)/[^/]+");
    private static final Pattern PROJECT_UPLOAD_BY_ID =
            Pattern.compile("/-/project/(\\d+)/uploads/([^/]+)/([^/]+)");
    private static final Pattern GROUP_UPLOAD_BY_ID =
            Pattern.compile("/-/group/(\\d+)/uploads/([^/]+)/([^/]+)");
    private static final Pattern GROUP_UPLOAD_BY_PATH =
            Pattern.compile("/groups/(.+?)/-/uploads/([^/]+)/([^/]+)");
    private static final Pattern PROJECT_UPLOAD_BY_PATH =
            Pattern.compile("/(.+)/uploads/([0-9a-fA-F]{10,64})/([^/]+)");
    private static final Pattern RAW = Pattern.compile("/(.+?)/-/raw/([^/]+)/(.+)");
    private static final Pattern LOGO_API = Pattern.compile(".*/api/v4/(projects|groups)/\\d+/avatar");

    // Servers and capabilities whose remembered "no API" was checked again this run (S2)
    private static final Set<String> sRecheckedThisRun =
            Collections.synchronizedSet(new HashSet<>());

    private PictureAddresses() {
    }

    /** Marks a request already at the address that answered: not moved to the API again. */
    private static final class AsIs {
        static final AsIs INSTANCE = new AsIs();
    }

    /**
     * {@code builder} sent to its address as it is: a follow-up read of a file at the address
     * that already answered (a video's next part, #378), which would otherwise be asked at
     * the API address again first.
     */
    public static Request.Builder asIs(Request.Builder builder) {
        return builder.tag(AsIs.class, AsIs.INSTANCE);
    }

    /** The server (an account's address) a request is for; null when none. */
    public interface ServerOf {
        @Nullable
        String serverFor(Request request);
    }

    /**
     * {@code url}'s API address when it's a picture or attachment on {@code server}, else
     * {@code url} as it is; also as it is when the server is remembered without that API.
     */
    public static String toApi(@Nullable String url, @Nullable String server) {
        if (url == null) return null;
        Match match = match(url, server);
        if (match == null || isRememberedWithout(server, match)) return url;
        return match.apiUrl;
    }

    // An upload's API address, after the server's own path: projects or groups, by id or
    // full path, its secret and file name
    private static final Pattern API_UPLOAD = Pattern.compile(
            "/api/v4/(projects|groups)/[^/]+/uploads/([0-9a-fA-F]{10,64})/([^/]+)");

    /**
     * THE one name of an upload on {@code server}, whichever of its addresses {@code url} is
     * (#395): the web address in a form {@link #match} knows, or the API address, by the
     * project's or group's id or full path ({@code /-/project/7/uploads/…},
     * {@code /group/project/uploads/…}, {@code /api/v4/projects/group%2Fproject/uploads/…}).
     * An upload there is named by the server, project or group, its secret and its file name:
     * GitLab makes the secret at random for each upload. So the same video, linked by the
     * project's path in one place and by its id in another, is one video. Anything else,
     * and anything not on {@code server} (another site's files are never taken as one):
     * {@code url} as it is.
     */
    public static String uploadIdentity(String url, @Nullable String server) {
        if (url == null || server == null || !TokenScope.isOnServer(url, server)) return url;
        HttpUrl parsed = HttpUrl.parse(url);
        HttpUrl base = HttpUrl.parse(server.trim());
        if (parsed == null || base == null) return url;
        String basePath = base.encodedPath();
        while (basePath.endsWith("/")) basePath = basePath.substring(0, basePath.length() - 1);
        String path = parsed.encodedPath();
        if (!path.startsWith(basePath + "/")) return url;
        String api;
        if (path.substring(basePath.length()).startsWith("/api/")) {
            api = path.substring(basePath.length());
        } else {
            // A web address: as its API address, if it's an upload's
            Match match = match(url, server);
            if (match == null || !(UPLOADS_CAPABILITY.equals(match.capability)
                    || GROUP_UPLOADS_CAPABILITY.equals(match.capability))) {
                return url;
            }
            HttpUrl apiUrl = HttpUrl.parse(match.apiUrl);
            if (apiUrl == null) return url;
            api = apiUrl.encodedPath().substring(basePath.length());
        }
        Matcher m = API_UPLOAD.matcher(api);
        if (!m.matches()) return url;
        String query = parsed.encodedQuery();
        return parsed.scheme() + "://" + hostPort(parsed) + basePath + " " + m.group(1)
                + " upload " + m.group(2).toLowerCase(java.util.Locale.ROOT) + "/"
                + decodeSegment(m.group(3)) + (query != null ? "?" + query : "");
    }

    /** Whether a GitLab answer's body says there's no such API address at all (old server). */
    public static boolean isMissingRoute(int code, @Nullable String body) {
        return code == 404 && body != null
                && body.replace(" ", "").contains("\"error\":\"404NotFound\"");
    }

    /**
     * A logo's API answer kept on the phone for a week, unchanged, for a
     * versioned address ({@code ?v=}, which changes with the logo): GitLab's API answers
     * "no-cache", so each logo was asked again every session and couldn't show from the
     * phone while GitLab asked to wait. Anything else as it is.
     */
    public static Response keepVersionedLogo(Response response) {
        HttpUrl url = response.request().url();
        if ((response.code() == 200 || response.code() == 304)
                && url.queryParameter("v") != null
                && LOGO_API.matcher(url.encodedPath()).matches()) {
            return response.newBuilder()
                    .header("Cache-Control", LOGO_CACHE_CONTROL)
                    .removeHeader("Pragma")
                    .removeHeader("Expires")
                    .build();
        }
        return response;
    }

    /**
     * THE image client's step asking for pictures and attachments at their API address
     * ({@link #toApi}); on a server without it, the web address once more, remembered.
     */
    public static Interceptor interceptor(ServerOf serverOf) {
        return chain -> {
            Request request = chain.request();
            String method = request.method();
            if (!"GET".equals(method) && !"HEAD".equals(method)) return chain.proceed(request);
            if (request.tag(AsIs.class) != null) return chain.proceed(request);
            String server = serverOf.serverFor(request);
            Match match = match(request.url().toString(), server);
            HttpUrl apiUrl = match != null ? HttpUrl.parse(match.apiUrl) : null;
            if (match == null || apiUrl == null) return chain.proceed(request);
            Request apiRequest = request.newBuilder().url(apiUrl).build();

            if (isRememberedWithout(server, match)) {
                Response web = chain.proceed(request);
                // Remembered without the API, but the web address fails: the server may have
                // been upgraded; the API asked once per run, and forgotten if it answers
                if (failedOnWeb(web)
                        && sRecheckedThisRun.add(ServerCapabilities.keyOf(server, match.capability))) {
                    // One answer open at a time: the web one closed first, asked again if
                    // the API fails too
                    web.close();
                    Response api = chain.proceed(apiRequest);
                    if (api.isSuccessful()) {
                        ServerCapabilities.forget(server, match.capability);
                        return api;
                    }
                    api.close();
                    return chain.proceed(request);
                }
                return web;
            }

            Response response = chain.proceed(apiRequest);
            int code = response.code();
            if (code == 404 && match.capability != null && isMissingRoute(404, peek(response))) {
                // Remembered for good; the debug log shows both requests (#378)
                ServerCapabilities.putBoolean(server, match.capability, false);
                response.close();
                return chain.proceed(request);
            }
            if (match.webIfRefused && (code == 401 || code == 403 || code == 404)) {
                // The API refused it (a role, or a branch with "/" in a raw address): its
                // web address once, as before; not remembered
                response.close();
                return chain.proceed(request);
            }
            return response;
        };
    }

    private static boolean isRememberedWithout(@Nullable String server, Match match) {
        return match.capability != null
                && !ServerCapabilities.getBoolean(server, match.capability, true);
    }

    /** A web address GitLab refused: an error, or its sign-in page. */
    private static boolean failedOnWeb(Response response) {
        int code = response.code();
        return code == 401 || code == 403 || code == 404
                || response.request().url().encodedPath().endsWith("/users/sign_in");
    }

    @Nullable
    private static String peek(Response response) {
        try {
            return response.peekBody(256).string();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** An address's API address and the capability it needs (null: every GitLab has it). */
    static final class Match {
        final String apiUrl;
        @Nullable final String capability;
        // An attachment or file: its web address once if the API refuses it (a logo's web
        // address never takes the token, so asking it adds a request for nothing)
        final boolean webIfRefused;

        Match(String apiUrl, @Nullable String capability, boolean webIfRefused) {
            this.apiUrl = apiUrl;
            this.capability = capability;
            this.webIfRefused = webIfRefused;
        }
    }

    @Nullable
    static Match match(String url, @Nullable String server) {
        if (server == null || !TokenScope.isOnServer(url, server)) return null;
        HttpUrl parsed = HttpUrl.parse(url);
        HttpUrl base = HttpUrl.parse(server.trim());
        if (parsed == null || base == null) return null;
        // A server under a path (https://example.org/gitlab): the address after it
        String basePath = base.encodedPath();
        while (basePath.endsWith("/")) basePath = basePath.substring(0, basePath.length() - 1);
        String path = parsed.encodedPath();
        if (!path.startsWith(basePath + "/")) return null;
        path = path.substring(basePath.length());
        if (path.startsWith("/api/")) return null;
        String api = parsed.scheme() + "://" + hostPort(parsed) + basePath + "/api/v4/";
        String query = parsed.encodedQuery();
        String withQuery = query != null ? "?" + query : "";

        Matcher m = PROJECT_AVATAR.matcher(path);
        if (m.matches()) {
            return new Match(api + "projects/" + m.group(1) + "/avatar" + withQuery,
                    AVATAR_CAPABILITY, false);
        }
        m = GROUP_AVATAR.matcher(path);
        if (m.matches()) {
            return new Match(api + "groups/" + m.group(1) + "/avatar" + withQuery,
                    GROUP_AVATAR_CAPABILITY, false);
        }
        m = PROJECT_UPLOAD_BY_ID.matcher(path);
        if (m.matches()) {
            return new Match(api + "projects/" + m.group(1) + "/uploads/" + m.group(2) + "/"
                    + m.group(3), UPLOADS_CAPABILITY, true);
        }
        m = GROUP_UPLOAD_BY_ID.matcher(path);
        if (m.matches()) {
            return new Match(api + "groups/" + m.group(1) + "/uploads/" + m.group(2) + "/"
                    + m.group(3), GROUP_UPLOADS_CAPABILITY, true);
        }
        m = GROUP_UPLOAD_BY_PATH.matcher(path);
        if (m.matches() && isFullPath(m.group(1), 1)) {
            return new Match(api + "groups/" + m.group(1).replace("/", "%2F") + "/uploads/"
                    + m.group(2) + "/" + m.group(3), GROUP_UPLOADS_CAPABILITY, true);
        }
        m = PROJECT_UPLOAD_BY_PATH.matcher(path);
        if (m.matches() && isFullPath(m.group(1), 2)) {
            return new Match(api + "projects/" + m.group(1).replace("/", "%2F") + "/uploads/"
                    + m.group(2) + "/" + m.group(3), UPLOADS_CAPABILITY, true);
        }
        m = RAW.matcher(path);
        if (m.matches() && isFullPath(m.group(1), 2)) {
            HttpUrl raw = HttpUrl.parse(api + "projects/" + m.group(1).replace("/", "%2F")
                    + "/repository/files/" + m.group(3).replace("/", "%2F") + "/raw");
            if (raw == null) return null;
            // The branch as GitLab wants it, encoded; an LFS file's content, not its pointer
            raw = raw.newBuilder()
                    .addQueryParameter("ref", decodeSegment(m.group(2)))
                    .addQueryParameter("lfs", "true")
                    .build();
            return new Match(raw.toString(), null, true);
        }
        return null;
    }

    /**
     * A group's or project's full path, of at least {@code minParts} parts, without GitLab's
     * "-" parts.
     */
    private static boolean isFullPath(String path, int minParts) {
        String[] parts = path.split("/");
        if (parts.length < minParts) return false;
        for (String part : parts) {
            if (part.isEmpty() || part.equals("-")) return false;
        }
        return !path.startsWith("uploads/") && !path.startsWith("groups/")
                && !path.startsWith("api/");
    }

    /** One encoded address part as text ("a%20b" → "a b"). */
    private static String decodeSegment(String encoded) {
        HttpUrl url = HttpUrl.parse("http://x/" + encoded);
        return url != null && url.pathSegments().size() == 1 ? url.pathSegments().get(0) : encoded;
    }

    private static String hostPort(HttpUrl url) {
        String host = url.host().contains(":") ? "[" + url.host() + "]" : url.host();
        return url.port() == HttpUrl.defaultPort(url.scheme()) ? host : host + ":" + url.port();
    }
}
