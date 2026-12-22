package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;

/**
 * THE addresses in GitLab's HTML shown in the app (#378): pictures at their own address,
 * relative addresses made absolute on the GitLab server they belong to, and videos shown in a
 * web view as the app's video tile.
 * <p>
 * GitLab's HTML links and loads relative to its own pages: root-relative ("/group/project/
 * -/wikis/uploads/…/image.png") and, from what the author wrote, relative to the page
 * ("uploads/…", "other-page"). Shown in a web view with the app's own base (file://), such an
 * address led nowhere: a wiki page showed broken pictures. Resolved here as a browser on the
 * page would; pictures on the account's own server then load signed in (WebViewImages),
 * others without sign-in.
 * <p>
 * Plain Java (OkHttp only), so it's tested without a phone.
 */
public final class HtmlAddresses {
    private HtmlAddresses() {
    }

    // The tags whose addresses load or open something
    private static final Pattern TAG =
            Pattern.compile("(?i)<(?:a|img|video|source|audio)\\b[^>]*>");
    private static final Pattern ADDRESS =
            Pattern.compile("(?i)(\\s(?:src|href|poster)=\")([^\"]*)(\")");
    private static final Pattern SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:");

    /**
     * {@code html} with each relative address of a link, picture or video made absolute
     * against {@code pageUrl}, the address of the GitLab page it belongs to (for a note or a
     * preview, its server with a trailing "/"); unchanged without one.
     */
    public static String absolute(String html, @Nullable String pageUrl) {
        HttpUrl base = pageUrl != null ? HttpUrl.parse(pageUrl) : null;
        if (base == null || html == null || html.isEmpty()) return html;
        Matcher tag = TAG.matcher(html);
        StringBuffer result = null;
        while (tag.find()) {
            Matcher address = ADDRESS.matcher(tag.group());
            StringBuffer fixed = new StringBuffer();
            while (address.find()) {
                address.appendReplacement(fixed, Matcher.quoteReplacement(address.group(1)
                        + resolve(address.group(2), base) + address.group(3)));
            }
            address.appendTail(fixed);
            if (result == null) result = new StringBuffer(html.length());
            tag.appendReplacement(result, Matcher.quoteReplacement(fixed.toString()));
        }
        if (result == null) return html;
        tag.appendTail(result);
        return result.toString();
    }

    /** {@code value} resolved against {@code base}; as it is when absolute or in-page. */
    static String resolve(String value, HttpUrl base) {
        String v = value.trim();
        if (v.isEmpty() || v.startsWith("#") || SCHEME.matcher(v).find()) return value;
        // Entities in the attribute (&amp;) are resolved as text and kept as they were
        HttpUrl resolved = base.resolve(v.replace("&amp;", "&"));
        return resolved != null ? resolved.toString().replace("&", "&amp;") : value;
    }

    /**
     * GitLab's HTML with each picture at its own address (#378): GitLab sends every
     * {@code <img>} lazy, a blank placeholder in {@code src} and the picture in
     * {@code data-src}, for GitLab web's script to swap in, which the app doesn't run. THE swap
     * for every place showing GitLab's HTML: comments and descriptions (HttpImageGetter) and
     * the comment editor's preview, and wiki pages. Every picture loaded at once, as before; for
     * a web view scrolling itself, see {@link #withImageSources(String, boolean)}.
     */
    public static String withImageSources(String html) {
        return withImageSources(html, false);
    }

