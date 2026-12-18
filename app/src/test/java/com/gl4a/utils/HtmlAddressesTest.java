package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * GitLab's HTML shown in the app: pictures at their own address, relative addresses made
 * absolute on the server they belong to (#378). Plain JUnit.
 */
public class HtmlAddressesTest {
    private static final String SERVER = "https://gitlab.example.com";
    private static final String PAGE = SERVER + "/group/wiki/-/wikis/Documentation/How-to";

    /** A picture as GitLab renders it in a wiki page: no placeholder, only data-src. */
    private static final String WIKI_IMG = "<a class=\"no-attachment-icon\" "
            + "href=\"/group/wiki/-/wikis/uploads/baa046c87180ed4d16ea1d6f264c7a2b/geo-dns.png\" "
            + "target=\"_blank\" data-canonical-src=\"uploads/baa046c87180ed4d16ea1d6f264c7a2b/"
            + "geo-dns.png\"><img data-sourcepos=\"7:1-7:86\" alt=\"geo-dns\" width=\"900\" "
            + "height=\"368\" decoding=\"async\" class=\"lazy\" "
            + "data-src=\"/group/wiki/-/wikis/uploads/baa046c87180ed4d16ea1d6f264c7a2b/"
            + "geo-dns.png\""
            + " data-canonical-src=\"uploads/baa046c87180ed4d16ea1d6f264c7a2b/geo-dns.png\"></a>";

    @Test
    public void wikiPicture_withoutPlaceholder_getsItsAddress_madeAbsolute() {
        String html = HtmlAddresses.absolute(HtmlAddresses.withImageSources(WIKI_IMG), PAGE);
        String upload = SERVER
                + "/group/wiki/-/wikis/uploads/baa046c87180ed4d16ea1d6f264c7a2b/geo-dns.png";
        assertTrue(html, html.contains("<img data-sourcepos=\"7:1-7:86\" alt=\"geo-dns\""));
        assertTrue(html, html.contains(" src=\"" + upload + "\""));
        assertTrue(html, html.contains("href=\"" + upload + "\""));
        assertFalse(html, html.contains("data-src"));
    }

    @Test
    public void lazyPictureWithPlaceholder_stillSwapped() {
        String html = HtmlAddresses.withImageSources("<img src=\"data:image/gif;base64,R0\" "
                + "alt=\"a\" class=\"lazy\" data-src=\"/uploads/a.png\">");
        assertTrue(html,
                html.startsWith("<img src=\"/uploads/a.png\" alt=\"a\" class=\"lazy\""));
        assertFalse(html, html.contains("data:") || html.contains("data-src"));
    }

    @Test
    public void relativeAddresses_resolvedAsOnThePage() {
        // Root-relative, page-relative, up a level, protocol-relative
        assertEquals("<a href=\"" + SERVER + "/group/project\">",
                HtmlAddresses.absolute("<a href=\"/group/project\">", PAGE));
        assertEquals("<img src=\"" + SERVER
                        + "/group/wiki/-/wikis/Documentation/uploads/x.png\">",
                HtmlAddresses.absolute("<img src=\"uploads/x.png\">", PAGE));
        assertEquals("<a href=\"" + SERVER + "/group/wiki/-/wikis/Home\">",
                HtmlAddresses.absolute("<a href=\"../Home\">", PAGE));
        assertEquals("<img src=\"https://cdn.example.net/x.png\">",
                HtmlAddresses.absolute("<img src=\"//cdn.example.net/x.png\">", PAGE));
    }

    @Test
    public void serverUnderAPath_rootRelativeIsTheHosts() {
        // GitLab's root-relative addresses already carry the server's path
        assertEquals("<img src=\"https://example.org/gitlab/group/p/uploads/x.png\">",
                HtmlAddresses.absolute("<img src=\"/gitlab/group/p/uploads/x.png\">",
                        "https://example.org/gitlab/"));
    }

    @Test
    public void absoluteInPageAndOtherAddresses_asTheyAre() {
        String html = "<a href=\"#create-an-account\">x</a><a href=\"https://www.example.net/\">"
                + "y</a><a href=\"mailto:someone@example.org\">z</a>"
                + "<img src=\"data:image/png;base64,AA\"><code>src=\"/not-a-tag\"</code>";
        assertEquals(html, HtmlAddresses.absolute(html, PAGE));
        assertEquals("<a href=\"x\">", HtmlAddresses.absolute("<a href=\"x\">", null));
    }

    @Test
    public void wikiVideo_becomesTheAppsTile_openingTheVideo() {
        String video = "<span class=\"media-container video-container\"><video "
                + "src=\"/group/wiki/-/wikis/uploads/e6472d8666e37ac068309028c6c01835/ns.mp4\" "
                + "controls=\"true\" data-setup=\"{}\" data-title=\"nameservers\" "
                + "preload=\"metadata\" width=\"900\"></video></span>";
        String upload = SERVER + "/group/wiki/-/wikis/uploads/e6472d8666e37ac068309028c6c01835/"
                + "ns.mp4";
        String html = HtmlAddresses.withVideoTiles(HtmlAddresses.absolute(video, PAGE), false);
        // No video element left for the web view's own player to download
        assertFalse(html, html.contains("<video"));
        assertTrue(html, html.contains("<a href=\"" + upload + "\"><img src=\"https://"
                + HtmlAddresses.TILE_HOST + "/?src="));
        assertTrue(html, html.contains("alt=\"nameservers\""));
        // The tile's address names the video, and only the tile's does
        String tile = html.substring(html.indexOf("<img src=\"") + 10);
        tile = tile.substring(0, tile.indexOf('"')).replace("&amp;", "&");
        assertEquals(upload, HtmlAddresses.videoOfTile(tile));
        assertEquals(null, HtmlAddresses.videoOfTile(upload));
        assertEquals(null, HtmlAddresses.videoOfTile(null));
    }

    @Test
    public void videoWithoutAnAbsoluteAddress_leftAsItIs() {
        String html = "<p>x</p><video src=\"uploads/a.mp4\"></video>";
        assertEquals(html, HtmlAddresses.withVideoTiles(html, false));
        assertEquals("<p>no video</p>", HtmlAddresses.withVideoTiles("<p>no video</p>", false));
    }

    @Test
    public void entitiesInAddresses_kept() {
        assertEquals("<a href=\"" + SERVER + "/search?a=1&amp;b=2\">",
                HtmlAddresses.absolute("<a href=\"/search?a=1&amp;b=2\">", PAGE));
    }

    // ── Loaded as it comes near the view (#378) ────────────────────────────────

    @Test
    public void picturesGitLabMarksLazy_stayLazy_onceEach() {
        String wiki = HtmlAddresses.withImageSources(WIKI_IMG, true);
        assertTrue(wiki, wiki.contains(" " + HtmlAddresses.LAZY + "></a>"));
        String placeholder = HtmlAddresses.withImageSources(
                "<img src=\"data:image/gif;base64,R0\" alt=\"a\" data-src=\"/uploads/a.png\" />",
                true);
        assertEquals("<img src=\"/uploads/a.png\" alt=\"a\" " + HtmlAddresses.LAZY + " />",
                placeholder);
        // Already saying how it loads: as it says
        String eager = "<img alt=\"e\" loading=\"eager\" data-src=\"/uploads/e.png\">";
        assertFalse(HtmlAddresses.withImageSources(eager, true).contains(HtmlAddresses.LAZY));
        // A picture GitLab didn't mark lazy: as it was
        String plain = "<img src=\"https://example.org/z.png\" alt=\"z\">";
        assertEquals(plain, HtmlAddresses.withImageSources(plain, true));
    }

    @Test
    public void videoTile_lazyToo() {
        String video = "<video src=\"" + SERVER + "/uploads/v.mp4\" data-title=\"v\"></video>";
        String html = HtmlAddresses.withVideoTiles(video, true);
        assertTrue(html, html.contains("alt=\"v\"" + HtmlAddresses.TILE_SIZE + " "
                + HtmlAddresses.LAZY + "></a>"));
        assertTrue(HtmlAddresses.withVideoTiles(video, false).contains("alt=\"v\"></a>"));
    }

    @Test
    public void asTallAsItsContent_everyPictureAtOnce_asBefore() {
        // A README or a comment's table: the whole page is in view
        String html = HtmlAddresses.withImageSources(WIKI_IMG);
        assertFalse(html, html.contains(HtmlAddresses.LAZY));
        assertEquals(html, HtmlAddresses.withImageSources(WIKI_IMG, false));
        assertTrue(html, html.contains(" src=\"/group/wiki/"));
    }

    @Test
    public void forPrinting_everyPictureAtOnce_textAsWritten() {
        String text = "<pre><code>" + HtmlAddresses.LAZY + "</code></pre>";
        String html = text + HtmlAddresses.withImageSources(WIKI_IMG, true);
        String printed = HtmlAddresses.withPicturesLoadedAtOnce(html);
        assertTrue(printed, printed.startsWith(text));
        assertFalse(printed, printed.substring(text.length()).contains(HtmlAddresses.LAZY));
        assertTrue(printed, printed.contains(" src=\"/group/wiki/"));
    }

    // ── Loaded as they come within a screen of the view (#378) ──────────────

    private static final String UPLOAD = "/group/wiki/-/wikis/uploads/"
            + "baa046c87180ed4d16ea1d6f264c7a2b/geo-dns.png";

    @Test
    public void lazyPicture_waitsInItsShape_forTheScript() {
        String html = HtmlAddresses.loadedNearTheView(
                HtmlAddresses.withImageSources(WIKI_IMG, true));
        // Its address only where the script reads it; a blank of GitLab's 900 by 368 shown
        assertTrue(html, html.contains(" src=\"" + HtmlAddresses.placeholder("900", "368")
                + "\" " + HtmlAddresses.NEAR_VIEW_SRC + "=\"" + UPLOAD + "\""));
        assertFalse(html, html.contains(" src=\"" + UPLOAD));
        assertFalse(html, html.contains(HtmlAddresses.LAZY));
        assertTrue(html, html.contains(" width=\"900\" height=\"368\""));
        // The placeholder is never asked of a server
        assertTrue(HtmlAddresses.placeholder("900", "368").startsWith("data:image/svg+xml,"));
    }

    @Test
    public void videoTile_waitsToo_inAVideosShape() {
        String tile = HtmlAddresses.loadedNearTheView(HtmlAddresses.withVideoTiles(
                "<video src=\"" + SERVER + "/uploads/v.mp4\" data-title=\"v\"></video>", true));
        assertTrue(tile, tile.contains("<img src=\"" + HtmlAddresses.placeholder("320", "180")
                + "\" " + HtmlAddresses.NEAR_VIEW_SRC + "=\"https://"
                + HtmlAddresses.TILE_HOST + "/?src="));
    }

    @Test
    public void notLazy_orAsTallAsItsContent_asItWas() {
        String plain = "<p><img src=\"https://example.org/z.png\" alt=\"z\"></p>";
        assertEquals(plain, HtmlAddresses.loadedNearTheView(plain));
        String eager = HtmlAddresses.withImageSources(WIKI_IMG);
        assertEquals(eager, HtmlAddresses.loadedNearTheView(eager));
    }

    @Test
    public void forPrinting_waitingPictures_atTheirOwnAddressAgain() {
        String eager = HtmlAddresses.withImageSources(WIKI_IMG);
        String waiting = HtmlAddresses.loadedNearTheView(
                HtmlAddresses.withImageSources(WIKI_IMG, true));
        assertEquals(eager, HtmlAddresses.withPicturesLoadedAtOnce(waiting));
    }

    private static String waiting(String img) {
        return HtmlAddresses.loadedNearTheView(HtmlAddresses.withImageSources(img, true));
    }

    @Test
    public void sizesNotPlainNumbers_leftToTheWebViewsOwnLazyLoading() {
        for (String sizes : new String[] { "width=\"100%\" height=\"200\"",
                "width=\"50px\" height=\"20px\"", "width=\"900\"", "height=\"368\"",
                "width=\"0\" height=\"10\"" }) {
            String html = waiting("<img alt=\"a\" " + sizes + " data-src=\"/uploads/a.png\">");
            assertFalse(html, html.contains(HtmlAddresses.NEAR_VIEW_SRC));
            assertTrue(html, html.contains(" src=\"/uploads/a.png\""));
            assertTrue(html, html.contains(HtmlAddresses.LAZY));
        }
    }

    @Test
    public void noSizes_aDot_neverWhatThePageAnchorsOn() {
        String html = waiting("<img alt=\"a\" data-src=\"/uploads/a.png\">");
        assertTrue(html, html.contains(" src=\"" + HtmlAddresses.placeholder("1", "1") + "\" "
                + HtmlAddresses.NEAR_VIEW_SRC + "=\"/uploads/a.png\""));
        assertTrue(HtmlAddresses.nearViewBlock(false).startsWith(
                "<style>img[" + HtmlAddresses.NEAR_VIEW_SRC + "]{overflow-anchor:none}</style>"));
    }

    @Test
    public void sharedStep_addsWhatLoadsThem_onlyWhenAnyWaits_andPrintingDropsIt() {
        String page = HtmlAddresses.withNearViewLoading(
                HtmlAddresses.withImageSources(WIKI_IMG, true), SERVER);
        assertTrue(page, page.endsWith(HtmlAddresses.nearViewBlock(false)));
        assertTrue(page, page.contains(" " + HtmlAddresses.NEAR_VIEW_SRC + "=\""));
        String plain = "<p><img src=\"https://example.org/z.png\" alt=\"z\"></p>";
        assertEquals(plain, HtmlAddresses.withNearViewLoading(plain, SERVER));
        // Printed: every picture at its address, and nothing left to load them, either way
        String printed = HtmlAddresses.withPicturesLoadedAtOnce(page);
        assertEquals(HtmlAddresses.withImageSources(WIKI_IMG), printed);
        String gitLabCom = HtmlAddresses.withNearViewLoading(
                HtmlAddresses.withImageSources(WIKI_IMG, true), "https://gitlab.com");
        assertTrue(gitLabCom, gitLabCom.endsWith(HtmlAddresses.nearViewBlock(true)));
        assertEquals(HtmlAddresses.withImageSources(WIKI_IMG),
                HtmlAddresses.withPicturesLoadedAtOnce(gitLabCom));
    }

    @Test
    public void theScripts_loadWithinAScreen_andDontSizePlaceholders() {
        assertTrue(HtmlAddresses.nearViewScript(true).contains("rootMargin:'100% 0px'"));
        assertTrue(HtmlAddresses.nearViewScript(true).contains("i.removeAttribute(a);"));
        assertTrue(HtmlAddresses.nearViewScript(true).contains("i.src=s;"));
        assertTrue(MarkdownStyle.IMAGE_SIZE_SCRIPT.contains(
                "!i.hasAttribute('" + HtmlAddresses.NEAR_VIEW_SRC + "')"));
    }

    @Test
    public void givenUpOn_waitsForTheViewAgain_leavingItFirst_askedAsNew() {
        String script = HtmlAddresses.nearViewScript(true);
        // The function the app calls (WebViewImages.nearViewAgainScript)
        assertTrue(script.contains("window." + HtmlAddresses.NEAR_VIEW_AGAIN + "=function(u){"));
        // Waits for the view again, after leaving it: not asked again while still shown
        assertTrue(script.contains("i.setAttribute(a,b);i.setAttribute(g,'');"));
        assertTrue(script.contains("if(!es[k].isIntersecting){t.removeAttribute(g);continue;}"
                + "if(t.hasAttribute(g))continue;"));
        // Asked as new, not the loading picture the web view keeps for the same address
        assertTrue(script.contains("r=/[?&]" + WebViewImages.RETRY_PARAMETER + "=\\d+$/"));
        assertTrue(script.contains("+'" + WebViewImages.RETRY_PARAMETER + "='+Date.now()"));
    }

    @Test
    public void picturesComingNear_startOneEachSpacing_inTheOrderTheyCame() {
        String script = HtmlAddresses.nearViewScript(true);
        assertEquals(600, HtmlAddresses.NEAR_VIEW_SPACING_MS);
        // Queued as they come near (a given-up one too, through the same observer), never
        // started directly
        assertTrue(script.contains("o.unobserve(t);near(t);}"));
        assertTrue(script.contains("function near(i){q.push(i);if(!timer)pump();}"));
        assertEquals(1, script.split("show\\(i\\);", -1).length - 1);
        // On gitlab.com, the first 8 one each 600 ms, the rest of the page one each 1200 ms;
        // counted from 0 on each page, as the script runs once per page loaded
        assertEquals(8, HtmlAddresses.NEAR_VIEW_BURST);
        assertEquals(1200, HtmlAddresses.NEAR_VIEW_SLOW_SPACING_MS);
        assertTrue(script.contains("var q=[],last=0,timer=0,n=0;"));
        assertTrue(script.contains("function gap(){return n<" + HtmlAddresses.NEAR_VIEW_BURST
                + "?" + HtmlAddresses.NEAR_VIEW_SPACING_MS + ":"
                + HtmlAddresses.NEAR_VIEW_SLOW_SPACING_MS + ";}"));
        // One each spacing, from the last started; then the next, if any
        assertTrue(script.contains("var w=last+gap()-Date.now();"
                + "if(w>0){timer=setTimeout(pump,w);return;}"));
        assertTrue(script.contains("show(i);}if(q.length)timer=setTimeout(pump,gap());}"));
        // A video tile takes two spacings: the next waits one more after it
        assertTrue(script.contains("var i=q.shift();if(i){var v=(i.getAttribute(a)||'')"
                + ".indexOf('" + HtmlAddresses.TILE_HOST + "')>=0;"
                + "if(!i.hasAttribute('data-octolab-started')){n++;"
                + "i.setAttribute('data-octolab-started','');}"
                + "last=Date.now()+(v?gap():0);show(i);}"));
        // Without IntersectionObserver: all of them, spaced the same way
        assertTrue(script.contains("for(var k=0;k<l.length;k++)near(l[k]);return;}"));
    }

    @Test
    public void selfHosted_600msThroughout_gitLabComSlowerAfterTheFirstFew() {
        assertTrue(HtmlAddresses.nearViewScript(false).contains("function gap(){return n<"
                + HtmlAddresses.NEAR_VIEW_BURST + "?" + HtmlAddresses.NEAR_VIEW_SPACING_MS + ":"
                + HtmlAddresses.NEAR_VIEW_SPACING_MS + ";}"));
        // By the screen's account's server
        assertTrue(HtmlAddresses.withNearViewLoading(HtmlAddresses.withImageSources(WIKI_IMG,
                true), "https://gitlab.example.com").endsWith(HtmlAddresses.nearViewBlock(false)));
        assertTrue(HtmlAddresses.withNearViewLoading(HtmlAddresses.withImageSources(WIKI_IMG,
                true), "https://gitlab.com/").endsWith(HtmlAddresses.nearViewBlock(true)));
        assertTrue(HtmlAddresses.withNearViewLoading(HtmlAddresses.withImageSources(WIKI_IMG,
                true), null).endsWith(HtmlAddresses.nearViewBlock(false)));
    }
}
