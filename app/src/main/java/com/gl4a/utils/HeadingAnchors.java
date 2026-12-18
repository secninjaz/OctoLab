package com.gl4a.utils;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Links to a heading of a Markdown file shown in the app (#364), from elsewhere or from within
 * the file, open at that heading, as on GitLab.
 *
 * Headings get GitLab's anchors ({@link #anchor}), not showdown's: showdown's GitHub-style ids
 * come from the Markdown source and remove only some punctuation, so e.g. "See [the
 * guide](docs/guide.md)", "Don’t panic" or "_Notes_" got another id than on GitLab.
 */
public final class HeadingAnchors {
    // What GitLab removes from a heading's text (Gitlab::HeadingSlug, Comrak's anchorize)
    private static final Pattern REJECTED = Pattern.compile("[^\\p{L}\\p{M}\\p{N}\\p{Pc}\\- ]");

    /** The gap left above a heading a link goes to, in CSS pixels, as GitLab web leaves. */
    static final int GAP_CSS_PX = 8;
    /**
     * How long a page scrolling itself keeps a heading a link went to at its top while
     * pictures above it load, in milliseconds (#378).
     */
    static final int KEEP_MS = 3000;

    /**
     * THE rule for a link to a heading in a web view of GitLab's HTML or a Markdown file (#364,
     * #378): window.scrollToAnchor(fragment) and taps on "#x" links in the page go to the
     * element with id x, or GitLab's user-content-x (its HTML links to "#x" while the heading's
     * id is "user-content-x", which GitLab web's own script bridges), or the reverse, or an
     * {@code <a name>}; within the page, never as a navigation. Where the page doesn't scroll
     * itself (a note's web view in a list, a README, as tall as its content), the list or page
     * around it shows the place (WebViewAnchors) and the page itself never scrolls. Used by
     * every web view: Markdown files and READMEs ({@link #SCRIPT}), wiki pages, notes shown
     * as web pages and the comment preview (MarkdownStyle).
     */
    public static final String LINK_SCRIPT = "(function(){"
            + "function find(f){"
            + "var p='user-content-',e=document.getElementById(f)||document.getElementById(p+f);"
            + "if(!e&&f.indexOf(p)===0)e=document.getElementById(f.substring(p.length));"
            // An <a name> in the file's own HTML, as the page itself would go to
            + "return e||document.getElementsByName(f)[0];"
            + "}"
            // A page scrolling itself keeps the heading at its top, the gap above it, while
            // pictures and video tiles above it load or change size (they load as they come
            // near the view, after the jump, #378): for a few seconds, until the user touches
            // or scrolls the page, or another link is followed. The user's scrolling starts
            // with a touch, the wheel or a key; any other scroll (the accessibility service,
            // find in page) that moves the heading from where it was kept stops it too. The
            // web view's own scroll anchoring moves the page, not the heading: it doesn't
            + "var stopKeeping=null;"
            + "function keep(e){"
            + "if(stopKeeping)stopKeeping();"
            + "var ro=null,t=0,at=window.scrollY,"
            + "ev=['touchstart','pointerdown','wheel','keydown'];"
            + "function off(){return e.getBoundingClientRect().top-" + GAP_CSS_PX + ";}"
            + "function place(){var d=off();"
            + "if(Math.abs(d)>=1)window.scrollBy(0,d);at=window.scrollY;}"
            + "function scrolled(){if(Math.abs(window.scrollY-at)<1)return;"
            + "if(Math.abs(off())<1){at=window.scrollY;return;}stop();}"
            + "function stop(){if(stopKeeping!==stop)return;stopKeeping=null;"
            + "clearTimeout(t);if(ro)ro.disconnect();"
            + "document.removeEventListener('load',place,true);"
            + "window.removeEventListener('scroll',scrolled);"
            + "for(var i=0;i<ev.length;i++)window.removeEventListener(ev[i],stop,true);}"
            + "stopKeeping=stop;"
            + "document.addEventListener('load',place,true);"
            + "window.addEventListener('scroll',scrolled,{passive:true});"
            + "for(var i=0;i<ev.length;i++)"
            + "window.addEventListener(ev[i],stop,{capture:true,passive:true});"
            + "if(window.ResizeObserver){ro=new ResizeObserver(place);"
            + "ro.observe(document.body||document.documentElement);}"
            + "t=setTimeout(stop," + KEEP_MS + ");"
            + "}"
            + "window.scrollToAnchor=function(f){"
            + "var e=find(f);"
            + "if(!e){try{var d=decodeURIComponent(f);if(d!==f)e=find(d);}catch(x){}}"
            + "if(!e)return;"
            // A web view as tall as its content (WebViewAnchors): the list or page around it
            // scrolls, never the web view's own content, which then stayed moved, cutting off
            // its top for good (#378). Any other page scrolls itself
            // The page's width to the fraction (innerWidth is whole CSS pixels, and its rounding
            // grew with the distance down a long README: the heading landed ~50 px too far, its
            // top cut off), and a small gap above the heading, as GitLab web leaves one
            + "if(window.OctoLabAnchors){var r=e.getBoundingClientRect(),y=window.scrollY,"
            + "w=document.documentElement.getBoundingClientRect().width||window.innerWidth;"
            + "OctoLabAnchors.show(Math.max(0,r.top+y-" + GAP_CSS_PX + "),r.bottom+y,w);}"
            // The same small gap above the heading on a page that scrolls itself (wiki,
            // viewer, preview), kept while pictures above it load
            + "else{e.scrollIntoView();window.scrollBy(0,-" + GAP_CSS_PX + ");keep(e);}"
            + "};"
            + "document.addEventListener('click',function(ev){"
            + "var a=ev.target.closest?ev.target.closest('a'):null,h=a&&a.getAttribute('href');"
            + "if(h&&h.length>1&&h.charAt(0)==='#'){ev.preventDefault();"
            + "window.scrollToAnchor(h.substring(1));}"
            + "});"
            + "})();\n";

