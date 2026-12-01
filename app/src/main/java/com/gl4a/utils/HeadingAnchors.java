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

    /**
     * Gives every heading of the page's #content GitLab's anchor, a taken one -1, -2…; makes
     * window.scrollToAnchor(fragment) and taps on "#heading" links in the page go to it.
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
            + "function find(f){"
            + "var p='user-content-',e=document.getElementById(f)||document.getElementById(p+f);"
            + "if(!e&&f.indexOf(p)===0)e=document.getElementById(f.substring(p.length));"
            // An <a name> in the file's own HTML, as the page itself would go to
            + "return e||document.getElementsByName(f)[0];"
            + "}"
            + "window.scrollToAnchor=function(f){"
            + "var e=find(f);"
            + "if(!e){try{var d=decodeURIComponent(f);if(d!==f)e=find(d);}catch(x){}}"
            + "if(e)e.scrollIntoView();"
            + "};"
            + "document.addEventListener('click',function(ev){"
            + "var a=ev.target.closest?ev.target.closest('a'):null,h=a&&a.getAttribute('href');"
            + "if(h&&h.length>1&&h.charAt(0)==='#'){ev.preventDefault();"
            + "window.scrollToAnchor(h.substring(1));}"
            + "});"
            + "})();\n";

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
