package com.gl4a.utils;

import androidx.annotation.Nullable;

/**
 * THE decision of which custom headers a sign-in sends to which server (#381). Headers are
 * always bound to the server shown when they were set, whether filled in from the active
 * account or saved in the editor, and only ever given for exactly that server (the same
 * normalised address the sign-in uses): while the server field shows anything else, partly
 * typed text included, there are none to show, keep or send, and they come back when it shows
 * their server again. Headers are never carried from one server to another; saving headers
 * for another server replaces them. None for gitlab.com. Immutable, plain Java.
 */
public final class SignInHeaders {
    public static final SignInHeaders NONE = new SignInHeaders(null, CustomHeaders.EMPTY);

    @Nullable private final String mServer;
    private final CustomHeaders mHeaders;

    private SignInHeaders(@Nullable String server, CustomHeaders headers) {
        mServer = server;
        mHeaders = headers;
    }

    /** {@code headers}, for {@code server} only. */
    public static SignInHeaders boundTo(@Nullable String server,
            @Nullable CustomHeaders headers) {
        if (server == null || headers == null || headers.isEmpty()) return NONE;
        return new SignInHeaders(server, headers);
    }

    /** The headers to send to {@code server}: none for any other server, or gitlab.com. */
    public CustomHeaders forServer(@Nullable String server) {
        if (mServer == null || server == null || !mServer.equals(server)
                || InstanceUrls.isGitLabCom(server)) {
            return CustomHeaders.EMPTY;
        }
        return mHeaders;
    }

    /** The server they're bound to, or null for none (to keep across a turn of the phone). */
    @Nullable
    public String server() {
        return mServer;
    }

    /** The headers, whichever server is shown (to keep across a turn of the phone). */
    public CustomHeaders headers() {
        return mHeaders;
    }
}
