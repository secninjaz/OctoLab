package com.gl4a.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.gl4a.ServiceFactory;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

/**
 * THE way a web view's pictures and files are loaded (the account taken once, when the web
 * view is set up, #378): through the image client, as every picture the app shows (comments,
 * the picture viewer, profile pictures and logos). So they go as the signed-in account on its
 * server only (at their API address, PictureAddresses), others without sign-in; a few at a
 * time per server, in the one shared queue, and waited for (PictureRequestGate). While GitLab
 * asks the app to wait, a picture the page couldn't get shows the app's loading picture, and
 * the page asks for it again by itself once the wait is over, as a comment's pictures do
 * (HttpImageGetter); nothing is asked during the wait. A web view sends no sign-in of its own.
 * Call from {@code shouldInterceptRequest}.
 */
public final class WebViewImages {
    private WebViewImages() {
    }

    /** Added to a picture's address when the page asks for it again after a wait. */
    static final String RETRY_PARAMETER = "octolab-retry";
    private static final Pattern RETRY = Pattern.compile("[?&]" + RETRY_PARAMETER + "=\\d+$");

    /** What a screen showing a web view does while its pictures wait (the picture viewer). */
    public interface WaitListener {
        /** GitLab asked to wait {@code waitMs} before the page's pictures can be asked again. */
        void onWaiting(long waitMs);

        /** The wait is over: the page asks for its pictures again. */
        void onAskingAgain();

        /**
         * A picture was asked again {@link #MAX_ASKING_AGAIN} times and GitLab still asks to
         * wait: it isn't asked again for this wait; it keeps the loading picture, and on a page
         * loading its pictures near the view it's asked again once it next comes near it.
         */
        default void onGaveUp() {
        }
    }

    // Each web view's pictures waiting to be asked again, its listener and its pending
    // asking again (any thread). Weak keys: a listener must not reach its web view strongly
    // (hold its screen weakly), and release() clears a web view's entries when it goes
    private static final Map<WebView, Set<String>> sWaiting = new WeakHashMap<>();
    private static final Map<WebView, WaitListener> sListeners = new WeakHashMap<>();
    private static final Map<WebView, Runnable> sPending = new WeakHashMap<>();
    // How often each picture of a web view's page was asked again after a wait
    private static final Map<WebView, Map<String, Integer>> sAttempts = new WeakHashMap<>();
    // Each web view's page's comment authors whose avatar it couldn't get (#392)
    private static final Map<WebView, Set<String>> sFailedAvatars = new WeakHashMap<>();
    /** A picture is asked again after a wait this often per page, at most (#378). */
    static final int MAX_ASKING_AGAIN = 3;

    /**
     * {@code listener} told about {@code view}'s waits; null: no longer. It must not hold the
     * web view or its screen strongly (a static class with a weak reference), as it's kept
     * against the web view until {@link #release}.
     */
    public static void setWaitListener(WebView view, @Nullable WaitListener listener) {
        synchronized (sWaiting) {
            if (listener == null) {
                sListeners.remove(view);
            } else {
                sListeners.put(view, listener);
            }
        }
    }

    /**
     * THE way a web view showing pictures loads a page (#378): the last page's waiting
     * pictures go ({@link #newPage}) on the main thread before the new page is loaded, so
     * before any of its pictures can be asked for. Done in onPageStarted, it came after a
     * picture answered at once (from the phone, during a wait) had already set its asking
     * again, which it then dropped: the picture viewer's countdown stopped at "1 s" and its
     * picture was never asked again.
     */
    public static void loadPage(WebView view, @Nullable String baseUrl, String html,
            @Nullable String mimeType) {
        newPage(view);
        view.loadDataWithBaseURL(baseUrl, html, mimeType, "utf-8", null);
    }

    /**
     * {@code view} starts showing a new page ({@link #loadPage}: a refresh, a recycled row
     * with other content): the old page's pictures waiting to be asked again, and how often
     * each was, go, so the new page's get their own {@link #MAX_ASKING_AGAIN} (#378). Its
     * listener stays.
     */
    public static void newPage(WebView view) {
        Runnable pending;
        synchronized (sWaiting) {
            sWaiting.remove(view);
            sAttempts.remove(view);
            sFailedAvatars.remove(view);
            pending = sPending.remove(view);
        }
        if (pending != null) view.removeCallbacks(pending);
    }