    /**
     * {@link #withImageSources(String)}, with {@code lazy}: those GitLab marked lazy stay lazy
     * ({@link #LAZY}), loaded only as they come near the view, as GitLab web loads them; a long
     * wiki page asked for all of its pictures at once, and GitLab soon asked the app to wait
     * (#378); the page then loads them as they come near the view ({@link #loadedNearTheView},
     * as the web view's own lazy loading started nearly all of them at once). Only for a web
     * view that scrolls itself (a wiki page, the editor's preview): one
     * as tall as its content (a README, a comment's table) has its whole page in view, so
     * nothing is saved, and pictures above a heading loading after a heading link scrolled to
     * it could move the heading down.
     */
    public static String withImageSources(String html, boolean lazy) {
        // Only inside <img> tags: text such as code showing data-src="…" stays as it is
        Matcher tag = IMG_TAG.matcher(html);
        StringBuffer result = null;
        while (tag.find()) {
            if (result == null) result = new StringBuffer(html.length());
            String img = tag.group();
            // The browser's own lazy loading, for those GitLab marked lazy (data-src)
            boolean lazyHere = lazy && DATA_SRC_ATTRIBUTE.matcher(img).find()
                    && !LOADING_ATTRIBUTE.matcher(img).find();
            if (!SRC_ATTRIBUTE.matcher(img).find()) {
                // No placeholder at all, as in a wiki page's rendering (#378): data-src is
                // the only address, and was dropped below, so the picture never loaded
                img = img.replaceFirst("(\\s)data-src=\"", "$1src=\"");
            }
            img = img
                    .replaceAll("\\ssrc=\"data:[^\"]*\"([^>]*?)data-src=\"([^\"]+)\"",
                            " src=\"$2\"$1")
                    .replaceAll("data-src=\"([^\"]+)\"([^>]*?)\\ssrc=\"data:[^\"]*\"",
                            "src=\"$1\"$2")
                    .replaceAll("\\s*data-src=\"[^\"]*\"", "")
                    .replaceAll("\\s*data-canonical-src=\"[^\"]*\"", "");
            if (lazyHere) {
                img = TAG_END.matcher(img).replaceFirst(
                        " " + LAZY + (img.endsWith("/>") ? " />" : ">"));
            }
            tag.appendReplacement(result, Matcher.quoteReplacement(img));
        }
        if (result == null) return html;
        tag.appendTail(result);
        return result.toString();
    }

    private static final Pattern IMG_TAG =
            Pattern.compile("(?i)<img\\b[^>]*>");
    private static final Pattern SRC_ATTRIBUTE =
            Pattern.compile("(?i)\\ssrc=\"");
    private static final Pattern DATA_SRC_ATTRIBUTE =
            Pattern.compile("(?i)\\sdata-src=\"");
    private static final Pattern LOADING_ATTRIBUTE =
            Pattern.compile("(?i)\\sloading=");
    /** A tag's end, "/>" or ">", with the spaces before it. */
    private static final Pattern TAG_END = Pattern.compile("\\s*/?>$");
    /** THE attribute a web view loads a picture with only as it comes near the view. */
    static final String LAZY = "loading=\"lazy\"";

    /**
     * {@code html} with every picture loaded at once, not only near the view ({@link #LAZY},
     * {@link #loadedNearTheView}): for a page printed as soon as it has loaded, which has no
     * view to come near (#378).
     */
    public static String withPicturesLoadedAtOnce(String html) {
        if (html == null || (!html.contains(LAZY) && !html.contains(NEAR_VIEW_SRC))) {
            return html;
        }
        // Nothing left waiting for the view: what loads it goes too
        html = html.replace(nearViewBlock(true), "").replace(nearViewBlock(false), "");
        // Only inside <img> tags, as it was added
        Matcher tag = IMG_TAG.matcher(html);
        StringBuffer result = new StringBuffer(html.length());
        while (tag.find()) {
            String img = tag.group().replace(" " + LAZY, "");
            Matcher waiting = NEAR_VIEW_SRC_ATTRIBUTE.matcher(img);
            if (waiting.find()) {
                // Its own address back in src, in place of the placeholder
                String src = waiting.group(1);
                img = SRC_VALUE.matcher(waiting.replaceFirst(""))
                        .replaceFirst(Matcher.quoteReplacement(" src=\"" + src + "\""));
            }
            tag.appendReplacement(result, Matcher.quoteReplacement(img));
        }
        tag.appendTail(result);
        return result.toString();
    }

    // ── Loaded as they come near the view (#378) ────────────────────────────────

    /** The attribute a picture waits in for {@link #nearViewScript} to load it. */
    static final String NEAR_VIEW_SRC = "data-octolab-src";
    private static final Pattern NEAR_VIEW_SRC_ATTRIBUTE =
            Pattern.compile("\\s" + NEAR_VIEW_SRC + "=\"([^\"]*)\"");
    private static final Pattern SRC_VALUE = Pattern.compile("(?i)\\ssrc=\"[^\"]*\"");
    private static final Pattern WIDTH = Pattern.compile("(?i)\\swidth=\"([^\"]*)\"");
    private static final Pattern HEIGHT = Pattern.compile("(?i)\\sheight=\"([^\"]*)\"");
    private static final Pattern DIGITS = Pattern.compile("\\d+");

