package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/**
 * Which custom headers a sign-in shows, keeps and sends for which server (#381): only for
 * exactly the server shown when they were set, back when the field shows it again, never for
 * another one. Plain JUnit; the field's text goes through InstanceUrls.typed, as the sign-in
 * dialog's enteredInstanceUrl() does.
 */
public class SignInHeadersTest {
    private static final String OWN = "https://git.example.org";
    private static final String OTHER = "https://other.example.net";
    private static final CustomHeaders CF = CustomHeaders.parse(
            "CF-Access-Client-Id: abc123.access\nCF-Access-Client-Secret: s3cr3t-value").headers;
    private static final CustomHeaders EDITED = CustomHeaders.parse("X-Proxy: edited").headers;

    /** What the dialog shows, keeps as pending and sends while the field holds {@code text}. */
    private static CustomHeaders forField(SignInHeaders headers, String text) {
        return headers.forServer(InstanceUrls.typed(text));
    }

    @Test
    public void sameServer_theHeaders() {
        SignInHeaders headers = SignInHeaders.boundTo(OWN, CF);
        assertEquals(CF, headers.forServer(OWN));
        assertEquals(CF, forField(headers, "https://git.example.org"));
        // The same normalised address, as the dialog takes it
        assertEquals(CF, forField(headers, "git.example.org"));
        assertEquals(CF, forField(headers, "https://git.example.org/"));
    }

    @Test
    public void changedAwayThenBack_restored() {
        // Filled in from the active account, or saved unchanged on its server
        SignInHeaders prefill = SignInHeaders.boundTo(OWN, CF);
        SignInHeaders savedUnchanged = SignInHeaders.boundTo(OWN, prefill.forServer(OWN));
        for (SignInHeaders headers : new SignInHeaders[] { prefill, savedUnchanged }) {
            // The field deleted: none (an empty field is gitlab.com)
            assertSame(CustomHeaders.EMPTY, forField(headers, ""));
            // The same server typed again: back
            assertEquals(CF, forField(headers, "https://git.example.org"));
        }
    }

    @Test
    public void partlyTypedInBetween_none() {
        SignInHeaders headers = SignInHeaders.boundTo(OWN, CF);
        for (String partial : new String[] { "h", "https://", "https://git", "git.example",
                "https://git.example.or", "git.example.o" }) {
            assertSame(partial, CustomHeaders.EMPTY, forField(headers, partial));
        }
        assertEquals(CF, forField(headers, "https://git.example.org"));
    }

    @Test
    public void otherOrLookAlikeServer_none() {
        SignInHeaders headers = SignInHeaders.boundTo(OWN, CF);
        assertSame(CustomHeaders.EMPTY, headers.forServer(OTHER));
        assertSame(CustomHeaders.EMPTY, forField(headers, "https://git.example.org.evil.example"));
        assertSame(CustomHeaders.EMPTY, forField(headers, "http://git.example.org"));
        assertSame(CustomHeaders.EMPTY, forField(headers, "https://git.example.org:8443"));
        assertSame(CustomHeaders.EMPTY, forField(headers, "https://git.example.org/gitlab"));
        assertSame(CustomHeaders.EMPTY, forField(headers, "https://evilgit.example.org"));
        assertSame(CustomHeaders.EMPTY, headers.forServer(null));
    }

    @Test
    public void setOnA_thenEditedOnB_boundToB_andADropped() {
        SignInHeaders onA = SignInHeaders.boundTo(OWN, CF);
        // The field changed to B, where the editor saves new headers
        SignInHeaders onB = SignInHeaders.boundTo(OTHER, EDITED);
        assertEquals(EDITED, onB.forServer(OTHER));
        // A's are gone: back on A there are none
        assertSame(CustomHeaders.EMPTY, onB.forServer(OWN));
        // And A's never showed on B
        assertSame(CustomHeaders.EMPTY, onA.forServer(OTHER));
    }

    @Test
    public void gitLabCom_andNothingSet_none() {
        assertSame(CustomHeaders.EMPTY,
                SignInHeaders.boundTo("https://gitlab.com", CF).forServer("https://gitlab.com"));
        assertSame(SignInHeaders.NONE, SignInHeaders.boundTo(OWN, CustomHeaders.EMPTY));
        assertSame(SignInHeaders.NONE, SignInHeaders.boundTo(null, CF));
        assertSame(CustomHeaders.EMPTY, SignInHeaders.NONE.forServer(OWN));
    }
}
