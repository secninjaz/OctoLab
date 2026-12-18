package com.gl4a.utils;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

/**
 * The app's side of {@link HeadingAnchors#LINK_SCRIPT} (#378): a web view that doesn't scroll
 * itself, as tall as its content (a note shown as a web page in a list, a project's README in
 * the About tab's scroll view), shows the heading a "#x" link goes to by asking the list or
 * scroll view around it to bring that place to its top.
 * Attach this only to web views as tall as their content: their page then never scrolls itself
 * (HeadingAnchors.LINK_SCRIPT); a web view that scrolls its own page goes there itself. Attach
 * once per web view.
 */
public final class WebViewAnchors {
    private WebViewAnchors() {
    }

    /** Lets {@code webView}'s page ask for a place to be shown. */
    public static void attach(WebView webView) {
        if (webView.getTag(com.gl4a.R.id.webview_anchors) != null) return;
        webView.setTag(com.gl4a.R.id.webview_anchors, Boolean.TRUE);
        webView.addJavascriptInterface(new Shower(webView), "OctoLabAnchors");
    }

    /**
     * Asks the nearest list or scroll view around {@code webView} to show {@code rect} (in the
     * web view's content coordinates), directly: not through the web view's own
     * requestRectangleOnScreen, which a web view may hold back while a touch is down or just
     * after (GitLabWebView), which is exactly when a link was tapped; and as the user's scroll
     * (TouchScrollGuard.userScroll), which the list or page around it takes though a touch's
     * scrolls are held. Offset as the framework does it on the way up.
     * <p>
     * The rectangle is made exactly as tall as the scroller's own space (at least the
     * heading's height): the stock NestedScrollView and RecyclerView then put its top at
     * theirs, going down and going up alike. A taller one (the screen's height) made them
     * align its bottom when going up, or not scroll when the heading was just above (#378).
     */
    static void showInScroller(WebView webView, Rect rect) {
        Rect position = new Rect(rect);
        View child = webView;
        ViewParent parent = child.getParent();
        while (parent instanceof ViewGroup) {
            if (isScroller(parent)) {
                // The user's scroll: past the hold of the touch that tapped the link (#378)
                ViewGroup scroller = (ViewGroup) parent;
                int space = scroller.getHeight() - scroller.getPaddingTop()
                        - scroller.getPaddingBottom();
                position.bottom = position.top + Math.max(position.height(), space);
                View shown = child;
                com.gl4a.widget.TouchScrollGuard.userScroll(
                        () -> scroller.requestChildRectangleOnScreen(shown, position, false));
                return;
            }
            position.offset(child.getLeft() - child.getScrollX(),
                    child.getTop() - child.getScrollY());
            child = (View) parent;
            parent = child.getParent();
        }
    }

    private static boolean isScroller(ViewParent parent) {
        return parent instanceof androidx.recyclerview.widget.RecyclerView
                || parent instanceof androidx.core.widget.NestedScrollView
                || parent instanceof android.widget.ScrollView;
    }

    private static final class Shower {
        private final java.lang.ref.WeakReference<WebView> mView;
        private final Handler mHandler = new Handler(Looper.getMainLooper());

        Shower(WebView view) {
            mView = new java.lang.ref.WeakReference<>(view);
        }

        /** The place, top and bottom in page pixels of a page {@code pageWidth} wide. */
        @JavascriptInterface
        public void show(float top, float bottom, float pageWidth) {
            mHandler.post(() -> {
                WebView view = mView.get();
                if (view != null) place(view, top, bottom, pageWidth, false);
            });
        }

        /**
         * Shows the place; if the web view is for the moment shorter than its page (it grew
         * since it was laid out) and the place lies beyond, once more after its next layout,
         * when it's as tall as its page again (#378).
         */
        private void place(WebView view, float top, float bottom, float pageWidth,
                boolean again) {
            if (pageWidth <= 0 || view.getWidth() <= 0) return;
            // Its own content at its top: a web view as tall as its content never scrolls
            // itself (one moved cut off its top, which the page around it can't scroll back
            // to, #378); only the list or page around it does
            if (view.getScrollY() != 0) view.scrollTo(view.getScrollX(), 0);
            float scale = view.getWidth() / pageWidth;
            // In the view's content coordinates (its own scroll now 0), as
            // requestChildRectangleOnScreen takes them
            int y = Math.round(top * scale);
            // The heading; made as tall as the scroller's space there (showInScroller), so
            // the list or page puts it at its top
            int height = Math.max(1, Math.round((bottom - top) * scale));
            if (!again && y + height > view.getHeight()) {
                view.getViewTreeObserver().addOnGlobalLayoutListener(
                        new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                            @Override
                            public void onGlobalLayout() {
                                view.getViewTreeObserver()
                                        .removeOnGlobalLayoutListener(this);
                                place(view, top, bottom, pageWidth, true);
                            }
                        });
                view.requestLayout();
                return;
            }
            showInScroller(view, new Rect(0, y, view.getWidth(), y + height));
        }
    }
}
