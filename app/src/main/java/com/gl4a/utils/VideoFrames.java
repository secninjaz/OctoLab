package com.gl4a.utils;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.media.MediaMetadataRetriever;
import android.util.Log;
import android.util.LruCache;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.gl4a.Gl4Application;

import java.io.IOException;

import okhttp3.OkHttpClient;

/**
 * THE video tile: a video's first frame with a play button over it, as a comment shows a
 * video (HttpImageGetter) and, since #378, a web view of GitLab's HTML does too (a wiki page,
 * a note shown as a web page, the Markdown preview, through WebViewImages). The frame is read
 * with range requests through the app's client (HttpRangeReader), only as far as the system's
 * reader needs it, and kept for the app's run, so a video shown again isn't asked for again.
 */
public final class VideoFrames {
    private VideoFrames() {
    }

    /**
     * How much the kept first frames may take (#378): an eighth of the app's memory, at least
     * the 8 MB it always had and at most 64 MB. 8 MB held only about five frames at half the
     * screen's width (a 4:5 frame 540 pixels wide takes 1.5 MB), so on an issue with forty
     * videos each was read again from the server when scrolled back to, and after turning
     * the phone (wider frames) nearly every one.
     */
    static int framesBudget(long appMemory) {
        long eighth = appMemory / 8;
        return (int) Math.max(8L * 1024 * 1024, Math.min(eighth, 64L * 1024 * 1024));
    }

    /**
     * First frames by account and video address ({@link #readKey}), so showing a video again
     * doesn't fetch it again, and never shows one account's frame to another.
     */
    private static final LruCache<String, Bitmap> sFrames = new LruCache<String, Bitmap>(
            framesBudget(Runtime.getRuntime().maxMemory())) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    /**
     * THE way kept first frames give memory back (#378), from the app's onTrimMemory and
     * onLowMemory: half of them while the phone runs low (TRIM_MEMORY_RUNNING_LOW or the app
     * in the background), all when it's critical or the app is about to be stopped. A frame
     * let go is read again when shown again.
     */
    public static void trimMemory(int level) {
        int keep = keptAfterTrim(level, sFrames.maxSize());
        synchronized (sFrames) {
            if (keep < sFrames.maxSize()) sFrames.trimToSize(keep);
        }
    }

