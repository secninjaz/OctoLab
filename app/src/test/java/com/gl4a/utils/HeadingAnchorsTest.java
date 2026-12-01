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
}
