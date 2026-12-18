package com.gl4a.utils;

import com.sun.net.httpserver.HttpServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Cache;
import okhttp3.CacheControl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * A picture kept on the phone can be shown from it while GitLab asks the app to wait, also
 * once it's older than GitLab's max-age (#378). Plain JUnit, with a local HTTP server and a real
 * OkHttp cache.
 */
public class PictureWaitCacheTest {
    /** As GitLab sends its uploads, with a max-age of 1 s instead of 60 to keep the test short. */
    private static final String GITLAB_CACHE_CONTROL = "max-age=1, private, must-revalidate, "
            + "stale-while-revalidate=60, stale-if-error=300, s-maxage=60";

    private HttpServer mServer;
    private File mCacheDir;
    private final AtomicInteger mAsked = new AtomicInteger();
    /** Whole pictures sent, as against "not modified" answers. */
    private final AtomicInteger mSent = new AtomicInteger();

    @Before
    public void setUp() throws IOException {
        mServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mServer.createContext("/uploads/picture.png", exchange -> {
            mAsked.incrementAndGet();
            byte[] body = new byte[] { 1, 2, 3, 4 };
            exchange.getResponseHeaders().add("Cache-Control", GITLAB_CACHE_CONTROL);
            exchange.getResponseHeaders().add("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // As GitLab sends its uploads, with its own minute: fresh throughout a test
        mServer.createContext("/uploads/fresh.png", exchange -> {
            mAsked.incrementAndGet();
            byte[] body = new byte[] { 5, 6, 7 };
            exchange.getResponseHeaders().add("Cache-Control",
                    "max-age=60, private, must-revalidate");
            exchange.getResponseHeaders().add("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // With an ETag: asked about again with If-None-Match, answered "not modified"
        mServer.createContext("/uploads/tagged.png", exchange -> {
            mAsked.incrementAndGet();
            exchange.getResponseHeaders().add("Cache-Control",
                    "max-age=60, private, must-revalidate");
            exchange.getResponseHeaders().add("ETag", "\"v1\"");
            if ("\"v1\"".equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }
            mSent.incrementAndGet();
            byte[] body = new byte[] { 7, 8 };
            exchange.getResponseHeaders().add("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // A signed address sending on to storage that's asked without a sign-in
        mServer.createContext("/signed/picture.png", exchange -> {
            mAsked.incrementAndGet();
            exchange.getResponseHeaders().add("Location", "/storage/picture.png");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        mServer.createContext("/storage/picture.png", exchange -> {
            mAsked.incrementAndGet();
            byte[] body = new byte[] { 9 };
            exchange.getResponseHeaders().add("Cache-Control", "max-age=60, private");
            exchange.getResponseHeaders().add("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        mServer.start();
        mCacheDir = Files.createTempDirectory("picture-cache").toFile();
    }

    @After
    public void tearDown() {
        mServer.stop(0);
        deleteTree(mCacheDir);
        PictureRequestGate.resetForTests();
    }

    private OkHttpClient client(boolean showableDuringWaits) {
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .cache(new Cache(mCacheDir, 1024 * 1024));
        if (showableDuringWaits) {
            builder.addNetworkInterceptor(chain -> PictureRequestGate.showableDuringWaits(
                    chain.proceed(chain.request())));
        }
        return builder.build();
    }

    private String url() {
        return "http://127.0.0.1:" + mServer.getAddress().getPort() + "/uploads/picture.png";
    }

    /** What the gate asks while GitLab asks to wait: only what's kept on the phone. */
    private int duringWait(OkHttpClient client) throws IOException {
        try (Response response = client.newCall(new Request.Builder().url(url())
                .cacheControl(CacheControl.FORCE_CACHE).build()).execute()) {
            return response.code();
        }
    }

    private void load(OkHttpClient client) throws IOException {
        try (Response response = client.newCall(new Request.Builder().url(url()).build())
                .execute()) {
            assertEquals(200, response.code());
            response.body().bytes();
        }
    }

    @Test
    public void olderThanItsMaxAge_stillShownDuringAWait() throws Exception {
        OkHttpClient client = client(true);
        load(client);
        Thread.sleep(1600);
        // Older than GitLab's max-age: shown from the phone, nothing asked
        assertEquals(200, duringWait(client));
        assertEquals(1, mAsked.get());
    }

    @Test
    public void asGitLabSendsIt_notShownOnceOlderThanItsMaxAge() throws Exception {
        // The cause (386e log: 200 at 14:47:56, 46 s after loading; 504 at 14:48:34, 84 s)
        OkHttpClient client = client(false);
        load(client);
        assertEquals(200, duringWait(client));
        Thread.sleep(1600);
        assertEquals(504, duringWait(client));
    }

    @Test
    public void outsideAWait_anOldCopyIsStillAskedAboutAgain() throws Exception {
        OkHttpClient client = client(true);
        load(client);
        Thread.sleep(1600);
        load(client);
        assertEquals(2, mAsked.get());
    }

    @Test
    public void onlyTheRevalidateDirectivesGo() {
        Response response = new Response.Builder()
                .request(new Request.Builder().url("https://gitlab.example.com/x.png").build())
                .protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .header("Cache-Control", "max-age=60, private, Must-Revalidate, "
                        + "proxy-revalidate, s-maxage=60")
                .build();
        assertEquals("max-age=60, private, s-maxage=60",
                PictureRequestGate.showableDuringWaits(response).header("Cache-Control"));
        Response only = response.newBuilder().header("Cache-Control", "must-revalidate").build();
        assertNull(PictureRequestGate.showableDuringWaits(only).header("Cache-Control"));
        Response other = response.newBuilder().header("Cache-Control", "no-store").build();
        assertEquals("no-store",
                PictureRequestGate.showableDuringWaits(other).header("Cache-Control"));
    }

    @Test
    public void splitOverSeveralLines_allRead_everyOtherDirectiveKept() {
        Response split = new Response.Builder()
                .request(new Request.Builder().url("https://gitlab.example.com/x.png").build())
                .protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .addHeader("Cache-Control", "max-age=60, private")
                .addHeader("Cache-Control", "must-revalidate, s-maxage=60")
                .build();
        Response kept = PictureRequestGate.showableDuringWaits(split);
        assertEquals(1, kept.headers("Cache-Control").size());
        assertEquals("max-age=60, private, s-maxage=60", kept.header("Cache-Control"));
    }

    // ── Kept per account (#378) ─────────────────────────────────────────────

    private static final String SERVER = "https://gitlab.example.com";

    private static String stampOf(Request request) {
        String login = ViewingAccount.of(request);
        return login != null ? PictureRequestGate.accountStamp(login, SERVER) : null;
    }

    /**
     * The image client's steps, as ServiceFactory orders them: the gate, the sign-in on each hop
     * (here only for the server's own addresses, as for GitLab's), then the app's own helper
     * keeping the answer stamped and showable.
     */
    private OkHttpClient gatedClient() {
        return new OkHttpClient.Builder()
                .cache(new Cache(mCacheDir, 1024 * 1024))
                .addInterceptor(new PictureRequestGate(ViewingAccount::of,
                        PictureWaitCacheTest::stampOf))
                .addNetworkInterceptor(chain -> {
                    Request hop = chain.request();
                    String login = ViewingAccount.of(hop);
                    boolean signed = login != null
                            && !hop.url().encodedPath().startsWith("/storage/");
                    return chain.proceed(!signed ? hop
                            : hop.newBuilder().header("PRIVATE-TOKEN", "token-" + login).build());
                })
                .addNetworkInterceptor(chain -> PictureRequestGate.keptAnswer(
                        chain.proceed(chain.request()), chain.request(),
                        stampOf(chain.request())))
                .build();
    }

    private Response ask(OkHttpClient client, String login) throws IOException {
        return ask(client, login, "/uploads/fresh.png");
    }

    private Response ask(OkHttpClient client, String login, String path) throws IOException {
        return client.newCall(ViewingAccount.as(new Request.Builder(), login)
                .url("http://127.0.0.1:" + mServer.getAddress().getPort() + path)
                .build()).execute();
    }

    private static void loadAs(Response response) throws IOException {
        try (Response r = response) {
            assertEquals(200, r.code());
            r.body().bytes();
        }
    }

    @Test
    public void duringAWait_aPrivateCopyIsShownToItsAccountOnly() throws Exception {
        PictureRequestGate.setClockForTests(System::currentTimeMillis);
        OkHttpClient client = gatedClient();
        try {
            loadAs(ask(client, "a"));
            PictureRequestGate.waitForTests("127.0.0.1", 60_000);
            try (Response forA = ask(client, "a")) {
                assertEquals(200, forA.code());
            }
            try (Response forB = ask(client, "b")) {
                // Not A's picture: the gate's own "not kept" answer, nothing asked
                assertEquals(504, forB.code());
                assertEquals("1", forB.header(PictureRequestGate.HEADER));
            }
            assertEquals(1, mAsked.get());
        } finally {
            PictureRequestGate.waitForTests("127.0.0.1", -1);
        }
    }

    @Test
    public void duringAWait_aPublicCopyIsShownToAnyAccount() throws Exception {
        PictureRequestGate.setClockForTests(System::currentTimeMillis);
        OkHttpClient client = gatedClient();
        try {
            // Asked without any sign-in (another site, a public picture)
            loadAs(ask(client, null));
            PictureRequestGate.waitForTests("127.0.0.1", 60_000);
            try (Response forB = ask(client, "b")) {
                assertEquals(200, forB.code());
            }
        } finally {
            PictureRequestGate.waitForTests("127.0.0.1", -1);
        }
    }

    @Test
    public void outsideAWait_anotherAccountsFreshCopyIsAskedForAgain() throws Exception {
        PictureRequestGate.setClockForTests(System::currentTimeMillis);
        OkHttpClient client = gatedClient();
        loadAs(ask(client, "a"));
        // Still fresh, but A's: B gets its own answer, with its own sign-in
        loadAs(ask(client, "b"));
        assertEquals(2, mAsked.get());
        // Now B's own fresh copy: not asked again
        loadAs(ask(client, "b"));
        assertEquals(2, mAsked.get());
    }

    @Test
    public void anotherAccountsCopy_unchanged_notDownloadedAgain_andThenItsOwn() throws Exception {
        PictureRequestGate.setClockForTests(System::currentTimeMillis);
        OkHttpClient client = gatedClient();
        try {
            loadAs(ask(client, "a", "/uploads/tagged.png"));
            // B asks GitLab with its own sign-in: "not modified", nothing downloaded again
            loadAs(ask(client, "b", "/uploads/tagged.png"));
            assertEquals(2, mAsked.get());
            assertEquals(1, mSent.get());
            // The kept copy is now B's: shown to B during a wait, no longer to A
            PictureRequestGate.waitForTests("127.0.0.1", 60_000);
            try (Response forB = ask(client, "b", "/uploads/tagged.png")) {
                assertEquals(200, forB.code());
                assertEquals(PictureRequestGate.accountStamp("b", SERVER),
                        forB.header(PictureRequestGate.ACCOUNT_HEADER));
            }
            try (Response forA = ask(client, "a", "/uploads/tagged.png")) {
                assertEquals(504, forA.code());
            }
            assertEquals(2, mAsked.get());
        } finally {
            PictureRequestGate.waitForTests("127.0.0.1", -1);
        }
    }

    @Test
    public void sentOnToStorageWithoutASignIn_keptAsPublic() throws Exception {
        PictureRequestGate.setClockForTests(System::currentTimeMillis);
        OkHttpClient client = gatedClient();
        try {
            loadAs(ask(client, "a", "/signed/picture.png"));
            assertEquals(2, mAsked.get());
            // The storage copy was asked without A's sign-in: any account may see it
            PictureRequestGate.waitForTests("127.0.0.1", 60_000);
            try (Response forB = ask(client, "b", "/storage/picture.png")) {
                assertEquals(200, forB.code());
                assertEquals(PictureRequestGate.PUBLIC,
                        forB.header(PictureRequestGate.ACCOUNT_HEADER));
            }
            assertEquals(2, mAsked.get());
        } finally {
            PictureRequestGate.waitForTests("127.0.0.1", -1);
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
