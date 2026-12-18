package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.CacheControl;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Reads parts of a file over HTTP with range requests, through the app's own client (#378):
 * a video's first frame for its thumbnail. The system's media reader, given an address and
 * headers, sent the account's token on every redirect, also to a file store elsewhere; this
 * way every hop goes through the client, so the token only goes to the account's server
 * ({@link TokenScope}).
 * <p>
 * The same requests the system's reader made: one open-ended range request
 * ({@code bytes=N-}) read on as long as the reads go forward, a new one only where a read
 * jumps elsewhere (e.g. to the index at a video's end), and the address that answered (after
 * GitLab's redirects, or its web address if the API refused it) for those, as the system's
 * reader did. Read in blocks; the last few are kept in memory, so reading a part again costs
 * no request. From a server answering a range request with the whole file, one request is
 * read on and, up to {@link #MAX_WHOLE_BYTES}, kept whole, so no part is asked twice.
 * Nothing is kept on the phone's storage: a video would push out the logos.
 * <p>
 * Plain Java (OkHttp only), so it's tested without a phone. Not for the main thread.
 */
public final class HttpRangeReader {
    /** What's read from the server at a time, and kept. */
    static final int BLOCK_SIZE = 64 * 1024;
    /** Blocks kept in memory: 1 MB. */
    static final int MAX_BLOCKS = 16;
    /** A forward jump up to this is read through on the open answer instead of a new request. */
    static final long MAX_SKIP = 256 * 1024;
    /**
     * A file up to this size from a server that sends it whole, not in parts, is kept whole
     * while it's read (#378): asking it again would send all of it again.
     */
    static final long MAX_WHOLE_BYTES = 8L * 1024 * 1024;

    private static final Pattern CONTENT_RANGE =
            Pattern.compile("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)", Pattern.CASE_INSENSITIVE);

    private final OkHttpClient mClient;
    private final String mUrl;
    // The address that answered the first request, asked as it is from then on
    @Nullable private HttpUrl mAnsweredUrl;
    private long mSize = -1;
    private boolean mSizeKnown;
    // Whether a request was made; the failure that ended reading, if one did
    private boolean mOpened;
    @Nullable private IOException mFailure;
    // The last failure of any read: an answer it couldn't use, or no answer at all
    @Nullable private IOException mLastFailure;

    /**
     * The server answered, but not with the file's part: a refusal (HTTP 4xx/5xx, the gate's
     * own answers during a wait) or an answer that can't be read as one. Any other
     * IOException means no answer came (no connection, a broken-off transfer).
     */
    public static final class NotReadable extends IOException {
        NotReadable(String message) {
            super(message);
        }

        NotReadable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** The last read's failure, if one failed (#378): {@link NotReadable}, or no answer. */
    @Nullable
    public synchronized IOException lastFailure() {
        return mLastFailure;
    }
    // Closed by the media reader: no more requests
    private boolean mClosed;

    @Nullable private Response mResponse;
    @Nullable private InputStream mStream;
    // Where mStream reads next
    private long mStreamPosition;

    // Block index → its bytes (shorter than BLOCK_SIZE only for the file's last block)
    private final LinkedHashMap<Long, byte[]> mBlocks =
            new LinkedHashMap<Long, byte[]>(MAX_BLOCKS, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, byte[]> eldest) {
            return size() > MAX_BLOCKS && !keepsWhole();
        }
    };

    // The server answered a range request with the whole file (200), not the part, at least
    // once (#378): blocks are kept whole (capped, keepsWhole)
    private boolean mWhole;
    // The open answer is the whole file (200): a forward jump reads on through it. Per answer,
    // so a later part (206) goes back to range requests (#378)
    private boolean mStreamWhole;

    /** Whether every block read is kept: a whole file from a server without parts, not big. */
    private boolean keepsWhole() {
        return mWhole && mSizeKnown && mSize >= 0 && mSize <= MAX_WHOLE_BYTES;
    }

    public HttpRangeReader(OkHttpClient client, String url) {
        mClient = client;
        mUrl = url;
    }

    // When the whole reading must be over (System.nanoTime()); 0: no limit
    private long mDeadlineNanos;

    /**
     * Ends the whole reading {@code millis} from now (#378): each of its requests, its answer
     * read included, only gets the time left (a call timeout of its own, not the shared
     * client's), and none is made after it. A stalled server then fails the read with an
     * IOException instead of holding it for good.
     */
    public HttpRangeReader within(long millis) {
        mDeadlineNanos = System.nanoTime() + millis * 1_000_000L;
        return this;
    }

    /** The file's size in bytes, or -1 if the server doesn't say. */
    public synchronized long getSize() throws IOException {
        if (mFailure != null) throw mFailure;
        if (!mSizeKnown && !mOpened && !mClosed) {
            // The request reading from the start, which the first read uses
            try {
                open(0);
            } catch (IOException e) {
                mLastFailure = e;
                throw e;
            }
        }
        return mSize;
    }

    /**
     * Up to {@code size} bytes from {@code position} into {@code buffer} at {@code offset}:
     * how many were read, or -1 at the file's end (or once closed).
     */
    public synchronized int readAt(long position, byte[] buffer, int offset, int size)
            throws IOException {
        if (position < 0) throw new IOException("Negative position " + position);
        if (size <= 0) return 0;
        if (mClosed) return -1;
        if (mSizeKnown && mSize >= 0 && position >= mSize) return -1;
        int read = 0;
        while (read < size) {
            long at = position + read;
            long index = at / BLOCK_SIZE;
            byte[] block;
            try {
                block = block(index);
            } catch (IOException e) {
                mLastFailure = e;
                throw e;
            }
            int inBlock = (int) (at - index * BLOCK_SIZE);
            if (block == null || inBlock >= block.length) break;
            int n = Math.min(size - read, block.length - inBlock);
            System.arraycopy(block, inBlock, buffer, offset + read, n);
            read += n;
            // The file's last block
            if (block.length < BLOCK_SIZE) break;
        }
        return read > 0 ? read : -1;
    }

    public synchronized void close() {
        mClosed = true;
        closeStream();
        mBlocks.clear();
    }

    /** Block {@code index}, from memory or the server; null past the file's end. */
    @Nullable
    private byte[] block(long index) throws IOException {
        byte[] block = mBlocks.get(index);
        if (block != null) return block;
        long start = index * BLOCK_SIZE;
        if (mSizeKnown && mSize >= 0 && start >= mSize) return null;
        // From a server sending the whole file, any forward jump reads on through the open
        // answer: a new request would send it all again from its start, so reaching the
        // index at a video's end cost the whole file twice (#378)
        if (mStream == null || start < mStreamPosition
                || (!mStreamWhole && start - mStreamPosition > MAX_SKIP)) {
            if (!open(start)) return null;
        }
        // Read on to it, keeping the blocks passed on the way
        while (mStreamPosition < start + BLOCK_SIZE) {
            long passedIndex = mStreamPosition / BLOCK_SIZE;
            int skipInBlock = (int) (mStreamPosition - passedIndex * BLOCK_SIZE);
            byte[] passed;
            try {
                passed = readBlock(BLOCK_SIZE - skipInBlock);
            } catch (IOException e) {
                // Broken off: a later read asks again from where it's needed
                closeStream();
                throw e;
            }
            if (skipInBlock == 0 && passed.length > 0) mBlocks.put(passedIndex, passed);
            if (passed.length < BLOCK_SIZE - skipInBlock) {
                // The end of the file
                if (!mSizeKnown || mSize < 0) {
                    mSize = mStreamPosition;
                    mSizeKnown = true;
                }
                closeStream();
                break;
            }
        }
        return mBlocks.get(index);
    }

    /**
     * Up to {@code length} bytes from the open answer; fewer only at the file's end. An answer
     * ending before the file's end (a server sending parts of a limited size) is followed by
     * a request for the rest, so a short part is never taken for the file's last one.
     */
    private byte[] readBlock(int length) throws IOException {
        byte[] bytes = new byte[length];
        int read = 0;
        boolean justOpened = false;
        while (read < length) {
            int n = mStream.read(bytes, read, length - read);
            if (n < 0) {
                boolean cutShort = mSizeKnown && mSize >= 0 && mStreamPosition < mSize;
                if (!cutShort) break;
                if (justOpened) {
                    // Asked for the rest, and nothing came: not asked again
                    throw new NotReadable("Nothing from " + mStreamPosition + " of " + mSize);
                }
                if (!open(mStreamPosition)) break;
                justOpened = true;
                continue;
            }
            if (n > 0) justOpened = false;
            read += n;
            mStreamPosition += n;
        }
        if (read == length) return bytes;
        byte[] shorter = new byte[read];
        System.arraycopy(bytes, 0, shorter, 0, read);
        return shorter;
    }

    /** A request reading from {@code from} on; false if it's past the file's end. */
    private boolean open(long from) throws IOException {
        // A failed file isn't asked again on each of the reader's following reads
        if (mFailure != null) throw mFailure;
        mOpened = true;
        try {
            return request(from);
        } catch (IOException e) {
            mFailure = e;
            throw e;
        }
    }

    private boolean request(long from) throws IOException {
        closeStream();
        HttpUrl url = mAnsweredUrl != null ? mAnsweredUrl : HttpUrl.parse(mUrl);
        if (url == null) throw new NotReadable("Not an address: " + mUrl);
        Request.Builder rb = new Request.Builder().url(url)
                .header("Range", "bytes=" + from + "-")
                // Parts of a video aren't kept on the phone: they'd push out the logos
                .cacheControl(new CacheControl.Builder().noStore().build());
        if (mAnsweredUrl != null) PictureAddresses.asIs(rb);
        okhttp3.Call call = mClient.newCall(rb.build());
        if (mDeadlineNanos != 0) {
            long left = mDeadlineNanos - System.nanoTime();
            if (left <= 0) throw new java.io.InterruptedIOException("Took too long: " + mUrl);
            call.timeout().timeout(left, java.util.concurrent.TimeUnit.NANOSECONDS);
        }
        Response response = call.execute();
        // Kept open only when reading goes on from it; closed on anything else
        boolean keep = false;
        try {
            int code = response.code();
            if (code == 416) {
                if (!mSizeKnown) {
                    mSize = from;
                    mSizeKnown = true;
                }
                return false;
            }
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null || (code != 200 && code != 206)) {
                throw new NotReadable("HTTP " + code + " for " + url.encodedPath());
            }
            if (mAnsweredUrl == null) mAnsweredUrl = response.request().url();
            long start;
            if (code == 206) {
                Matcher m = CONTENT_RANGE.matcher(String.valueOf(response.header("Content-Range")));
                if (!m.find()) throw new NotReadable("No Content-Range for " + url.encodedPath());
                start = Long.parseLong(m.group(1));
                if (!"*".equals(m.group(3)) && !mSizeKnown) {
                    mSize = Long.parseLong(m.group(3));
                    mSizeKnown = true;
                }
            } else {
                // The whole file: the server doesn't read parts
                mWhole = true;
                start = 0;
                if (!mSizeKnown && body.contentLength() >= 0) {
                    mSize = body.contentLength();
                    mSizeKnown = true;
                }
            }
            if (start > from) throw new NotReadable("Answer starts at " + start + ", not " + from);
            InputStream stream = body.byteStream();
            long position = start;
            // An answer from before the part asked for (a server without parts): read up to it
            while (position < from) {
                long skipped = stream.skip(from - position);
                if (skipped <= 0) {
                    if (stream.read() < 0) return false;
                    skipped = 1;
                }
                position += skipped;
            }
            mResponse = response;
            mStream = stream;
            mStreamPosition = position;
            mStreamWhole = code == 200;
            keep = true;
            return true;
        } catch (NumberFormatException e) {
            throw new NotReadable("Unreadable Content-Range for " + url.encodedPath(), e);
        } finally {
            if (!keep) response.close();
        }
    }

    private void closeStream() {
        if (mResponse != null) {
            mResponse.close();
        }
        mResponse = null;
        mStream = null;
        mStreamWhole = false;
    }
}
