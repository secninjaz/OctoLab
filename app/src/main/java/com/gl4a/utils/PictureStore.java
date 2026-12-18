package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import okhttp3.HttpUrl;

/**
 * THE store of profile pictures and project and group logos on the phone (#378), apart from
 * the image client's store of pictures in items: AvatarHandler keeps each picture here at the
 * largest size the app shows it, so it survives restarts and isn't asked for again while it's
 * fresh:
 * <ul>
 * <li>a picture whose address carries its version (GitLab's {@code ?v=}, also added to a
 * group's {@code /avatar} API address from GitLab's data) is used without asking while the
 * version stays the same; a new version is asked for once, conditionally (ETag or date),
 * as GitLab's {@code v} follows the user's, project's or group's record, not only its
 * picture: a "not modified" answer keeps the picture and records the new version;</li>
 * <li>any other (Gravatar, a picture found by a lookup) is used for {@link #UNVERSIONED_MS},
 * then asked for again with GitLab's or Gravatar's ETag or date, so an unchanged picture
 * costs a "not modified" answer only.</li>
 * </ul>
 * The least recently used pictures are removed once the store is over {@link #MAX_BYTES}.
 * Each picture is kept under a scope: its server for profile pictures, the server and
 * account for logos, which can be private to an account.
 * <p>
 * Files: {@code root/scope/ID.png} (one per user or logo, whatever the version), with what
 * it was asked at in {@code ID.meta}. A picture an older version saved without its
 * {@code .meta} is given one ({@link #keptBefore}) and used for a week.
 * Plain Java, so it's tested without a phone.
 */
public final class PictureStore {
    /** How much the store keeps on the phone. */
    public static final long MAX_BYTES = 50L * 1024 * 1024;
    /** How long a picture without a version is used before it's asked for again. */
    public static final long UNVERSIONED_MS = 7L * 24 * 60 * 60 * 1000;
    /** Trimmed down to this share of the limit, so it isn't trimmed again at every picture. */
    private static final double TRIM_TO = 0.9;
    private static final String PICTURE = ".png";
    private static final String META = ".meta";

    /** What a kept picture was asked at, when, and the server's validators for it. */
    public static final class Meta {
        @Nullable public final String url;
        public final long savedAt;
        // Only values a request header may carry; anything else is dropped (OkHttp refuses it)
        @Nullable public final String etag;
        @Nullable public final String lastModified;
        // Had another way than its address (a fallback, e.g. Gravatar for a versioned
        // address that failed): kept for UNVERSIONED_MS like an unversioned one
        public final boolean agesOut;

        public Meta(@Nullable String url, long savedAt, @Nullable String etag,
                @Nullable String lastModified) {
            this(url, savedAt, etag, lastModified, false);
        }

        public Meta(@Nullable String url, long savedAt, @Nullable String etag,
                @Nullable String lastModified, boolean agesOut) {
            this.url = url;
            this.savedAt = savedAt;
            this.etag = headerValue(etag);
            this.lastModified = headerValue(lastModified);
            this.agesOut = agesOut;
        }

        /** The same picture, confirmed unchanged at {@code now}. */
        public Meta confirmedAt(long now) {
            return new Meta(url, now, etag, lastModified, agesOut);
        }

        /**
         * The same picture, confirmed unchanged ("not modified") at {@code now} when asked at
         * {@code askedAt}: its new version recorded, so it isn't asked again (#378).
         */
        public Meta confirmedAt(String askedAt, long now) {
            return new Meta(askedAt, now, etag, lastModified, agesOut);
        }
    }

