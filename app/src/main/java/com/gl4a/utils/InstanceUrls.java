package com.gl4a.utils;

import androidx.annotation.Nullable;

/**
 * Which server an account's requests go to (#378): always the account's own setting. The
 * shared setting is what the sign-in screen types into, for checking a token before its
 * account exists; while it's typed, an account's requests, pictures and logo lookups went to
 * the typed server with that account's token. Plain Java, no Android.
 */
public final class InstanceUrls {
    public static final String DEFAULT_INSTANCE = "https://gitlab.com";

    private InstanceUrls() {
    }

    /**
     * An account's server: its own setting; the shared one only for an account added before
     * each account had its own (never set since).
     */
    public static String forAccount(@Nullable String ownSetting, @Nullable String shared) {
        String own = normalized(ownSetting);
        return own != null ? own : orDefault(shared);
    }

    /**
     * The server typed on the sign-in screen, as its token is checked against and its account
     * is kept on (#378): https:// where no scheme is given, no trailing slashes, gitlab.com
     * when empty.
     */
    public static String typed(@Nullable String typed) {
        String url = normalized(typed);
        if (url == null) return DEFAULT_INSTANCE;
        if (!url.contains("://")) url = "https://" + url;
        return url;
    }

    /** {@code url} without trailing slashes, or gitlab.com when empty. */
    public static String orDefault(@Nullable String url) {
        String n = normalized(url);
        return n != null ? n : DEFAULT_INSTANCE;
    }

    /**
     * Whether {@code server} is gitlab.com (#378), whose pictures are behind a limit of its
     * own (Cloudflare's), which self-hosted servers don't have.
     */
    public static boolean isGitLabCom(@Nullable String server) {
        String n = normalized(server);
        if (n == null) return false;
        try {
            String host = new java.net.URI(n.contains("://") ? n : "https://" + n).getHost();
            return host != null && host.equalsIgnoreCase(
                    new java.net.URI(DEFAULT_INSTANCE).getHost());
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    @Nullable
    private static String normalized(@Nullable String url) {
        if (url == null) return null;
        String s = url.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s.isEmpty() ? null : s;
    }
}
