package com.gl4a.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The debug log's redaction (#278). A canary account and server stand in for real ones: no
 * canary value may survive in any kind of log line, including kinds future features may add.
 * Plain JUnit, no Android: also run on its own in CI (test:redaction).
 */
public class LogRedactorTest {
    private static final String SERVER = "canary-git.internal.example-corp.net";
    private static final String USER = "canaryuser";
    private static final String NAME = "Canary Person";
    private static final String TOKEN = "canary-secret-0123456789";

    private static LogRedactor redactor() {
        return new LogRedactor()
                .addServer("https://" + SERVER)
                .addServer("https://gitlab.com")
                .addAccount(USER, NAME)
                .addSecret(TOKEN);
    }

    private static final String[] LINES = {
            "10-14 08:16:55.735 [API] GET https://" + SERVER
                    + "/api/v4/projects/344/issues?iids%5B%5D=1&with_labels_details=true"
                    + "&per_page=100 → 200",
            "10-14 08:18:08.802 [API] GET https://" + SERVER
                    + "/api/v4/projects/canary-group%2Fsecret-project → 200",
            "10-14 08:18:09.000 [API] GET https://" + SERVER + "/canary-group/secret-project"
                    + "/-/issues/12#note_345 → 200",
            "10-14 08:18:10.000 [API] GET https://" + SERVER + "/api/v4/users?username="
                    + USER + " → 200",
            "10-14 08:18:11.000 [API] GET https://gitlab.com/api/v4/projects/"
                    + "private-group%2Fprivate-repo/repository/tree?ref=feature-branch → 200",
            "10-14 20:34:55.324 [API] GET https://" + SERVER + "/api/v4/todos?state=pending"
                    + " failed: ConnectException — Failed to connect to " + SERVER
                    + "/192.168.119.227:443",
            "10-14 20:34:56.976 [API] GET https://" + SERVER + "/api/v4/todos failed:"
                    + " UnknownHostException — Unable to resolve host \"" + SERVER + "\"",
            "10-14 20:34:57.006 [Worker] Checking to-dos failed for " + USER
                    + ": UnknownHostException — Unable to resolve host \"gitlab.com\"",
            "10-14 20:35:00.000 [Worker] Comments [" + USER + "]: GitLab not reachable",
            "10-14 20:36:00.000 [UI] Opened profile of " + NAME + " (@" + USER + ")",
            "10-14 20:37:00.000 [API] GET https://" + USER + ":" + TOKEN + "@" + SERVER
                    + "/api/v4/user?private_token=" + TOKEN + " → 401",
            // Picture and logo downloads and the picture gate's lines (#356)
            "11-27 21:06:11.802 [API] GET https://" + SERVER + "/api/v4/groups/5/avatar?s=158"
                    + " → 404 (33B)",
            // Where an answer came from: asked and not modified, or kept on the phone (#378)
            "12-17 20:35:53.292 [API] GET https://" + SERVER + "/api/v4/projects/"
                    + "canary-group%2Fsecret-project/uploads/0123/image.png → 200 (2915807B)"
                    + " (not modified)",
            "12-17 20:35:54.000 [API] GET https://" + SERVER + "/canary-group/secret-project"
                    + "/uploads/0123/image.png → 200 (375760B) (kept)",
            "11-27 21:06:12.000 [Image] Waiting 60 s before asking " + SERVER
                    + " for pictures and files again (too many requests)",
            "11-27 21:06:13.000 [Image] Not asking again (refused 404 recently):"
                    + " /api/v4/groups/5/avatar",
            "11-27 21:06:14.000 [Image] Not a picture (33 bytes): https://" + SERVER
                    + "/api/v4/groups/5/avatar?s=158",
            // Milestones: GitLab's GraphQL errors, quoted names left out (#157)
            "11-29 12:00:00.000 [OctoLab] Milestone counts: GitLab answered Query has"
                    + " complexity of 303, which exceeds max complexity of 300",
            // Issues' Mentioned tab, GraphQL's errors as the tab logs them (#377)
            "12-11 09:00:00.000 [API] Mentioned: GraphQL failed ([Unable to resolve host \""
                    + SERVER + "\": No address associated with hostname]); REST for this load",
            "12-11 09:00:01.000 [API] Mentioned: GraphQL failed ([Failed to connect to "
                    + SERVER + "/192.168.119.227:443]); REST for this load",
            "12-11 09:00:02.000 [API] Mentioned: GraphQL failed ([{message=Request timed out."
                    + " Please try a less complex query or a smaller date range.}]);"
                    + " REST for this load",
            "12-11 09:00:03.000 [API] Mentioned: GitLab can't answer its GraphQL query"
                    + " ([{message=Argument 'type' on Field 'todos' has an invalid value"
                    + " ([ISSUE, WORKITEM]). Expected type '[TodoTargetEnum!]'.,"
                    + " extensions={code=argumentLiteralsIncompatible, argumentName=type}}]);"
                    + " REST from now on",
            "12-11 09:00:04.000 [API] Mentioned: GraphQL failed ([HTTP 502 from https://"
                    + SERVER + "/api/graphql for " + USER + "]); REST for this load",
            // Work items asked the other way, CI statuses asked again (#377)
            "12-11 09:00:05.000 [API] Work items: GitLab has no features; asked again with"
                    + " widgets",
            "12-11 09:00:06.000 [Gl4a] CI status: asked again with detailedStatus { icon text"
                    + " label group }",
            // Pipeline icons in lists that span projects refused (#372)
            "12-21 09:00:07.000 [Gl4a] CI list statuses: refused, remembered for the account",
            // Touches and scroll requests on GitLab content, debug builds (#378): no text
            "12-15 16:00:00.000 [Touch] app text: touch down",
            "12-15 16:00:00.500 [Touch] app text: long press on unfocused text",
            "12-15 16:00:00.501 [Touch] app text: focus gained by touch",
            "12-15 16:00:00.502 [Touch] app text: focus gained, its scroll requests held for"
                    + " this touch",
            "12-15 16:00:00.503 [Touch] scroll blocked: requestChildFocus in list (touch)",
            "12-15 16:00:00.520 [Touch] scroll blocked: requestRectangleOnScreen from app text",
            "12-15 16:00:00.530 [Touch] app text: long press selected text",
            "12-15 16:00:01.000 [Touch] web page: touch up",
            "12-15 16:00:01.020 [Touch] web page: drawn after the touch, scroll requests"
                    + " allowed again",
            "12-15 16:00:02.000 [Touch] scroll allowed: requestChildRectangleOnScreen in list,"
                    + " scrolled",
            "12-15 16:00:03.000 [Touch] list scrolled -240 px while held: source unknown",
            "12-15 16:00:03.100 [Touch] list scrolled 12 px while held: source row height"
                    + " change kept in place",
            "12-15 16:00:04.000 [Touch] web page: detached, touch and its hold let go",
            "12-16 09:01:46.307 [Touch] scroll blocked: requestChildRectangleOnScreen in list"
                    + " (5210 px high, held for a touch) via"
                    + " RecyclerView$LayoutManager.requestChildRectangleOnScreen"
                    + " < RecyclerView.requestChildRectangleOnScreen"
                    + " < View.requestRectangleOnScreen < Editor$HandleView.updatePosition",
            "12-16 09:01:46.400 [Touch] list scrolled -399 px after a touch, not held:"
                    + " source unknown",
            "12-16 09:01:46.500 [Touch] web page: height changed 120 px around a touch",
            "12-15 16:00:04.100 [Touch] web page: selection started",
            "12-16 10:29:01.000 [API] GraphQL errors, mutation awardEmojiAdd: The resource"
                    + " that you are attempting to access does not exist or you don't have"
                    + " permission to perform this action",
            // Paths in GitLab's messages are masked as they're logged (GraphQLErrors)
            "12-16 10:29:02.000 [API] GraphQL errors, query group: Group <path> not found for "
                    + USER,
            // Commit pages: a status query refused as too complex, a server without
            // Commit.signature (#398): no values
            "12-19 22:00:00.000 [Gl4a] Commit statuses: too complex with warnings, asked"
                    + " without them",
            "12-19 22:00:01.000 [Gl4a] Commit page signatures: not on this server",
            // The project overview's way to the tabs, timed from the screen's opening (#398)
            // Debug builds (#389): the body read, and the commits with a count of links only
            "12-19 22:00:01.900 [Gl4a] Project overview: body read, 1790 ms after opening",
            "12-19 22:00:01.950 [Gl4a] Project overview: 25 commits read in 3 ms, 1312 author"
                    + " links kept, 1795 ms after opening",
            "12-19 22:00:02.000 [Gl4a] Project overview: answer parsed, 1840 ms after opening",
            "12-19 22:00:02.010 [Gl4a] About tab: project overview received (merge requests"
                    + " count, star), 1850 ms after opening",
            "12-19 22:00:02.020 [Gl4a] Files tab: project overview received, 1852 ms after"
                    + " opening",
            // A timeline row shown blank (#376): kinds, IDs, lengths and origins only
            // As BlankTextLog.line writes them; plain text, as this test is also built alone in CI
            // (test:redaction), and BlankTextLogTest checks they match BlankTextLog.line
            "12-20 16:41:00.000 [Text] blank row: system note 45249, source 290 chars, shown 0"
                    + " chars, from stored HTML",
            "12-20 16:41:00.010 [Text] blank row: state event 3637, source 6 chars, shown 1"
                    + " chars, from built locally",
            "12-20 16:41:00.020 [Text] blank row: comment 44946, source 50 chars, shown 0"
                    + " chars, from kept rendering",
            "12-20 16:41:00.030 [Text] blank row: system note 44949, source 292 chars, shown 0"
                    + " chars, from render failed",
            "10-14 20:38:00.000 [Future] something new mentions " + SERVER.toUpperCase()
                    + " and fe80:0:0:0:200:f8ff:fe21:67cf and someone@" + SERVER,
    };