    /**
     * For a Markdown file shown with showdown: gives every heading of the page's #content
     * GitLab's anchor, a taken one -1, -2…, then {@link #LINK_SCRIPT}.
     */
    public static final String SCRIPT = "(function(){"
            + "var c=document.getElementById('content');"
            + "if(!c)return;"
            + "var hs=c.querySelectorAll('h1,h2,h3,h4,h5,h6'),used=Object.create(null);"
            + "for(var i=0;i<hs.length;i++){"
            + "var b=HtmlUtils.headingAnchor(hs[i].textContent),id=b,n=0;"
            + "while(used[id])id=b+'-'+(++n);"
            + "used[id]=1;hs[i].id=id;"
            + "}"
            + "})();\n" + LINK_SCRIPT;

    private HeadingAnchors() {
    }

    /**
     * GitLab's anchor for a heading's text: lower case, without punctuation and symbols except
     * - and _, spaces made dashes.
     */
    public static String anchor(String text) {
        if (text == null) return "";
        return REJECTED.matcher(text.trim().toLowerCase(Locale.ROOT)).replaceAll("")
                .replace(' ', '-');
    }

    /**
     * Goes to {@code fragment}'s heading once the page is loaded and shown, as GitLab does on
     * opening a link to it; needs {@link #SCRIPT} first.
     */
    public static String scrollScript(String fragment) {
        StringBuilder f = new StringBuilder();
        for (int i = 0; i < fragment.length(); i++) {
            char ch = fragment.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')
                    || ch == '-' || ch == '_') {
                f.append(ch);
            } else {
                f.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
            }
        }
        // A page still hidden behind the progress bar has no height yet
        return "(function(){"
                + "function go(){"
                + "if(document.readyState!=='complete'||!window.innerHeight"
                + "||!window.scrollToAnchor)return;"
                + "window.removeEventListener('load',go);"
                + "window.removeEventListener('resize',go);"
                + "window.scrollToAnchor('" + f + "');"
                + "}"
                + "window.addEventListener('load',go);"
                + "window.addEventListener('resize',go);"
                + "go();"
                + "})();\n";
    }
}