    /**
     * {@code html} with each lazy picture and video tile ({@link #LAZY}: those GitLab marks
     * lazy, {@link #withImageSources(String, boolean)}) loaded only as it comes within a
     * screen of the view, by {@link #nearViewScript} ({@link #withNearViewLoading} adds
     * both); meanwhile a
     * blank placeholder of the picture's shape (GitLab's width and height) holds its place
     * ({@link #placeholderFor}).
     * The web view's own lazy loading loads pictures up to about four phone screens below the
     * view: a wiki page asked for 13 of its 15 pictures and its video at once, and gitlab.com
     * asked the app to wait (#378). Only for a web view that scrolls itself (a wiki page, the
     * editor's preview).
     */
    public static String loadedNearTheView(String html) {
        if (html == null || !html.contains(LAZY)) return html;
        Matcher tag = IMG_TAG.matcher(html);
        StringBuffer result = new StringBuffer(html.length());
        while (tag.find()) {
            String img = tag.group();
            Matcher src = SRC.matcher(img);
            String shape = img.contains(" " + LAZY) && src.find() ? placeholderFor(img) : null;
            if (shape != null) {
                img = SRC_VALUE.matcher(img.replace(" " + LAZY, "")).replaceFirst(
                        Matcher.quoteReplacement(" src=\"" + shape + "\" "
                                + NEAR_VIEW_SRC + "=\"" + src.group(1) + "\""));
            }
            tag.appendReplacement(result, Matcher.quoteReplacement(img));
        }
        tag.appendTail(result);
        return result.toString();
    }

    /**
     * The blank picture {@code img} waits as: GitLab's width by height when both are plain
     * numbers; a dot when it has neither, which the page doesn't anchor its scrolling on
     * ({@link #nearViewBlock}); null otherwise ("100%", "50px", only one of them), as a
     * blank picture sized by those would show as a square across the page: such a picture
     * is left to the web view's own lazy loading.
     */
    @Nullable
    private static String placeholderFor(String img) {
        Matcher width = WIDTH.matcher(img);
        Matcher height = HEIGHT.matcher(img);
        boolean hasWidth = width.find();
        boolean hasHeight = height.find();
        if (!hasWidth && !hasHeight) return placeholder("1", "1");
        if (hasWidth && hasHeight && DIGITS.matcher(width.group(1)).matches()
                && DIGITS.matcher(height.group(1)).matches()
                && !"0".equals(width.group(1)) && !"0".equals(height.group(1))) {
            return placeholder(width.group(1), height.group(1));
        }
        return null;
    }

    /** A blank picture {@code w} by {@code h}, so it's shown in the shape of the one it holds. */
    static String placeholder(String w, String h) {
        return "data:image/svg+xml,%3Csvg%20xmlns=%27http://www.w3.org/2000/svg%27%20width=%27"
                + w + "%27%20height=%27" + h + "%27/%3E";
    }

    /**
     * THE way a web view that scrolls itself (a wiki page, the editor's preview) loads its
     * pictures (#378): {@code html} as {@link #loadedNearTheView}, followed by what loads them
     * ({@link #nearViewBlock}) when any waits; as it is otherwise. {@code server}: the server
     * of the screen's account; on gitlab.com the pictures after the first few are spaced more
     * ({@link #NEAR_VIEW_SLOW_SPACING_MS}), as only its Cloudflare limits them so.
     */
    public static String withNearViewLoading(String html, @Nullable String server) {
        String waiting = loadedNearTheView(html);
        if (waiting == null || !waiting.contains(" " + NEAR_VIEW_SRC + "=\"")) return waiting;
        return waiting + nearViewBlock(InstanceUrls.isGitLabCom(server));
    }

    /**
     * The page's function the app calls with the addresses of pictures given up on after
     * their waits (WebViewImages): each waits for the view again, showing the loading picture
     * meanwhile, and is asked again once it has left the view and comes near it again.
     */
    static final String NEAR_VIEW_AGAIN = "octolabNearViewAgain";
    /** Marks a picture given up on that must leave the view before it's asked again. */
    private static final String LEAVE_FIRST = "data-octolab-again";
    /** Marks a picture started once: asked again, it isn't counted among the first few. */
    private static final String STARTED = "data-octolab-started";

