package com.gl4a.utils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

/**
 * Video first frames read one at a time on a thread of their own (#378): one read per video
 * and account, and nothing left behind once read.
 */
@RunWith(RobolectricTestRunner.class)
public class VideoFramesReadTest {
    private static final String VIDEO = "https://gitlab.example.com/uploads/a/clip.mp4";

    @Test
    public void oneReadPerVideoAndAccount_neverShared() {
        OkHttpClient a = new OkHttpClient();
        OkHttpClient b = new OkHttpClient();
        assertEquals(VideoFrames.readKey(a, null, VIDEO), VideoFrames.readKey(a, null, VIDEO));
        assertNotEquals(VideoFrames.readKey(a, null, VIDEO), VideoFrames.readKey(b, null, VIDEO));
        assertNotEquals(VideoFrames.readKey(a, null, VIDEO),
                VideoFrames.readKey(a, null, VIDEO + "?other"));
    }

    @Test
    public void twoAccounts_sameVideo_neverShareAFrame() throws Exception {
        OkHttpClient a = new OkHttpClient();
        OkHttpClient b = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new java.io.IOException("not asked in a test");
        }).build();
        android.graphics.Bitmap framesOfA = android.graphics.Bitmap.createBitmap(
                16, 9, android.graphics.Bitmap.Config.ARGB_8888);
        VideoFrames.keep(VideoFrames.readKey(a, null, VIDEO), framesOfA);
        // A's frame is A's
        assertEquals(framesOfA, VideoFrames.firstFrame(a, null, VIDEO, 540));
        // B, the same video: not from A's frame, read for B (nothing readable in a test)
        assertNull(VideoFrames.kept(VideoFrames.readKey(b, null, VIDEO)));
        Object forB;
        try {
            forB = VideoFrames.firstFrame(b, null, VIDEO, 540);
        } catch (java.io.IOException e) {
            forB = e;
        }
        org.junit.Assert.assertNotSame(framesOfA, forB);
    }

    @Test
    public void newestAskedFirst_droppedOnesGone() throws Exception {
        VideoFrames.NewestFirst waiting = new VideoFrames.NewestFirst();
        Runnable top = () -> { }, middle = () -> { }, bottom = () -> { };
        // Asked as the user scrolls down: top, middle, then bottom, now on screen
        waiting.offer(top);
        waiting.offer(middle);
        waiting.offer(bottom);
        waiting.remove(middle);
        assertEquals(bottom, waiting.take());
        assertEquals(top, waiting.take());
        assertNull(waiting.poll());
    }

    @Test
    public void askedAgainWhileWaiting_toTheFront() throws Exception {
        VideoFrames.NewestFirst waiting = new VideoFrames.NewestFirst();
        Runnable first = () -> { }, second = () -> { };
        waiting.offer(first);
        waiting.offer(second);
        // The first shown again: taken out and put back, so it's next
        if (waiting.remove(first)) waiting.offer(first);
        assertEquals(first, waiting.take());
        assertEquals(second, waiting.take());
    }

    @Test
    public void unreadable_null_andNothingLeftBehind() throws Exception {
        // No video at this address (the system's reader reads nothing in a test): no frame
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new java.io.IOException("not asked in a test");
        }).build();
        Thread[] askers = new Thread[3];
        Object[] results = new Object[3];
        for (int i = 0; i < askers.length; i++) {
            final int n = i;
            askers[i] = new Thread(() -> {
                try {
                    results[n] = VideoFrames.firstFrame(client, null, VIDEO, 540);
                } catch (java.io.IOException e) {
                    results[n] = e;
                }
            });
            askers[i].start();
        }
        for (Thread t : askers) t.join(10_000);
        for (Object result : results) {
            if (!(result instanceof java.io.IOException)) assertNull(result);
        }
        assertEquals(0, VideoFrames.unfinishedReads());
    }
}