    private static String log() {
        return String.join("\n", LINES);
    }

    @Test
    public void noCanaryValueSurvives() {
        String out = redactor().redact(log()).text.toLowerCase();
        for (String canary : new String[] { SERVER, USER, NAME.toLowerCase(), TOKEN,
                "canary", "secret-project", "canary-group", "private-repo", "private-group",
                "feature-branch", "192.168.119.227", "fe80", "someone@" }) {
            assertFalse("Left in the log: " + canary + "\n" + out, out.contains(canary));
        }
    }

    @Test
    public void keepsWhatMakesTheLogReadable() {
        String out = redactor().redact(log()).text;
        assertTrue(out, out.startsWith(LogRedactor.HEADER));
        assertTrue(out, out.contains("10-14 08:16:55.735 [API] GET https://server1.example.com"
                + "/api/v4/projects/344/issues?iids%5B%5D=1&with_labels_details=true"
                + "&per_page=100 → 200"));
        assertTrue(out, out.contains("/-/issues/12#note_345"));
        assertTrue(out, out.contains("https://gitlab.com/api/v4/projects/"));
        assertTrue(out, out.contains("UnknownHostException"));
        assertTrue(out, out.contains("Unable to resolve host \"gitlab.com\""));
        assertTrue(out, out.contains("Checking to-dos failed for user1"));
        // Log times aren't taken for addresses
        assertTrue(out, out.contains("20:34:55.324"));
        // Where an answer came from stays readable
        assertTrue(out, out.contains(" → 200 (2915807B) (not modified)"));
        assertTrue(out, out.contains(" → 200 (375760B) (kept)"));
        // A blank timeline row's line stays whole (#376)
        assertTrue(out, out.contains("[Text] blank row: system note 45249, source 290 chars,"
                + " shown 0 chars, from stored HTML"));
        assertTrue(out, out.contains("[Text] blank row: state event 3637, source 6 chars,"
                + " shown 1 chars, from built locally"));
        assertTrue(out, out.contains("[Text] blank row: comment 44946, source 50 chars,"
                + " shown 0 chars, from kept rendering"));
        assertTrue(out, out.contains("[Text] blank row: system note 44949, source 292 chars,"
                + " shown 0 chars, from render failed"));
        // The project overview's debug timings (#389), as they were logged
        assertTrue(out, out.contains("Project overview: body read, 1790 ms after opening"));
        assertTrue(out, out.contains("Project overview: 25 commits read in 3 ms, 1312 author"
                + " links kept, 1795 ms after opening"));
    }

