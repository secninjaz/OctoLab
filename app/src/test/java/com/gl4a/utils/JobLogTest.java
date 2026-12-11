package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The job log converter (#171): GitLab's colours and sections, escaped. Plain JUnit, no
 * Android: runs with javac and junit alone, as the redaction test does.
 */
public class JobLogTest {
    private static final String ESC = "\u001b";

    @Test
    public void colours__becomeGitLabsClasses() {
        String html = JobLog.toHtml(ESC + "[32;1mFetching changes" + ESC + "[0;m\n", 1);
        assertTrue(html, html.contains("<span class='term-fg-green term-bold'>Fetching changes"
                + "</span>"));
        assertFalse(html, html.contains(ESC));
    }

    @Test
    public void brightAnd256Colours__becomeGitLabsClasses() {
        String html = JobLog.toHtml(ESC + "[91mred" + ESC + "[38;5;208morange" + ESC + "[0m\n",
                1);
        assertTrue(html, html.contains("term-fg-l-red"));
        assertTrue(html, html.contains("xterm-fg-208"));
    }

    @Test
    public void text__isEscaped() {
        String html = JobLog.toHtml("<script>alert('x')</script> & more\n", 1);
        assertTrue(html, html.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; more"));
        assertFalse(html, html.contains("<script>"));
    }

    @Test
    public void sections__becomeCollapsibleHeadersWithDuration() {
        String log = "section_start:100:get_sources\r" + ESC + "[0K" + ESC
                + "[36;1mGetting source" + ESC + "[0;m\n"
                + "Fetching\n"
                + "section_end:112:get_sources\r" + ESC + "[0K\n";
        String html = JobLog.toHtml(log, 1);
        assertTrue(html, html.contains("<details open><summary>"));
        assertTrue(html, html.contains("Getting source"));
        assertTrue(html, html.contains("<span class='d'>00:12</span>"));
        assertTrue(html, html.contains("</div></details>"));
        assertFalse(html, html.contains("section_"));
    }

    @Test
    public void collapsedSections__startClosed() {
        String log = "section_start:1:install[collapsed=true]\r" + ESC + "[0KInstalling\n"
                + "x\nsection_end:2:install\r" + ESC + "[0K\n";
        assertTrue(JobLog.toHtml(log, 1).contains("<details><summary>"));
    }

    @Test
    public void unclosedSections__areClosed() {
        String html = JobLog.toHtml("section_start:1:a\r" + ESC + "[0KA\nline\n", 1);
        assertEquals(html.split("<details", -1).length - 1,
                html.split("</details>", -1).length - 1);
    }

    @Test
    public void lineNumbers__startWhereAsked() {
        String html = JobLog.toHtml("one\ntwo\n", 5);
        assertTrue(html, html.contains("<span class='n'>5</span>"));
        assertTrue(html, html.contains("<span class='n'>6</span>"));
    }

    @Test
    public void raw__hasNoColoursOrMarkers() {
        String raw = JobLog.toRawHtml("section_start:1:a\r" + ESC + "[0K" + ESC + "[32mok"
                + ESC + "[0m\n");
        assertFalse(raw, raw.contains(ESC));
        assertFalse(raw, raw.contains("section_start"));
        assertTrue(raw, raw.contains("ok"));
    }

    @Test
    public void textBeforeASection__isALineOfItsOwn_andTheHeaderTakesTheNextNumber() {
        String html = JobLog.toHtml("first\nbefore section_start:1:a\r" + ESC + "[0KA\n"
                + "section_end:2:a\r" + ESC + "[0K\n", 1);
        assertTrue(html, html.contains("<span class='n'>2</span><span class='c'>before "));
        assertTrue(html, html.contains("<summary><div class='l h'><span class='n'>3</span>"));
        assertEquals(html, 1, html.split("<span class='n'>2</span>", -1).length - 1);
    }

    @Test
    public void blankLinesAndSectionEnds__takeNoNumber_asOnGitLab() {
        String html = JobLog.toHtml("one\n\n" + ESC + "[0K\nsection_start:1:a\r" + ESC
                + "[0KA\nin\nsection_end:2:a\r" + ESC + "[0K\ntwo\n", 1);
        assertTrue(html, html.contains("<span class='n'>1</span><span class='c'>one"));
        assertTrue(html, html.contains("<span class='n'>2</span><span class='c'>A"));
        assertTrue(html, html.contains("<span class='n'>3</span><span class='c'>in"));
        assertTrue(html, html.contains("<span class='n'>4</span><span class='c'>two"));
        assertFalse(html, html.contains("<span class='n'>5</span>"));
    }

    @Test
    public void blankLines__keepTheirColours() {
        String html = JobLog.toHtml(ESC + "[32m\nok\n", 1);
        assertTrue(html, html.contains("<span class='term-fg-green'>ok</span>"));
    }

    // A log with the runner's timestamps (FF_TIMESTAMPS), as gitlab.com's runners write it
    private static final String STAMPED =
            "2026-12-01T08:39:03.374298Z 00O " + ESC + "[0KRunning with gitlab-runner\n"
            + "2026-12-01T08:39:03.374637Z 00O section_start:1796114343:prepare_executor\r"
            + ESC + "[0K\n"
            + "2026-12-01T08:39:03.374642Z 00O+" + ESC + "[0K" + ESC
            + "[36;1mPreparing the executor" + ESC + "[0;m\n"
            + "2026-12-01T08:39:29.280014Z 01E Resolving deltas:  96%\r\n"
            + "2026-12-01T08:39:29.333820Z 01E+Resolving deltas: 100%, done.\n"
            + "2026-12-01T08:39:40.812869Z 01O \n"
            + "2026-12-01T08:39:45.448288Z 00O section_end:1796114347:prepare_executor\r"
            + ESC + "[0K\n";

    @Test
    public void timestamps__areTakenOff_andContinuedLinesJoined_asOnGitLab() {
        assertTrue(JobLog.hasTimestamps(STAMPED));
        String html = JobLog.toHtml(STAMPED, 1);
        assertFalse(html, html.contains("2026-12-01"));
        assertFalse(html, html.contains("00O"));
        assertTrue(html, html.contains("<span class='n'>1</span><span class='t'>08:39:03</span>"
                + "<span class='c'>Running with gitlab-runner</span>"));
        // The section's header joins its continued line, with the first part's time
        assertTrue(html, html.contains("<summary><div class='l h'><span class='n'>2</span>"
                + "<span class='t'>08:39:03</span><span class='c'><span class='term-fg-cyan "
                + "term-bold'>Preparing the executor</span>"));
        assertTrue(html, html.contains("<span class='d'>00:04</span>"));
        // A progress line rewritten in place shows its last state, under one number
        assertTrue(html, html.contains("<span class='n'>3</span><span class='t'>08:39:29</span>"
                + "<span class='c'>Resolving deltas: 100%, done.</span>"));
        assertFalse(html, html.contains("<span class='n'>4</span>"));
    }

    @Test
    public void logsWithoutTimestamps__haveNoTimes() {
        assertFalse(JobLog.hasTimestamps("Running with gitlab-runner\n"));
        String html = JobLog.toHtml("Running 2026-12-01T08:39:03.374298Z 00O x\n", 1);
        assertFalse(html, html.contains("class='t'"));
        assertTrue(html, html.contains("Running 2026-12-01T08:39:03.374298Z 00O x"));
    }

    @Test
    public void raw__takesTimestampsOff_andKeepsTheTimes() {
        String raw = JobLog.toRawHtml(STAMPED);
        assertFalse(raw, raw.contains("2026-12-01"));
        assertTrue(raw, raw.contains("<span class='t'>08:39:03</span>Running with gitlab-runner\n"));
        assertTrue(raw, raw.contains("Preparing the executor"));
        assertFalse(raw, raw.contains("section_"));
    }

    @Test
    public void searchBox__hasGitLabsWords_escaped_andItsResultButtonsStartDisabled() {
        String html = JobLog.searchBox("Search visible log output", "Search", "Clear",
                "Scroll to previous result", "Scroll to next 'result'");
        assertTrue(html, html.contains("placeholder='Search visible log output'"));
        assertTrue(html, html.contains("aria-label='Scroll to next &#39;result&#39;'"));
        assertTrue(html, html.contains("class='logbar-btn js-prev'"));
        int prev = html.indexOf("js-prev");
        assertTrue(html, html.indexOf(" disabled>", prev) > prev);
        assertTrue(html, html.startsWith("<form class='logbar-search'"));
        assertTrue(html, html.endsWith("</form>"));
    }

    @Test
    public void barButton__isEnabledUnlessAsked() {
        assertFalse(JobLog.barButton("js-top", "Scroll to top", JobLog.ICON_SCROLL_UP, "x()")
                .contains(" disabled"));
        assertTrue(JobLog.barButton("js-top", "Scroll to top", JobLog.ICON_SCROLL_UP, "x()",
                true).contains("' disabled><svg"));
    }

    @Test
    public void rows__areNumberedInOrder_soTheScriptFindsLineNByIndex() {
        // The page's script takes line N as the Nth row (class 'l'): every row numbered, in
        // order, from 1
        String html = JobLog.toHtml("a\n\nsection_start:1:s\r" + ESC + "[0KS\nb\n"
                + "section_end:2:s\r" + ESC + "[0K\nc\n", 1);
        String[] rows = html.split("<div class='l( h)?'><span class='n'>", -1);
        for (int i = 1; i < rows.length; i++) {
            assertTrue(html, rows[i].startsWith(i + "</span>"));
        }
        assertEquals(html, 5, rows.length);
    }

    @Test
    public void clock__asGitLab() {
        assertEquals("01:52", JobLog.clock(112, false));
        assertEquals("00:01:52", JobLog.clock(112, true));
        assertEquals("01:00:05", JobLog.clock(3605, false));
    }
}