    /**
     * {@code view} is going (its screen destroyed, the preview detached): its listener, its
     * waiting pictures and its pending asking again are dropped (#378).
     */
    public static void release(WebView view) {
        Runnable pending;
        synchronized (sWaiting) {
            sListeners.remove(view);
            sWaiting.remove(view);
            sAttempts.remove(view);
            sFailedAvatars.remove(view);
            pending = sPending.remove(view);
        }
        if (pending != null) view.removeCallbacks(pending);
    }

    /**
     * The answer to a web view's picture or file request; null for anything else (the page
     * itself, another site's files) and when it couldn't be asked.
     */
    @Nullable
    public static WebResourceResponse intercept(WebView view, WebResourceRequest request,
            @Nullable String login) {
        if (request.isForMainFrame() || !"GET".equalsIgnoreCase(request.getMethod())) {
            return null;
        }
        // The page asking again after a wait: the same picture
        String url = withoutRetry(request.getUrl().toString());
        if (AccountScope.isNone(login)) {
            // A screen whose account is gone: nothing is asked, nor by the web view itself
            return empty(403);
        }
        if (AvatarHandler.isWebAvatar(url)) {
            // A comment card's avatar (WebCommentCards, #392): as a row shows it, for this
            // screen's account, never asked for at its made-up address
            Set<String> failed;
            synchronized (sWaiting) {
                failed = sFailedAvatars.get(view);
                if (failed == null) {
                    failed = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
                    sFailedAvatars.put(view, failed);
                }
            }
            return AvatarHandler.webAvatar(view.getContext(), url, login, failed);
        }
        String video = HtmlAddresses.videoOfTile(url);
        if (video != null) {
            return videoTile(view, url, video, login);
        }
        boolean onServer = login != null
                && TokenScope.isOnServer(url, ServiceFactory.serverOf(login));
        // Pictures from anywhere through the shared queue and waits (other servers without
        // sign-in); files and videos only from the account's server, as before
        if (!onServer && !(isPicture(request) && url.startsWith("http"))) {
            return null;
        }
        return proxy(view, url, request, login);
    }

    /** {@code url} without the page's marker for asking again. */
    static String withoutRetry(String url) {
        return RETRY.matcher(url).replaceFirst("");
    }

    /** Whether the web view asks for a picture (an {@code <img>}), not a file or video. */
    private static boolean isPicture(WebResourceRequest request) {
        String accept = request.getRequestHeaders().get("Accept");
        return accept != null && accept.startsWith("image/");
    }

    /**
     * A video's tile in a web view (HtmlAddresses.withVideoTiles, #378): its first frame with
     * a play button, as in a comment, read with as few bytes as the frame needs and kept
     * (VideoFrames), so opening the page again asks for nothing. While GitLab asks to wait,
     * the app's loading picture, and asked again once the wait is over; when no answer came,
     * the loading picture too, asked again when it next comes near the view; the tile without
     * its frame only when the frame can't be read otherwise. Signed in on the
     * account's server only, as any picture; never null, so the made-up address isn't asked
     * for.
     */
    private static WebResourceResponse videoTile(WebView view, String tileUrl, String videoUrl,
            @Nullable String login) {
        android.util.DisplayMetrics metrics =
                android.content.res.Resources.getSystem().getDisplayMetrics();
        Bitmap frame;
        try {
            // Kept at the same width whichever way the phone is turned (#378)
            frame = VideoFrames.firstFrame(
                    ServiceFactory.getImageHttpClient(login), login, videoUrl,
                    VideoFrames.frameWidth());
        } catch (java.io.IOException e) {
            // No answer came (no connection, broken off), e.g. when asked again right after
            // a wait: the loading picture, and asked again when it next comes near the view,
            // as a picture given up on; the frameless tile stayed for good (#378)
            view.post(() -> view.evaluateJavascript(nearViewAgainScript(tileUrl), null));
            return loadingPicture(view.getContext());
        }
        if (frame == null && askAgainAfterWait(view, tileUrl,
                PictureRequestGate.waitLeftForUrlMs(videoUrl))) {
            // GitLab asked to wait: the app's loading picture, as for any picture, until the
            // page asks again; a tile without its frame looked like a blank video (#378)
            return loadingPicture(view.getContext());
        }
        // The tile without its frame as wide as its frame would be, as in a comment (#378)
        int tileWidth = Math.min(Math.round(320 * metrics.density), VideoFrames.frameWidth());
        Bitmap tile = VideoFrames.tile(frame, tileWidth, metrics.density);
        return png(tile);
    }