    /**
     * {@code value} if a request header may carry it (printable ASCII and tabs), else null: a
     * server's ETag or date with other characters made OkHttp throw when it was sent back.
     */
    @Nullable
    static String headerValue(@Nullable String value) {
        if (value == null || value.isEmpty()) return null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if ((c < 0x20 && c != '\t') || c > 0x7e) return null;
        }
        return value;
    }

    private final File mRoot;
    private final long mMaxBytes;
    // Bytes in the store; -1 until counted
    private long mTotal = -1;
    // Scopes removed this run (deleteScope)
    private final java.util.Set<String> mDeleted = new java.util.HashSet<>();

    public PictureStore(File root, long maxBytes) {
        mRoot = root;
        mMaxBytes = maxBytes;
    }

    /** Whether {@code url} carries the picture's version: it changes when the picture does. */
    public static boolean isVersioned(@Nullable String url) {
        HttpUrl parsed = url != null ? HttpUrl.parse(url) : null;
        String version = parsed != null ? parsed.queryParameter("v") : null;
        return version != null && !version.isEmpty();
    }

    /**
     * Whether a kept picture is used without asking. {@code url}: the address it's asked at
     * now, or null when that's only known by asking GitLab (a logo found by a lookup, a
     * picture found by email): then by age alone. A picture saved by an older version
     * ({@link #keptBefore}, its address unknown) also by age alone.
     */
    public static boolean isFresh(@Nullable Meta meta, @Nullable String url, long now) {
        if (meta == null) return false;
        if (url != null && meta.url != null) {
            if (!withoutVersion(url).equals(withoutVersion(meta.url))) return false;
            if (isVersioned(url)) {
                // Another version: asked once, conditionally (canRevalidate)
                if (!url.equals(meta.url)) return false;
                if (!meta.agesOut) return true;
            }
        }
        long age = now - meta.savedAt;
        return age >= 0 && age < UNVERSIONED_MS;
    }

    /**
     * The details given to a picture an older version saved without them (1.6.6 and before),
     * when the store takes it over: used for {@link #UNVERSIONED_MS} from {@code now} without
     * asking, then asked again, so an update doesn't download every saved picture at once
     * (#378). Its address isn't known, so it isn't asked conditionally.
     */
    public static Meta keptBefore(long now) {
        return new Meta(null, now, null, null);
    }

    /** Whether a picture is kept with its details (not one saved by an older version). */
    public synchronized boolean hasMeta(String scope, long id) {
        return metaFile(scope, id).isFile();
    }

    /** Whether asking {@code url} again can be conditional: the same address, with a validator. */
    public static boolean canRevalidate(@Nullable Meta meta, @Nullable String url) {
        return meta != null && url != null && meta.url != null
                && withoutVersion(url).equals(withoutVersion(meta.url))
                && (meta.etag != null || meta.lastModified != null);
    }

    /**
     * {@code url} without GitLab's {@code v}: the same picture's address whatever its version
     * (#378).
     */
    static String withoutVersion(String url) {
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null || parsed.queryParameter("v") == null) return url;
        return parsed.newBuilder().removeAllQueryParameters("v").build().toString();
    }

    /** Where the picture is kept; only a path, so no lock (the main thread reads it). */
    public File pictureFile(String scope, long id) {
        return new File(new File(mRoot, scope), id + PICTURE);
    }

    /** The kept picture's details, or null; marks it used, for the least-recently-used order. */
    @Nullable
    public synchronized Meta use(String scope, long id) {
        File picture = pictureFile(scope, id);
        if (!picture.isFile()) return null;
        //noinspection ResultOfMethodCallIgnored
        picture.setLastModified(System.currentTimeMillis());
        File meta = metaFile(scope, id);
        if (!meta.isFile()) return null;
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(meta)) {
            p.load(in);
        } catch (IOException e) {
            return null;
        }
        long savedAt;
        try {
            savedAt = Long.parseLong(p.getProperty("savedAt", "0"));
        } catch (NumberFormatException e) {
            savedAt = 0;
        }
        return new Meta(p.getProperty("url"), savedAt, p.getProperty("etag"),
                p.getProperty("lastModified"), "true".equals(p.getProperty("agesOut")));
    }

    /**
     * Keeps {@code png} as the picture, then removes the least used ones over the limit. Not
     * into a scope deleted this run (an account removed while its picture was downloading).
     * Written to a new file, then put in place, so a picture is never read half written.
     */
    public synchronized void put(String scope, long id, byte[] png, Meta meta) {
        if (isDeleted(scope)) return;
        File picture = pictureFile(scope, id);
        File dir = picture.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
        long before = picture.length() + metaFile(scope, id).length();
        File temp = new File(dir, id + PICTURE + ".tmp");
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write(png);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            return;
        }
        if (!temp.renameTo(picture)) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            return;
        }
        writeMeta(scope, id, meta);
        if (mTotal >= 0) {
            mTotal += picture.length() + metaFile(scope, id).length() - before;
        }
        trim();
    }

    /** The picture's details only, e.g. confirmed unchanged by the server. */
    public synchronized void putMeta(String scope, long id, Meta meta) {
        if (isDeleted(scope) || !pictureFile(scope, id).isFile()) return;
        long before = metaFile(scope, id).length();
        writeMeta(scope, id, meta);
        if (mTotal >= 0) mTotal += metaFile(scope, id).length() - before;
    }

    /**
     * Removes every picture of {@code scope} and below, e.g. an account's logos, and keeps
     * downloads still running from putting any back this run.
     */
    public synchronized void deleteScope(String scope) {
        mDeleted.add(scope);
        deleteTree(new File(mRoot, scope));
        mTotal = -1;
    }

    /** Keeps pictures in {@code scope} again, e.g. an account added again after removing it. */
    public synchronized void allowScope(String scope) {
        mDeleted.remove(scope);
    }

    private boolean isDeleted(String scope) {
        for (String deleted : mDeleted) {
            if (scope.equals(deleted) || scope.startsWith(deleted + "/")) return true;
        }
        return false;
    }

    private File metaFile(String scope, long id) {
        return new File(new File(mRoot, scope), id + META);
    }

    private void writeMeta(String scope, long id, Meta meta) {
        Properties p = new Properties();
        if (meta.url != null) p.setProperty("url", meta.url);
        p.setProperty("savedAt", Long.toString(meta.savedAt));
        if (meta.etag != null) p.setProperty("etag", meta.etag);
        if (meta.lastModified != null) p.setProperty("lastModified", meta.lastModified);
        if (meta.agesOut) p.setProperty("agesOut", "true");
        try (OutputStream out = new FileOutputStream(metaFile(scope, id))) {
            p.store(out, null);
        } catch (IOException e) {
            // Without it the picture is asked for again, as one kept before #378
        }
    }

    /** Removes the least recently used pictures while the store is over its limit. */
    synchronized void trim() {
        if (mTotal < 0) mTotal = sizeOf(mRoot);
        if (mTotal <= mMaxBytes) return;
        List<File> pictures = new ArrayList<>();
        collectPictures(mRoot, pictures);
        Collections.sort(pictures, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        long target = (long) (mMaxBytes * TRIM_TO);
        for (File picture : pictures) {
            if (mTotal <= target) break;
            String name = picture.getName();
            File meta = new File(picture.getParentFile(),
                    name.substring(0, name.length() - PICTURE.length()) + META);
            mTotal -= picture.length() + meta.length();
            //noinspection ResultOfMethodCallIgnored
            picture.delete();
            //noinspection ResultOfMethodCallIgnored
            meta.delete();
        }
    }

    private static void collectPictures(File dir, List<File> into) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                collectPictures(child, into);
            } else if (child.getName().endsWith(PICTURE)) {
                into.add(child);
            }
        }
    }

    private static long sizeOf(File file) {
        File[] children = file.listFiles();
        if (children == null) return file.isFile() ? file.length() : 0;
        long total = 0;
        for (File child : children) total += sizeOf(child);
        return total;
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
