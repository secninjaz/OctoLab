package com.gl4a.utils;

import android.os.SystemClock;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import okhttp3.Interceptor;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * THE gate for the image client's requests (#356): profile pictures and logos, and also
 * images in descriptions and comments, attachments and files.
 * <ul>
 * <li>A server that said "too many requests" (429) isn't asked again before the wait it gave
 * (Retry-After), for any of them: gitlab.com counts these downloads per address, and asking
 * on only made the wait longer. Saved pictures keep showing meanwhile.</li>
 * <li>A profile picture or logo ({@link #pictureRequest}) refused to an account (401, 403,
 * 404, 410) isn't asked for again by that account for a while: one logo was asked for five
 * times in sixteen seconds, once per row showing it. An attachment or image the user opens
 * is always asked for again.</li>
 * </ul>
 * Answers it gives itself carry {@link #HEADER}, so they're never mistaken for GitLab's.
 */
public final class PictureRequestGate implements Interceptor {
    public static final String HEADER = "X-OctoLab-Gate";

    private static final long DEFAULT_WAIT_MS = 60_000;
    private static final long MAX_WAIT_MS = 30 * 60_000;
    private static final long REFUSED_FOR_MS = 10 * 60_000;

    // Server → when it may be asked again
    private static final Map<String, Long> sWaitUntil = new HashMap<>();
    // Account and address → when it may be asked again, and GitLab's answer till then
    private static final Map<String, long[]> sRefused = new HashMap<>();

    /** The account the request is sent as, for refusals; null when none. */
    public interface AccountOf {
        String accountFor(Request request);
    }

    /** Marks a profile picture or logo request: refusals are remembered for these only. */
    private static final class Picture {
        static final Picture INSTANCE = new Picture();
    }

    /** THE start of a profile picture or logo request (AvatarHandler's downloads and lookups). */
    public static Request.Builder pictureRequest() {
        return new Request.Builder().tag(Picture.class, Picture.INSTANCE);
    }

    private final AccountOf mAccountOf;

    public PictureRequestGate(AccountOf accountOf) {
        mAccountOf = accountOf;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        String host = request.url().host();
        boolean picture = request.tag(Picture.class) != null;
        String refusedKey = picture ? mAccountOf.accountFor(request) + "|" + request.url() : null;
        long now = SystemClock.elapsedRealtime();
        synchronized (PictureRequestGate.class) {
            Long until = sWaitUntil.get(host);
            if (until != null) {
                if (now < until) {
                    // Only what's already stored, without asking the server: comment images
                    // and attachments seen before still show; OkHttp answers 504 for the rest
                    return chain.proceed(request.newBuilder()
                            .cacheControl(okhttp3.CacheControl.FORCE_CACHE).build());
                }
                sWaitUntil.remove(host);
            }
            long[] refused = picture ? sRefused.get(refusedKey) : null;
            if (refused != null) {
                if (now < refused[0]) {
                    DebugLogger.get().log("Image", "Not asking again (refused "
                            + refused[1] + " recently): " + request.url().encodedPath());
                    return answer(request, (int) refused[1], "Refused before");
                }
                sRefused.remove(refusedKey);
            }
        }

        Response response = chain.proceed(request);
        int code = response.code();
        if (code == 429) {
            long wait = retryAfterMs(response.header("Retry-After"));
            synchronized (PictureRequestGate.class) {
                sWaitUntil.put(host, SystemClock.elapsedRealtime() + wait);
            }
            DebugLogger.get().log("Image", "Waiting " + (wait / 1000) + " s before asking "
                    + host + " for pictures and files again (too many requests)");
        } else if (picture && (code == 401 || code == 403 || code == 404 || code == 410)) {
            synchronized (PictureRequestGate.class) {
                sRefused.put(refusedKey,
                        new long[] { SystemClock.elapsedRealtime() + REFUSED_FOR_MS, code });
            }
        }
        return response;
    }

    private static long retryAfterMs(String header) {
        Long seconds = com.gl4a.ApiRequestException.retryAfterSeconds(header);
        return seconds != null && seconds > 0
                ? Math.min(seconds * 1000, MAX_WAIT_MS) : DEFAULT_WAIT_MS;
    }

    private static Response answer(Request request, int code, String message) {
        return new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(message)
                .header(HEADER, "1")
                .body(ResponseBody.create("", (okhttp3.MediaType) null))
                .build();
    }
}
