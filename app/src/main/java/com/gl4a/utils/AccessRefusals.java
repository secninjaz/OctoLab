package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * THE way the app adapts to the access each account has (#378): a request GitLab answers only
 * for some accounts (admins, members, paid tiers) isn't sent where GitLab's own data already
 * says no (such as its "who am I" answer's is_admin), and otherwise is sent once: when GitLab
 * refuses it (401 or 403), that's remembered for the account and not asked again until the
 * account signs in again. Nothing is shown for it; what needs it is just left out.
 */
public final class AccessRefusals {
    private AccessRefusals() {
    }

    /** A user's memberships (GET /users/:id/memberships): GitLab answers admins only. */
    public static final String USER_MEMBERSHIPS = "user_memberships";

    /**
     * A group's epics (GET /groups/:id/epics): only where its top-level group's tier has them
     * (Premium or Ultimate; the whole instance's on GitLab Self-Managed).
     */
    public static String groupEpics(String groupPath) {
        String top = groupPath;
        int slash = top.indexOf('/');
        if (slash > 0) top = top.substring(0, slash);
        return "group_epics:" + top.toLowerCase(Locale.ROOT);
    }

    /**
     * Whether to ask: never when it was refused, and for an admins-only request only when
     * GitLab said the account is an admin ({@code isAdmin} null: not known yet, not asked).
     */
    static boolean shouldAsk(boolean adminsOnly, @Nullable Boolean isAdmin, boolean refused) {
        if (refused) return false;
        return !adminsOnly || Boolean.TRUE.equals(isAdmin);
    }

    /** Whether GitLab's answer {@code code} refuses the account (401, 403). */
    public static boolean isRefusal(int code) {
        return code == 401 || code == 403;
    }

    /** Whether {@code error} is GitLab refusing the account (401, 403). */
    public static boolean isRefusal(@Nullable Throwable error) {
        return error instanceof com.gl4a.ApiRequestException
                && isRefusal(((com.gl4a.ApiRequestException) error).getStatus());
    }

    /** Whether {@code login} may ask for {@code what} (see {@link #shouldAsk}). */
    public static boolean mayAsk(@Nullable String login, String what, boolean adminsOnly) {
        if (AccountScope.isNone(login)) return false;
        // Signed out there is no account to refuse: ask as 1.6.6 did, remembering nothing;
        // what only administrators may ask needs an account
        if (login == null) return !adminsOnly;
        com.gl4a.Gl4Application app = com.gl4a.Gl4Application.get();
        return shouldAsk(adminsOnly, app.isAdmin(login), app.isRefused(login, what));
    }

    /** GitLab refused {@code what} to {@code login}: not asked again until it signs in. */
    public static void remember(@Nullable String login, String what) {
        if (login == null || AccountScope.isNone(login)) return;
        com.gl4a.Gl4Application.get().rememberRefused(login, what);
    }

    /** {@link #remember} when {@code error} is a refusal; true if it was. */
    public static boolean rememberIfRefused(@Nullable String login, String what,
            @Nullable Throwable error) {
        if (!isRefusal(error)) return false;
        remember(login, what);
        return true;
    }
}
