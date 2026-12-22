package com.gl4a.utils;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Custom headers' checks and text form (#381). Plain JUnit. */
public class CustomHeadersTest {
    private static final String CF = "CF-Access-Client-Id: abc123.access\n"
            + "CF-Access-Client-Secret: s3cr3t-value";

    @Test
    public void parse__namesAndValues_trimmedInOrder() {
        CustomHeaders.Parsed parsed = CustomHeaders.parse(
                "  CF-Access-Client-Id :  abc123.access  \n\n\nCF-Access-Client-Secret:s3cr3t-value\n");
        assertTrue(parsed.ok());
        assertEquals(Arrays.asList("CF-Access-Client-Id", "CF-Access-Client-Secret"),
                parsed.headers.names());
        assertEquals(Arrays.asList("abc123.access", "s3cr3t-value"), parsed.headers.values());
        assertEquals(CF, parsed.headers.toText());
    }

    @Test
    public void parse__blankOrNull_noHeaders() {
        assertSame(CustomHeaders.EMPTY, CustomHeaders.parse(null).headers);
        assertSame(CustomHeaders.EMPTY, CustomHeaders.parse("  \n \n").headers);
        assertTrue(CustomHeaders.EMPTY.isEmpty());
    }

    @Test
    public void parse__valueMayHoldColonsAndSpaces() {
        CustomHeaders.Parsed parsed = CustomHeaders.parse("Proxy-Authorization: Bearer a:b c");
        assertTrue(parsed.ok());
        assertEquals("Bearer a:b c", parsed.headers.asMap().get("Proxy-Authorization"));
    }

    @Test
    public void parse__refusedNames_caseInsensitive() {
        for (String name : new String[] { "Host", "authorization", "PRIVATE-TOKEN",
                "Private-Token", "Job-Token", "Cookie", "Content-Length", "Content-Type",
                "Transfer-Encoding", "Connection", "Accept", "Accept-Encoding", "Range",
                "Cache-Control", "User-Agent", "If-None-Match", "if-modified-since", "TE",
                "Upgrade", "Expect", "Sudo", "SUDO", "X-HTTP-Method-Override",
                "x-http-method-override" }) {
            CustomHeaders.Parsed parsed = CustomHeaders.parse("X-Ok: 1\n" + name + ": v");
            assertFalse(name, parsed.ok());
            assertEquals(name, CustomHeaders.Problem.REFUSED_NAME, parsed.problem);
            assertEquals(2, parsed.line);
            assertEquals(name, parsed.name);
        }
        // glab's Identity-Aware Proxy example: allowed
        assertTrue(CustomHeaders.parse("Proxy-Authorization: Bearer x").ok());
    }

    @Test
    public void parse__lineBreaksCanNeverBeInjected() {
        // A CR alone, or CRLF, is a line break: the second part is its own line, checked
        CustomHeaders.Parsed cr = CustomHeaders.parse("X-A: v\rHost: evil.example");
        assertEquals(CustomHeaders.Problem.REFUSED_NAME, cr.problem);
        CustomHeaders.Parsed crlf = CustomHeaders.parse("X-A: v\r\nAuthorization: x");
        assertEquals(CustomHeaders.Problem.REFUSED_NAME, crlf.problem);
        // A line break after the value's text is a line without a colon
        assertEquals(CustomHeaders.Problem.NO_COLON,
                CustomHeaders.parse("X-A: v\r\nfoo").problem);
        // Other control characters and non-ASCII are refused in values
        assertEquals(CustomHeaders.Problem.BAD_VALUE,
                CustomHeaders.parse("X-A: v\u0000x").problem);
        assertEquals(CustomHeaders.Problem.BAD_VALUE,
                CustomHeaders.parse("X-A: v\u000bx").problem);
        assertEquals(CustomHeaders.Problem.BAD_VALUE,
                CustomHeaders.parse("X-A: café").problem);
        // A tab inside is fine, as in HTTP
        assertTrue(CustomHeaders.parse("X-A: a\tb").ok());
    }

    @Test
    public void parse__badNames() {
        for (String line : new String[] { ": v", "X A: v", "X(A): v", "Xé: v",
                "X/A: v", ":authority: v" }) {
            CustomHeaders.Parsed parsed = CustomHeaders.parse(line);
            assertFalse(line, parsed.ok());
            assertEquals(line, CustomHeaders.Problem.BAD_NAME, parsed.problem);
        }
        assertEquals(CustomHeaders.Problem.NO_COLON, CustomHeaders.parse("X-A v").problem);
    }

    @Test
    public void parse__duplicateEmptyTooLongTooMany() {
        assertEquals(CustomHeaders.Problem.DUPLICATE_NAME,
                CustomHeaders.parse("X-A: 1\nx-a: 2").problem);
        assertEquals(CustomHeaders.Problem.EMPTY_VALUE, CustomHeaders.parse("X-A:  ").problem);
        StringBuilder longValue = new StringBuilder("X-A: ");
        for (int i = 0; i <= CustomHeaders.MAX_VALUE_LENGTH; i++) longValue.append('v');
        assertEquals(CustomHeaders.Problem.VALUE_TOO_LONG,
                CustomHeaders.parse(longValue.toString()).problem);
        StringBuilder many = new StringBuilder();
        for (int i = 0; i <= CustomHeaders.MAX_HEADERS; i++) many.append("X-").append(i).append(": v\n");
        CustomHeaders.Parsed tooMany = CustomHeaders.parse(many.toString());
        assertEquals(CustomHeaders.Problem.TOO_MANY, tooMany.problem);
        assertEquals(CustomHeaders.MAX_HEADERS + 1, tooMany.line);
    }

    @Test
    public void stored__roundTrip_andUncheckedTextGivesNone() {
        CustomHeaders headers = CustomHeaders.parse(CF).headers;
        assertEquals(headers, CustomHeaders.fromStored(headers.toText()));
        assertSame(CustomHeaders.EMPTY, CustomHeaders.fromStored(null));
        // Text that no longer passes (edited by hand, an older rule): nothing is sent
        assertSame(CustomHeaders.EMPTY, CustomHeaders.fromStored("Host: evil.example"));
    }

    @Test
    public void toString__neverTheValues() {
        String text = CustomHeaders.parse(CF).headers.toString();
        assertTrue(text.contains("CF-Access-Client-Id"));
        assertFalse(text.contains("abc123"));
        assertFalse(text.contains("s3cr3t"));
    }

    @Test
    public void parsedProblem_noHeaders() {
        CustomHeaders.Parsed parsed = CustomHeaders.parse("nonsense");
        assertNull(parsed.headers);
        assertFalse(parsed.ok());
        assertEquals(1, parsed.line);
    }
}
