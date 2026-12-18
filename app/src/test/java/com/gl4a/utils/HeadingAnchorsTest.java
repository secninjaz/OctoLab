package com.gl4a.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Headings get GitLab's anchors (#364). Plain JUnit, no Android. */
public class HeadingAnchorsTest {
    @Test
    public void anchor_isGitLabs() {
        assertEquals("new-and-reworked-screens", HeadingAnchors.anchor("New and reworked screens"));
        assertEquals("see-the-guide", HeadingAnchors.anchor("See the guide."));
        assertEquals("dont-panic", HeadingAnchors.anchor("Don’t panic!"));
        assertEquals("build---release", HeadingAnchors.anchor("Build - Release"));
        assertEquals("snake_case-v12", HeadingAnchors.anchor("snake_case v1.2"));
        assertEquals("über-uns", HeadingAnchors.anchor("Über uns"));
        assertEquals("2024", HeadingAnchors.anchor("2024"));
        assertEquals("", HeadingAnchors.anchor(null));
    }

    @Test
    public void scrollScript_keepsTheFragmentInsideItsString() {
        String script = HeadingAnchors.scrollScript("a'b</script>");
        assertTrue(script.contains("scrollToAnchor('a\\u0027b\\u003c\\u002fscript\\u003e')"));
    }

    @Test
    public void everyWebView_sameLinkRule() {
        // GitLab's HTML links to "#x" while the heading is "user-content-x", and the reverse
        assertTrue(HeadingAnchors.LINK_SCRIPT.contains("document.getElementById(p+f)"));
        assertTrue(HeadingAnchors.LINK_SCRIPT.contains("f.substring(p.length)"));
        // Markdown files use the same rule after naming their headings
        assertTrue(HeadingAnchors.SCRIPT.endsWith(HeadingAnchors.LINK_SCRIPT));
    }

    @Test
    public void contentTallWebView_exactWidthAndAGapAbove() {
        // The page's width to the fraction, not whole CSS pixels (innerWidth), whose rounding
        // grew down a long README; and a small gap above the heading (#378)
        String script = HeadingAnchors.LINK_SCRIPT;
        assertTrue(script.contains("document.documentElement.getBoundingClientRect().width"));
        assertTrue(script.contains("r.top+y-" + HeadingAnchors.GAP_CSS_PX));
        assertTrue(script.contains("Math.max(0,"));
    }

    @Test
    public void contentTallWebView_pageNeverScrollsItself() {
        // A README or a note in a list: the app scrolls the page around it; the web view's own
        // content scrolled too, cutting off its top for good (#378)
        String script = HeadingAnchors.LINK_SCRIPT;
        int report = script.indexOf("if(window.OctoLabAnchors)");
        int own = script.indexOf("e.scrollIntoView()");
        assertTrue(report >= 0 && own > report);
        // A page that scrolls itself: to the heading, with the same small gap above it
        assertTrue(script.contains("else{e.scrollIntoView();window.scrollBy(0,-"
                + HeadingAnchors.GAP_CSS_PX + ");keep(e);}"));
        assertEquals(script.indexOf("e.scrollIntoView()"),
                script.lastIndexOf("e.scrollIntoView()"));
        // Kept only there: a web view as tall as its content never scrolls itself
        assertEquals(script.indexOf("keep(e);"), script.lastIndexOf("keep(e);"));
    }

    @Test
    public void pageScrollingItself_keepsTheHeading_whilePicturesLoad_untilTheUserActs() {
        String script = HeadingAnchors.LINK_SCRIPT;
        // Back to the heading, the gap above it, whenever a picture loads or the page resizes
        assertTrue(script.contains("function off(){return e.getBoundingClientRect().top-"
                + HeadingAnchors.GAP_CSS_PX + ";}"));
        assertTrue(script.contains("function place(){var d=off();"
                + "if(Math.abs(d)>=1)window.scrollBy(0,d);at=window.scrollY;}"));
        assertTrue(script.contains("document.addEventListener('load',place,true);"));
        assertTrue(script.contains("ro=new ResizeObserver(place);"));
        // For a few seconds at most, stopped by the user's touch, wheel or keys
        assertEquals(3000, HeadingAnchors.KEEP_MS);
        assertTrue(script.contains("t=setTimeout(stop," + HeadingAnchors.KEEP_MS + ");"));
        assertTrue(script.contains("ev=['touchstart','pointerdown','wheel','keydown'];"));
        assertTrue(script.contains("window.addEventListener(ev[i],stop,{capture:true,"
                + "passive:true});"));
        // Another link: the last one's keeping stops first
        assertTrue(script.contains("function keep(e){if(stopKeeping)stopKeeping();"));
    }

    @Test
    public void keptHeading_anotherScrollMovingIt_stopsKeeping() {
        String script = HeadingAnchors.LINK_SCRIPT;
        // Where it was kept: from the jump, then each time it was put back
        assertTrue(script.contains("var ro=null,t=0,at=window.scrollY,"));
        // A scroll from elsewhere (accessibility, find in page) moving the heading stops it;
        // the web view's scroll anchoring, which leaves the heading where it is, doesn't
        assertTrue(script.contains("function scrolled(){if(Math.abs(window.scrollY-at)<1)return;"
                + "if(Math.abs(off())<1){at=window.scrollY;return;}stop();}"));
        assertTrue(script.contains("window.addEventListener('scroll',scrolled,{passive:true});"));
        assertTrue(script.contains("window.removeEventListener('scroll',scrolled);"));
    }
}
