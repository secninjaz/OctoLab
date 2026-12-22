package com.gl4a.utils;

import org.junit.After;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * An account's custom headers (#381) go exactly where its token
 * goes: on every hop to its own server, never to another server, never on a redirect off it,
 * and never into the shared debug log. Plain JUnit.
 */
public class CustomHeadersScopeTest {
    private static final String SERVER = "https://gitlab.example.com";
    private static final CustomHeaders CF = CustomHeaders.parse(
            "CF-Access-Client-Id: abc123.access\nCF-Access-Client-Secret: s3cr3t-value").headers;

    private final List<ServerSocket> mSockets = new ArrayList<>();

    @After
    public void closeServers() throws IOException {
        for (ServerSocket socket : mSockets) socket.close();
    }

    private static Request granted(String url, String server, CustomHeaders custom) {
        return TokenScope.grant(new Request.Builder().url(url), server, "PRIVATE-TOKEN",
                "glpat-x", custom).build();
    }

    @Test
    public void ownServer_everyHeaderWithTheToken() {
        Request request = granted(SERVER + "/api/v4/user", SERVER, CF);
        // Not on the request itself: only added per hop
        assertNull(request.header("CF-Access-Client-Id"));
        Request hop = TokenScope.forHop(request);
        assertEquals("glpat-x", hop.header("PRIVATE-TOKEN"));
        assertEquals("abc123.access", hop.header("CF-Access-Client-Id"));
        assertEquals("s3cr3t-value", hop.header("CF-Access-Client-Secret"));
    }

