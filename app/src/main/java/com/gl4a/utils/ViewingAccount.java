package com.gl4a.utils;

import androidx.annotation.Nullable;

import okhttp3.Interceptor;
import okhttp3.Request;

/**
 * The account a picture, file or video request is made as, named on the OkHttp request (#378).
 * Not a concept of its own: the account is the screen's ({@link ScreenAccount#loginOf}, taken
 * when the view is bound or the loader made), or the work's ({@link AccountScope}) where no
 * screen exists; this only carries it to the image client, which signs the request in as that
 * account, its token going to that account's own server only, on every hop
 * ({@link TokenScope}). Content on any other server, another of the user's accounts' too,
 * loads without sign-in. A request naming no account gets no token, and one named
 * {@link AccountScope#NONE} (a screen whose account is gone) isn't sent at all.
 * <p>
 * Plain Java (OkHttp only), so it's tested without a phone.
 */
public final class ViewingAccount {
    private ViewingAccount() {
    }

    /** The account named on a request. */
    private static final class Tag {
        final String login;

        Tag(String login) {
            this.login = login;
        }
    }

    /** {@code builder} made as {@code login}'s account; null names none (no token). */
    public static Request.Builder as(Request.Builder builder, @Nullable String login) {
        return builder.tag(Tag.class, login != null ? new Tag(login) : null);
    }

    /** The account named on {@code request}, or null: then it goes without sign-in. */
    @Nullable
    public static String of(Request request) {
        Tag tag = request.tag(Tag.class);
        return tag != null ? tag.login : null;
    }

    /**
     * A client's first step naming {@code login} on every request that names none: the image
     * client of a screen or loader, made once with its account (ServiceFactory).
     */
    public static Interceptor naming(@Nullable String login) {
        return chain -> {
            Request request = chain.request();
            if (login == null || request.tag(Tag.class) != null) return chain.proceed(request);
            return chain.proceed(as(request.newBuilder(), login).build());
        };
    }
}
