package com.gl4a.utils;

import org.junit.Test;

import okhttp3.Request;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * What a download sends (#381): with the token exactly as before; a download that never had
 * the token goes, for an account with custom headers, with those only, never the token.
 * Plain JUnit.
 */
public class DownloadSendingTest {
    private static final String SERVER = "https://gitlab.example.com";
    private static final CustomHeaders CF = CustomHeaders.parse(
            "CF-Access-Client-Id: abc123.access\nCF-Access-Client-Secret: s3cr3t-value").headers;

    @Test
    public void decision() {
        // As before: with the token on the server, nothing elsewhere or without it
        assertEquals(DownloadAddress.Sending.TOKEN_AND_HEADERS,
                DownloadAddress.sendingFor(true, true, false));
        assertEquals(DownloadAddress.Sending.NOTHING,
                DownloadAddress.sendingFor(true, false, false));
        assertEquals(DownloadAddress.Sending.NOTHING,
                DownloadAddress.sendingFor(false, true, false));
        assertEquals(DownloadAddress.Sending.NOTHING,
                DownloadAddress.sendingFor(false, false, false));
        // With custom headers: the token where it went before, the headers only where not
        assertEquals(DownloadAddress.Sending.TOKEN_AND_HEADERS,
                DownloadAddress.sendingFor(true, true, true));
        assertEquals(DownloadAddress.Sending.HEADERS_ONLY,
                DownloadAddress.sendingFor(false, true, true));
        // Never to another site
        assertEquals(DownloadAddress.Sending.NOTHING,
                DownloadAddress.sendingFor(false, false, true));
        assertEquals(DownloadAddress.Sending.NOTHING,
                DownloadAddress.sendingFor(true, false, true));
    }

    @Test
    public void headersOnly_neverTheToken() {
        // As DownloadAddress.resolve grants a download that never had the token
        Request request = AccountAuth.grant(new Request.Builder()
                        .url(SERVER + "/-/snippets/1/raw/main/a.txt"), SERVER, null,
                "personal_access_token", CF).build();
        Request hop = TokenScope.forHop(request);
        assertEquals("abc123.access", hop.header("CF-Access-Client-Id"));
        assertEquals("s3cr3t-value", hop.header("CF-Access-Client-Secret"));
        assertNull(hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
    }
}
