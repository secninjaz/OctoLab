package com.gl4a.utils;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import androidx.annotation.Nullable;

/**
 * THE way a sideways drag stays in a web view inside a list or between tabs, instead of being
 * taken over by them part way through (#251, #353). Vertical drags and taps are untouched.
 */
public final class SidewaysDrags {
    /**
     * For pages that tell which drags to keep: where the blocks that scroll sideways (wide code
     * blocks, tables) are, in page pixels, sent when the page is ready and again when its
     * layout changes (images loading, rotation), so a touch can be checked at its very start.
     */
    public static final String BLOCKS_SCRIPT =
            "(function() {"
            + " function report() {"
            + "  if (!window.OctoLabDrags) return;"
            + "  var r = [], all = document.body ? document.body.getElementsByTagName('*') : [];"
            + "  for (var i = 0; i < all.length; i++) {"
            + "   var n = all[i];"
            + "   if (n.scrollWidth > n.clientWidth + 1) {"
            + "    var o = getComputedStyle(n).overflowX;"
            + "    if (o === 'auto' || o === 'scroll') {"
            + "     var b = n.getBoundingClientRect();"
            + "     r.push(b.left + window.scrollX, b.top + window.scrollY,"
            + "      b.right + window.scrollX, b.bottom + window.scrollY);"
            + "    }"
            + "   }"
            + "  }"
            + "  OctoLabDrags.blocks(r.join(','), window.innerWidth);"
            + " }"
            + " report();"
            + " window.addEventListener('load', report);"
            + " window.addEventListener('resize', report);"
            + " document.addEventListener('toggle', report, true);"
            + " var imgs = document.images;"
            + " for (var j = 0; j < imgs.length; j++) imgs[j].addEventListener('load', report);"
            + "})();\n";

    private SidewaysDrags() {
    }

    /**
     * Every sideways drag stays in {@code webView}; {@code onTap} runs on a plain tap (#251).
     * On a page with {@link #BLOCKS_SCRIPT}, a drag on a wide code block or table is kept from
     * its very start too, so a fast swipe doesn't escape to the tabs around (#353).
     */
    public static void keep(WebView webView, @Nullable Runnable onTap) {
        Blocks blocks = new Blocks();
        webView.addJavascriptInterface(blocks, "OctoLabDrags");
        attach(webView, blocks, onTap, true);
    }

    /**
     * Only a drag that starts on a block that scrolls sideways stays in {@code webView}, at any
     * speed (#353): the parents are told at the touch's start, and let go again if it turns out
     * vertical. Its page must include {@link #BLOCKS_SCRIPT}.
     */
    public static View.OnTouchListener keepOnScrollingBlocks(WebView webView) {
        Blocks blocks = new Blocks();
        webView.addJavascriptInterface(blocks, "OctoLabDrags");
        return attach(webView, blocks, null, false);
    }

    /** Where the page's sideways-scrolling blocks are, as the page last said. */
    private static final class Blocks {
        volatile float[] rects = new float[0];
        volatile float pageWidth;

        @JavascriptInterface
        public void blocks(String list, float width) {
            String[] parts = list.isEmpty() ? new String[0] : list.split(",");
            float[] parsed = new float[parts.length - parts.length % 4];
            try {
                for (int i = 0; i < parsed.length; i++) parsed[i] = Float.parseFloat(parts[i]);
            } catch (NumberFormatException e) {
                parsed = new float[0];
            }
            rects = parsed;
            pageWidth = width;
        }

        /** Whether the view's point x, y (pixels, scrolled by the view's own scroll) is on one. */
        boolean contains(WebView view, float x, float y) {
            float[] r = rects;
            if (r.length == 0 || pageWidth <= 0 || view.getWidth() <= 0) return false;
            // Page pixels per view pixel, from the page's width as the view shows it
            float scale = pageWidth / view.getWidth();
            float px = (x + view.getScrollX()) * scale;
            float py = (y + view.getScrollY()) * scale;
            for (int i = 0; i + 3 < r.length; i += 4) {
                if (px >= r[i] && px <= r[i + 2] && py >= r[i + 1] && py <= r[i + 3]) return true;
            }
            return false;
        }
    }

    /**
     * {@code everySideways}: any mostly sideways drag stays (#251), else only one that started
     * on a block (the README, where a swipe on text switches tabs).
     */
    private static View.OnTouchListener attach(WebView webView, Blocks blocks,
            @Nullable Runnable onTap, boolean everySideways) {
        final int touchSlop = ViewConfiguration.get(webView.getContext()).getScaledTouchSlop();
        final float[] down = new float[2];
        final boolean[] decided = new boolean[1];
        final boolean[] heldAtStart = new boolean[1];
        View.OnTouchListener listener = (v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = event.getX();
                    down[1] = event.getY();
                    decided[0] = false;
                    // On a block that scrolls sideways: the tabs keep out from the start, so
                    // even a fast swipe stays with the block (#353)
                    heldAtStart[0] = v.getParent() != null
                            && blocks.contains((WebView) v, event.getX(), event.getY());
                    if (heldAtStart[0]) {
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (!decided[0] && onTap != null) {
                        onTap.run();
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!decided[0]) {
                        float dx = Math.abs(event.getX() - down[0]);
                        float dy = Math.abs(event.getY() - down[1]);
                        if (dx > touchSlop || dy > touchSlop) {
                            decided[0] = true;
                            if (v.getParent() == null) break;
                            if (heldAtStart[0] && dy >= dx) {
                                // Up or down after all: the list or page scrolls as usual
                                v.getParent().requestDisallowInterceptTouchEvent(false);
                            } else if (everySideways && dx > dy) {
                                // Every sideways drag (#251)
                                v.getParent().requestDisallowInterceptTouchEvent(true);
                            }
                        }
                    }
                    break;
                default:
                    break;
            }
            return false; // the web view still handles every touch itself
        };
        webView.setOnTouchListener(listener);
        return listener;
    }
}
