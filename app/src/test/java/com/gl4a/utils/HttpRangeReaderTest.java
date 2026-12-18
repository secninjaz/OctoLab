package com.gl4a.utils;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A video's parts read with range requests through the app's client, for its thumbnail
 * (#378): the same requests the system's reader made, and no more. Plain JUnit, with a fake
 * server in an OkHttp client (no network).
 */
public class HttpRangeReaderTest {
    private static final String VIDEO =
            "https://gitlab.example.com/-/project/290/uploads/0123456789abcdef/clip.mp4";
    private static final String STORE = "https://store.example/bucket/clip.mp4?sig=x";
    private static final int BLOCK = HttpRangeReader.BLOCK_SIZE;

    /** A server answering ranges of {@code mFile}, recording each request. */
    private static class FakeServer implements Interceptor {
        final List<Request> sent = new ArrayList<>();
        final byte[] file;
        boolean ranges = true;
        // Where the first request ends up (a redirect), null: where it was sent
        String redirectTo;
        int failWith;
        // At most this much per answer (a server sending parts of a limited size); 0: all
        int cap;
        String badContentRange;
        TrackedBody lastBody;

        FakeServer(int size) {
            file = new byte[size];
            for (int i = 0; i < size; i++) file[i] = (byte) (i * 31 + 7);
        }

        OkHttpClient client() {
            return new OkHttpClient.Builder().addInterceptor(this).build();
        }

        @Override
        public Response intercept(Chain chain) {
            Request request = chain.request();
            sent.add(request);
            Request answered = request;
            if (redirectTo != null && sent.size() == 1) {
                answered = request.newBuilder().url(redirectTo).build();
            }
            Response.Builder rb = new Response.Builder().request(answered)
                    .protocol(Protocol.HTTP_1_1).message("");
            if (failWith != 0) {
                return rb.code(failWith).body(ResponseBody.create("no", null)).build();
            }
            String range = request.header("Range");
            if (!ranges || range == null) {
                return rb.code(200).body(ResponseBody.create(file,
                        MediaType.get("video/mp4"))).build();
            }
            long from = Long.parseLong(range.substring("bytes=".length(), range.length() - 1));
            if (from >= file.length) {
                return rb.code(416).header("Content-Range", "bytes */" + file.length)
                        .body(ResponseBody.create("", null)).build();
            }
            int end = cap > 0 ? (int) Math.min(file.length, from + cap) : file.length;
            byte[] part = Arrays.copyOfRange(file, (int) from, end);
            String contentRange = badContentRange != null ? badContentRange
                    : "bytes " + from + "-" + (end - 1) + "/" + file.length;
            lastBody = new TrackedBody(part);
            return rb.code(206).header("Content-Range", contentRange).body(lastBody).build();
        }
    }

    /** A part's body that tells whether it was closed. */
    private static final class TrackedBody extends ResponseBody {
        private final okio.Buffer mBuffer = new okio.Buffer();
        private final long mLength;
        boolean closed;

        TrackedBody(byte[] bytes) {
            mBuffer.write(bytes);
            mLength = bytes.length;
        }

        @Override
        public MediaType contentType() {
            return MediaType.get("video/mp4");
        }

        @Override
        public long contentLength() {
            return mLength;
        }

        @Override
        public okio.BufferedSource source() {
            return okio.Okio.buffer(new okio.ForwardingSource(mBuffer) {
                @Override
                public void close() throws IOException {
                    closed = true;
                    super.close();
                }
            });
        }

        @Override
        public void close() {
            closed = true;
            super.close();
        }
    }

    private static byte[] read(HttpRangeReader reader, long position, int size)
            throws IOException {
        byte[] buffer = new byte[size];
        int n = reader.readAt(position, buffer, 0, size);
        return n < 0 ? null : Arrays.copyOf(buffer, n);
    }

    private static byte[] slice(FakeServer server, long from, int size) {
        return Arrays.copyOfRange(server.file, (int) from, (int) from + size);
    }

    @Test
    public void size_thenReadingOn_oneOpenEndedRequest() throws IOException {
        FakeServer server = new FakeServer(5 * BLOCK + 123);
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        assertEquals(5 * BLOCK + 123, reader.getSize());
        // Small reads going forward, across blocks, as the system's reader makes them
        for (long at = 0; at < 3 * BLOCK; at += 4000) {
            assertArrayEquals(slice(server, at, 4000), read(reader, at, 4000));
        }
        assertEquals(1, server.sent.size());
        assertEquals("bytes=0-", server.sent.get(0).header("Range"));
        // Never kept on the phone's storage
        assertTrue(server.sent.get(0).cacheControl().noStore());
    }

    @Test
    public void readAgain_fromMemory_noRequest() throws IOException {
        FakeServer server = new FakeServer(4 * BLOCK);
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        read(reader, 0, 100);
        read(reader, 2 * BLOCK, 100);
        assertArrayEquals(slice(server, 10, 50), read(reader, 10, 50));
        assertArrayEquals(slice(server, BLOCK + 5, 50), read(reader, BLOCK + 5, 50));
        assertEquals(1, server.sent.size());
    }

    @Test
    public void jumpToTheEnd_andBack_oneRequestEach() throws IOException {
        // An MP4 with its index at the end: the start, the index, then the first frame
        int size = 40 * BLOCK;
        FakeServer server = new FakeServer(size);
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        assertArrayEquals(slice(server, 0, 32), read(reader, 0, 32));
        long index = size - 3000;
        assertArrayEquals(slice(server, index, 3000), read(reader, index, 4096));
        long frame = 20L * BLOCK + 17;
        assertArrayEquals(slice(server, frame, 9000), read(reader, frame, 9000));
        assertEquals(3, server.sent.size());
        assertEquals("bytes=" + (39L * BLOCK) + "-", server.sent.get(1).header("Range"));
        assertEquals("bytes=" + (20L * BLOCK) + "-", server.sent.get(2).header("Range"));
    }

    @Test
    public void shortForwardJump_readOnTheOpenAnswer() throws IOException {
        FakeServer server = new FakeServer(20 * BLOCK);
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        read(reader, 0, 10);
        long near = 3L * BLOCK + 1;
        assertArrayEquals(slice(server, near, 10), read(reader, near, 10));
        assertEquals(1, server.sent.size());
        // Further than that: a new request rather than reading through
        long far = near + HttpRangeReader.MAX_SKIP + 2L * BLOCK;
        assertArrayEquals(slice(server, far, 10), read(reader, far, 10));
        assertEquals(2, server.sent.size());
    }

    @Test
    public void onlyWhatsNeeded_isRead() throws IOException {
        FakeServer server = new FakeServer(100 * BLOCK);
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        read(reader, 0, 10);
        // No request for the rest; the open answer is closed, not read to its end
        reader.close();
        assertEquals(1, server.sent.size());
    }

    @Test
    public void theEnd_minusOne_withoutARequest() throws IOException {
        FakeServer server = new FakeServer(BLOCK + 10);
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        assertArrayEquals(slice(server, BLOCK, 10), read(reader, BLOCK, 100));
        assertNull(read(reader, BLOCK + 10, 100));
        assertNull(read(reader, 5L * BLOCK, 100));
        assertEquals(1, server.sent.size());
    }

    @Test
    public void afterARedirect_theAnsweringAddress_asItIs() throws IOException {
        FakeServer server = new FakeServer(40 * BLOCK);
        server.redirectTo = STORE;
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        read(reader, 0, 10);
        read(reader, 30L * BLOCK, 10);
        assertEquals(2, server.sent.size());
        assertEquals(VIDEO, server.sent.get(0).url().toString());
        // Not GitLab's address again (it would redirect once more), nor its API address first
        assertEquals(STORE, server.sent.get(1).url().toString());
        assertEquals(VIDEO, server.sent.get(0).url().toString());
        assertTrue(server.sent.get(1).cacheControl().noStore());
    }

    @Test
    public void followUp_notMovedToTheApiAgain() throws IOException {
        // The image client's step moving attachments to the API leaves follow-ups as they are
        ServerCapabilities.useMemoryStore();
        FakeServer server = new FakeServer(40 * BLOCK);
        List<String> seen = new ArrayList<>();
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(PictureAddresses.interceptor(r -> "https://gitlab.example.com"))
                .addInterceptor(chain -> {
                    seen.add(chain.request().url().toString());
                    // The API refuses it (a role): its web address answers
                    if (chain.request().url().encodedPath().startsWith("/api/")) {
                        return new Response.Builder().request(chain.request())
                                .protocol(Protocol.HTTP_1_1).code(403).message("")
                                .body(ResponseBody.create("{}", null)).build();
                    }
                    return server.intercept(chain);
                })
                .build();
        HttpRangeReader reader = new HttpRangeReader(client, VIDEO);
        read(reader, 0, 10);
        read(reader, 30L * BLOCK, 10);
        // The API once, its web address, then the web address straight away
        assertEquals(3, seen.size());
        assertTrue(seen.get(0).contains("/api/v4/projects/290/uploads/"));
        assertEquals(VIDEO, seen.get(1));
        assertEquals(VIDEO, seen.get(2));
    }

    @Test
    public void serverWithoutRanges_readUpToThePart() throws IOException {
        FakeServer server = new FakeServer(10 * BLOCK);
        server.ranges = false;
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        assertEquals(10 * BLOCK, reader.getSize());
        long at = 5L * BLOCK + 3;
        assertArrayEquals(slice(server, at, 100), read(reader, at, 100));
    }

    @Test
    public void serverSendingTheWholeFile_oneRequest_forTheEndAndBack() throws IOException {
        // As gitlab.com answered once after a wait (#378): 200 with all of it to a range
        // request. A video's index at its end, then its first frame at its start: the file
        // was asked for, and sent, twice in full
        FakeServer server = new FakeServer(20 * BLOCK);
        server.ranges = false;
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        assertArrayEquals(slice(server, 0, 100), read(reader, 0, 100));
        long end = 19L * BLOCK + 10;
        assertArrayEquals(slice(server, end, 100), read(reader, end, 100));
        long frame = BLOCK + 5;
        assertArrayEquals(slice(server, frame, 100), read(reader, frame, 100));
        assertEquals(1, server.sent.size());
    }

    @Test
    public void bigFileSentWhole_endAndBack_twoRequests() throws IOException {
        // Over MAX_WHOLE_BYTES it isn't kept whole: the end is read on through the one answer,
        // but going back to the start asks once more (the bound stays, #378)
        int blocks = (int) (HttpRangeReader.MAX_WHOLE_BYTES / BLOCK) + 4;
        FakeServer server = new FakeServer(blocks * BLOCK);
        server.ranges = false;
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        assertArrayEquals(slice(server, 0, 100), read(reader, 0, 100));
        long end = (blocks - 1L) * BLOCK + 10;
        assertArrayEquals(slice(server, end, 100), read(reader, end, 100));
        assertEquals(1, server.sent.size());
        long frame = BLOCK + 5;
        assertArrayEquals(slice(server, frame, 100), read(reader, frame, 100));
        assertEquals(2, server.sent.size());
    }

    @Test
    public void partAfterTheWholeFile_backToRangeRequests() throws IOException {
        // Sent whole once (read to its end, so that answer is done), then in parts: a far jump
        // on a part asks for the new place again, as for any server sending parts (#378)
        FakeServer server = new FakeServer(20 * BLOCK);
        server.ranges = false;
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        long end = 19L * BLOCK + 10;
        assertArrayEquals(slice(server, end, 100), read(reader, end, 100));
        assertEquals(1, server.sent.size());
        server.ranges = true;
        long start = 2L * BLOCK;
        assertArrayEquals(slice(server, start, 100), read(reader, start, 100));
        assertEquals(2, server.sent.size());
        long far = 10L * BLOCK;
        assertArrayEquals(slice(server, far, 100), read(reader, far, 100));
        assertEquals(3, server.sent.size());
        assertEquals("bytes=" + far + "-", server.sent.get(2).header("Range"));
    }

    @Test
    public void refused_notAskedAgainOnEachRead() throws IOException {
        FakeServer server = new FakeServer(BLOCK);
        server.failWith = 403;
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        for (int i = 0; i < 3; i++) {
            try {
                read(reader, i * 1000L, 10);
                fail();
            } catch (IOException expected) {
                // the reader gives up
            }
        }
        try {
            reader.getSize();
            fail();
        } catch (IOException expected) {
            // also for the size
        }
        assertEquals(1, server.sent.size());
    }

    @Test
    public void stalledServer_readEndsWithinItsTime_asNoAnswer() throws Exception {
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/clip.mp4", exchange -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/clip.mp4";
            HttpRangeReader reader = new HttpRangeReader(new OkHttpClient(), url).within(500);
            long start = System.nanoTime();
            try {
                read(reader, 0, 10);
                fail();
            } catch (IOException expected) {
                // ended by its own time limit
            }
            assertTrue((System.nanoTime() - start) / 1_000_000 < 3_000);
            // No answer, so asked again later, never taken for a refusal
            assertFalse(reader.lastFailure() instanceof HttpRangeReader.NotReadable);
            // Its time over: no request made any more
            HttpRangeReader late = new HttpRangeReader(new OkHttpClient(), url).within(0);
            try {
                late.getSize();
                fail();
            } catch (IOException expected) {
                // not asked
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void refused_orNoAnswer_toldApart() {
        // Refused (as Cloudflare's 429, or the gate's own answer during a wait): the server
        // answered, so the tile isn't asked again before the wait is over
        FakeServer refusing = new FakeServer(BLOCK);
        refusing.failWith = 429;
        HttpRangeReader refused = new HttpRangeReader(refusing.client(), VIDEO);
        assertNull(refused.lastFailure());
        try {
            read(refused, 0, 10);
            fail();
        } catch (IOException expected) {
            // given up
        }
        assertTrue(refused.lastFailure() instanceof HttpRangeReader.NotReadable);
        // No answer at all (the phone offline: "Unable to resolve host"): asked again later
        OkHttpClient offline = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new java.net.UnknownHostException("Unable to resolve host");
        }).build();
        HttpRangeReader unanswered = new HttpRangeReader(offline, VIDEO);
        try {
            unanswered.getSize();
            fail();
        } catch (IOException expected) {
            // no answer
        }
        assertTrue(unanswered.lastFailure() instanceof java.net.UnknownHostException);
        assertFalse(unanswered.lastFailure() instanceof HttpRangeReader.NotReadable);
    }

    @Test
    public void emptyFile_endAtOnce() throws IOException {
        FakeServer server = new FakeServer(0);
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        assertEquals(0, reader.getSize());
        assertNull(read(reader, 0, 10));
        assertFalse(server.sent.isEmpty());
        assertEquals(1, server.sent.size());
    }

    @Test
    public void shortParts_notTakenForTheEnd_theRestAskedFor() throws IOException {
        // A server sending at most 10000 bytes per answer, the size still said in full
        FakeServer server = new FakeServer(3 * BLOCK + 50);
        server.cap = 10000;
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        assertEquals(3 * BLOCK + 50, reader.getSize());
        assertArrayEquals(slice(server, 0, BLOCK), read(reader, 0, BLOCK));
        assertArrayEquals(slice(server, 2L * BLOCK, BLOCK + 50),
                read(reader, 2L * BLOCK, BLOCK + 50));
        assertNull(read(reader, 3L * BLOCK + 50, 10));
        // Each request continues where the last answer ended
        assertEquals("bytes=10000-", server.sent.get(1).header("Range"));
    }

    @Test
    public void unreadableContentRange_answerClosed_givesUp() throws IOException {
        FakeServer server = new FakeServer(BLOCK);
        server.badContentRange = "bytes 99999999999999999999-1/2";
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        try {
            read(reader, 0, 10);
            fail();
        } catch (IOException expected) {
            // not a crash of the media reader
        }
        assertTrue(server.lastBody.closed);
        server.badContentRange = "nonsense";
        HttpRangeReader other = new HttpRangeReader(server.client(), VIDEO);
        try {
            other.getSize();
            fail();
        } catch (IOException expected) {
            // no Content-Range
        }
        assertTrue(server.lastBody.closed);
    }

    @Test
    public void afterClose_endWithoutARequest() throws IOException {
        FakeServer server = new FakeServer(4 * BLOCK);
        HttpRangeReader reader = new HttpRangeReader(server.client(), VIDEO);
        read(reader, 0, 10);
        reader.close();
        assertNull(read(reader, 0, 10));
        assertNull(read(reader, 3L * BLOCK, 10));
        assertEquals(1, server.sent.size());
        HttpRangeReader unused = new HttpRangeReader(server.client(), VIDEO);
        unused.close();
        assertEquals(-1, unused.getSize());
        assertEquals(1, server.sent.size());
    }

    // ---- Over real HTTP, with OkHttp's own redirects and TokenScope.PER_HOP ----

    /** A local HTTP server recording each request's path and sign-in headers. */
    private static final class LocalServer implements AutoCloseable {
        final com.sun.net.httpserver.HttpServer server;
        final List<String[]> seen = java.util.Collections.synchronizedList(new ArrayList<>());
        final byte[] file = new FakeServer(40 * BLOCK).file;

        LocalServer() throws IOException {
            server = com.sun.net.httpserver.HttpServer.create(
                    new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            server.start();
        }

        String origin() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        void redirect(String path, String location) {
            server.createContext(path, exchange -> {
                record(exchange);
                exchange.getResponseHeaders().set("Location", location);
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });
        }

        void serve(String path) {
            server.createContext(path, exchange -> {
                record(exchange);
                String range = exchange.getRequestHeaders().getFirst("Range");
                int from = range != null ? Integer.parseInt(
                        range.substring("bytes=".length(), range.length() - 1)) : 0;
                exchange.getResponseHeaders().set("Content-Range",
                        "bytes " + from + "-" + (file.length - 1) + "/" + file.length);
                exchange.sendResponseHeaders(206, file.length - from);
                try (java.io.OutputStream out = exchange.getResponseBody()) {
                    out.write(file, from, file.length - from);
                } catch (IOException e) {
                    // the reader closed it early
                }
                exchange.close();
            });
        }

        private void record(com.sun.net.httpserver.HttpExchange exchange) {
            seen.add(new String[] { exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("PRIVATE-TOKEN"),
                    exchange.getRequestHeaders().getFirst("Authorization") });
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    /** A client sending every request as an account of {@code server}, as the image client. */
    private static OkHttpClient clientFor(String server, String header, String value) {
        return new OkHttpClient.Builder()
                .addInterceptor(chain -> chain.proceed(TokenScope.grant(
                        chain.request().newBuilder(), server, header, value).build()))
                .addNetworkInterceptor(TokenScope.PER_HOP)
                .build();
    }

    @Test
    public void realRedirects_tokenOnlyOnTheServersHops_notOnTheStoreNorFollowUps()
            throws Exception {
        for (String[] grant : new String[][] { { "PRIVATE-TOKEN", "glpat-x" },
                { "Authorization", "Bearer oauth-x" } }) {
            try (LocalServer gitlab = new LocalServer(); LocalServer store = new LocalServer()) {
                String server = gitlab.origin() + "/gitlab";
                // Web address → API address (the same server) → a file store elsewhere
                gitlab.redirect("/gitlab/-/project/1/uploads/",
                        server + "/api/v4/projects/1/uploads/a/clip.mp4");
                gitlab.redirect("/gitlab/api/", store.origin() + "/bucket/clip.mp4?sig=s");
                store.serve("/bucket/");
                HttpRangeReader reader = new HttpRangeReader(
                        clientFor(server, grant[0], grant[1]),
                        server + "/-/project/1/uploads/a/clip.mp4");
                byte[] first = new byte[100];
                assertEquals(100, reader.readAt(0, first, 0, 100));
                assertArrayEquals(Arrays.copyOfRange(store.file, 0, 100), first);
                byte[] far = new byte[100];
                assertEquals(100, reader.readAt(30L * BLOCK, far, 0, 100));
                assertArrayEquals(Arrays.copyOfRange(store.file, 30 * BLOCK, 30 * BLOCK + 100),
                        far);
                reader.close();

                // Both of the server's hops carried the account's header
                assertEquals(2, gitlab.seen.size());
                for (String[] hop : gitlab.seen) {
                    assertEquals(grant[1], "PRIVATE-TOKEN".equals(grant[0]) ? hop[1] : hop[2]);
                }
                // The store: the redirect's hop and the follow-up, neither header
                assertEquals(2, store.seen.size());
                for (String[] hop : store.seen) {
                    assertNull(hop[0], hop[1]);
                    assertNull(hop[0], hop[2]);
                }
            }
        }
    }

    @Test
    public void realRedirect_toAnotherPathOnTheServersHost_noToken() throws Exception {
        try (LocalServer host = new LocalServer()) {
            // GitLab under /gitlab, a file store under /minio on the same host and port
            String server = host.origin() + "/gitlab";
            host.redirect("/gitlab/", host.origin() + "/minio/bucket/clip.mp4?sig=s");
            host.serve("/minio/");
            HttpRangeReader reader = new HttpRangeReader(
                    clientFor(server, "PRIVATE-TOKEN", "glpat-x"),
                    server + "/-/project/1/uploads/a/clip.mp4");
            assertEquals(10, reader.readAt(0, new byte[10], 0, 10));
            reader.close();
            assertEquals(2, host.seen.size());
            assertEquals("/gitlab/-/project/1/uploads/a/clip.mp4", host.seen.get(0)[0]);
            assertEquals("glpat-x", host.seen.get(0)[1]);
            assertEquals("/minio/bucket/clip.mp4", host.seen.get(1)[0]);
            assertNull(host.seen.get(1)[1]);
            assertNull(host.seen.get(1)[2]);
        }
    }
}
