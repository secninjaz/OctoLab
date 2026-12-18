package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * A picture a web view's page asks for again after a wait is the same picture (#378). Plain
 * JUnit.
 */
public class WebViewImagesTest {
    private static final String PICTURE =
            "https://gitlab.example.com/group/wiki/-/wikis/uploads/0123456789abcdef/a.png";

    @Test
    public void askedAgain_theSamePicture() {
        assertEquals(PICTURE, WebViewImages.withoutRetry(PICTURE + "?octolab-retry=1734271234"));
        assertEquals(PICTURE + "?v=2",
                WebViewImages.withoutRetry(PICTURE + "?v=2&octolab-retry=1734271234"));
        // Only the page's own marker, at the end
        assertEquals(PICTURE + "?octolab-retry=x", WebViewImages.withoutRetry(
                PICTURE + "?octolab-retry=x"));
        assertEquals(PICTURE, WebViewImages.withoutRetry(PICTURE));
        // A video's tile asked again is the same video's tile
        String tile = HtmlAddresses.tileUrl(PICTURE.replace("a.png", "v.mp4"));
        assertEquals(PICTURE.replace("a.png", "v.mp4"), HtmlAddresses.videoOfTile(
                WebViewImages.withoutRetry(tile + "&octolab-retry=5")));
    }
}