    /**
     * The least time between two pictures (or video tiles) the page starts loading, in
     * milliseconds (#378): gitlab.com's Cloudflare refused a page scrolled through quickly,
     * about 9 to 12 pictures and a video's parts within 4 to 5 seconds, with "too many
     * requests", and still the 11th within 3.5 seconds at 400 ms. Spaced in the page, so no
     * request waits in the app holding a turn. A video tile counts twice: reading its frame
     * takes two or more requests.
     */
    static final int NEAR_VIEW_SPACING_MS = 600;
    /**
     * How many of a gitlab.com page's pictures start {@link #NEAR_VIEW_SPACING_MS} apart; the
     * rest of that page's start {@link #NEAR_VIEW_SLOW_SPACING_MS} apart (#378): Cloudflare
     * still refused the 11th within about 6 seconds at 600 ms, so it seems to count requests
     * over a longer time. Counted again for each page loaded; a picture asked again isn't
     * counted. Self-hosted servers: {@link #NEAR_VIEW_SPACING_MS} throughout.
     */
    static final int NEAR_VIEW_BURST = 8;
    /** The spacing after a page's first {@link #NEAR_VIEW_BURST} pictures. */
    static final int NEAR_VIEW_SLOW_SPACING_MS = 1200;

    /**
     * THE script loading the pictures of {@link #loadedNearTheView} as they come within a
     * screen of the view, above or below; in a web view without IntersectionObserver, all of
     * them. They start loading in the order they came near, the first
     * {@link #NEAR_VIEW_BURST} one each {@link #NEAR_VIEW_SPACING_MS}, the rest one each
     * {@link #NEAR_VIEW_SLOW_SPACING_MS}; one that left the view again meanwhile still loads, in
     * its turn. A picture given up on ({@link #NEAR_VIEW_AGAIN}) is asked again the same way,
     * marked as asked again (WebViewImages.RETRY_PARAMETER) so the web view doesn't reuse the
     * loading picture it was shown. {@code gitLabCom}: the slower spacing after the first
     * few; else {@link #NEAR_VIEW_SPACING_MS} throughout.
     */
    static String nearViewScript(boolean gitLabCom) {
        int slow = gitLabCom ? NEAR_VIEW_SLOW_SPACING_MS : NEAR_VIEW_SPACING_MS;
        return "(function(){var a='" + NEAR_VIEW_SRC + "',"
            + "g='" + LEAVE_FIRST + "',r=/[?&]" + WebViewImages.RETRY_PARAMETER + "=\\d+$/;"
            + "var l=document.querySelectorAll('img['+a+']');"
            + "function show(i){var s=i.getAttribute(a);if(s===null)return;"
            + "i.removeAttribute(a);i.removeAttribute(g);"
            + "if(i.src.replace(r,'')===s)s+=(s.indexOf('?')<0?'?':'&')+'"
            + WebViewImages.RETRY_PARAMETER + "='+Date.now();"
            + "i.src=s;}"
            // One picture started each spacing, in the order they came near, the spacing
            // longer after the page's first few; after a video tile, two spacings
            + "var q=[],last=0,timer=0,n=0;"
            + "function gap(){return n<" + NEAR_VIEW_BURST + "?" + NEAR_VIEW_SPACING_MS
            + ":" + slow + ";}"
            + "function pump(){timer=0;var w=last+gap()-Date.now();"
            + "if(w>0){timer=setTimeout(pump,w);return;}"
            + "while(q.length&&!q[0].hasAttribute(a))q.shift();"
            + "var i=q.shift();if(i){var v=(i.getAttribute(a)||'').indexOf('"
            + HtmlAddresses.TILE_HOST + "')>=0;"
            + "if(!i.hasAttribute('" + STARTED + "')){n++;i.setAttribute('" + STARTED
            + "','');}"
            + "last=Date.now()+(v?gap():0);show(i);}"
            + "if(q.length)timer=setTimeout(pump,gap());}"
            + "function near(i){q.push(i);if(!timer)pump();}"
            + "if(!('IntersectionObserver' in window)){"
            + "for(var k=0;k<l.length;k++)near(l[k]);return;}"
            + "var o=new IntersectionObserver(function(es){"
            + "for(var k=0;k<es.length;k++){var t=es[k].target;"
            + "if(!es[k].isIntersecting){t.removeAttribute(g);continue;}"
            + "if(t.hasAttribute(g))continue;"
            + "o.unobserve(t);near(t);}"
            + "},{rootMargin:'100% 0px'});"
            + "for(var k=0;k<l.length;k++)o.observe(l[k]);"
            + "window." + NEAR_VIEW_AGAIN + "=function(u){var im=document.images;"
            + "for(var k=0;k<im.length;k++){var i=im[k],b=i.src.split('#')[0].replace(r,'');"
            + "if(u.indexOf(b)<0||i.hasAttribute(a))continue;"
            + "i.setAttribute(a,b);i.setAttribute(g,'');o.unobserve(i);o.observe(i);}};"
            + "})();";
    }

