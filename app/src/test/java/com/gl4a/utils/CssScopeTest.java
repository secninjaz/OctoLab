package com.gl4a.utils;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

/**
 * The app's comment look within one part of another page only (#392): the diff viewer's
 * comments, whose page keeps its own look for the diff. Plain JUnit.
 */
public class CssScopeTest {
    private static final String S = ".note-body";

    @Test
    public void body_isTheScope_andItsChildren() {
        assertEquals(".note-body{margin:0}", CssScope.within("body{margin:0}", S));
        assertEquals(".note-body>:first-child,.note-body #content>:first-child{margin-top:0}",
                CssScope.within("body>:first-child,#content>:first-child{margin-top:0}", S));
    }

    @Test
    public void otherSelectors_lookedForInsideTheScope() {
        assertEquals(".note-body pre{white-space:pre}",
                CssScope.within("pre{white-space:pre}", S));
        assertEquals(".note-body a,.note-body a:visited{color:red}",
                CssScope.within("a,a:visited{color:red}", S));
        assertEquals(".note-body [align=center]{text-align:center}"
                        + ".note-body ::-webkit-scrollbar{display:none}",
                CssScope.within("[align=center]{text-align:center}"
                        + "::-webkit-scrollbar{display:none}", S));
        // A tag that merely starts with "body" isn't the page's body
        assertEquals(".note-body bodyx{color:red}", CssScope.within("bodyx{color:red}", S));
    }

    @Test
    public void fonts_keptAsTheyAre() {
        String font = "@font-face{font-family:'GitLab Sans';src:url('file:///a.ttf')}";
        assertEquals(font + ".note-body p{margin:0}", CssScope.within(font + "p{margin:0}", S));
    }

    @Test
    public void rulesInsideMediaAndSupports_scopedToo_keyframesKept() {
        assertEquals("@media (max-width:400px){.note-body pre{font-size:90%}"
                        + ".note-body{margin:0}}.note-body p{margin:0}",
                CssScope.within("@media (max-width:400px){pre{font-size:90%}body{margin:0}}"
                        + "p{margin:0}", S));
        assertEquals("@supports (display:grid){@media print{.note-body a{color:red}}}",
                CssScope.within("@supports (display:grid){@media print{a{color:red}}}", S));
        String keyframes = "@keyframes spin{from{opacity:0}to{opacity:1}}";
        assertEquals(keyframes + ".note-body p{margin:0}",
                CssScope.within(keyframes + "p{margin:0}", S));
    }

    @Test
    public void commasAndBracesInBracketsOrQuotes_notSplit() {
        assertEquals(Arrays.asList("a:is(b,c)", "d[x=\"1,2\"]"),
                CssScope.splitSelectors("a:is(b,c),d[x=\"1,2\"]"));
        assertEquals(".note-body li::before{content:'{}'}",
                CssScope.within("li::before{content:'{}'}", S));
    }
}
