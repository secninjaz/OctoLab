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
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A sign-in refused by a proxy in front of the server, not by GitLab (#381): told apart by
 * the answer not being GitLab's JSON. GitLab's own 401 and 403 stay as they were. Plain JUnit.
 */
public class ProxyRefusalTest {
    private static final Request REQUEST =
            new Request.Builder().url("https://git.example.org/api/v4/user").build();

    private final List<ServerSocket> mSockets = new ArrayList<>();

    @After
    public void closeServers() throws IOException {
        for (ServerSocket socket : mSockets) socket.close();
    }

    private static Response answer(int code, String contentType, Response prior) {
        Response.Builder b = new Response.Builder().request(REQUEST).protocol(Protocol.HTTP_1_1)
                .code(code).message("x").priorResponse(prior);
        if (contentType != null) b.header("Content-Type", contentType);
        if (code >= 300 && code < 400) b.header("Location", "https://login.example.net/");
        return b.build();
    }

    @Test
    public void gitLabsOwnRefusals_notAProxy() {
        assertFalse(ProxyRefusal.isFromProxy(answer(401, "application/json", null)));
        assertFalse(ProxyRefusal.isFromProxy(answer(403, "application/json; charset=utf-8",
                null)));
        assertFalse(ProxyRefusal.isFromProxy(answer(200, "application/json", null)));
        // Other errors keep their own messages
        assertFalse(ProxyRefusal.isFromProxy(answer(500, "text/html", null)));
        assertFalse(ProxyRefusal.isFromProxy(answer(404, "text/html", null)));
    }

    @Test
    public void proxysPages_aProxy() {
        assertTrue(ProxyRefusal.isFromProxy(answer(403, "text/html", null)));
        assertTrue(ProxyRefusal.isFromProxy(answer(401, null, null)));
        // Sent on to a login page: not followed, or followed to an HTML page
        assertTrue(ProxyRefusal.isFromProxy(answer(302, "text/html", null)));
        assertTrue(ProxyRefusal.isFromProxy(
                answer(200, "text/html", answer(302, null, null))));
    }

    @Test
    public void throughOkHttp_proxy403Html_isAProxyRefusal() throws Exception {
        int port = serve("HTTP/1.1 403 Forbidden\r\nContent-Type: text/html\r\n"
                + "Content-Length: 9\r\nConnection: close\r\n\r\nForbidden");
        try (Response ignored = client().newCall(new Request.Builder()
                .url("http://127.0.0.1:" + port + "/api/v4/user").build()).execute()) {
            fail("A proxy's refusal should be reported as such");
        } catch (ProxyRefusal e) {
            assertEquals(403, e.getStatus());
        }
    }

    @Test
    public void throughOkHttp_redirectFollowedTo200Html_isAProxyRefusal() throws Exception {
        // The proxy sends the API request on to its login page, a 200 HTML page
        int login = serve("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n"
                + "Content-Length: 13\r\nConnection: close\r\n\r\n<html></html>");
        int api = serve("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + login
                + "/cdn-cgi/access/login\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
        try (Response ignored = client().newCall(new Request.Builder()
                .url("http://127.0.0.1:" + api + "/api/v4/user").build()).execute()) {
            fail("A redirect to a proxy's login page should be reported as a proxy refusal");
        } catch (ProxyRefusal e) {
            assertEquals(200, e.getStatus());
        }
    }

    @Test
    public void throughOkHttp_gitLab401Json_unchanged() throws Exception {
        String body = "{\"message\":\"401 Unauthorized\"}";
        int port = serve("HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\n"
                + "Content-Length: " + body.length() + "\r\nConnection: close\r\n\r\n" + body);
        try (Response response = client().newCall(new Request.Builder()
                .url("http://127.0.0.1:" + port + "/api/v4/user").build()).execute()) {
            assertEquals(401, response.code());
            assertEquals(body, response.body().string());
        }
    }

    private static OkHttpClient client() {
        return new OkHttpClient.Builder().addInterceptor(ProxyRefusal.SIGN_IN_CHECK).build();
    }

    /** A one-thread HTTP server on 127.0.0.1 giving {@code answer} to every request. */
    private int serve(String answer) throws IOException {
        ServerSocket socket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        mSockets.add(socket);
        Thread thread = new Thread(() -> {
            while (!socket.isClosed()) {
                try (Socket s = socket.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(
                            s.getInputStream(), StandardCharsets.ISO_8859_1));
                    String line;
                    while ((line = in.readLine()) != null && !line.isEmpty()) {
                        // Headers read and dropped
                    }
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