    /**
     * What {@link #withNearViewLoading} adds after the page's HTML ({@link #nearViewScript});
     * gone when printed. A waiting picture is never what the page keeps in place while what's
     * above it loads (overflow-anchor): a heading a link went to stays where it is.
     */
    static String nearViewBlock(boolean gitLabCom) {
        return "<style>img[" + NEAR_VIEW_SRC + "]{overflow-anchor:none}</style><script>"
                + nearViewScript(gitLabCom) + "</script>";
    }

    /**
     * THE wrapping of a web view's tables (#248): each in a {@code .table-scroll} box, so only
     * a table wider than the screen scrolls sideways, in its box, and it's never cut off; for
     * the shared page (MarkdownStyle.webViewPage) and the diff viewer's comments (#392).
     */
    public static String withScrollingTables(String html) {
        return html.replaceAll("(?i)<table\\b", "<div class=\"table-scroll\"><table")
                .replaceAll("(?i)</table>", "</table></div>");
    }

    // ── Videos in a web view (#378) ─────────────────────────────────────────────

    /** The made-up address a web view asks for a video's tile at; answered by the app. */
    static final String TILE_HOST = "video-tile.octolab.invalid";
    private static final Pattern VIDEO =
            Pattern.compile("(?is)<video\\b([^>]*)>.*?</video>|<video\\b([^>]*)/>");
    private static final Pattern SRC = Pattern.compile("(?i)\\ssrc=\"([^\"]+)\"");
    private static final Pattern TITLE = Pattern.compile("(?i)\\sdata-title=\"([^\"]*)\"");
    /** A lazy tile's size while it waits for the view: a video's 16:9. */
    static final String TILE_SIZE = " width=\"320\" height=\"180\"";

    /**
     * {@code html} with each video as the app shows one in a comment: its first frame with a
     * play button, opening the video in the app's player when tapped. A web view's own video
     * player downloaded the whole file to show it, again on each opening, as GitLab answers
     * with the whole file. The tile is read with as few bytes as the frame needs and kept
     * (VideoFrames). Make the addresses absolute first ({@link #absolute}). Each tile is
     * lazy ({@link #LAZY}) when {@code lazy}, as the page's pictures
     * ({@link #withImageSources(String, boolean)}), and then a video's shape (16:9,
     * {@link #TILE_SIZE}) while it waits for the view; once shown, it's sized from the tile
     * itself (MarkdownStyle.IMAGE_SIZE_SCRIPT), as before.
     */
    public static String withVideoTiles(String html, boolean lazy) {
        if (html == null || !html.toLowerCase(Locale.ROOT).contains("<video")) return html;
        Matcher video = VIDEO.matcher(html);
        StringBuffer result = new StringBuffer(html.length());
        while (video.find()) {
            String attributes = video.group(1) != null ? video.group(1) : video.group(2);
            Matcher src = SRC.matcher(" " + attributes);
            if (!src.find() || !src.group(1).startsWith("http")) {
                video.appendReplacement(result, Matcher.quoteReplacement(video.group()));
                continue;
            }
            String url = src.group(1).replace("&amp;", "&");
            Matcher title = TITLE.matcher(" " + attributes);
            String alt = title.find() ? title.group(1) : "";
            String tile = "<a href=\"" + url.replace("&", "&amp;") + "\">"
                    + "<img src=\"" + tileUrl(url).replace("&", "&amp;") + "\" alt=\""
                    + alt + "\"" + (lazy ? TILE_SIZE + " " + LAZY : "") + "></a>";
            video.appendReplacement(result, Matcher.quoteReplacement(tile));
        }
        video.appendTail(result);
        return result.toString();
    }

    /** The made-up address of {@code videoUrl}'s tile. */
    static String tileUrl(String videoUrl) {
        return new HttpUrl.Builder().scheme("https").host(TILE_HOST)
                .addQueryParameter("src", videoUrl).build().toString();
    }

    /** The video whose tile {@code url} asks for, or null when it isn't a tile's address. */
    @Nullable
    public static String videoOfTile(@Nullable String url) {
        HttpUrl parsed = url != null ? HttpUrl.parse(url) : null;
        if (parsed == null || !TILE_HOST.equals(parsed.host())) return null;
        return parsed.queryParameter("src");
    }
}
