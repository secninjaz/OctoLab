package com.gl4a.utils;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.webkit.JavascriptInterface;
import android.widget.HorizontalScrollView;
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
            // A suggested change's whole card, while its code scrolls (#384)
            + "  var cards = document.querySelectorAll('.suggestion');"
            + "  for (var k = 0; k < cards.length; k++) {"
            + "   if (!wide(cards[k])) continue;"
            + "   var c = cards[k].getBoundingClientRect();"
            + "   r.push(c.left + window.scrollX, c.top + window.scrollY,"
            + "    c.right + window.scrollX, c.bottom + window.scrollY);"
            + "  }"
            + "  OctoLabDrags.blocks(r.join(','), window.innerWidth);"
            + " }"
            + " function wide(card) {"
            + "  var p = card.querySelectorAll('pre');"
            + "  for (var i = 0; i < p.length; i++) {"
            + "   if (p[i].scrollWidth > p[i].clientWidth + 1) return true;"
            + "  }"
            + "  return false;"
            + " }"
            // A sideways drag on a suggested change's header or padding scrolls its code, as
            // one on the code does (#384); decided by its first direction, so the page and the
            // list still scroll up and down, and taps and links are left alone
            + " var drag = null;"
            + " document.addEventListener('touchstart', function(e) {"
            + "  drag = null;"
            + "  if (e.touches.length != 1 || !e.target.closest) return;"
            + "  var card = e.target.closest('.suggestion');"
            + "  if (!card || e.target.closest('pre') || !wide(card)) return;"
            + "  var p = card.querySelectorAll('pre'), left = [];"
            + "  for (var i = 0; i < p.length; i++) left.push(p[i].scrollLeft);"
            + "  drag = { pre: p, left: left, x: e.touches[0].clientX,"
            + "   y: e.touches[0].clientY, dir: 0 };"
            + " }, { passive: true });"
            + " document.addEventListener('touchmove', function(e) {"
            + "  if (!drag || e.touches.length != 1) return;"
            + "  var dx = e.touches[0].clientX - drag.x, dy = e.touches[0].clientY - drag.y;"
            + "  if (!drag.dir) {"
            + "   if (Math.abs(dx) < 8 && Math.abs(dy) < 8) return;"
            + "   drag.dir = Math.abs(dx) > Math.abs(dy) ? 1 : 2;"
            + "  }"
            + "  if (drag.dir != 1) return;"
            + "  for (var i = 0; i < drag.pre.length; i++) {"
            + "   drag.pre[i].scrollLeft = drag.left[i] - dx;"
            + "  }"
            + " }, { passive: true });"
            + " document.addEventListener('touchend', function() { drag = null; });"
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

    /**
     * A sideways drag anywhere on {@code parts} (a code card and its title row, file name and
     * padding) scrolls the card's {@code code} (#384): a card of one or two lines is a small
     * target, and a swipe next to its code switched tabs. Decided by the drag's first
     * direction past the touch slop, so the list still scrolls up and down; taps, long presses
     * and links work as before. Only while the code is wider than its box.
     */
    public static void scrollCodeFromCard(HorizontalScrollView code, View... parts) {
        final int touchSlop = ViewConfiguration.get(code.getContext()).getScaledTouchSlop();
        for (View part : parts) {
            if (part == null) continue;
            final float[] down = new float[2];
            // 0: not taking part, 1: undecided, 2: sideways (the code's), 3: up or down
            final int[] state = new int[1];
            part.setOnTouchListener((v, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        boolean scrolls = code.getVisibility() == View.VISIBLE
                                && (code.canScrollHorizontally(1)
                                        || code.canScrollHorizontally(-1));
                        state[0] = scrolls ? 1 : 0;
                        down[0] = event.getRawX();
                        down[1] = event.getRawY();
                        if (!scrolls) return false;
                        // The list and tabs keep out from the start, so even a fast flick
                        // stays with the code, as on a web view's wide block (#353)
                        if (v.getParent() != null) {
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        // The part's own taps and long presses, as without this
                        v.onTouchEvent(event);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (state[0] == 1) {
                            float dx = Math.abs(event.getRawX() - down[0]);
                            float dy = Math.abs(event.getRawY() - down[1]);
                            if (dx > touchSlop && dx > dy) {
                                state[0] = 2;
                                if (v.getParent() != null) {
                                    v.getParent().requestDisallowInterceptTouchEvent(true);
                                }
                                // No tap or long press on the part after a drag
                                MotionEvent cancel = MotionEvent.obtain(event);
                                cancel.setAction(MotionEvent.ACTION_CANCEL);
                                v.onTouchEvent(cancel);
                                cancel.recycle();
                                // From where the drag began, so the code moves with it at once
                                forward(code, event, MotionEvent.ACTION_DOWN, down[0], down[1]);
                            } else if (dy > touchSlop) {
                                state[0] = 3;
                                // Up or down after all: the list scrolls as usual
                                if (v.getParent() != null) {
                                    v.getParent().requestDisallowInterceptTouchEvent(false);
                                }
                            }
                        }
                        if (state[0] == 2) {
                            forward(code, event, MotionEvent.ACTION_MOVE, event.getRawX(),
                                    event.getRawY());
                            return true;
                        }
                        if (state[0] == 0) return false;
                        v.onTouchEvent(event);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        int was = state[0];
                        state[0] = 0;
                        if (was == 2) {
                            // Ends the code's drag, with its fling
                            forward(code, event, event.getActionMasked(), event.getRawX(),
                                    event.getRawY());
                            return true;
                        }
                        if (was == 0) return false;
                        v.onTouchEvent(event);
                        return true;
                    default:
                        return state[0] != 0 && v.onTouchEvent(event);
                }
            });
        }
    }

    /** {@code event} as {@code action} at screen point rawX, rawY, on {@code code}. */
    private static void forward(HorizontalScrollView code, MotionEvent event, int action,
            float rawX, float rawY) {
        int[] at = new int[2];
        code.getLocationOnScreen(at);
        MotionEvent copy = MotionEvent.obtain(event);
        copy.setAction(action);
        copy.setLocation(rawX - at[0], rawY - at[1]);
        code.onTouchEvent(copy);
        copy.recycle();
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
