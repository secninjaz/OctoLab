package com.gl4a.utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;

/**
 * How long the image client waits after "too many requests" (#378): a minute, twice as long
 * each time it's said again within ten minutes of a wait's end, up to ten minutes; a minute
 * again once the server gave any other answer, or said it again only later; always its
 * Retry-After when it sends one. Plain JUnit, on a test clock.
 */
public class PictureBackOffTest {
    private static final String HOST = "gitlab.example.com";
    private final AtomicLong mNow = new AtomicLong(1_000_000);

    @Before
    public void setUp() {
        PictureRequestGate.resetForTests();
        PictureRequestGate.setClockForTests(mNow::get);
    }

    @After
    public void tearDown() {
        PictureRequestGate.resetForTests();
    }

    /** The wait ends, and the first request after it is refused again. */
    private long refusedRightAfter(String retryAfter) {
        mNow.addAndGet(PictureRequestGate.waitLeftMs(HOST) + 1);
        return PictureRequestGate.waitAfterTooMany(HOST, retryAfter);
    }

    @Test
    public void refusedAgainAfterEachWait_twiceAsLong_upToTenMinutes() {
        assertEquals(60_000, refusedRightAfter(null));
        assertEquals(120_000, refusedRightAfter(null));
        assertEquals(240_000, refusedRightAfter(null));
        assertEquals(480_000, refusedRightAfter(null));
        assertEquals(600_000, refusedRightAfter(null));
        assertEquals(600_000, refusedRightAfter(null));
    }

    @Test
    public void answeredOnce_aMinuteAgain() {
        assertEquals(60_000, refusedRightAfter(null));
        assertEquals(120_000, refusedRightAfter(null));
        mNow.addAndGet(PictureRequestGate.waitLeftMs(HOST) + 1);
        answered();
        assertEquals(60_000, PictureRequestGate.waitAfterTooMany(HOST, null));
    }

    @Test
    public void answeredDuringAWait_byARequestSentBefore_notCounted() {
        assertEquals(60_000, refusedRightAfter(null));
        answered();
        assertEquals(120_000, refusedRightAfter(null));
    }

    @Test
    public void retryAfter_always_andTheNextDoubledFromIt() {
        assertEquals(60_000, refusedRightAfter(null));
        assertEquals(5_000, refusedRightAfter("5"));
        assertEquals(60_000, refusedRightAfter(null));
        assertEquals(30_000, refusedRightAfter("30"));
    }

    @Test
    public void refusedDuringAWait_notLonger_unlessItsRetryAfterIs() {
        assertEquals(60_000, refusedRightAfter(null));
        mNow.addAndGet(10_000);
        // Sent with the one that began the wait
        assertEquals(0, PictureRequestGate.waitAfterTooMany(HOST, null));
        assertEquals(50_000, PictureRequestGate.waitLeftMs(HOST));
        assertEquals(0, PictureRequestGate.waitAfterTooMany(HOST, "120"));
        assertEquals(120_000, PictureRequestGate.waitLeftMs(HOST));
    }

    @Test
    public void refusedAgainOnlyLongAfterTheWait_aMinuteAgain() {
        assertEquals(60_000, refusedRightAfter(null));
        assertEquals(120_000, refusedRightAfter(null));
        // Within ten minutes of the wait's end: still twice as long
        mNow.addAndGet(PictureRequestGate.waitLeftMs(HOST) + 600_000);
        assertEquals(240_000, PictureRequestGate.waitAfterTooMany(HOST, null));
        // Later than that: a minute again
        mNow.addAndGet(PictureRequestGate.waitLeftMs(HOST) + 600_001);
        assertEquals(60_000, PictureRequestGate.waitAfterTooMany(HOST, null));
    }

    @Test
    public void anyOtherAnswerThroughTheGate_a404Too_aMinuteAgain() throws Exception {
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/missing.png", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String host = "127.0.0.1";
            mNow.addAndGet(1);
            assertEquals(60_000, PictureRequestGate.waitAfterTooMany(host, null));
            mNow.addAndGet(PictureRequestGate.waitLeftMs(host) + 1);
            assertEquals(120_000, PictureRequestGate.waitAfterTooMany(host, null));
            mNow.addAndGet(PictureRequestGate.waitLeftMs(host) + 1);
            okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                    .addInterceptor(new PictureRequestGate(r -> null, r -> null)).build();
            try (okhttp3.Response response = client.newCall(new okhttp3.Request.Builder()
                    .url("http://127.0.0.1:" + server.getAddress().getPort() + "/missing.png")
                    .build()).execute()) {
                assertEquals(404, response.code());
            }
            assertEquals(60_000, PictureRequestGate.waitAfterTooMany(host, null));
        } finally {
            server.stop(0);
        }
    }

    /** A request answered by the server, through the gate. */
    private static void answered() {
        PictureRequestGate.answeredAfterWaits(HOST);
    }
}