    @Test
    public void sameValueSamePlaceholder() {
        String out = redactor().redact(log()).text;
        int first = out.indexOf("server1.example.com");
        assertTrue(out, first >= 0);
        assertFalse(out, out.contains("server2.example.com"));
        assertTrue(out, out.contains("/api/v4/projects/name1%2Fname2"));
        assertTrue(out, out.contains("/name1/name2/-/issues/12"));
    }

    @Test
    public void listsWhatWasReplaced() {
        LogRedactor.Result result = redactor().redact(log());
        assertEquals("server1.example.com", result.replacements.get(SERVER));
        assertEquals("user1", result.replacements.get(USER));
    }

    @Test
    public void accountWithoutDisplayNameIsAUser() {
        LogRedactor.Result result = new LogRedactor()
                .addAccount("plain-user", "plain-user")
                .redact("Checking to-dos failed for plain-user");
        assertTrue(result.text, result.text.endsWith("failed for user1"));
        assertEquals("user1", result.replacements.get("plain-user"));
    }

    @Test
    public void commonBranchesAndGitLabWordsStay() {
        String out = new LogRedactor().redact("GET https://gitlab.com/api/v4/projects/5/"
                + "starrers?ref=main and /projects/5/issues/1/resource_milestone_events").text;
        assertTrue(out, out.contains("/starrers?ref=main"));
        assertTrue(out, out.contains("/resource_milestone_events"));
    }