    @Test
    public void ownServer_withoutAToken_stillTheHeaders() {
        // The OAuth code exchange and revoke: no token header, only the proxy's
        Request request = TokenScope.grant(new Request.Builder().url(SERVER + "/oauth/token"),
                SERVER, null, null, CF).build();
        Request hop = TokenScope.forHop(request);
        assertEquals("abc123.access", hop.header("CF-Access-Client-Id"));
        assertNull(hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
    }

    @Test
    public void otherServer_none() {
        for (String url : new String[] { "https://other.example.com/api/v4/user",
                "https://gitlab.example.com.evil.example/x", "http://gitlab.example.com/x",
                "https://gitlab.example.com:8443/x", "https://s3.amazonaws.com/b/f" }) {
            Request hop = TokenScope.forHop(granted(url, SERVER, CF));
            assertNull(url, hop.header("CF-Access-Client-Id"));
            assertNull(url, hop.header("CF-Access-Client-Secret"));
            assertNull(url, hop.header("PRIVATE-TOKEN"));
        }
        // A server under a path: not the rest of its host
        Request hop = TokenScope.forHop(granted("https://example.org/minio/f",
                "https://example.org/gitlab", CF));
        assertNull(hop.header("CF-Access-Client-Id"));
    }

    @Test
    public void lookAlikeHost_none() {
        Request hop = TokenScope.forHop(granted(
                "https://gitlab.example.com.evil.example/api/v4/user", SERVER, CF));
        assertNull(hop.header("CF-Access-Client-Id"));
        assertNull(hop.header("CF-Access-Client-Secret"));
        hop = TokenScope.forHop(granted("https://evilgitlab.example.com/api/v4/user", SERVER,
                CF));
        assertNull(hop.header("CF-Access-Client-Secret"));
    }

    @Test
    public void httpsToHttpDowngrade_none() {
        // The account's server is https: its plain-http address is never given them
        Request hop = TokenScope.forHop(granted("http://gitlab.example.com/api/v4/user",
                SERVER, CF));
        assertNull(hop.header("CF-Access-Client-Id"));
        assertNull(hop.header("CF-Access-Client-Secret"));
        // Also when a redirect on the server sends to it
        Request redirected = TokenScope.forHop(granted(SERVER + "/api/v4/user", SERVER, CF))
                .newBuilder().url("http://gitlab.example.com/api/v4/user").build();
        assertNull(TokenScope.forHop(redirected).header("CF-Access-Client-Secret"));
    }

    @Test
    public void otherPort_none() {
        Request hop = TokenScope.forHop(granted("https://gitlab.example.com:8443/api/v4/user",
                SERVER, CF));
        assertNull(hop.header("CF-Access-Client-Id"));
        assertNull(hop.header("CF-Access-Client-Secret"));
        // The usual port written out is the same server
        hop = TokenScope.forHop(granted("https://gitlab.example.com:443/api/v4/user", SERVER,
                CF));
        assertEquals("s3cr3t-value", hop.header("CF-Access-Client-Secret"));
    }

    @Test
    public void redirectOffServer_takenOff() {
        Request request = granted(SERVER + "/-/project/290/uploads/abc/file.png", SERVER, CF);
        // OkHttp starts a redirect's hop from the previous hop's headers, with the same tags
        Request firstHop = TokenScope.forHop(request);
        Request redirected = firstHop.newBuilder()
                .url(HttpUrl.get("https://files.example.net/bucket/file.png"))
                .build();
        assertEquals("s3cr3t-value", redirected.header("CF-Access-Client-Secret"));
        Request hop = TokenScope.forHop(redirected);
        assertNull(hop.header("CF-Access-Client-Id"));
        assertNull(hop.header("CF-Access-Client-Secret"));
        assertNull(hop.header("PRIVATE-TOKEN"));
    }

    @Test
    public void accountWithoutHeaders_requestsUnchanged() {
        String url = SERVER + "/api/v4/projects/290";
        Request before = TokenScope.grant(new Request.Builder().url(url), SERVER,
                "PRIVATE-TOKEN", "glpat-x").build();
        Request after = TokenScope.grant(new Request.Builder().url(url), SERVER,
                "PRIVATE-TOKEN", "glpat-x", CustomHeaders.EMPTY).build();
        Request afterNull = TokenScope.grant(new Request.Builder().url(url), SERVER,
                "PRIVATE-TOKEN", "glpat-x", null).build();
        assertEquals(TokenScope.forHop(before).headers(), TokenScope.forHop(after).headers());
        assertEquals(TokenScope.forHop(before).headers(),
                TokenScope.forHop(afterNull).headers());
        // No token and no headers: no grant at all, as before
        assertNull(TokenScope.grant(new Request.Builder().url(url), SERVER, "PRIVATE-TOKEN",
                null, CustomHeaders.EMPTY).build().tag(TokenScope.Grant.class));
        assertNull(TokenScope.grant(new Request.Builder().url(url), SERVER, null, null, null)
                .build().tag(TokenScope.Grant.class));
    }

    @Test
    public void realRedirect_ownServerGetsThem_otherServerNone() throws Exception {
        // Two servers: "127.0.0.1" (the account's) sends on to "localhost" (another host)
        List<String> otherSeen = Collections.synchronizedList(new ArrayList<>());
        int other = serve(otherSeen, null);
        List<String> ownSeen = Collections.synchronizedList(new ArrayList<>());
        int own = serve(ownSeen, "http://localhost:" + other + "/bucket/file.png");
        String server = "http://127.0.0.1:" + own;
        OkHttpClient client = new OkHttpClient.Builder()
                .addNetworkInterceptor(TokenScope.PER_HOP)
                .build();
        try (Response response = client.newCall(
                granted(server + "/-/project/1/uploads/a/file.png", server, CF)).execute()) {
            assertEquals(200, response.code());
        }
        String ownHeaders = String.join("\n", ownSeen).toLowerCase(Locale.ROOT);
        String otherHeaders = String.join("\n", otherSeen).toLowerCase(Locale.ROOT);
        assertTrue(ownHeaders.contains("cf-access-client-id: abc123.access"));
        assertTrue(ownHeaders.contains("cf-access-client-secret: s3cr3t-value"));
        assertTrue(ownHeaders.contains("private-token: glpat-x"));
        assertFalse(otherSeen.isEmpty());
        assertFalse(otherHeaders.contains("cf-access"));
        assertFalse(otherHeaders.contains("s3cr3t"));
        assertFalse(otherHeaders.contains("private-token"));
    }

    @Test
    public void sharedLog_valuesRedacted() {
        // Never logged; a value that got into the log anyway is replaced, like a token
        LogRedactor redactor = new LogRedactor();
        for (String value : CF.values()) redactor.addSecret(value);
        String log = "12:00 GET /api/v4/user 200 CF-Access-Client-Secret: s3cr3t-value"
                + " id abc123.access";
        String text = redactor.redact(log).text;
        assertFalse(text.contains("s3cr3t-value"));
        assertFalse(text.contains("abc123.access"));
        // A header list written to the log by mistake shows names only
        assertFalse(String.valueOf(CF).contains("s3cr3t"));
    }

    /**
     * A one-thread HTTP server on 127.0.0.1 that records each request's header lines and
     * answers with a redirect to {@code redirectTo}, or 200 when null. Returns its port.
     */
    private int serve(List<String> seen, String redirectTo) throws IOException {
        ServerSocket socket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        mSockets.add(socket);
        Thread thread = new Thread(() -> {
            while (!socket.isClosed()) {
                try (Socket s = socket.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(
                            s.getInputStream(), StandardCharsets.ISO_8859_1));
                    String line;
                    while ((line = in.readLine()) != null && !line.isEmpty()) seen.add(line);
                    String answer = redirectTo != null
                            ? "HTTP/1.1 302 Found\r\nLocation: " + redirectTo
                            + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            : "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n"
                            + "Connection: close\r\n\r\nok";
                    OutputStream out = s.getOutputStream();
                    out.write(answer.getBytes(StandardCharsets.ISO_8859_1));
                    out.flush();
                } catch (IOException e) {
                    // Closed at the end of the test
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
        return socket.getLocalPort();
    }
}