    /** How much of {@code budget} the kept frames may still take at memory {@code level}. */
    static int keptAfterTrim(int level, int budget) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE
                || level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            return 0;
        }
        // Leaving the app (UI_HIDDEN, sent on every switch to another app) keeps everything,
        // so coming back reads nothing again; only real memory pressure halves the frames
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            return budget / 2;
        }
        return budget;
    }

    /**
     * THE width a video's first frame is kept at (#378): half the screen's shorter side, the
     * width it had held upright, whichever way the phone is turned. Kept at half the screen's
     * width, a frame read upright was read again after turning the phone (a wider one), and
     * wider frames held fewer in memory; one frame now serves both ways. Shown at its own size
     * in a comment and in a web view, so a turned phone shows it as held upright.
     */
    public static int frameWidth() {
        android.util.DisplayMetrics metrics =
                android.content.res.Resources.getSystem().getDisplayMetrics();
        return frameWidth(metrics.widthPixels, metrics.heightPixels);
    }

    /** {@link #frameWidth()} for a screen {@code width} by {@code height} pixels. */
    static int frameWidth(int width, int height) {
        return Math.max(1, Math.min(width, height) / 2);
    }

    /**
     * {@code videoUrl}'s first frame, at most {@code maxWidth} wide ({@link #frameWidth()}):
     * kept, else read through
     * {@code client} (the screen's image client, signed in on its account's server only);
     * null if it can't be read: refused (also while GitLab asks to wait) or not a video read
     * by the system's reader. One at a time, app-wide: many at once slowed the whole phone
     * (#202). Blocks. {@code login}: the client's account, whose server's uploads are one
     * video whichever of their addresses is linked (#395); null for none.
     *
     * @throws IOException no answer came (no connection, a broken-off transfer): it may be
     *                     read later (#378)
     */
    @WorkerThread
    @Nullable
    public static Bitmap firstFrame(OkHttpClient client, @Nullable String login,
            String videoUrl, int maxWidth) throws IOException {
        // Kept and read per account: one account's frame is never shown to another (#378)
        String server = login != null && !AccountScope.isNone(login)
                ? com.gl4a.ServiceFactory.serverOf(login) : null;
        String key = readKey(client, server, videoUrl);
        Bitmap frame;
        synchronized (sFrames) {
            frame = sFrames.get(key);
        }
        if (frame != null) return frame;
        Read read;
        synchronized (sReads) {
            read = sReads.get(key);
            if (read == null) {
                read = new Read(key, client, videoUrl, maxWidth);
                sReads.put(key, read);
                READER.execute(read.task);
            } else if (!read.started && READER.remove(read.task)) {
                // Asked again (shown again) while still waiting its turn: to the front
                READER.execute(read.task);
            }
            read.waiting++;
        }
        try {
            return await(read, videoUrl);
        } catch (InterruptedException e) {
            // The one asking went (its screen closed or turned): the read goes on if it has
            // started, so its frame is kept for the screen asking next
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException("No longer waiting for " + videoUrl);
        } catch (java.util.concurrent.CancellationException e) {
            throw new java.io.InterruptedIOException("Not read: nobody waits for " + videoUrl);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            // An Error (out of memory) as it would have been on the asking thread before, not
            // an IOException a web view would ask again after (#378)
            if (cause instanceof Error) throw (Error) cause;
            throw new IOException(cause);
        } finally {
            synchronized (sReads) {
                // Nobody waits for one not started yet: not read at all
                if (--read.waiting == 0 && !read.started) {
                    read.task.cancel(false);
                    READER.remove(read.task);
                    sReads.remove(key);
                }
            }
        }
    }

    /** The longest a frame's whole read may take (#378). */
    static final long READ_MS = 45_000;
    /** The longest one waits for a read once it has started: a little over {@link #READ_MS}. */
    static final long WAIT_AFTER_START_MS = READ_MS + 5_000;

    /**
     * {@code read}'s frame, once read: however long it waits its turn (each read before it ends
     * within {@link #READ_MS}), at most {@link #WAIT_AFTER_START_MS} once it has started.
     */
    @Nullable
    private static Bitmap await(Read read, String videoUrl) throws InterruptedException,
            java.util.concurrent.ExecutionException, IOException {
        while (true) {
            try {
                return read.task.get(1, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                long startedAt;
                synchronized (sReads) {
                    startedAt = read.startedAt;
                }
                if (startedAt != 0 && android.os.SystemClock.elapsedRealtime() - startedAt
                        > WAIT_AFTER_START_MS) {
                    throw new java.io.InterruptedIOException("Took too long: " + videoUrl);
                }
            }
        }
    }

    /**
     * Frames read one at a time, app-wide (#202), on one thread of their own (#378): a read
     * under way isn't broken off when the screen that asked for it goes (turned, closed), so
     * its frame is kept for the screen asking next, instead of read again from the start; one
     * not started yet that nobody waits for any more is dropped. One read per video and
     * account, however many ask for it at once. The newest asked first: the tiles the user is
     * looking at now, not those scrolled past.
     */
    private static final java.util.concurrent.ThreadPoolExecutor READER =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L,
                    java.util.concurrent.TimeUnit.MILLISECONDS, new NewestFirst(), runnable -> {
                        Thread thread = new Thread(runnable, "VideoFrames");
                        thread.setDaemon(true);
                        return thread;
                    });

    /** The reads waiting their turn, the newest taken first. */
    static final class NewestFirst
            extends java.util.concurrent.LinkedBlockingDeque<Runnable> {
        @Override
        public boolean offer(Runnable runnable) {
            return offerFirst(runnable);
        }

        @Override
        public boolean add(Runnable runnable) {
            addFirst(runnable);
            return true;
        }

        @Override
        public void put(Runnable runnable) throws InterruptedException {
            putFirst(runnable);
        }
    }
    // Reads asked for and not finished, by account (its client) and video
    private static final java.util.Map<String, Read> sReads = new java.util.HashMap<>();

    /** Reads asked for and not finished (tests). */
    static int unfinishedReads() {
        synchronized (sReads) {
            return sReads.size();
        }
    }

    // Each image client (one per account, ServiceFactory.getImageHttpClient) and its number,
    // never given to another while it's in use
    private static final java.util.Map<OkHttpClient, Long> sClientIds =
            new java.util.WeakHashMap<>();
    private static long sNextClientId;

    /**
     * THE key of a video's frame, kept and read (#378): the account asking for it (its image
     * client) and the video. The same video shown to another account is read again for it,
     * never shown from the first account's frame. An upload on the account's {@code server}
     * is one video whichever of its addresses is linked (PictureAddresses.uploadIdentity,
     * #395).
     */
    static String readKey(OkHttpClient client, @Nullable String server, String videoUrl) {
        long id;
        synchronized (sClientIds) {
            Long known = sClientIds.get(client);
            if (known == null) {
                known = ++sNextClientId;
                sClientIds.put(client, known);
            }
            id = known;
        }
        // One video whichever of its addresses a page links (#395): it was read twice when
        // linked by the project's path in one place and by its id in another
        return id + " " + PictureAddresses.uploadIdentity(videoUrl, server);
    }

    /** {@code key}'s frame kept in memory, if it is (tests). */
    @Nullable
    static Bitmap kept(String key) {
        synchronized (sFrames) {
            return sFrames.get(key);
        }
    }

    /** Keeps {@code frame} as {@code key}'s (tests). */
    static void keep(String key, Bitmap frame) {
        synchronized (sFrames) {
            sFrames.put(key, frame);
        }
    }

    /** One frame read, and how many wait for it. */
    private static final class Read {
        // Set once, by the constructor; not final so its own work can see whether it was dropped
        java.util.concurrent.FutureTask<Bitmap> task;
        int waiting;
        boolean started;
        // When it started (elapsedRealtime), 0 before
        long startedAt;

        Read(String key, OkHttpClient client, String videoUrl, int maxWidth) {
            task = new java.util.concurrent.FutureTask<>(() -> {
                synchronized (sReads) {
                    started = true;
                    startedAt = android.os.SystemClock.elapsedRealtime();
                    // Dropped just as it was taken: nobody waits for it
                    if (task.isCancelled()) {
                        if (sReads.get(key) == this) sReads.remove(key);
                        return null;
                    }
                }
                try {
                    Bitmap frame;
                    synchronized (sFrames) {
                        frame = sFrames.get(key);
                    }
                    if (frame != null) return frame;
                    frame = readFirstFrame(client, videoUrl, maxWidth);
                    if (frame != null) {
                        synchronized (sFrames) {
                            sFrames.put(key, frame);
                        }
                    }
                    return frame;
                } finally {
                    synchronized (sReads) {
                        if (sReads.get(key) == this) sReads.remove(key);
                    }
                }
            });
        }
    }

    @Nullable
    private static Bitmap readFirstFrame(OkHttpClient client, String videoUrl, int maxWidth)
            throws IOException {
        // Read through the image client, like pictures (#378): its range requests go as the
        // account only on its server, hop by hop (the system's reader sent the token on every
        // redirect, also to a file store elsewhere); an attachment at its API address first,
        // its web address if refused (PictureAddresses); never kept on the phone's storage
        // At most READ_MS for the whole read: a stalled one held every other tile (#378)
        HttpRangeReader reader = new HttpRangeReader(client, videoUrl).within(READ_MS);
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(new RangeDataSource(reader));
            Bitmap frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame != null) {
                return scaleToWidth(frame, maxWidth);
            }
        } catch (RuntimeException e) {
            Log.d(Gl4Application.LOG_TAG, "Couldn't read a frame of " + videoUrl, e);
        } finally {
            try {
                retriever.release();
            } catch (Exception e) {
                // nothing to clean up
            }
            reader.close();
        }
        // No answer came, not an unreadable video: said so, so it's asked again (#378)
        IOException failure = reader.lastFailure();
        if (failure != null && !(failure instanceof HttpRangeReader.NotReadable)) {
            throw failure;
        }
        return null;
    }

    /**
     * The tile: {@code frame} with a play button, or a plain dark tile with it when the frame
     * couldn't be read ({@code tileWidth} wide, 16:9). A new bitmap each time; the kept frame
     * is never recycled.
     */
    public static Bitmap tile(@Nullable Bitmap frame, int tileWidth, float density) {
        int width = frame != null ? frame.getWidth() : tileWidth;
        int height = frame != null ? frame.getHeight() : tileWidth * 9 / 16;
        Bitmap thumbnail = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(thumbnail);
        if (frame != null) {
            canvas.drawBitmap(frame, 0, 0, null);
        } else {
            canvas.drawColor(0xff303030);
        }
        drawPlayButton(canvas, width, height, density);
        return thumbnail;
    }

    /** The system's media reader reading a file through {@link HttpRangeReader}. */
    private static final class RangeDataSource extends android.media.MediaDataSource {
        private final HttpRangeReader mReader;

        RangeDataSource(HttpRangeReader reader) {
            mReader = reader;
        }

        @Override
        public int readAt(long position, byte[] buffer, int offset, int size) throws IOException {
            return mReader.readAt(position, buffer, offset, size);
        }

        @Override
        public long getSize() throws IOException {
            return mReader.getSize();
        }

        @Override
        public void close() {
            mReader.close();
        }
    }

    private static Bitmap scaleToWidth(Bitmap frame, int maxWidth) {
        if (frame.getWidth() <= maxWidth) {
            return frame;
        }
        int height = Math.round(frame.getHeight() * (maxWidth / (float) frame.getWidth()));
        Bitmap scaled = Bitmap.createScaledBitmap(frame, maxWidth, Math.max(height, 1), true);
        if (scaled != frame) {
            frame.recycle();
        }
        return scaled;
    }

    private static void drawPlayButton(Canvas canvas, int width, int height, float density) {
        float radius = Math.min(28 * density, Math.min(width, height) / 3f);
        float cx = width / 2f;
        float cy = height / 2f;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0x99000000);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setColor(Color.WHITE);
        Path triangle = new Path();
        float side = radius * 0.9f;
        triangle.moveTo(cx - side * 0.4f, cy - side * 0.5f);
        triangle.lineTo(cx - side * 0.4f, cy + side * 0.5f);
        triangle.lineTo(cx + side * 0.5f, cy);
        triangle.close();
        canvas.drawPath(triangle, paint);
    }
}
