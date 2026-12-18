package com.gl4a.utils;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Where a download or played video really comes from, followed hop by hop as the account
 * (#378). Plain JUnit, with a fake server in an OkHttp client.
 */
public class DownloadAddressTest {
    private static final String SERVER = "https://gitlab.example.com";
    private static final String FILE = SERVER + "/api/v4/projects/1/packages/generic/app/1/a.apk";
    private static final String STORE = "https://store.example/bucket/a.apk?X-Amz-Signature=s";

    /** Answers by address: a Location to send on to, else the file; records each request. */
    private static final class Server {
        final List<Request> sent = new ArrayList<>();
        final java.util.Map<String, String> redirects = new java.util.HashMap<>();
        int failuresLeft;

        DownloadAddress.HopClient client() {
            OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
                Request request = chain.request();
                sent.add(request);
                if (failuresLeft > 0) {
                    failuresLeft--;
                    throw new IOException("no answer");
                }
                Response.Builder rb = new Response.Builder().request(request)
                        .protocol(Protocol.HTTP_1_1).message("");
                String location = redirects.get(request.url().toString());
                if (location != null) {
                    return rb.code(302).header("Location", location)
                            .body(ResponseBody.create("", null)).build();
                }
                return rb.code(200).body(ResponseBody.create(new byte[1024], null)).build();
            }).build();
            return client::newCall;
        }
    }

    private static final DownloadAddress.Grant GRANT = builder ->
            TokenScope.grant(builder, SERVER, "PRIVATE-TOKEN", "glpat-x");

    @Test
    public void onTheServer_oneGetPerHop_withTheGrant() throws IOException {
        Server server = new Server();
        DownloadAddress.Resolved resolved =
                DownloadAddress.resolve(FILE, SERVER, GRANT, server.client());
        assertEquals(FILE, resolved.url);
        assertTrue(resolved.onServer);
        assertEquals(1, server.sent.size());
        // A GET, as the download will be: a file store's address signed for a HEAD can't be
        // downloaded
        assertEquals("GET", server.sent.get(0).method());
        assertTrue(server.sent.get(0).tag(TokenScope.Grant.class) != null);
    }

    @Test
    public void sentToAFileStore_itsAddress_withoutTheToken_notAsked() throws IOException {
        Server server = new Server();
        server.redirects.put(FILE, STORE);
        DownloadAddress.Resolved resolved =
                DownloadAddress.resolve(FILE, SERVER, GRANT, server.client());
        assertEquals(STORE, resolved.url);
        assertFalse(resolved.onServer);
        // The store itself isn't asked: the download manager asks it
        assertEquals(1, server.sent.size());
    }

    @Test
    public void sentOnWithinTheServer_followed() throws IOException {
        Server server = new Server();
        String web = SERVER + "/group/project/-/package_files/1/download";
        server.redirects.put(web, FILE);
        DownloadAddress.Resolved resolved =
                DownloadAddress.resolve(web, SERVER, GRANT, server.client());
        assertEquals(FILE, resolved.url);
        assertTrue(resolved.onServer);
        assertEquals(2, server.sent.size());
    }

    @Test
    public void noAnswer_askedOnceMore() throws IOException {
        Server server = new Server();
        server.failuresLeft = 1;
        DownloadAddress.Resolved resolved =
                DownloadAddress.resolve(FILE, SERVER, GRANT, server.client());
        assertTrue(resolved.onServer);
        assertEquals(2, server.sent.size());
    }

    @Test
    public void noAnswerTwice_fails_neverWithoutTheToken() {
        Server server = new Server();
        server.failuresLeft = 2;
        try {
            DownloadAddress.resolve(FILE, SERVER, GRANT, server.client());
            fail();
        } catch (IOException expected) {
            // the download or playback shows it failed
        }
        assertEquals(2, server.sent.size());
    }

    @Test
    public void tooManyRedirectsOnTheServer_fails() {
        Server server = new Server();
        for (int i = 0; i < 10; i++) {
            server.redirects.put(SERVER + "/r" + i, SERVER + "/r" + (i + 1));
        }
        try {
            DownloadAddress.resolve(SERVER + "/r0", SERVER, GRANT, server.client());
            fail();
        } catch (IOException expected) {
            // not handed over without the token
        }
    }

    @Test
    public void offTheServer_notAsked() throws IOException {
        Server server = new Server();
        DownloadAddress.Resolved resolved =
                DownloadAddress.resolve(STORE, SERVER, GRANT, server.client());
        assertFalse(resolved.onServer);
        assertEquals(0, server.sent.size());
    }
}
