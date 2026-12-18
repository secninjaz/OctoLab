package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.Locale;

import okhttp3.HttpUrl;
import okhttp3.Request;

/**
 * For whom a profile picture or logo is loaded, decided once, when its view is bound (#378):
 * the account of the screen showing it (or a drawer row's, a notification's own), its server
 * and API address, and where the picture is kept. Every later step uses these, never the
 * account active by the time it runs: a logo queued before an account switch is still asked
 * for as, looked up on, signed in as and kept for the account it was bound for.
 * <p>
 * Plain Java (OkHttp only), so it's tested without a phone.
 */
public final class PictureTarget {
    /** The app's accounts: each one's server and how a server is named as a folder. */
    public interface Accounts {
        /** The server of {@code login}, e.g. "https://gitlab.example.com". */
        String serverOf(String login);

        /** The folder a server's pictures are kept in. */
        String folderOf(String server);
    }

    /** The account, {@link AccountScope#NONE} for a screen whose account is gone, or null. */
    @Nullable public final String account;
    /** Its server, without a trailing "/"; null when nothing is sent. */
    @Nullable public final String server;
    /** Where its profile pictures are kept: its server's folder (ids are per server). */
    public final String userScope;
    /** Where its logos are kept: its server's folder, then the account's (private logos). */
    public final String logoScope;

    private PictureTarget(@Nullable String account, @Nullable String server, String userScope,
            String logoScope) {
        this.account = account;
        this.server = server;
        this.userScope = userScope;
        this.logoScope = logoScope;
    }

    /** The target of {@code account}'s pictures. */
    public static PictureTarget of(@Nullable String account, Accounts accounts) {
        if (account == null || AccountScope.isNone(account)) {
            return new PictureTarget(account, null, "_", "_/@_");
        }
        String server = trimSlashes(accounts.serverOf(account));
        String folder = accounts.folderOf(server);
        return new PictureTarget(account, server, folder, folder + "/@" + accountFolder(account));
    }

    /** Whether anything may be asked for it: an account, and not one that's gone. */
    public boolean sends() {
        return server != null;
    }

    /** Its API's address, ending in "/"; null when nothing is sent. */
    @Nullable
    public String apiBase() {
        return server != null ? server + "/api/v4/" : null;
    }

    /** {@code builder} made as its account (the image client signs it in on its server). */
    public Request.Builder named(Request.Builder builder) {
        return ViewingAccount.as(builder, account);
    }

    /** The address of a project, to find its logo: on its account's server. */
    public String projectUrl(long projectId) {
        return apiBase() + "projects/" + projectId;
    }

    /** The address of a group, to find a logo up the groups: on its account's server. */
    public String groupUrl(long groupId) {
        return apiBase() + "groups/" + groupId;
    }

    /**
     * THE address of a group's logo: the API's avatar endpoint, which the app's token may
     * read (#313), with the version of GitLab's own address for it ({@code avatarUrl}'s
     * {@code ?v=}), so the kept logo is used until it changes.
     */
    public String groupAvatarUrl(long groupId, @Nullable String avatarUrl) {
        String url = apiBase() + "groups/" + groupId + "/avatar";
        HttpUrl parsed = avatarUrl != null ? HttpUrl.parse(absolute(avatarUrl)) : null;
        String version = parsed != null ? parsed.queryParameter("v") : null;
        if (version == null || version.isEmpty()) return url;
        HttpUrl withVersion = HttpUrl.parse(url);
        return withVersion != null
                ? withVersion.newBuilder().addQueryParameter("v", version).build().toString()
                : url;
    }

    /** {@code url} made absolute on its server when it's relative (/uploads/…). */
    public String absolute(String url) {
        return url.startsWith("/") && server != null ? server + url : url;
    }

    /**
     * An account key as a folder name: letters, digits, '.' and '-' as they are, any other
     * character as '_' and its four-digit code, so no two keys share one.
     */
    public static String accountFolder(@Nullable String login) {
        if (login == null) return "_";
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < login.length(); i++) {
            char c = login.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '-') {
                name.append(c);
            } else {
                name.append('_').append(String.format(Locale.ROOT, "%04x", (int) c));
            }
        }
        return name.length() == 0 || name.charAt(0) == '.' ? "_" + name : name.toString();
    }

    private static String trimSlashes(String url) {
        String s = url.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }
}
