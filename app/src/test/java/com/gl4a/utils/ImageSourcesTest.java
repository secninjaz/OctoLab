package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** GitLab's lazy pictures at their own addresses, wherever its HTML is shown (#378). */
public class ImageSourcesTest {
    // As gitlab.com renders a picture (an issue's descriptionHtml, 14 Dec 2026)
    private static final String LAZY = "<img data-sourcepos=\"19:6-19:144\""
            + " src=\"data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw==\""
            + " alt=\"s\" class=\"lazy gfm\" data-src=\"https://gitlab.com/g/p/-/uploads/a/s.png\""
            + " data-canonical-src=\"/uploads/a/s.png\">";

    @Test
    public void lazyPicture__ownAddress() {
        String html = HtmlUtils.withImageSources("<p>" + LAZY + "</p>");
        assertTrue(html.contains("src=\"https://gitlab.com/g/p/-/uploads/a/s.png\""));
        assertFalse(html.contains("data:image/gif"));
        assertFalse(html.contains("data-src"));
        assertFalse(html.contains("data-canonical-src"));
    }

    @Test
    public void dataSrcFirst__ownAddressToo() {
        String html = HtmlUtils.withImageSources(
                "<img data-src=\"/uploads/a/x.png\" alt=\"x\" src=\"data:image/gif;base64,R0\">");
        assertTrue(html.startsWith("<img src=\"/uploads/a/x.png\" alt=\"x\""));
        assertFalse(html.contains("data:"));
    }

    @Test
    public void codeText__keptAsWritten() {
        String code = "<pre><code>&lt;img data-src=\"a.png\" src=\"data:x\"&gt; data-src=\"b\""
                + "</code></pre>";
        String html = HtmlUtils.withImageSources(code + "<p>" + LAZY);
        assertTrue(html.startsWith(code + "<p><img "));
        assertTrue(html.contains(" src=\"https://gitlab.com/g/p/-/uploads/a/s.png\""));
        assertFalse(html.substring(code.length()).contains("data-src"));
    }

    @Test
    public void plainPicture__unchanged() {
        String plain = "<p><img src=\"https://example.org/z.png\" alt=\"z\"></p>";
        assertEquals(plain, HtmlUtils.withImageSources(plain));
    }
}