    @Nullable
    private static WebResourceResponse proxy(WebView view, String urlStr,
            WebResourceRequest request, @Nullable String login) {
        okhttp3.Response resp = null;
        try {
            okhttp3.OkHttpClient client = ServiceFactory.getImageHttpClient(login);
            // The image client adds the account's token, in the header its kind needs (#70),
            // on its server only
            okhttp3.Request.Builder rb = new okhttp3.Request.Builder()
                    .url(urlStr);
            // Videos are fetched in ranges, so they play and seek without being downloaded whole
            String range = request.getRequestHeaders().get("Range");
            if (range != null) rb.header("Range", range);
            resp = client.newCall(rb.build()).execute();
            if (!resp.isSuccessful() || resp.body() == null) {
                int code = resp.code();
                resp.close();
                long waitMs = PictureRequestGate.waitLeftForUrlMs(urlStr);
                if (waitMs > 0 && isPicture(request)
                        && askAgainAfterWait(view, urlStr, waitMs)) {
                    // GitLab asked to wait (or the gate answered for it): the app's loading
                    // picture now, asked again by the page once the wait is over (#378)
                    return loadingPicture(view.getContext());
                }
                // GitLab's answer, not null: the web view would ask again itself, without the
                // sign-in and without waiting (#378). A web view takes no redirect here.
                if (code < 400 || code > 599) code = 502;
                return empty(code);
            }
            String ct = resp.header("Content-Type", "application/octet-stream");
            // Guess MIME for octet-stream (GitLab returns this for PNG uploads).
            if (ct == null || ct.startsWith("application/octet-stream")) {
                String guessed = java.net.URLConnection.guessContentTypeFromName(urlStr);
                if (guessed != null) ct = guessed;
            }
            // Strip charset suffix — encoding for binary must be null.
            int semi = ct != null ? ct.indexOf(';') : -1;
            if (semi > 0) ct = ct.substring(0, semi).trim();
            Map<String, String> headers = new HashMap<>();
            for (String name : new String[] { "Content-Length", "Content-Range", "Accept-Ranges" }) {
                String value = resp.header(name);
                if (value != null) headers.put(name, value);
            }
            String reason = !TextUtils.isEmpty(resp.message()) ? resp.message() : "OK";
            // Streamed rather than read into memory; the WebView closes the stream, which
            // releases the response. null encoding = binary/raw.
            return new WebResourceResponse(ct, null, resp.code(), reason, headers,
                    resp.body().byteStream());
        } catch (Exception e) {
            if (resp != null) resp.close();
            // An answer, not null: the web view would ask itself, without sign-in and with
            // the page's asking-again marker
            return empty(502);
        }
    }

    /**
     * {@code url} (a picture of {@code view}'s page) asked for again by the page once the wait
     * GitLab gave is over, with the others of the page waiting with it, in one go (#378); at
     * most {@link #MAX_ASKING_AGAIN} times in a row. Then it's given up for this wait: it
     * waits for the view again ({@link #nearViewAgainScript}), with its own tries. Whether the
     * loading picture is shown meanwhile (false when there's no wait).
     */
    private static boolean askAgainAfterWait(WebView view, String url, long waitMs) {
        if (waitMs <= 0) return false;
        WaitListener listener;
        boolean first;
        synchronized (sWaiting) {
            Map<String, Integer> attempts = sAttempts.get(view);
            if (attempts == null) {
                attempts = new HashMap<>();
                sAttempts.put(view, attempts);
            }
            Integer done = attempts.get(url);
            if (done != null && done >= MAX_ASKING_AGAIN) {
                // Given up for this wait: still the loading picture, not a broken one, and
                // asked again when it next comes near the view, with its own tries (#378)
                attempts.remove(url);
                WaitListener gaveUp = sListeners.get(view);
                view.post(() -> {
                    view.evaluateJavascript(nearViewAgainScript(url), null);
                    if (gaveUp != null) gaveUp.onGaveUp();
                });
                return true;
            }
            attempts.put(url, done == null ? 1 : done + 1);
            Set<String> waiting = sWaiting.get(view);
            first = waiting == null;
            if (first) {
                waiting = new LinkedHashSet<>();
                sWaiting.put(view, waiting);
            }
            waiting.add(url);
            listener = sListeners.get(view);
        }
        if (!first) return true;
        if (listener != null) view.post(() -> listener.onWaiting(waitMs));
        // A little after the wait, so the gate lets it through; dropped by release()
        // Holding the web view weakly: it's kept against the web view (sPending)
        java.lang.ref.WeakReference<WebView> ref = new java.lang.ref.WeakReference<>(view);
        Runnable again = () -> {
            WebView shown = ref.get();
            if (shown != null) askAgain(shown);
        };
        synchronized (sWaiting) {
            sPending.put(view, again);
        }
        view.postDelayed(again, waitMs + 500);
        return true;
    }

