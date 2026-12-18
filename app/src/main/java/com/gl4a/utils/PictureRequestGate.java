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
 * on only made the wait longer. Saved pictures keep showing meanwhile. Without a Retry-After,
 * a minute, twice as long each time it's said again soon after a wait (#378).</li>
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
    /** The longest a wait grows to when "too many requests" comes again right after one. */
    private static final long MAX_BACK_OFF_MS = 10 * 60_000;
    private static final long REFUSED_FOR_MS = 10 * 60_000;

    // Server → when it may be asked again
    private static final Map<String, Long> sWaitUntil = new HashMap<>();
    // Server → the wait it was last given and when that wait ends, while its server keeps
    // saying "too many requests" (no other answer from it since): the next one, if it comes
    // soon after, is twice as long (#378)
    private static final Map<String, long[]> sLastWait = new HashMap<>();
    // Account and address → when it may be asked again, and GitLab's answer till then
    private static final Map<String, long[]> sRefused = new HashMap<>();

    /** The account the request is sent as, for refusals; null when none. */
    public interface AccountOf {
        String accountFor(Request request);
    }

    /**
     * The stamp of the account a request is sent as ({@link #accountStamp}), which a copy kept
     * on the phone must carry to be shown to it during a wait; null when none.
     */
    public interface StampOf {
        @androidx.annotation.Nullable
        String stampFor(Request request);
    }

    /** The clock the waits run on; a test's own in tests. */
    interface Clock {
        long now();
    }

    private static Clock sClock = SystemClock::elapsedRealtime;

    static void setClockForTests(Clock clock) {
        sClock = clock;
    }

    /** The phone's clock again, and no waits or refusals (after a test). */
    static void resetForTests() {
        sClock = SystemClock::elapsedRealtime;
        synchronized (PictureRequestGate.class) {
            sWaitUntil.clear();
            sLastWait.clear();
            sRefused.clear();
        }
    }

    /** {@code host} asks to wait {@code waitMs} from now, as after a 429 (tests). */
    static void waitForTests(String host, long waitMs) {
        synchronized (PictureRequestGate.class) {
            sWaitUntil.put(host, sClock.now() + waitMs);
        }
    }

    /**
     * The header a copy kept on the phone carries: the stamp of the account it was asked for
     * with its sign-in ({@link #accountStamp}), or {@link #PUBLIC} when it was asked for
     * without any (another site, a public picture), never the account's name (#378).
     */
    public static final String ACCOUNT_HEADER = "X-OctoLab-Account";
    public static final String PUBLIC = "public";

    /**
     * An account's stamp: a hash of its key and its server, so one account's private picture
     * kept on the phone is never shown to another account (#378), without the key itself
     * being written to the phone's store.
     */
    public static String accountStamp(String login, String server) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(
                    (login + "@" + server).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 12; i++) hex.append(String.format("%02x", hash[i]));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * {@code response} to {@code hop} as the image client keeps it: stamped with the account
     * it was asked for with its sign-in, or {@link #PUBLIC} when the hop carried none.
     */
    public static Response stamped(Response response, Request hop,
            @androidx.annotation.Nullable String accountStamp) {
        boolean signedIn = hop.header(AccountAuth.TOKEN_HEADER) != null
                || hop.header(AccountAuth.OAUTH_HEADER) != null;
        return response.newBuilder()
                .header(ACCOUNT_HEADER, signedIn && accountStamp != null ? accountStamp : PUBLIC)
                .build();
    }

    /**
     * THE way the image client keeps an answer to {@code hop} (its network interceptor, #378):
     * showable during waits ({@link #showableDuringWaits}) and stamped with the account
     * ({@link #stamped}).
     */
    public static Response keptAnswer(Response response, Request hop,
            @androidx.annotation.Nullable String accountStamp) {
        return stamped(showableDuringWaits(response), hop, accountStamp);
    }

    /** Whether a kept copy may be shown to the account with {@code stamp}: its own, or public. */
    static boolean keptFor(Response kept, @androidx.annotation.Nullable String stamp) {
        String keptStamp = kept.header(ACCOUNT_HEADER);
        return keptStamp != null && (PUBLIC.equals(keptStamp) || keptStamp.equals(stamp));
    }

    /** Marks a profile picture or logo request: refusals are remembered for these only. */
    private static final class Picture {
        static final Picture INSTANCE = new Picture();
    }

    /** THE start of a profile picture or logo request (AvatarHandler's downloads and lookups). */
    public static Request.Builder pictureRequest() {
        return new Request.Builder().tag(Picture.class, Picture.INSTANCE);
    }

    /**
     * How long {@code host} is still not asked, after it said "too many requests"; 0 when it
     * may be asked. Profile pictures wait for it instead of trying Gravatar or other ways
     * meanwhile, and are asked again when it's over (#378).
     */
    public static long waitLeftMs(@androidx.annotation.Nullable String host) {
        if (host == null) return 0;
        synchronized (PictureRequestGate.class) {
            Long until = sWaitUntil.get(host);
            long left = until != null ? until - sClock.now() : 0;
            return Math.max(left, 0);
        }
    }

    /** {@link #waitLeftMs} for the server of {@code url}; 0 for none or no address. */
    public static long waitLeftForUrlMs(@androidx.annotation.Nullable String url) {
        okhttp3.HttpUrl parsed = url != null ? okhttp3.HttpUrl.parse(url) : null;
        return parsed != null ? waitLeftMs(parsed.host()) : 0;
    }

    private final AccountOf mAccountOf;
    private final StampOf mStampOf;

    public PictureRequestGate(AccountOf accountOf, StampOf stampOf) {
        mAccountOf = accountOf;
        mStampOf = stampOf;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        String host = request.url().host();
        boolean picture = request.tag(Picture.class) != null;
        String refusedKey = picture ? mAccountOf.accountFor(request) + "|" + request.url() : null;
        long now = sClock.now();
        boolean waiting = false;
        synchronized (PictureRequestGate.class) {
            Long until = sWaitUntil.get(host);
            if (until != null) {
                if (now < until) {
                    waiting = true;
                } else {
                    sWaitUntil.remove(host);
                }
            }
        }
        if (waiting) {
            // Only what's already stored, without asking the server: comment images and
            // attachments seen before still show, to the account they were kept for
            return keptDuringWait(chain, request, mStampOf.stampFor(request));
        }
        synchronized (PictureRequestGate.class) {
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

        Response response;
        try {
            response = chain.proceed(request);
            if (response.networkResponse() == null && response.cacheResponse() != null
                    && response.isSuccessful()) {
                String stamp = mStampOf.stampFor(request);
                if (!keptFor(response, stamp)) {
                    // Kept for another account, or not stamped (still fresh): never shown to
                    // this one; asked about again with its own sign-in, conditionally (max-age
                    // 0: the kept copy's ETag or date), so a "not modified" answer stamps it
                    // for this account too without downloading it again (#378)
                    response.close();
                    response = chain.proceed(request.newBuilder()
                            .cacheControl(new okhttp3.CacheControl.Builder()
                                    .maxAge(0, java.util.concurrent.TimeUnit.SECONDS).build())
                            .build());
                }
            }
        } catch (WaitBegan e) {
            // Queued, and GitLab asked to wait meanwhile: not sent (TURNS), answered here as
            // any request during the wait, without lengthening it (#356, #378)
            return answer(request, 429, "Waiting");
        }
        int code = response.code();
        if (code == 429) {
            long wait = waitAfterTooMany(host, response.header("Retry-After"));
            if (wait > 0) {
                DebugLogger.get().log("Image", "Waiting " + (wait / 1000) + " s before asking "
                        + host + " for pictures and files again (too many requests)");
            }
        } else if (picture && (code == 401 || code == 403 || code == 404 || code == 410)) {
            synchronized (PictureRequestGate.class) {
                sRefused.put(refusedKey,
                        new long[] { sClock.now() + REFUSED_FOR_MS, code });
            }
        }
        if (code != 429 && response.networkResponse() != null) {
            answeredAfterWaits(host);
        }
        return response;
    }

    /**
     * Starts {@code host}'s wait after its "too many requests" (#356, #378): as long as its
     * Retry-After says when it sends one; else a minute, and twice the last wait when it said
     * so again within {@link #MAX_BACK_OFF_MS} of that wait's end (no other answer from it
     * since), up to {@link #MAX_BACK_OFF_MS}, so that a server still refusing isn't asked again
     * every minute; said again only later, a minute again. Answers to requests
     * sent before the wait began don't lengthen a wait already running. Returns the wait
     * begun, or 0 when one was running.
     */
    static long waitAfterTooMany(String host, @androidx.annotation.Nullable String retryAfter) {
        Long seconds = com.gl4a.ApiRequestException.retryAfterSeconds(retryAfter);
        long now = sClock.now();
        synchronized (PictureRequestGate.class) {
            Long until = sWaitUntil.get(host);
            if (until != null && now < until) {
                // Sent with the one that began it; only a longer Retry-After counts
                if (seconds != null && seconds > 0) {
                    long end = Math.max(until, now + Math.min(seconds * 1000, MAX_WAIT_MS));
                    sWaitUntil.put(host, end);
                    long[] last = sLastWait.get(host);
                    if (last != null) last[1] = end;
                }
                return 0;
            }
            long[] last = sLastWait.get(host);
            long wait;
            if (seconds != null && seconds > 0) {
                wait = Math.min(seconds * 1000, MAX_WAIT_MS);
            } else if (last != null && now - last[1] <= MAX_BACK_OFF_MS) {
                wait = Math.max(DEFAULT_WAIT_MS, Math.min(last[0] * 2, MAX_BACK_OFF_MS));
            } else {
                wait = DEFAULT_WAIT_MS;
            }
            sWaitUntil.put(host, now + wait);
            sLastWait.put(host, new long[] { wait, now + wait });
            return wait;
        }
    }

    /**
     * {@code host} answered a request sent after its waits (no wait running) with anything but
     * "too many requests", a 404 too: it answers again, so the next "too many requests" waits a
     * minute again, or its Retry-After.
     */
    static void answeredAfterWaits(String host) {
        long now = sClock.now();
        synchronized (PictureRequestGate.class) {
            if (!sLastWait.containsKey(host)) return;
            Long until = sWaitUntil.get(host);
            if (until == null || now >= until) sLastWait.remove(host);
        }
    }

    /**
     * During a wait: the copy kept on the phone, whatever its age, when it was kept for this
     * account or without any sign-in; anything else, an unstamped copy included (none should
     * be left: the store's folder is new), answered by the gate as not kept (#378).
     */
    private static Response keptDuringWait(Chain chain, Request request,
            @androidx.annotation.Nullable String stamp) throws IOException {
        Response kept = chain.proceed(request.newBuilder()
                .cacheControl(okhttp3.CacheControl.FORCE_CACHE).build());
        if (!kept.isSuccessful() || keptFor(kept, stamp)) return kept;
        kept.close();
        return answer(request, 504, "Not kept for this account");
    }

    /** Pictures and files asked of one server at once, at most (#378). */
    static final int AT_ONCE = 4;
    /** How often a request waiting for its turn checks whether it was cancelled. */
    private static final long TURN_CHECK_MS = 250;
    /** A host's turns, and how many requests use them now (waiting or sent). */
    private static final class Turns {
        final java.util.concurrent.Semaphore turns =
                new java.util.concurrent.Semaphore(AT_ONCE, true);
        int users;
    }

    // Host → its turns, only while a request uses them: removed when idle
    private static final Map<String, Turns> sTurns = new HashMap<>();

    /**
     * THE queue of every picture and file the app shows (comments, web views, the picture
     * viewer, profile pictures and logos), a network interceptor of the image client (#378):
     * a hop is sent once fewer than {@link #AT_ONCE} others to its host are waiting for their
     * answer, in the order they came. A wiki page asked gitlab.com for 16 pictures within a
     * second and got "too many requests" for the rest. Per hop, so an answer from the phone's
     * store never waits, a redirect to a file store or the API-then-web fallback isn't held
     * on one turn, and profile pictures kept on the phone don't queue behind a page's
     * pictures. The turn ends when the answer's headers are in; a body still being read (a
     * video, a download) doesn't hold it. A call cancelled while waiting stops waiting.
     */
    public static final Interceptor TURNS = chain -> {
        String host = chain.request().url().host();
        Turns entry;
        synchronized (PictureRequestGate.class) {
            entry = sTurns.get(host);
            if (entry == null) {
                entry = new Turns();
                sTurns.put(host, entry);
            }
            entry.users++;
        }
        java.util.concurrent.Semaphore turns = entry.turns;
        try {
            try {
                while (!turns.tryAcquire(TURN_CHECK_MS,
                        java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    if (chain.call().isCanceled()) {
                        throw new java.io.IOException("Canceled while waiting its turn");
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.io.InterruptedIOException("Interrupted while waiting its turn");
            }
            if (waitLeftMs(host) > 0) {
                // The server asked to wait while this one queued: not sent, so it doesn't
                // lengthen the wait (#356); the gate answers it (a network interceptor can't)
                turns.release();
                throw new WaitBegan();
            }
            try {
                return chain.proceed(chain.request());
            } finally {
                turns.release();
            }
        } finally {
            synchronized (PictureRequestGate.class) {
                if (--entry.users == 0 && sTurns.get(host) == entry) sTurns.remove(host);
            }
        }
    };

    /**
     * A queued request not sent, as its server asked to wait meanwhile (TURNS). An
     * InterruptedIOException, so OkHttp doesn't try it again on another connection.
     */
    static final class WaitBegan extends java.io.InterruptedIOException {
        WaitBegan() {
            super("The server asked to wait while this request waited its turn");
        }
    }

    /**
     * {@code response} as the image client keeps it: without {@code must-revalidate} (or
     * {@code proxy-revalidate}), so the copy kept on the phone can still be shown from the
     * phone while its server asks to wait (the gate's FORCE_CACHE, #356), however old (#378).
     * GitLab sends its uploads with "max-age=60, private, must-revalidate", and OkHttp never
     * shows a copy older than its max-age when it must be revalidated, even when asked only
     * for what's kept: a wiki page reopened during a wait showed every picture it had shown a
     * minute before as loading. Outside a wait nothing changes: a copy older than its max-age
     * is still asked about again (conditionally, with its ETag) before it's shown.
     */
    public static Response showableDuringWaits(Response response) {
        // Every Cache-Control line: a server may split its directives over several
        java.util.List<String> lines = response.headers("Cache-Control");
        if (lines.isEmpty()) return response;
        String all = String.join(",", lines);
        String lower = all.toLowerCase(java.util.Locale.ROOT);
        if (!lower.contains("must-revalidate") && !lower.contains("proxy-revalidate")) {
            return response;
        }
        StringBuilder kept = new StringBuilder();
        for (String directive : all.split(",")) {
            String d = directive.trim();
            String name = d.toLowerCase(java.util.Locale.ROOT);
            if (d.isEmpty() || name.equals("must-revalidate") || name.equals("proxy-revalidate")) {
                continue;
            }
            if (kept.length() > 0) kept.append(", ");
            kept.append(d);
        }
        Response.Builder builder = response.newBuilder();
        if (kept.length() == 0) {
            builder.removeHeader("Cache-Control");
        } else {
            builder.header("Cache-Control", kept.toString());
        }
        return builder.build();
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