    @Test
    public void javaNamesAreNotHosts() {
        String out = new LogRedactor().redact("failed: java.net.UnknownHostException at"
                + " com.gl4a.worker.NotificationsWorker").text;
        assertTrue(out, out.contains("java.net.UnknownHostException"));
        assertTrue(out, out.contains("com.gl4a.worker.NotificationsWorker"));
    }

    @Test
    public void unknownHostsInTextAreReplaced() {
        String out = new LogRedactor().redact("connecting to other.company.com now").text;
        assertFalse(out, out.contains("other.company.com"));
    }

    @Test
    public void newLogLinesStayReadable() {
        String out = redactor().redact(log()).text;
        // GitLab's own words and the app's stay; the server and the account don't
        assertTrue(out, out.contains("Mentioned: GraphQL failed ([Unable to resolve host"
                + " \"server1.example.com\""));
        assertTrue(out, out.contains("Request timed out. Please try a less complex query"));
        assertTrue(out, out.contains("Argument 'type' on Field 'todos' has an invalid value"
                + " ([ISSUE, WORKITEM])"));
        assertTrue(out, out.contains("[API] Work items: GitLab has no features; asked again"
                + " with widgets"));
        assertTrue(out, out.contains("[Gl4a] CI status: asked again with detailedStatus"
                + " { icon text label group }"));
        assertTrue(out, out.contains("[Gl4a] CI list statuses: refused, remembered for the"
                + " account"));
        assertTrue(out, out.contains("HTTP 502 from https://server1.example.com/api/graphql"
                + " for user1"));
    }
}