    /** On the main thread: the page asks again for its pictures that waited. */
    private static void askAgain(WebView view) {
        Set<String> waiting;
        WaitListener listener;
        synchronized (sWaiting) {
            waiting = sWaiting.remove(view);
            listener = sListeners.get(view);
            sPending.remove(view);
        }
        if (waiting == null || waiting.isEmpty()) return;
        if (listener != null) listener.onAskingAgain();
        view.evaluateJavascript(askAgainScript(waiting), null);
    }

    /**
     * {@code url}'s pictures in the page wait for the view again (HtmlAddresses.NEAR_VIEW_AGAIN)
     * on a page loading its pictures near the view; elsewhere they keep the loading picture.
     */
    static String nearViewAgainScript(String url) {
        org.json.JSONArray list = new org.json.JSONArray();
        list.put(url);
        return "window." + HtmlAddresses.NEAR_VIEW_AGAIN + "&&window."
                + HtmlAddresses.NEAR_VIEW_AGAIN + "(" + list + ");";
    }

    /**
     * Sets each of {@code urls}' pictures in the page to its address again, marked
     * ({@link #RETRY_PARAMETER}) so the web view asks rather than reusing the loading picture.
     */
    static String askAgainScript(Set<String> urls) {
        org.json.JSONArray list = new org.json.JSONArray();
        for (String url : urls) list.put(url);
        // A #fragment isn't part of the address asked for: compared without it, and kept
        return "(function(u){var n=Date.now(),im=document.images;"
                + "for(var i=0;i<im.length;i++){"
                + "var s=im[i].src,h='',k=s.indexOf('#');"
                + "if(k>=0){h=s.substring(k);s=s.substring(0,k);}"
                + "var b=s.replace(/[?&]" + RETRY_PARAMETER + "=\\d+$/,'');"
                + "if(u.indexOf(b)>=0)im[i].src=b+(b.indexOf('?')<0?'?':'&')+'"
                + RETRY_PARAMETER + "='+n+h;"
                + "}})(" + list + ");";
    }

    /** The app's loading picture (image_loading), as a comment shows while it loads. */
    private static WebResourceResponse loadingPicture(Context context) {
        Drawable d = ContextCompat.getDrawable(context, com.gl4a.R.drawable.image_loading);
        int w = d != null ? Math.max(1, d.getIntrinsicWidth()) : 1;
        int h = d != null ? Math.max(1, d.getIntrinsicHeight()) : 1;
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        if (d != null) {
            d.setBounds(0, 0, w, h);
            d.draw(new Canvas(bitmap));
        }
        return png(bitmap);
    }

    private static WebResourceResponse png(Bitmap bitmap) {
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, png);
        bitmap.recycle();
        Map<String, String> headers = new HashMap<>();
        // Never kept by the web view: the real picture comes in its place later
        headers.put("Cache-Control", "no-store");
        return new WebResourceResponse("image/png", null, 200, "OK", headers,
                new java.io.ByteArrayInputStream(png.toByteArray()));
    }

    private static WebResourceResponse empty(int code) {
        return new WebResourceResponse("text/plain", null, code, "Not loaded",
                new HashMap<>(), new java.io.ByteArrayInputStream(new byte[0]));
    }
}
