package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.Response;

/**
 * A sign-in refused before it reached GitLab (#381): an access proxy in front of the server
 * (Cloudflare Access, …) answered 401 or 403, or sent on to its own login page, with a page of
 * its own rather than GitLab's JSON. The sign-in dialog then says to check the custom headers.
 * GitLab's own refusals are JSON and are left as they are, with their own messages. Plain Java
 * (OkHttp only), tested without a phone.
 */
public final class ProxyRefusal extends IOException {
    private final int mStatus;

    ProxyRefusal(int status) {
        super("Refused before GitLab: HTTP " + status);
        mStatus = status;
    }

    /** The final answer's status, e.g. 403, or 200 for a login page after a redirect. */
    public int getStatus() {
        return mStatus;
    }

    /** Whether {@code response}, the final one after redirects, is a proxy's and not GitLab's. */
    static boolean isFromProxy(Response response) {
        if (isJson(response.header("Content-Type"))) return false;
        int code = response.code();
        if (code == 401 || code == 403) return true;
        // A redirect not followed, or one followed to a page that isn't the API's answer
        if (response.isRedirect()) return true;
        Response prior = response.priorResponse();
        return prior != null && prior.isRedirect();
    }

    private static boolean isJson(@Nullable String contentType) {
        return contentType != null && contentType.toLowerCase(java.util.Locale.ROOT)
                .contains("json");
    }

    /**
     * For a sign-in's requests only (the token check and who signed in): a proxy's refusal
     * becomes a {@link ProxyRefusal}; everything else goes on unchanged.
     */
    public static final Interceptor SIGN_IN_CHECK = chain -> {
        Response response = chain.proceed(chain.request());
        if (isFromProxy(response)) {
            int code = response.code();
            response.close();
            throw new ProxyRefusal(code);
        }
        return response;
    };
}
