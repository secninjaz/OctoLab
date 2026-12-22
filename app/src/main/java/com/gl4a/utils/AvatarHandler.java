package com.gl4a.utils;
import com.gl4a.gitlab.model.GitLabUser;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import androidx.collection.LongSparseArray;
import androidx.collection.LruCache;
import android.text.TextUtils;
import android.util.Log;
import android.view.MenuItem;
import android.widget.ImageView;

import com.gl4a.ServiceFactory;

import okhttp3.OkHttpClient;

public class AvatarHandler {
    private static final String TAG = "GravatarHandler";

    private static final int MAX_CACHED_IMAGE_SIZE = 60; /* dp - maximum gravatar view size used */

    // Logo style: how every project and group logo looks, in lists, headers, group trees and
    // notifications. Change it here only; every path reads these (#246).

    // Corner radius of a logo, its letter tile and its frame, as a fraction of their size —
    // a fraction, not a fixed dp, so the curve is the same at every size (a fixed 8dp frame
    // looked rounder on small rows than on a header, #246).
    private static final float LOGO_CORNER_FRACTION = 0.20f;

    // The frame behind every logo (see newLogoFrame), so white or transparent logos stay
    // visible on any background.
    private static final @ColorInt int LOGO_FRAME_COLOR = 0x26000000;

    // Hairline gap (dp) kept between a project/group logo tile and its surrounding
    // rounded-square frame — shared by both the real-logo path
    // (fitLogoToSquare) and the initials-tile placeholder (DefaultAvatarDrawable) so
    // a loaded logo and its own placeholder look consistent, and neither renders
    // perfectly flush against the frame (which reads as the two shapes merging).
    private static final float LOGO_INSET_DP = 1f;

    // Same hairline gap as LOGO_INSET_DP, but as a fraction of the logo's own resolution —
    // fitLogoToSquare() builds an intermediate bitmap at the SOURCE image's native size (which
    // can be far larger than the ~40dp it's ultimately displayed at, e.g. a 730px-wide fetched
    // logo), and that bitmap gets scaled down afterward by RoundedBitmapDrawable/ImageView. A
    // fixed pixel/dp inset baked into the oversized source washes out to sub-pixel once scaled
    // down — same reason the corner radius is also a fraction, not a fixed dp.
    private static final float LOGO_INSET_FRACTION = 0.025f;

    // A notification's project badge on the author's avatar: its size, and the gap cut around
    // it, as fractions of the icon.
    private static final float BADGE_SIZE_FRACTION = 0.46f;
    private static final float BADGE_GAP_FRACTION = 0.035f;

    private static float logoCornerRadius(float size) {
        return size * LOGO_CORNER_FRACTION;
    }

    // Keyed by cacheKey(): server and id, not the id alone (#356)
    private static LruCache<String, Bitmap> sCache;
    // Keys whose picture was found fresh or downloaded this run, not only read as a
    // placeholder (#378); guarded by AvatarHandler.class
    private static final java.util.Set<String> sConfirmed = new java.util.HashSet<>();
    private static int sNextRequestId = 1;

    private static class Request {
        long id;
        // Where the picture is kept (pictureScope: its server, and for a logo its account) and
        // its cache key (#356, #378)
        String instance;
        String key;
        String url;
        String email;        // used to call /api/v4/avatar?email= if primary URL fails
        String fallbackUrl;  // Gravatar URL, tried if Avatar API also fails
        boolean apiFirst;    // true → try GitLab Avatar API before url (for email-only lookups)
        long projectId;      // > 0 → fetch avatar via GET /projects/{id} (project avatar path)
        // For whom it's loaded, decided when its view was bound: the screen's account, its
        // server and where it's kept; never the account active when it's sent (#378)
        PictureTarget target;
        // true → use rounded-rectangle clip (20% radius) instead of full circle.
        // Square org/group logos have content at the corners; full circle clips them.
        boolean isLogo;
        ArrayList<ViewDelegate> views;
        // The copy saved on the phone, read ahead of the download (#343)
        java.util.concurrent.Future<Bitmap> disk;
        // What the saved copy was asked at and when (PictureStore), read with it (#378)
        volatile PictureStore.Meta meta;
        // No longer wanted: its views show other pictures; the worker leaves it (#378)
        volatile boolean cancelled;

        /** The address it's asked at, or null when only a lookup finds it (#378). */
        @Nullable
        String knownUrl() {
            return apiFirst ? null : url;
        }
    }

    // Saved pictures are read here, one after another, apart from the downloads: on one worker
    // a saved picture waited for every download queued before it, so on a slow connection a
    // list or account picker stayed on initials though its pictures were on the phone (#343)
    private static final java.util.concurrent.ExecutorService sDiskReader =
            java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "AvatarDisk");
                thread.setDaemon(true);
                return thread;
            });

    /** Shows {@code request}'s saved picture as soon as it's read, before any download. */
    private static void readFromDisk(int requestId, Request request) {
        String instance = request.instance;
        long id = request.id;
        request.disk = sDiskReader.submit(() -> {
            Context ctx = com.gl4a.Gl4Application.get();
            // Its details first, read before the worker waits on this (#378)
            request.meta = ctx != null ? store(ctx).use(instance, id) : null;
            Bitmap bitmap = ctx != null ? loadAvatarFromDisk(ctx, instance, id) : null;
            if (bitmap != null) {
                sHandler.obtainMessage(MSG_DISK_LOADED, requestId, 0, bitmap).sendToTarget();
            }
            return bitmap;
        });
    }
    private static final LongSparseArray<Request> sRequests = new LongSparseArray<>();
    private static int sMaxImageSizePx = -1;
    // The largest a picture is shown at (a profile's 60dp, a notification's icon): kept no
    // larger (#378)
    private static int sStoreSizePx = -1;
    private static PictureStore sStore;

    /** THE store of profile pictures and logos on the phone (#378). */
    private static synchronized PictureStore store(Context context) {
        if (sStore == null) {
            sStore = new PictureStore(new File(context.getFilesDir(), "avatars"),
                    PictureStore.MAX_BYTES);
        }
        return sStore;
    }


    /**
     * A commit's author: the account GitLab links the commit to (#244), else the git author by
     * email. The one way to show a commit's author: lists, the About tab, a commit (#319).
     */
    public static void assignCommitAuthorAvatar(ImageView view,
            com.gl4a.gitlab.model.GitLabCommit commit) {
        if (commit.authorUser != null) {
            assignAvatar(view, commit.authorUser);
        } else {
            assignGitAuthorAvatar(view, commit.authorName, commit.authorEmail);
        }
    }

    /** Remembers the account GitLab linked an email's commit to, for every git author (#319). */
    public static void rememberGitAuthor(@Nullable String email, @Nullable GitLabUser user) {
        GitAuthorLinks.put(email, user);
    }

    /**
     * {@link #rememberGitAuthor} for every link of a list (a commit list's authors), in its
     * order, saved once (#389).
     */
    public static void rememberGitAuthors(@Nullable GitAuthorLinks.Batch links) {
        GitAuthorLinks.putAll(links);
    }

    /** Returns the resolved GitLabUser for a commit author email, or null if not yet loaded. */
    /**
     * A git author (commit author, contributor): the avatar of the GitLab account with that
     * email, else Gravatar, else initials. The one way to show a git author (#239).
     */
    public static void assignGitAuthorAvatar(ImageView view, String name, String email) {
        // The account GitLab linked this email to, once any commit of it was linked (#319)
        GitLabUser linked = getCachedUserForEmail(email);
        if (linked != null) {
            assignAvatar(view, linked);
            return;
        }
        GitLabUser author = new GitLabUser();
        author.name = name;
        author.username = email;
        author.email = email;
        assignAvatar(view, author);
    }

    /**
     * Opens the profile of the GitLab account behind a git author: the given account if known,
     * else the one already found for the email, else asks GitLab (#244). The one way to open a
     * git author's profile, used by Commits and Contributors (#239).
     *
     * @param projectPath the project the author committed to, to ask GitLab which account it
     *     links the commit to (works for private emails too); may be null
     * @param sha one of the author's commits; if null, one is looked up by the author's email
     */
    public static void openGitAuthorProfile(Context context, @Nullable GitLabUser known,
            String email, @Nullable String projectPath, long projectId, @Nullable String sha) {
        GitLabUser user = known != null ? known : getCachedUserForEmail(email);
        if (user != null) {
            openProfile(context, user);
            return;
        }
        io.reactivex.Single.fromCallable(() -> resolveGitAuthor(email, projectPath, projectId, sha))
                .subscribeOn(io.reactivex.schedulers.Schedulers.io())
                .observeOn(io.reactivex.android.schedulers.AndroidSchedulers.mainThread())
                .subscribe(found -> {
                    GitAuthorLinks.put(email, found);
                    openProfile(context, found);
                }, error -> android.widget.Toast.makeText(context,
                        com.gl4a.R.string.git_author_no_account,
                        android.widget.Toast.LENGTH_SHORT).show());
    }

    /**
     * A commit's author, from a commit list or the commit screen: the project path comes from
     * the commit's own web URL (GitLab's), never from display names such as "F-Droid/Data",
     * which GitLab can't look up (#244).
     */
    public static void openGitAuthorProfile(Context context,
            com.gl4a.gitlab.model.GitLabCommit commit) {
        String[] project = ApiHelpers.projectFromWebUrl(commit.webUrl);
        openGitAuthorProfile(context, commit.authorUser, commit.authorEmail,
                project != null ? project[0] + "/" + project[1] : null, 0, commit.sha());
    }

    private static void openProfile(Context context, GitLabUser user) {
        android.content.Intent intent = com.gl4a.activities.UserActivity.makeIntent(context, user);
        if (intent != null) context.startActivity(intent);
    }

    /** Blocking. Throws if GitLab links the author to no account the viewer can see. */
    static GitLabUser resolveGitAuthor(String email, @Nullable String projectPath,
            long projectId, @Nullable String sha) throws Exception {
        com.gl4a.gitlab.service.GitLabUserService users = com.gl4a.ServiceFactory.get(
                com.gl4a.gitlab.service.GitLabUserService.class, false);
        String username = null;
        if (projectPath == null && projectId > 0) {
            // The project's real path from GitLab, as GraphQL needs it
            com.gl4a.gitlab.model.GitLabProject project = bodyOf(com.gl4a.ServiceFactory
                    .get(com.gl4a.gitlab.service.GitLabProjectService.class, false)
                    .getProject(projectId).blockingGet());
            if (project != null) projectPath = project.pathWithNamespace;
        }
        // 1. GitLab's own link from the commit to an account, as on GitLab web
        if (projectPath != null) {
            String commit = sha;
            if (commit == null && email != null) {
                java.util.List<com.gl4a.gitlab.model.GitLabCommit> commits = bodyOf(users
                        .getCommitsByAuthor(android.net.Uri.encode(projectPath), email, 1)
                        .blockingGet());
                if (commits != null && !commits.isEmpty()) commit = commits.get(0).id;
            }
            if (commit != null) {
                java.util.Map<String, Object> variables = new java.util.HashMap<>();
                variables.put("path", projectPath);
                variables.put("ref", commit);
                java.util.Map<String, Object> body = new java.util.HashMap<>();
                body.put("query", "query($path: ID!, $ref: String!) { project(fullPath: $path)"
                        + " { repository { commit(ref: $ref) { author { username } } } } }");
                body.put("variables", variables);
                com.gl4a.gitlab.model.GitLabCommitAuthorResponse response = bodyOf(com.gl4a.ServiceFactory
                        .getGraphQL(com.gl4a.gitlab.service.GitLabGraphQLService.class)
                        .getCommitAuthor(body).blockingGet());
                if (response != null) username = response.username();
            }
        }
        // 2. The email itself (public emails only, unless the viewer is an admin)
        if (username == null && email != null) {
            java.util.List<GitLabUser> found = bodyOf(users.searchUsersByTerm(email, 1)
                    .blockingGet());
            if (found != null && !found.isEmpty()) return found.get(0);
        }
        if (username == null) throw new IllegalStateException("No account for " + email);
        // 3. The account itself, by username
        java.util.List<GitLabUser> byName = bodyOf(users.searchUsers(username, 1, 1).blockingGet());
        if (byName == null || byName.isEmpty()) {
            throw new IllegalStateException("No account " + username);
        }
        return byName.get(0);
    }

    /** GitLab said too many requests: lookups wait rather than add to it (#322). */
    public static class RateLimitedException extends RuntimeException {
        /** How long GitLab asks to wait, in milliseconds. */
        public final long retryAfterMs;

        RateLimitedException(long retryAfterMs) {
            super("GitLab's limit on requests was reached");
            this.retryAfterMs = retryAfterMs;
        }
    }

    /** GitLab's Retry-After on a 429, in milliseconds; a minute when it gives none (#322). */
    static long retryAfterMs(retrofit2.Response<?> response) {
        // The one reading of GitLab's Retry-After (#350)
        Long seconds = com.gl4a.ApiRequestException.retryAfterSeconds(response);
        return seconds != null ? Math.max(1, seconds) * 1000L : 60 * 1000L;
    }

    /** A response's body; throws {@link RateLimitedException} on 429 (#322). */
    static <T> T bodyOf(retrofit2.Response<T> response) {
        if (response.code() == 429) throw new RateLimitedException(retryAfterMs(response));
        return response.body();
    }

    public static GitLabUser getCachedUserForEmail(String email) {
        if (email == null || email.isEmpty()) return null;
        // Kept per account until it's logged out (#322)
        return GitAuthorLinks.get(email);
    }

    private static final int MSG_LOAD       = 1;
    private static final int MSG_LOADED     = 2;
    private static final int MSG_DESTROY    = 3;
    private static final int MSG_DISK_LOADED = 4;
    // The server asked to wait (429): the saved copy now, asked again when the wait is over
    private static final int MSG_DEFERRED = 5;
    private static final int MSG_RETRY = 6;
    // The saved copy isn't fresh: asked for only while a view shows it (#378)
    private static final int MSG_NEEDS_NETWORK = 7;
    private static final int MSG_FETCH = 8;
    private static final long RETRY_MARGIN_MS = 1000;
    // Pictures asked again one after another, not all at once into the next "wait" (#378)
    private static final long RETRY_STAGGER_MS = 200;
    private static long sNextRetryAt;

    private static HandlerThread sWorkerThread = null;
    private static Handler sWorkerHandler = null;

    private static final Handler sHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case MSG_DISK_LOADED:
                    // Disk bitmap arrived — show immediately as placeholder, no crossfade.
                    applyDiskPlaceholder(msg.arg1, (Bitmap) msg.obj);
                    break;
                case MSG_LOADED:
                    // arg2 == 1 means the network bitmap differs from disk — crossfade allowed.
                    processResult(msg.arg1, (Bitmap) msg.obj, msg.arg2 == 1);
                    if (sRequests.size() == 0) {
                        sendEmptyMessageDelayed(MSG_DESTROY, 3000);
                    }
                    break;
                case MSG_DESTROY:
                    shutdownWorker();
                    break;
                case MSG_DEFERRED:
                    if (!keepShownViews(msg.arg1)) break;
                    showSavedCopy(msg.arg1);
                    long at = Math.max(
                            android.os.SystemClock.uptimeMillis() + (Long) msg.obj
                                    + RETRY_MARGIN_MS,
                            sNextRetryAt + RETRY_STAGGER_MS);
                    sNextRetryAt = at;
                    sendMessageAtTime(obtainMessage(MSG_RETRY, msg.arg1, 0), at);
                    break;
                case MSG_RETRY:
                    retry(msg.arg1);
                    break;
                case MSG_NEEDS_NETWORK:
                    fetchIfShown(msg.arg1, (Request) msg.obj);
                    break;
            }
        }

        /**
         * After the server's wait (#378): the picture asked for again, for the views still
         * showing it; none left (each since showing another picture) → nothing asked.
         */
        private void retry(int requestId) {
            Request request = sRequests.get(requestId);
            if (request == null || !keepShownViews(requestId)) return;
            worker().obtainMessage(MSG_FETCH, requestId, 0, request).sendToTarget();
        }

        /**
         * Its saved copy isn't fresh (#378): asked for if a view shows it now, after the
         * layout that bound it, else once one of its views comes on screen (a row bound
         * ahead of scrolling), and not at all for rows recycled meanwhile.
         */
        private void fetchIfShown(int requestId, Request request) {
            if (sRequests.get(requestId) != request || request.cancelled) return;
            for (ViewDelegate view : request.views) {
                if (view.isShown()) {
                    worker().obtainMessage(MSG_FETCH, requestId, 0, request).sendToTarget();
                    return;
                }
            }
            sRequests.remove(requestId);
            for (ViewDelegate view : request.views) {
                view.whenShown(() -> resume(request, view));
            }
            if (sRequests.size() == 0) {
                sendEmptyMessageDelayed(MSG_DESTROY, 3000);
            }
        }

        /**
         * Leaves only the views still on screen in a deferred request: not one taken off its
         * window, or on a screen that's closing. None left: the request is dropped, and the
         * worker stopped as after a load. Whether any are left (#378).
         */
        private boolean keepShownViews(int requestId) {
            Request request = sRequests.get(requestId);
            if (request == null) return false;
            for (int i = request.views.size() - 1; i >= 0; i--) {
                if (!request.views.get(i).isShown()) request.views.remove(i);
            }
            if (!request.views.isEmpty()) return true;
            sRequests.remove(requestId);
            if (sRequests.size() == 0) {
                sendEmptyMessageDelayed(MSG_DESTROY, 3000);
            }
            return false;
        }

        private void applyDiskPlaceholder(int requestId, Bitmap diskBitmap) {
            Request request = sRequests.get(requestId);
            if (request == null || diskBitmap == null) return;
            // In memory as a placeholder only: not used without checking it's fresh (#378)
            remember(request.key, diskBitmap, false);
            // Apply the same logo treatment as processResult so disk-cache hits render
            // identically to network-loaded bitmaps (fixes first-load circle crop).
            Bitmap toDisplay = request.isLogo ? fitLogoToSquare(diskBitmap) : diskBitmap;
            float radius = request.isLogo
                    ? logoCornerRadius(Math.max(toDisplay.getWidth(), toDisplay.getHeight()))
                    : Math.max(toDisplay.getWidth() / 2, toDisplay.getHeight() / 2);
            Resources res = request.views.get(0).getContext().getResources();
            RoundedBitmapDrawable d = RoundedBitmapDrawableFactory.create(res, toDisplay);
            d.setCornerRadius(radius);
            d.setAntiAlias(true);
            for (ViewDelegate view : request.views) {
                view.setDrawable(d);
            }
        }

        private void processResult(int requestId, Bitmap bitmap, boolean changed) {
            final Request request = sRequests.get(requestId);
            if (request != null) {
                if (bitmap != null) {
                    // Found fresh, or downloaded (or confirmed unchanged) now
                    remember(request.key, bitmap, true);
                    for (ViewDelegate view : request.views) {
                        // The same as the saved copy shown: only a view that joined after it
                        // was shown, still on initials (#378)
                        if (changed || view.getDrawable() instanceof DefaultAvatarDrawable) {
                            if (request.isLogo) {
                                Bitmap logo = fitLogoToSquare(bitmap);
                                applyAvatarToView(view, logo, true,
                                        logoCornerRadius(Math.max(logo.getWidth(), logo.getHeight())));
                            } else {
                                applyAvatarToView(view, bitmap);
                            }
                        }
                    }
                } else {
                    // Its refresh failed (an error, a timeout, no network): the saved copy
                    // counts as checked for this run, so rebinding its row doesn't ask again
                    // and again (#378, rule 25); the next run asks again
                    Bitmap kept = showSavedCopy(requestId);
                    if (kept != null) remember(request.key, kept, true);
                }
                for (ViewDelegate view : request.views) {
                    if (view.request() == request) view.setRequest(null);
                }
            }
            sRequests.remove(requestId);
        }

        /**
         * Network failed — apply cached bitmap (LruCache or disk) so views never stay on
         * initials when a cached avatar exists from a previous session.
         */
        @Nullable
        private Bitmap showSavedCopy(int requestId) {
            final Request request = sRequests.get(requestId);
            if (request == null || request.views.isEmpty()) return null;
            Bitmap fallback;
            synchronized (AvatarHandler.class) {
                fallback = (sCache != null) ? sCache.get(request.key) : null;
            }
            if (fallback == null && request.disk != null && request.disk.isDone()) {
                // The copy already read off the main thread (#343), not read again here
                try {
                    fallback = request.disk.get();
                } catch (Exception e) {
                    // No saved copy to show
                }
            }
            if (fallback == null && (request.disk == null || !request.disk.isDone())) {
                Context ctx = com.gl4a.Gl4Application.get();
                fallback = (ctx != null)
                        ? loadAvatarFromDisk(ctx, request.instance, request.id) : null;
                if (fallback != null) {
                    remember(request.key, fallback, false);
                }
            }
            if (fallback != null) {
                applyDiskPlaceholder(requestId, fallback);
            }
            return fallback;
        }
    };

    /** The worker that reads and downloads pictures, started if it isn't running. */
    private static Handler worker() {
        sHandler.removeMessages(MSG_DESTROY);
        if (sWorkerThread == null) {
            sWorkerThread = new HandlerThread("GravatarLoader");
            sWorkerThread.start();
            sWorkerHandler = new WorkerHandler(sWorkerThread.getLooper());
        }
        return sWorkerHandler;
    }

    /** Starts loading {@code request}'s picture: its saved copy, then, if not fresh, GitLab. */
    private static void startLoading(int requestId, Request request) {
        sRequests.put(requestId, request);
        for (ViewDelegate view : request.views) view.setRequest(request);
        Handler worker = worker();
        readFromDisk(requestId, request);
        worker.obtainMessage(MSG_LOAD, requestId, 0, request).sendToTarget();
    }

    /** {@code view} joins {@code request}, already loading the same picture. */
    private static void join(Request request, ViewDelegate view) {
        if (!request.views.contains(view)) request.views.add(view);
        view.setRequest(request);
    }

    /**
     * A row bound off screen came on screen (#378): its picture asked for now, unless the row
     * shows another one since, or it already loaded or is loading. Its saved copy, put in
     * memory as a placeholder, doesn't count: it was found not fresh.
     */
    private static void resume(Request request, ViewDelegate view) {
        if (view.request() != request) return;
        Request loading = getRequestForKey(request.key);
        if (loading != null) {
            join(loading, view);
            return;
        }
        Bitmap cached = loadBitmapFromCache(view.getContext(), request.key);
        if (cached != null) {
            view.setRequest(null);
            if (request.isLogo) {
                Bitmap logo = fitLogoToSquare(cached);
                applyAvatarToView(view, logo, false,
                        logoCornerRadius(Math.max(logo.getWidth(), logo.getHeight())));
            } else {
                applyAvatarToView(view, cached, false);
            }
            return;
        }
        request.views.clear();
        request.views.add(view);
        request.cancelled = false;
        int requestId = sNextRequestId++;
        sRequests.put(requestId, request);
        worker().obtainMessage(MSG_FETCH, requestId, 0, request).sendToTarget();
    }

    public static void assignAvatar(ImageView view, GitLabUser user) {
        if (user == null) {
            assignAvatarInternal(new ImageViewDelegate(view), null, 0, null, null);
            return;
        }
        if (user.id() == 0L) {
            // No user ID — use email-based lookup (GitLab Avatar API → Gravatar) if available.
            if (user.email != null && !user.email.isEmpty()) {
                assignAvatarByEmail(view, user.name != null ? user.name : user.login(), user.email);
            } else {
                assignAvatarInternal(new ImageViewDelegate(view), null, 0, null, null);
            }
            return;
        }
        // Persist the avatar URL and display name so both are available when this account
        // is shown as an inactive MenuItem in the drawer (which has no GitLabUser object).
        String avatarUrl = user.avatarUrl();
        // Only the active account's own user, kept under the account's key: any user shown
        // was kept under their username, so a namesake on another server overwrote an
        // account's picture and name (#318)
        Accounts.Account me = Accounts.active();
        if (Accounts.isAccount(me, user)) {
            if (avatarUrl != null) {
                com.gl4a.Gl4Application.get().updateStoredAvatarUrl(me.key, avatarUrl);
            }
            if (user.name() != null) {
                com.gl4a.Gl4Application.get().updateStoredName(me.key, user.name());
            }
        }
        // Pass email so we can fall back to Gravatar if the instance avatar fails.
        assignAvatarInternal(new ImageViewDelegate(view), user.login(), user.id(),
                avatarUrl, user.email);
    }

    public static void assignAvatar(ImageView view, String userName, long userId, String url) {
        assignAvatarInternal(new ImageViewDelegate(view), userName, userId, url, null, false,
                targetOf(view));
    }

    /**
     * An account's own picture, e.g. in an account picker: shown for that account, so it goes
     * with that account's sign-in, on its own server only (#378), and is kept under that
     * server, as its ids are its own (#356).
     */
    public static void assignAccountAvatar(ImageView view, String login, long userId,
            String url) {
        assignAvatarInternal(new ImageViewDelegate(view), login, userId, url, null, false,
                target(login));
    }

    /**
     * Like {@link #assignAvatar} but uses a rounded-rectangle clip (20% corner radius) instead
     * of a full circle. Use for project/group logos whose content extends to the image corners.
     */
    private static void assignAvatarLogo(ImageView view, String name, long key, String url,
            PictureTarget target) {
        assignAvatarInternal(new ImageViewDelegate(view), name, key, url, null, true, target);
    }

    // ── For whom (#378) ──────────────────────────────────────────────────────
    // A picture is loaded for the account of the screen its view is on (ScreenAccount), taken
    // when the view is bound; a drawer row, an account picker and a notification name their
    // own account. Its server, lookups, sign-in and store folder all follow from it.

    private static final PictureTarget.Accounts ACCOUNTS = new PictureTarget.Accounts() {
        @Override
        public String serverOf(String login) {
            return ServiceFactory.serverOf(login);
        }

        @Override
        public String folderOf(String server) {
            return instanceFolder(server);
        }
    };

    /**
     * THE way a view shows only initials (no picture to load): it leaves the request it was
     * waiting on first, so a recycled row doesn't get the previous item's picture when that
     * request ends (#378).
     */
    private static void showInitials(ImageView view, Drawable tile) {
        removeOldRequest(new ImageViewDelegate(view));
        view.setImageDrawable(tile);
    }

    /**
     * THE way a view that may have shown a picture shows a plain icon instead (0: nothing), as
     * {@link #showInitials}: a recycled bookmark row whose author's picture was still loading
     * doesn't get it over its type's icon when that request ends (#379). Every icon is drawn
     * at list_type_icon_size, centred in the picture's place, whatever its own size, never
     * stretched to a larger picture's size; a view that shows pictures again sets its scale
     * type back (BookmarkActions.bindIcon).
     */
    public static void showIcon(ImageView view, @androidx.annotation.DrawableRes int icon) {
        removeOldRequest(new ImageViewDelegate(view));
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Drawable drawable = icon != 0
                ? androidx.appcompat.content.res.AppCompatResources.getDrawable(
                        view.getContext(), icon)
                : null;
        if (drawable != null) {
            int size = view.getResources().getDimensionPixelSize(
                    com.gl4a.R.dimen.list_type_icon_size);
            android.graphics.drawable.LayerDrawable sized =
                    new android.graphics.drawable.LayerDrawable(new Drawable[] { drawable });
            sized.setLayerSize(0, size, size);
            view.setImageDrawable(sized);
        } else {
            view.setImageDrawable(null);
        }
    }

    /** The pictures of {@code login}'s account; null: no account (nothing signed in). */
    static PictureTarget target(@Nullable String login) {
        return PictureTarget.of(login, ACCOUNTS);
    }

    /** The pictures of the account of the screen {@code view} is on. */
    private static PictureTarget targetOf(android.view.View view) {
        return target(ScreenAccount.loginOf(view.getContext()));
    }

    // Cache keys: users by their ID; group logos, project logos and email avatars each in a range
    // of their own, so a user, a group and a project with the same number never share a cached
    // bitmap or a request (a group's logo showed user #5's missing avatar, #234)
    private static final long GROUP_LOGO_KEYS = 1L << 42;
    private static final long PROJECT_LOGO_KEYS = 2L << 42;
    private static final long EMAIL_KEYS = 3L << 42;
    private static final long KEY_ID_MASK = (1L << 42) - 1;

    private static long groupLogoKey(long groupId) {
        return GROUP_LOGO_KEYS + groupId;
    }

    private static long projectLogoKey(long projectId) {
        return PROJECT_LOGO_KEYS + projectId;
    }

    /**
     * Loads an avatar for a git author who has no GitLab user account (e.g. commit authors).
     * Order: GitLab Avatar API (/api/v4/avatar?email=) → Gravatar → initials.
     * The API is tried first because it returns the actual instance profile picture; Gravatar
     * is the fallback for authors who have no account on this instance.
     */
    public static void assignAvatarByEmail(ImageView view, String userName, String email) {
        if (email == null || email.trim().isEmpty()) {
            showInitials(view, new DefaultAvatarDrawable(userName, null));
            return;
        }
        // Derive a stable, always-positive cache key so the userId <= 0 guard is bypassed.
        long cacheId = EMAIL_KEYS + ((long) email.toLowerCase(java.util.Locale.ROOT).trim()
                .hashCode() & 0x7FFF_FFFFL) + 1L;

        ImageViewDelegate delegate = new ImageViewDelegate(view);
        removeOldRequest(delegate);

        // The screen's account's server: the address is looked up there (#356, #378)
        PictureTarget target = targetOf(view);
        if (!target.sends()) {
            view.setImageDrawable(new DefaultAvatarDrawable(userName, email));
            return;
        }
        String instance = target.userScope;
        String key = cacheKey(instance, cacheId);
        Bitmap cached = loadBitmapFromCache(view.getContext(), key);
        if (cached != null) {
            applyAvatarToView(delegate, cached, false);
            return;
        }

        view.setImageDrawable(new DefaultAvatarDrawable(userName, email));
        showKeptCopy(delegate, key, false);

        Request existing = getRequestForKey(key);
        if (existing != null) {
            join(existing, delegate);
            return;
        }

        int requestId = sNextRequestId++;
        Request request = new Request();
        request.id = cacheId;
        request.instance = instance;
        request.key = key;
        request.url = buildGravatarUrl(email); // Gravatar as fallback when API fails
        request.email = email;
        request.apiFirst = true;
        request.fallbackUrl = null;
        request.target = target;
        request.views = new ArrayList<>();
        request.views.add(delegate);
        startLoading(requestId, request);
    }

    /**
     * THE project logo for every screen and notification (#172, #176). Do not derive project
     * logos anywhere else. Order: the project's own avatar; its parent group's avatar (via the
     * API avatar endpoint, as group /uploads/ URLs 401 without a session cookie); if the
     * project data is slim (e.g. from the Todos API) or the project sits in a nested group,
     * GET /projects/:id and walk up the ancestor groups (cached per project); else the
     * initials tile of the project's own name. Show it in a {@link com.gl4a.widget.LogoImageView}.
     */
    public static void assignProjectLogo(ImageView view, com.gl4a.gitlab.model.GitLabProject project) {
        String name = projectLogoName(project);
        // The screen's account's: its server's ids and addresses (#378)
        PictureTarget target = targetOf(view);
        String inlineUrl = target.sends() ? inlineProjectLogoUrl(project, target) : null;
        if (inlineUrl != null) {
            assignAvatarLogo(view, name, inlineLogoId(project), inlineUrl, target);
        } else if (target.sends() && needsProjectLogoLookup(project)) {
            assignProjectLogoByLookup(view, name, project.id, target);
        } else {
            showInitials(view, new DefaultAvatarDrawable(name, null, true));
        }
    }

    /**
     * {@link #assignProjectLogo} as a Bitmap, for notifications. Same decision, same result,
     * drawn as the app draws it on its frame (see {@link #renderLogoTile}).
     * Performs blocking network I/O — call from a background thread only.
     */
    public static Bitmap loadProjectLogoSynchronously(
            @Nullable com.gl4a.gitlab.model.GitLabProject project, int placeholderSizePx,
            @Nullable String accountLogin) {
        String name = project != null ? projectLogoName(project) : "GitLab";
        long id = project != null ? project.id : 0;
        // The notification's own account, not the active one: they can be on different
        // instances, and project ids are per instance (#182). As that account, signed in on
        // its own server only, and kept with the app's own logos for it (#378)
        PictureTarget target = target(accountLogin);
        if (project != null && target.sends()) {
            String scope = target.logoScope;
            String inlineUrl = inlineProjectLogoUrl(project, target);
            Bitmap bitmap = null;
            if (inlineUrl != null) {
                bitmap = loadKept(scope, inlineLogoId(project),
                        makeUrl(target.absolute(inlineUrl)), null, target);
            } else if (needsProjectLogoLookup(project)) {
                bitmap = loadKept(scope, Long.MIN_VALUE / 2 + project.id, null,
                        () -> fetchProjectAvatarUrl(project.id, target), target);
            }
            if (bitmap != null) return renderLogoTile(bitmap, name, id, placeholderSizePx);
        }
        return renderLogoTile(null, name, id, placeholderSizePx);
    }

    /** Finds a picture's address by asking GitLab (a logo up the groups, #378). */
    private interface Lookup {
        @Nullable
        String url() throws IOException;
    }

    /**
     * THE way a picture is had outside a view (notifications), blocking: the store's copy
     * while it's fresh, without asking; else asked for (conditionally where the server allows)
     * and kept; the saved copy if that fails (#378). In memory too.
     *
     * @param knownUrl the address it's asked at; null → found by {@code lookup}
     */
    @Nullable
    private static Bitmap loadKept(String scope, long id, @Nullable String knownUrl,
            @Nullable Lookup lookup, PictureTarget target) {
        Context ctx = com.gl4a.Gl4Application.get();
        String key = cacheKey(scope, id);
        Bitmap cached = loadBitmapFromCache(ctx, key);
        if (cached != null) return cached;
        PictureStore.Meta kept = store(ctx).use(scope, id);
        Bitmap saved = loadAvatarFromDisk(ctx, scope, id);
        Bitmap bitmap = saved;
        boolean confirmed = saved != null
                && PictureStore.isFresh(kept, knownUrl, System.currentTimeMillis());
        if (!confirmed) {
            try {
                String url = knownUrl != null ? knownUrl : lookup != null ? lookup.url() : null;
                // Asked conditionally only with a saved copy: GitLab's "not changed" (304)
                // leaves nothing to show without one
                Fetched got = url != null
                        ? fetchPicture(url, target, saved != null ? kept : null) : null;
                if (got != null) {
                    bitmap = keep(scope, id, got, saved, knownUrl);
                    confirmed = bitmap != null;
                }
            } catch (IOException | RuntimeException e) {
                // Also an answer OkHttp can't take (a header it refuses): the saved copy, and
                // the next run tries again rather than failing for good (#378)
                Log.d(TAG, "Picture not loaded, the saved one used, for id=" + id, e);
            }
        }
        if (bitmap != null) {
            remember(key, bitmap, confirmed);
        }
        return bitmap;
    }

    /** The name the initials tile uses: always the project's own name (#176). */
    private static String projectLogoName(com.gl4a.gitlab.model.GitLabProject project) {
        if (project.name != null && !project.name.isEmpty()) return project.name;
        return project.path != null ? project.path : "";
    }

    /** A logo URL available in the project data itself, or null. */
    @Nullable
    private static String inlineProjectLogoUrl(com.gl4a.gitlab.model.GitLabProject project,
            PictureTarget target) {
        if (project.avatarUrl != null && !project.avatarUrl.isEmpty()) return project.avatarUrl;
        if (project.namespace != null && "group".equals(project.namespace.kind)
                && project.namespace.avatarUrl != null && !project.namespace.avatarUrl.isEmpty()
                && project.namespace.id > 0) {
            return target.groupAvatarUrl(project.namespace.id, project.namespace.avatarUrl);
        }
        return null;
    }

    private static long inlineLogoId(com.gl4a.gitlab.model.GitLabProject project) {
        // A project's own logo, else its group's: the same key as the group's own logo
        return project.avatarUrl != null && !project.avatarUrl.isEmpty()
                ? projectLogoKey(project.id) : groupLogoKey(project.namespace.id);
    }

    /**
     * Whether the logo may be further up than the project data shows: slim data without a
     * namespace (Todos API), or a namespace that is itself a subgroup.
     */
    private static boolean needsProjectLogoLookup(com.gl4a.gitlab.model.GitLabProject project) {
        if (project.id <= 0) return false;
        if (project.namespace == null) return true;
        return "group".equals(project.namespace.kind)
                && project.namespace.parentId != null && project.namespace.parentId > 0;
    }

    /**
     * The single group logo derivation (#172): the group's avatar via the API avatar endpoint
     * (group /uploads/ URLs return 401 without a session cookie), else the initials tile.
     * Show it in a {@link com.gl4a.widget.LogoImageView}.
     */
    public static void assignGroupLogo(ImageView view, com.gl4a.gitlab.model.GitLabGroup group) {
        // The screen's account's server and group id (#378); the address is
        // PictureTarget.groupAvatarUrl, the API's, with GitLab's version (#313, #378)
        PictureTarget target = targetOf(view);
        if (target.sends() && group.avatarUrl != null && !group.avatarUrl.isEmpty()
                && group.id > 0) {
            String groupAvatarUrl = target.groupAvatarUrl(group.id, group.avatarUrl);
            assignAvatarLogo(view, group.name, groupLogoKey(group.id), groupAvatarUrl, target);
        } else {
            showInitials(view, new DefaultAvatarDrawable(group.name, null, true));
        }
    }

    /** Async GET /projects/:id + ancestor walk for {@link #assignProjectLogo}; cached per project. */
    private static void assignProjectLogoByLookup(ImageView view, String projectName,
            long projectId, PictureTarget target) {
        if (projectId <= 0) {
            showInitials(view, new DefaultAvatarDrawable(projectName, null, true));
            return;
        }
        // Use a large negative offset so project IDs don't collide with user IDs in the cache.
        long cacheId = Long.MIN_VALUE / 2 + projectId;

        ImageViewDelegate delegate = new ImageViewDelegate(view);
        removeOldRequest(delegate);

        // Project ids are per server: the screen's account's (#356); a logo may be private to
        // it, so kept per account (#378)
        String instance = target.logoScope;
        String key = cacheKey(instance, cacheId);
        Bitmap cached = loadBitmapFromCache(view.getContext(), key);
        if (cached != null) {
            // Project avatar — rounded-square clip (20% radius), matching RepositoryAdapter.
            Bitmap logo = fitLogoToSquare(cached);
            applyAvatarToView(delegate, logo, false,
                    logoCornerRadius(Math.max(logo.getWidth(), logo.getHeight())));
            return;
        }

        view.setImageDrawable(new DefaultAvatarDrawable(projectName, projectId, true));
        showKeptCopy(delegate, key, true);

        Request existing = getRequestForKey(key);
        if (existing != null) {
            join(existing, delegate);
            return;
        }

        int requestId = sNextRequestId++;
        Request request = new Request();
        request.id = cacheId;
        request.instance = instance;
        request.key = key;
        request.projectId = projectId;
        request.apiFirst = true; // worker checks projectId > 0 and uses project path
        request.isLogo = true; // project avatar — rounded-square, not a full circle
        request.target = target;
        request.views = new ArrayList<>();
        request.views.add(delegate);
        startLoading(requestId, request);
    }

    /**
     * A user avatar as a round bitmap, as the app shows avatars, for places that take a plain
     * bitmap rather than a drawable (notification icons).
     */
    public static Bitmap toCircle(Bitmap src) {
        if (src == null) return null;
        int size = Math.min(src.getWidth(), src.getHeight());
        Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        android.graphics.Paint paint = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        paint.setXfermode(new android.graphics.PorterDuffXfermode(
                android.graphics.PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(src, (size - src.getWidth()) / 2f, (size - src.getHeight()) / 2f, paint);
        return result;
    }

    /**
     * A notification icon showing both who and where: the round {@code avatar} with the project
     * {@code logo} (from {@link #loadProjectLogoSynchronously}, already on its frame) as a badge
     * on its bottom-right corner. A transparent gap around the badge is cut into the avatar so
     * the two don't run together on any background. Either may be null.
     */
    public static Bitmap withProjectBadge(Bitmap avatar, Bitmap logo, int sizePx) {
        if (avatar == null) return logo;
        Bitmap round = toCircle(avatar);
        if (logo == null) return round;
        Bitmap result = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(round, null, new android.graphics.RectF(0, 0, sizePx, sizePx), paint);

        int badge = Math.round(sizePx * BADGE_SIZE_FRACTION);
        Bitmap badgeBitmap = Bitmap.createBitmap(badge, badge, Bitmap.Config.ARGB_8888);
        new Canvas(badgeBitmap).drawBitmap(logo, null,
                new android.graphics.RectF(0, 0, badge, badge), paint);

        // Clear a gap around the badge's shape, then draw the badge into it
        float left = sizePx - badge, top = sizePx - badge;
        float gap = Math.max(2f, sizePx * BADGE_GAP_FRACTION);
        Bitmap shape = badgeBitmap.extractAlpha();
        Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
        clear.setXfermode(new android.graphics.PorterDuffXfermode(
                android.graphics.PorterDuff.Mode.DST_OUT));
        for (int angle = 0; angle < 360; angle += 30) {
            double rad = Math.toRadians(angle);
            canvas.drawBitmap(shape, left + (float) (gap * Math.cos(rad)),
                    top + (float) (gap * Math.sin(rad)), clear);
        }
        canvas.drawBitmap(shape, left, top, clear);
        canvas.drawBitmap(badgeBitmap, left, top, paint);
        return result;
    }

    /**
     * A project logo as the app shows it — the logo, or its letter tile when {@code logo} is
     * null, on the logo frame — as a plain bitmap for notifications. The notification shade
     * follows the system's light/dark mode, not the app's theme, so the frame's background and
     * the letter tile's colours are the app's own for the system's mode (#246).
     */
    private static Bitmap renderLogoTile(@Nullable Bitmap logo, String name, long projectId,
            int sizePx) {
        Resources res = systemThemedResources();
        Bitmap result = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        android.graphics.RectF rect = new android.graphics.RectF(0, 0, sizePx, sizePx);
        float radius = logoCornerRadius(sizePx);

        // The frame over the surface it sits on in the app
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColor(res.getColor(com.gl4a.R.color.theme_surface));
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setColor(LOGO_FRAME_COLOR);
        canvas.drawRoundRect(rect, radius, radius, paint);

        if (logo != null) {
            // Kept within the frame's rounded shape, as RoundedBitmapDrawable does in the app
            paint.setColor(0xff000000);
            paint.setXfermode(new android.graphics.PorterDuffXfermode(
                    android.graphics.PorterDuff.Mode.SRC_ATOP));
            canvas.drawBitmap(fitLogoToSquare(logo), null, rect, paint);
        } else {
            DefaultAvatarDrawable tile = new DefaultAvatarDrawable(name,
                    projectId > 0 ? projectId : null, true, res);
            tile.setBounds(0, 0, sizePx, sizePx);
            tile.draw(canvas);
        }
        return result;
    }

    /** The app's resources in the system's light/dark mode rather than the app's theme. */
    private static Resources systemThemedResources() {
        Context app = com.gl4a.Gl4Application.get();
        android.content.res.Configuration config =
                new android.content.res.Configuration(app.getResources().getConfiguration());
        int nightMask = android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        config.uiMode = (config.uiMode & ~nightMask)
                | (Resources.getSystem().getConfiguration().uiMode & nightMask);
        return app.createConfigurationContext(config).getResources();
    }

    /**
     * The frame behind every project and group logo: a translucent rounded square with the
     * logo's own corner curve at any size. {@link com.gl4a.widget.LogoImageView} uses it.
     */
    /**
     * THE way a view gets the logo frame, or loses it (#286): LogoImageView always has it; a view
     * that shows either a user's round avatar or a logo (the bookmark list) switches it per row.
     */
    public static void setLogoFrame(android.view.View view, boolean on) {
        view.setBackground(on ? newLogoFrame() : null);
    }

    public static Drawable newLogoFrame() {
        return new LogoFrameDrawable();
    }

    private static class LogoFrameDrawable extends Drawable {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF mRect = new android.graphics.RectF();

        LogoFrameDrawable() {
            mPaint.setColor(LOGO_FRAME_COLOR);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            mRect.set(getBounds());
            float radius = logoCornerRadius(Math.min(mRect.width(), mRect.height()));
            canvas.drawRoundRect(mRect, radius, radius, mPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(android.graphics.Color.alpha(LOGO_FRAME_COLOR) * alpha / 255);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            mPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    public static void assignAvatar(Context context, MenuItem item,
            String userName, long userId) {
        // Look up the stored avatar URL so inactive accounts can also do a network fetch
        // and benefit from the disk cache across sessions.
        String avatarUrl = com.gl4a.Gl4Application.get().getAvatarUrlForLogin(userName);
        // A relative URL (common for self-hosted instances) must resolve against THIS
        // account's own instance, not whichever instance happens to be globally active —
        // the drawer can show accounts from a different instance than the active one.
        // Resolving it here, before it reaches the shared fetch pipeline, means every
        // other caller (project logos, comment authors, etc., which pass usernames that
        // aren't necessarily one of the app's own logged-in accounts) is unaffected.
        String instanceUrl = com.gl4a.Gl4Application.get().getInstanceUrlForLogin(userName);
        if (avatarUrl != null && avatarUrl.startsWith("/")) {
            avatarUrl = instanceUrl + avatarUrl;
        }
        // Kept under the account's own server too: its user id is that server's (#356); shown
        // for that account, so only its own server gets its sign-in (#378)
        assignAvatarInternal(new MenuItemDelegate(context, item), userName, userId, avatarUrl,
                null, false, target(userName));
    }

    /**
     * @param account the account {@code user} is shown for (a notification's own account): the
     *                picture goes with its sign-in, on its own server only (#378), and is kept
     *                under that server, as user ids are per server (#356)
     */
    public static Bitmap loadUserAvatarSynchronously(Context context, GitLabUser user,
            @Nullable String account) {
        if (user == null) {
            return null;
        }
        PictureTarget target = target(account);
        if (!target.sends()) return null;
        String instance = target.userScope;
        Bitmap cachedBitmap = loadBitmapFromCache(context, cacheKey(instance, user.id()));
        if (cachedBitmap != null) {
            return cachedBitmap;
        }
        String avatarUrl = user.avatarUrl() != null
                ? makeUrl(target.absolute(user.avatarUrl())) : null;
        if (avatarUrl == null) return null;
        // From the store while fresh, as in the app (#378)
        return loadKept(instance, user.id(), avatarUrl, null, target);
    }

    // ── Avatars in web views (#392) ─────────────────────────────────────────
    // A comment card in a web view (WebCommentCards) shows its author's avatar at a made-up
    // address the app answers (WebViewImages.intercept), from the same store, sign-in and
    // initials as an avatar in a row: one the app already keeps is shown without asking.

    /** The made-up host a web view asks for a user's avatar at; answered by the app. */
    static final String WEB_AVATAR_HOST = "avatar.octolab.invalid";

    /**
     * The address a web view shows {@code user}'s avatar at (answered by {@link #webAvatar}):
     * a token the app made, standing for the user (id, username, avatar address). Only
     * addresses made here are answered, so a note's own HTML on the page can't name another
     * user's id with a picture of its choosing and have it kept as theirs.
     */
    public static String webAvatarUrl(@Nullable GitLabUser user) {
        WebAvatar avatar = user != null
                ? new WebAvatar(user.id(), user.login(), user.avatarUrl())
                : new WebAvatar(0, null, null);
        return new okhttp3.HttpUrl.Builder().scheme("https").host(WEB_AVATAR_HOST)
                .addPathSegment("user").addQueryParameter("t", webAvatarToken(avatar))
                .build().toString();
    }

    /** A user a web view's avatar address stands for ({@link #webAvatarUrl}). */
    static final class WebAvatar {
        final long id;
        @Nullable
        final String login;
        @Nullable
        final String url;

        WebAvatar(long id, @Nullable String login, @Nullable String url) {
            this.id = id;
            this.login = login;
            this.url = url;
        }

        String key() {
            return id + "\n" + (login != null ? login : "") + "\n" + (url != null ? url : "");
        }
    }

    // The addresses the app made (#392): token -> user, and each user's token, so the same
    // user keeps one address (one picture in the web view's own cache). The oldest go first.
    private static final int WEB_AVATAR_TOKENS = 4096;
    private static final java.security.SecureRandom WEB_AVATAR_RANDOM =
            new java.security.SecureRandom();
    private static final java.util.Map<String, String> sWebAvatarTokens =
            new java.util.HashMap<>();
    private static final java.util.Map<String, WebAvatar> sWebAvatars =
            new java.util.LinkedHashMap<String, WebAvatar>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, WebAvatar> eldest) {
                    if (size() <= WEB_AVATAR_TOKENS) return false;
                    sWebAvatarTokens.remove(eldest.getValue().key());
                    return true;
                }
            };

    private static String webAvatarToken(WebAvatar avatar) {
        synchronized (sWebAvatars) {
            String key = avatar.key();
            String token = sWebAvatarTokens.get(key);
            if (token != null && sWebAvatars.get(token) != null) return token;
            byte[] bytes = new byte[16];
            WEB_AVATAR_RANDOM.nextBytes(bytes);
            StringBuilder hex = new StringBuilder(32);
            for (byte b : bytes) hex.append(String.format(java.util.Locale.ROOT, "%02x", b));
            token = hex.toString();
            sWebAvatars.put(token, avatar);
            sWebAvatarTokens.put(key, token);
            return token;
        }
    }

    /** The user the app's avatar address {@code url} stands for; null: not one it made. */
    @Nullable
    static WebAvatar webAvatarOf(@Nullable String url) {
        okhttp3.HttpUrl parsed = url != null ? okhttp3.HttpUrl.parse(url) : null;
        if (parsed == null || !WEB_AVATAR_HOST.equals(parsed.host())) return null;
        String token = parsed.queryParameter("t");
        if (token == null) return null;
        synchronized (sWebAvatars) {
            return sWebAvatars.get(token);
        }
    }

    /** Whether {@code url} is a web view's avatar address ({@link #webAvatarUrl}). */
    public static boolean isWebAvatar(String url) {
        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(url);
        return parsed != null && WEB_AVATAR_HOST.equals(parsed.host());
    }

    /**
     * The answer to a web view's avatar address: the avatar as a row shows it (round), for
     * {@code login}'s account (the web view's screen): from memory or the store while fresh,
     * else asked for with its sign-in on its own server only, as any avatar; the initials
     * when there's none. Blocking: called from shouldInterceptRequest.
     *
     * @param failed the page's authors it couldn't get (kept by WebViewImages, cleared with a
     *               new page): not asked again, shown as initials
     */
    public static android.webkit.WebResourceResponse webAvatar(Context context, String url,
            @Nullable String login, java.util.Set<String> failed) {
        WebAvatar avatar = webAvatarOf(url);
        if (avatar == null) {
            // Not an address the app made (#392), e.g. one written in a note: no picture,
            // nothing asked for or kept
            return new android.webkit.WebResourceResponse("image/png", null, 404, "Not found",
                    new java.util.HashMap<>(), new java.io.ByteArrayInputStream(new byte[0]));
        }
        long id = avatar.id;
        String name = avatar.login;
        String avatarUrl = avatar.url;
        synchronized (AvatarHandler.class) {
            if (sCache == null) initialize(context);
        }
        PictureTarget target = target(login);
        Bitmap bitmap = null;
        if (id > 0 && target.sends()) {
            // One at a time: an author on several notes of a page is asked for once, then
            // found in memory
            synchronized (WEB_AVATAR_LOCK) {
                String instance = target.userScope;
                String key = cacheKey(instance, id);
                bitmap = loadBitmapFromCache(context, key);
                // An author the page couldn't get isn't asked again for its other notes: the
                // initials, until the page is loaded anew
                String known = bitmap == null && avatarUrl != null && !failed.contains(key)
                        ? makeUrl(target.absolute(avatarUrl)) : null;
                if (known != null) {
                    bitmap = loadKept(instance, id, known, null, target);
                    if (bitmap == null) failed.add(key);
                }
            }
        }
        int size = Math.max(sMaxImageSizePx, 1);
        Bitmap shown;
        if (bitmap != null) {
            shown = toCircle(bitmap);
        } else {
            // The initials, as a row shows them for this user
            shown = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Drawable tile = new DefaultAvatarDrawable(name, id, false);
            tile.setBounds(0, 0, size, size);
            tile.draw(new Canvas(shown));
        }
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        shown.compress(Bitmap.CompressFormat.PNG, 100, png);
        return new android.webkit.WebResourceResponse("image/png", null,
                new java.io.ByteArrayInputStream(png.toByteArray()));
    }

    private static final Object WEB_AVATAR_LOCK = new Object();

    /**
     * The picture {@code view} shows, or null when it shows initials or nothing: what a
     * {@link com.gl4a.fragment.PicturePreviewDialogFragment} starts from at once (#358).
     */
    @Nullable
    public static Bitmap shownBitmap(ImageView view) {
        Drawable d = view.getDrawable();
        if (d instanceof TransitionDrawable) {
            // Crossfading from initials: the picture is the last layer
            TransitionDrawable transition = (TransitionDrawable) d;
            d = transition.getDrawable(transition.getNumberOfLayers() - 1);
        }
        if (d instanceof RoundedBitmapDrawable) {
            return ((RoundedBitmapDrawable) d).getBitmap();
        }
        if (d instanceof android.graphics.drawable.BitmapDrawable) {
            return ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
        }
        return null;
    }

    /**
     * A picture's large version, about {@code sizePx} on its longer side, for a preview (#358).
     * Blocking, so call it off the main thread; one request, and not kept in the avatar caches
     * or on disk, which are for small avatars.
     */
    public static Bitmap fetchLargePicture(String avatarUrl, int sizePx,
            @Nullable String account) throws IOException {
        // As the screen's account, taken when the preview opened (#378)
        PictureTarget target = target(account);
        String url = largePictureUrl(avatarUrl, sizePx, target);
        if (url == null || !target.sends()) {
            throw new IOException("No picture URL");
        }
        return fetchBitmap(url, sizePx, target);
    }

    /**
     * {@code url} asking for the picture large: GitLab's ?width= (and any s= or size=) dropped,
     * so GitLab sends the uploaded picture as it is; Gravatar asked for {@code sizePx} (#358).
     */
    @Nullable
    static String largePictureUrl(@Nullable String url, int sizePx, PictureTarget target) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        url = target.absolute(url);
        Uri uri = Uri.parse(url);
        Uri.Builder builder = uri.buildUpon().clearQuery();
        for (String name : uri.getQueryParameterNames()) {
            if (name.equals("width") || name.equals("s") || name.equals("size")) {
                continue;
            }
            for (String value : uri.getQueryParameters(name)) {
                builder.appendQueryParameter(name, value);
            }
        }
        String host = uri.getHost();
        if (host != null && host.endsWith("gravatar.com")) {
            // Gravatar's largest size is 2048
            builder.appendQueryParameter("s", String.valueOf(Math.min(sizePx, 2048)));
        }
        return builder.toString();
    }

    /**
     * The picture in memory, to be used without asking: only one found fresh or downloaded
     * this run. A saved copy put there as a placeholder (applyDiskPlaceholder, showSavedCopy)
     * isn't, so a row bound again still checks it, and a changed picture doesn't stay old all
     * session (#378).
     */
    private static Bitmap loadBitmapFromCache(Context context, String key) {
        synchronized (AvatarHandler.class) {
            if (sCache == null) {
                initialize(context);
            }
            return sConfirmed.contains(key) ? sCache.get(key) : null;
        }
    }

    /**
     * The saved copy already in memory, not yet found fresh, shown at once while it's checked,
     * instead of the initials until it's read again (#378).
     */
    private static void showKeptCopy(ViewDelegate view, String key, boolean isLogo) {
        Bitmap kept;
        synchronized (AvatarHandler.class) {
            kept = sCache != null ? sCache.get(key) : null;
        }
        if (kept == null) return;
        if (isLogo) {
            Bitmap logo = fitLogoToSquare(kept);
            applyAvatarToView(view, logo, false,
                    logoCornerRadius(Math.max(logo.getWidth(), logo.getHeight())));
        } else {
            applyAvatarToView(view, kept, false);
        }
    }

    /** Puts a picture in memory; {@code confirmed}: fresh or downloaded this run (#378). */
    private static void remember(String key, Bitmap bitmap, boolean confirmed) {
        synchronized (AvatarHandler.class) {
            if (sCache == null) return;
            if (confirmed) {
                sConfirmed.add(key);
                sCache.put(key, bitmap);
            } else if (sCache.get(key) == null) {
                sCache.put(key, bitmap);
            }
        }
    }

    // ── Per-server keys (#356) ───────────────────────────────────────────────
    // User, project and group ids are per GitLab server: user 1 on gitlab.com and user 1 on a
    // self-hosted server are different people. Pictures were kept by id alone, so two accounts
    // on different servers sharing a number showed one picture, flipping between them. Every
    // picture is now kept under its server and its id: in memory, in flight and on the phone.
    // Only where it is kept changes; the id itself (and the initials' colour) stays as it was.

    // instanceUrl → instanceFolder(), worked out once per address
    private static final java.util.concurrent.ConcurrentHashMap<String, String> sInstanceFolders =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The server a picture belongs to, as a folder name ("gitlab.com",
     * "git.example.org_8443"): scheme, host, port and path, lower case. {@code instanceUrl}
     * null → the active account's server.
     */
    private static String instanceFolder(@Nullable String instanceUrl) {
        if (instanceUrl == null) instanceUrl = com.gl4a.Gl4Application.get().getInstanceUrl();
        String folder = sInstanceFolders.get(instanceUrl);
        if (folder == null) {
            folder = toInstanceFolder(instanceUrl);
            sInstanceFolders.put(instanceUrl, folder);
        }
        return folder;
    }

    private static String toInstanceFolder(String instanceUrl) {
        String trimmed = instanceUrl.trim();
        Uri uri = Uri.parse(trimmed);
        String host = uri.getHost();
        StringBuilder name = new StringBuilder();
        if (host == null || host.isEmpty()) {
            name.append(trimmed);
        } else {
            String scheme = uri.getScheme();
            if (scheme != null && !"https".equalsIgnoreCase(scheme)) {
                name.append(scheme).append('_');
            }
            name.append(host);
            if (uri.getPort() != -1) name.append('_').append(uri.getPort());
            // A server under a path (https://example.org/gitlab) is a server of its own
            String path = uri.getPath();
            if (path != null) {
                while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
                name.append(path);
            }
        }
        String folder = name.toString().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9.-]", "_");
        // Never "", "." or "..": always a folder inside avatars/
        return folder.isEmpty() || folder.startsWith(".") ? "_" + folder : folder;
    }

    /** The key of the picture with cache id {@code id} on server {@code instance}. */
    private static String cacheKey(String instance, long id) {
        return instance + "/" + id;
    }
    // ── end per-server keys ──────────────────────────────────────────────────

    private static void assignAvatarInternal(ViewDelegate view,
            String userName, long userId, String url, String email) {
        // The account of the screen the view is on (#378)
        assignAvatarInternal(view, userName, userId, url, email, false,
                target(ScreenAccount.loginOf(view.getContext())));
    }

    /**
     * @param target for whom: the account the picture is shown for, decided now (#378), whose
     *               server it's kept under (#356)
     */
    private static void assignAvatarInternal(ViewDelegate view,
            String userName, long userId, String url, String email, boolean isLogo,
            PictureTarget target) {
        removeOldRequest(view);

        // A logo may be private to the account: kept per account (#378)
        String instance = isLogo ? target.logoScope : target.userScope;
        String key = cacheKey(instance, userId);
        Bitmap bitmap = loadBitmapFromCache(view.getContext(), key);
        if (bitmap != null) {
            if (isLogo) {
                Bitmap logo = fitLogoToSquare(bitmap);
                applyAvatarToView(view, logo, false,
                        logoCornerRadius(Math.max(logo.getWidth(), logo.getHeight())));
            } else {
                applyAvatarToView(view, bitmap, false);
            }
            return;
        }

        // A logo's key is offset (see GROUP_LOGO_KEYS); the tile uses the plain ID as before
        view.setDrawable(new DefaultAvatarDrawable(userName,
                isLogo ? (userId & KEY_ID_MASK) : userId, isLogo));
        // Nothing asked for a screen whose account is gone, or without one (#378)
        if (userId <= 0 || !target.sends()) {
            return;
        }
        showKeptCopy(view, key, isLogo);

        Request request = getRequestForKey(key);
        if (request != null) {
            join(request, view);
            return;
        }

        String resolvedUrl = url != null ? makeUrl(target.absolute(url)) : null;
        // Gravatar fallback: used when the primary URL is unavailable or auth-restricted.
        String gravatarFallback = buildGravatarUrl(email);
        if (resolvedUrl == null && gravatarFallback == null) {
            return;
        }
        if (resolvedUrl == null) {
            resolvedUrl = gravatarFallback;
            gravatarFallback = null; // primary is already Gravatar, no further fallback needed
        }

        int requestId = sNextRequestId++;
        request = new Request();
        request.id = userId;
        request.instance = instance;
        request.key = key;
        request.url = resolvedUrl;
        request.email = (email != null && !email.trim().isEmpty()) ? email.trim() : null;
        request.fallbackUrl = gravatarFallback;
        request.isLogo = isLogo;
        request.target = target;
        request.views = new ArrayList<>();
        request.views.add(view);
        startLoading(requestId, request);
    }

    /**
     * THE folder of an account's logos (PictureTarget.logoScope): its server, then the
     * account. Saving, reading, moving and removing all use it, so they can't differ (#378).
     */
    private static String logoScope(@Nullable String login) {
        return target(login).logoScope;
    }

    /**
     * A closed screen's pictures aren't asked for any more (#378): its views leave their
     * requests, and requests left without views are dropped before they're sent. Called when
     * the screen is destroyed (BaseActivity).
     */
    public static void forgetScreen(android.app.Activity screen) {
        // Turned, or re-created in place (HomeActivity's recreate): the same screen comes
        // back at once and binds the same pictures, which join the requests still under way
        // (getRequestForKey), as in 1.6.6, instead of asking for them again (#378, rule 25)
        if (screen.isChangingConfigurations()) return;
        for (int i = sRequests.size() - 1; i >= 0; i--) {
            Request request = sRequests.valueAt(i);
            for (int v = request.views.size() - 1; v >= 0; v--) {
                if (activityOf(request.views.get(v).getContext()) == screen) {
                    request.views.remove(v);
                }
            }
            if (request.views.isEmpty()) {
                cancel(request);
                sRequests.removeAt(i);
            }
        }
        if (sRequests.size() == 0) {
            sHandler.sendEmptyMessageDelayed(MSG_DESTROY, 3000);
        }
    }

    /** No longer read or asked for: the worker leaves it (#378). */
    private static void cancel(Request request) {
        request.cancelled = true;
        if (sWorkerHandler != null) {
            sWorkerHandler.removeMessages(MSG_LOAD, request);
            sWorkerHandler.removeMessages(MSG_FETCH, request);
        }
    }

    @Nullable
    private static android.app.Activity activityOf(Context context) {
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof android.app.Activity) return (android.app.Activity) context;
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    /**
     * Removes the logos kept for an account when it's removed from the app (#378), in the
     * background, after any save already running; downloads still running don't put any
     * back. Profile pictures are its server's and stay.
     */
    public static void deleteAccountPictures(Context context, String login) {
        if (login == null) return;
        String scope = logoScope(login);
        synchronized (AvatarHandler.class) {
            if (sCache != null) {
                for (String key : sCache.snapshot().keySet()) {
                    if (key.startsWith(scope + "/")) {
                        sCache.remove(key);
                        sConfirmed.remove(key);
                    }
                }
            }
        }
        Context app = context.getApplicationContext();
        sDiskReader.execute(() -> store(app).deleteScope(scope));
    }

    /** An account added (again): its logos are kept again (#378). */
    public static void allowAccountPictures(Context context, String login) {
        if (login == null) return;
        String scope = logoScope(login);
        Context app = context.getApplicationContext();
        sDiskReader.execute(() -> store(app).allowScope(scope));
    }

    private static void initialize(Context context) {
        final int maxMemory = (int) (Runtime.getRuntime().maxMemory() / 1024);
        // Use 10% of the available memory or 1MB for the cache, whatever is larger
        final int limit = Math.max(maxMemory / 10, 1024);

        sCache = new LruCache<String, Bitmap>(limit) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                final long sizeInBytes = value.getAllocationByteCount();
                return (int) (sizeInBytes / 1024);
            }
            // Do NOT override entryRemoved to call recycle(). On API 11+ with hardware
            // acceleration, RoundedBitmapDrawables attached to views can outlive the
            // LruCache entry; recycling the bitmap while it is still drawn causes
            // "BitmapShader's bitmap has been recycled" crashes. The GC handles cleanup.
        };

        Resources res = context.getResources();
        sMaxImageSizePx = Math.round(res.getDisplayMetrics().density * MAX_CACHED_IMAGE_SIZE);
        // The largest a picture is shown: a profile (MAX_CACHED_IMAGE_SIZE) or a notification's
        // icon, whichever is larger; kept no larger, in memory and on the phone (#378)
        sStoreSizePx = Math.max(sMaxImageSizePx,
                res.getDimensionPixelSize(android.R.dimen.notification_large_icon_width));
    }

    /**
     * Fetches the avatar URL for a project, walking up the namespace hierarchy when no avatar
     * is set at the project level:
     *   project avatar → parent group/namespace avatar → grandparent group → … → root namespace.
     * Returns null only when no level has an avatar (caller shows initials).
     * The namespace object is embedded in the project response so the first two levels cost
     * only one API call; each subsequent ancestor level costs one /groups/{id} call (max 5).
     */
    /**
     * @param target for whom: the project id is looked up on its account's server, as that
     *               account, whichever is active by now (#378)
     */
    private static String fetchProjectAvatarUrl(long projectId, PictureTarget target)
            throws IOException {
        OkHttpClient client = ServiceFactory.getImageHttpClient(null);

        String projectJson = fetchJsonString(client, target.projectUrl(projectId), target);
        if (projectJson == null) return null;

        try {
            org.json.JSONObject project = new org.json.JSONObject(projectJson);

            // Level 1: project's own avatar
            String avatarUrl = jsonAvatarUrl(project);
            if (avatarUrl != null) return avatarUrl;

            // Level 2: immediate parent namespace (embedded — no extra API call)
            org.json.JSONObject ns = project.optJSONObject("namespace");
            if (ns == null) return null;

            boolean isGroup = "group".equals(ns.optString("kind", ""));
            avatarUrl = jsonAvatarUrl(ns);
            if (avatarUrl != null) {
                // A group's logo by its API address, as everywhere else (#313)
                return isGroup && ns.optLong("id", 0) > 0
                        ? target.groupAvatarUrl(ns.optLong("id"), avatarUrl) : avatarUrl;
            }

            // User namespaces are always root — nothing further to walk.
            if (!isGroup) return null;

            // Levels 3+: walk up ancestor groups via parent_id (bounded to 5 levels)
            long parentId = ns.optLong("parent_id", 0);
            for (int depth = 0; depth < 5 && parentId > 0; depth++) {
                String groupJson = fetchJsonString(client, target.groupUrl(parentId), target);
                if (groupJson == null) break;
                org.json.JSONObject group = new org.json.JSONObject(groupJson);
                if (jsonAvatarUrl(group) != null) {
                    return target.groupAvatarUrl(parentId, jsonAvatarUrl(group));
                }
                parentId = group.optLong("parent_id", 0);
            }
        } catch (org.json.JSONException e) {
            Log.d(TAG, "JSON parse error in fetchProjectAvatarUrl for id=" + projectId, e);
        }
        return null;
    }

    /** Returns avatar_url from a JSONObject, or null if absent, JSON null, or empty string. */
    @Nullable
    private static String jsonAvatarUrl(org.json.JSONObject obj) {
        if (obj.isNull("avatar_url")) return null;
        String v = obj.optString("avatar_url", "");
        return v.isEmpty() ? null : v;
    }

    private static String fetchJsonString(OkHttpClient client, String url,
            PictureTarget target) throws IOException {
        okhttp3.Request req = target.named(PictureRequestGate.pictureRequest()).url(url).build();
        try (okhttp3.Response resp = client.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null;
            return resp.body().string();
        }
    }

    /**
     * Calls GET /api/v4/users?search=EMAIL&per_page=1.
     * Returns the first matching user's avatar_url — this is the actual uploaded profile picture,
     * unlike /api/v4/avatar?email= which ignores uploaded avatars on some instances and returns
     * a Gravatar URL regardless.
     */
    private static String fetchUserAvatarByEmail(String email, PictureTarget target)
            throws IOException {
        // On the screen's account's server, as that account (#378)
        String apiUrl = target.apiBase() + "users?search="
                + android.net.Uri.encode(email) + "&per_page=1";

        OkHttpClient client = ServiceFactory.getImageHttpClient(null);
        okhttp3.Request request = target.named(PictureRequestGate.pictureRequest())
                .url(apiUrl).build();

        try (okhttp3.Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) throw new IOException("Users API HTTP " + response.code());
            okhttp3.ResponseBody body = response.body();
            if (body == null) throw new IOException("Empty Users API body");
            String json = body.string();
            if (json.trim().startsWith("[]") || !json.contains("avatar_url")) return null;

            // Parse id
            long userId = 0;
            int idIdx = json.indexOf("\"id\":");
            if (idIdx >= 0) {
                int idStart = idIdx + 5;
                int idEnd = json.indexOf(",", idStart);
                if (idEnd > idStart) {
                    try { userId = Long.parseLong(json.substring(idStart, idEnd).trim()); }
                    catch (NumberFormatException ignored) {}
                }
            }
            // Parse username
            String username = null;
            int unIdx = json.indexOf("\"username\":\"");
            if (unIdx >= 0) {
                int unStart = unIdx + 12;
                int unEnd = json.indexOf("\"", unStart);
                if (unEnd > unStart) username = json.substring(unStart, unEnd);
            }
            // Parse avatar_url
            int avIdx = json.indexOf("\"avatar_url\":\"");
            if (avIdx < 0) return null;
            int avStart = avIdx + 14;
            int avEnd = json.indexOf("\"", avStart);
            if (avEnd <= avStart) return null;
            String avatarUrl = json.substring(avStart, avEnd)
                    .replace("\\u0026", "&")
                    .replace("\\/", "/");

            // Cache the resolved user so avatar clicks can open the correct profile.
            if (userId > 0 && username != null) {
                GitLabUser resolved = new GitLabUser();
                resolved.id = userId;
                resolved.username = username;
                resolved.avatarUrl = avatarUrl;
                GitAuthorLinks.put(email, resolved);
            }

            return avatarUrl.contains("gravatar.com") ? null : avatarUrl;
        }
    }

    /**
     * Calls GET /api/v4/avatar?email=EMAIL&size=N (authenticated via sImageHttpClient interceptor).
     * Returns the avatar_url from the JSON response, which is always an accessible URL
     * (Gravatar or GitLab-CDN), bypassing /uploads/ auth restrictions.
     */
    private static String fetchAvatarUrlFromApi(String email, PictureTarget target)
            throws IOException {
        // On the screen's account's server, as that account (#378)
        String apiUrl = target.apiBase() + "avatar?email="
                + android.net.Uri.encode(email) + "&size=" + sMaxImageSizePx;

        OkHttpClient client = ServiceFactory.getImageHttpClient(null);
        okhttp3.Request request = target.named(PictureRequestGate.pictureRequest())
                .url(apiUrl).build();

        try (okhttp3.Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Avatar API HTTP " + response.code());
            }
            okhttp3.ResponseBody body = response.body();
            if (body == null) throw new IOException("Empty Avatar API body");
            String json = body.string();
            // Parse "avatar_url":"VALUE" from JSON without adding a dependency
            int keyIdx = json.indexOf("\"avatar_url\":\"");
            if (keyIdx < 0) return null;
            int start = keyIdx + 14;
            int end = json.indexOf("\"", start);
            if (end <= start) return null;
            // Unescape JSON unicode escapes in the URL (e.g. & → &)
            return json.substring(start, end)
                    .replace("\\u0026", "&")
                    .replace("\\/", "/");
        }
    }

    private static String buildGravatarUrl(String email) {
        if (email == null || email.trim().isEmpty()) return null;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(email.trim().toLowerCase().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            // d=404 means return 404 (not a placeholder) if no Gravatar exists for this email.
            return "https://www.gravatar.com/avatar/" + hex + "?s=" + sMaxImageSizePx + "&d=404";
        } catch (java.security.NoSuchAlgorithmException e) {
            return null;
        }
    }

    /**
     * {@code url}, made absolute on the picture's own server by the caller
     * (PictureTarget.absolute, #356, #378), asked for at the size it's shown; null when it's
     * still relative (no server to complete it with).
     */
    @Nullable
    private static String makeUrl(@Nullable String url) {
        if (url == null || url.startsWith("/")) {
            return null;
        }
        Uri.Builder builder = Uri.parse(url).buildUpon()
                .appendQueryParameter("s", String.valueOf(sMaxImageSizePx));
        // Auth for instance avatars is handled by the sImageHttpClient in ServiceFactory,
        // which sends the account's token to its own server only; a project's logo is asked
        // for at its API address there (PictureAddresses, #378), with the project's id.
        // We do NOT add ?private_token to the URL — tokens in URLs appear in server logs.
        // Restricted instances (header auth also rejected) are handled by Gravatar fallback.
        return builder.toString();
    }

    private static void applyAvatarToView(ViewDelegate view, Bitmap avatar) {
        applyAvatarToView(view, avatar, true);
    }

    /**
     * @param crossfade if false, always sets directly without crossfade transition.
     *                  Use false for LruCache hits to prevent flicker when a RecyclerView
     *                  ViewHolder was recycled and shows a different item's placeholder.
     */
    private static void applyAvatarToView(ViewDelegate view, Bitmap avatar, boolean crossfade) {
        // Full circle for user/person avatars (standard profile photo style).
        applyAvatarToView(view, avatar, crossfade, Math.max(avatar.getWidth() / 2f, avatar.getHeight() / 2f));
    }

    /**
     * Fits a bitmap into a square canvas by centering it with transparent padding.
     * Prevents RoundedBitmapDrawable's CENTER_CROP from cutting portrait-oriented logos.
     * Only pads by a hairline (LOGO_INSET_DP) beyond what's needed to become square — a
     * previous fixed 20% inset here made every logo look shrunk inside its frame (#158).
     */
    private static Bitmap fitLogoToSquare(Bitmap src) {
        // Hairline inset (LOGO_INSET_FRACTION, not the fixed-dp LOGO_INSET_DP — see its
        // comment) so a loaded logo and its own initials-tile placeholder look consistent.
        // Applied on every source, square or not — a square source previously returned
        // unchanged (flush to the frame); a wide or tall source is only padded on its shorter
        // axis to become square, which still leaves its longer axis flush unless the canvas
        // itself is inset too.
        int contentSize = Math.max(src.getWidth(), src.getHeight());
        int inset = Math.round(contentSize * LOGO_INSET_FRACTION);
        int size = contentSize + inset * 2;
        Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        int left = (size - src.getWidth()) / 2;
        int top = (size - src.getHeight()) / 2;
        canvas.drawBitmap(src, left, top, null);
        return result;
    }

    private static void applyAvatarToView(ViewDelegate view, Bitmap avatar, boolean crossfade,
            float cornerRadius) {
        Resources res = view.getContext().getResources();
        RoundedBitmapDrawable d = RoundedBitmapDrawableFactory.create(res, avatar);
        d.setCornerRadius(cornerRadius);
        d.setAntiAlias(true);

        if (crossfade) {
            Drawable old = view.getDrawable();
            if (old instanceof DefaultAvatarDrawable) {
                TransitionDrawable transition = new TransitionDrawable(new Drawable[] { old, d });
                transition.setCrossFadeEnabled(true);
                transition.startTransition(res.getInteger(android.R.integer.config_shortAnimTime));
                view.setDrawable(transition);
                return;
            }
        }
        view.setDrawable(d);
    }

    private static Request getRequestForKey(String key) {
        int count = sRequests.size();
        for (int i = 0; i < count; i++) {
            Request request = sRequests.valueAt(i);
            if (key.equals(request.key)) {
                return request;
            }
        }
        return null;
    }

    /**
     * {@code view} (a recycled row) shows another picture now: it leaves its request, which is
     * dropped when no view is left, and not read or asked for any more (#378). The queued
     * load was removed by its address, which was null for a project's logo looked up, so
     * recycling one such row dropped every queued picture, leaving their rows on initials.
     */
    private static void removeOldRequest(ViewDelegate view) {
        // A row waiting to come on screen (fetchIfShown) shows another picture now
        view.setRequest(null);
        int count = sRequests.size();
        for (int i = 0; i < count; i++) {
            Request request = sRequests.valueAt(i);
            if (request.views.remove(view)) {
                if (request.views.isEmpty()) {
                    cancel(request);
                    sRequests.removeAt(i);
                }
                return;
            }
        }
    }

    /** How long the server of {@code url} still asks to wait (PictureRequestGate); 0: none. */
    private static long waitLeftMs(@Nullable String url) {
        return PictureRequestGate.waitLeftForUrlMs(url);
    }

    /** A profile picture or logo as downloaded for the store (#378). */
    private static final class Fetched {
        // Null when the server said it hasn't changed
        @Nullable final Bitmap bitmap;
        final PictureStore.Meta meta;

        Fetched(@Nullable Bitmap bitmap, PictureStore.Meta meta) {
            this.bitmap = bitmap;
            this.meta = meta;
        }
    }

    /**
     * THE download of a profile picture or logo (#378): through the image client's steps but
     * not its store (ServiceFactory.getPictureHttpClient), as the account it's shown for,
     * conditionally when {@code kept} was asked at the same address with a validator, and
     * made no larger than it's ever shown.
     */
    private static Fetched fetchPicture(String url, PictureTarget target,
            @Nullable PictureStore.Meta kept) throws IOException {
        url = target.absolute(url);
        okhttp3.Request.Builder rb = target.named(PictureRequestGate.pictureRequest()).url(url);
        boolean conditional = PictureStore.canRevalidate(kept, url);
        if (conditional) {
            if (kept.etag != null) rb.header("If-None-Match", kept.etag);
            if (kept.lastModified != null) rb.header("If-Modified-Since", kept.lastModified);
        }
        long now = System.currentTimeMillis();
        byte[] data;
        String etag;
        String lastModified;
        try (okhttp3.Response response = ServiceFactory.getPictureHttpClient()
                .newCall(rb.build()).execute()) {
            if (conditional && response.code() == 304) {
                // Unchanged, also at a new version: kept, the new version recorded (#378)
                return new Fetched(null, kept.confirmedAt(url, now));
            }
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("HTTP " + response.code() + " for " + url);
            }
            data = response.body().bytes();
            etag = response.header("ETag");
            lastModified = response.header("Last-Modified");
        }
        Bitmap bitmap = decodeForStore(data, url);
        return new Fetched(bitmap, new PictureStore.Meta(url, now, etag, lastModified));
    }

    /**
     * A downloaded picture decoded no larger than {@link #sStoreSizePx} on its longer side
     * (#378): an uploaded picture is often far larger than the 60dp it's shown at.
     */
    private static Bitmap decodeForStore(byte[] data, String url) throws IOException {
        if (data.length == 0) {
            throw new IOException("Zero-length image data for " + url);
        }
        int size = sStoreSizePx;
        if (size <= 0) {
            synchronized (AvatarHandler.class) {
                if (sCache == null) initialize(com.gl4a.Gl4Application.get());
            }
            size = sStoreSizePx;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        int longer = Math.max(options.outWidth, options.outHeight);
        int sample = 1;
        while (size > 0 && longer / (sample * 2) >= size) {
            sample *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (bitmap == null) {
            // In the debug log: a download that came but isn't a picture
            DebugLogger.get().log("Image", "Not a picture (" + data.length + " bytes): " + url);
            throw new IOException("BitmapFactory could not decode image from " + url);
        }
        longer = Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (size > 0 && longer > size) {
            float scale = size / (float) longer;
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, Math.round(bitmap.getWidth() * scale)),
                    Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
            if (scaled != bitmap) bitmap.recycle();
            bitmap = scaled;
        }
        bitmap.setDensity(0);
        return bitmap;
    }

    /**
     * Keeps a download in the store, or only its details when the picture is the same as the
     * saved one; the picture to show (#378). {@code knownUrl}: the address the picture is
     * known by (a picture had by another way, e.g. Gravatar, is kept under it, aging out),
     * null for a lookup.
     */
    @Nullable
    private static Bitmap keep(String scope, long id, Fetched got, @Nullable Bitmap saved,
            @Nullable String knownUrl) {
        Context ctx = com.gl4a.Gl4Application.get();
        PictureStore.Meta meta = got.meta;
        if (knownUrl != null && !knownUrl.equals(meta.url)) {
            // Had another way (the versioned address failed): kept under that address so it
            // isn't asked at every start, but only for a week, not as long as the version
            // stays, and without the other's validators
            meta = new PictureStore.Meta(knownUrl, meta.savedAt, null, null, true);
        }
        if (got.bitmap == null) {
            if (ctx != null) store(ctx).putMeta(scope, id, meta);
            return saved;
        }
        if (saved != null && got.bitmap.sameAs(saved)) {
            if (ctx != null) store(ctx).putMeta(scope, id, meta);
            return saved;
        }
        saveToDisk(scope, id, got.bitmap, meta);
        return got.bitmap;
    }

    /**
     * A large picture for a preview (#358): not kept in the store, which is for small ones.
     *
     * @param maxSizePx > 0: decoded at no less than this, halving a larger picture (#358)
     * @param target for whom: signed in on its account's server only (#378)
     */
    private static Bitmap fetchBitmap(String url, int maxSizePx, PictureTarget target)
            throws IOException {
        // gitlab.com and some self-hosted instances return relative avatar URLs (e.g. /uploads/...).
        // OkHttp requires an absolute URL; the picture's own server's address is put first.
        url = target.absolute(url);
        OkHttpClient client = ServiceFactory.getImageHttpClient(null);
        okhttp3.Request request = target.named(PictureRequestGate.pictureRequest())
                .url(url)
                .build();

        byte[] data;

        try (okhttp3.Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " for " + url);
            }
            okhttp3.ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("Empty response body for " + url);
            }
            data = body.bytes();
        }

        if (data.length == 0) {
            throw new IOException("Zero-length image data for " + url);
        }

        // Avatar images are small (60–180px requested via ?s=). Simple decode is sufficient —
        // the previous two-pass inSampleSize approach returned null when image dimensions were
        // smaller than sMaxImageSizePx (ratio = 0 in integer division).
        BitmapFactory.Options options = new BitmapFactory.Options();
        if (maxSizePx > 0) {
            // A large picture for a preview: halved while still at least maxSizePx, so an
            // uploaded picture far larger than the screen doesn't take its full memory (#358)
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            int longer = Math.max(options.outWidth, options.outHeight);
            int sample = 1;
            while (longer / sample > maxSizePx) {
                sample *= 2;
            }
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
        }
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (bitmap == null) {
            // In the debug log: a download that came but isn't a picture
            DebugLogger.get().log("Image", "Not a picture (" + data.length + " bytes): " + url);
            throw new IOException("BitmapFactory could not decode image from " + url);
        }
        bitmap.setDensity(0);
        return bitmap;
    }

    // ── Disk avatar cache ────────────────────────────────────────────────────
    // Pictures are kept in PictureStore, filesDir/avatars/{scope}/{id}.png (see pictureScope,
    // #356, #378), at the largest size shown, up to 50 MB, least recently used removed first.
    // On app restart, the saved picture shows at once (no initials flash); it's asked for again
    // only when it isn't fresh: its versioned address changed, or after a week for one without
    // a version, then conditionally (#378). They used to be asked for again every session.

    private static void saveToDisk(String instance, long id, Bitmap bitmap,
            PictureStore.Meta meta) {
        Context ctx = com.gl4a.Gl4Application.get();
        if (ctx == null || bitmap == null) return;
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)) {
            Log.d(TAG, "Failed to save avatar to disk for id=" + id);
            return;
        }
        store(ctx).put(instance, id, png.toByteArray(), meta);
    }

    /**
     * Reads the persisted avatar for id in {@code instance} (its scope) from disk, or null if
     * none. Does NOT populate the LruCache — the caller decides what to do with it.
     */
    @Nullable
    static Bitmap loadAvatarFromDisk(Context context, String instance, long id) {
        File f = store(context).pictureFile(instance, id);
        if (!f.exists()) return null;
        return BitmapFactory.decodeFile(f.getAbsolutePath());
    }

    /**
     * Called once at app start, off the main thread. Does not pre-load pictures: disk is read
     * on demand in assignAvatarInternal(); pre-loading into the LruCache would skip the check
     * whether a saved picture is still fresh (#378).
     *
     * <p>Deletes the pictures saved before they were kept per server, directly in avatars/:
     * which server's they were can't be told, so one could be another account's person (#356).
     * They download again once, with initials until then. Only a list of a few folders after.
     */
    public static void prewarmFromDisk(Context context) {
        // On the thread that reads saved pictures for views, before any of them: none is read
        // in its old place while it's being moved (#378)
        Context app = context.getApplicationContext();
        sDiskReader.execute(() -> takeOverOldPictures(app));
    }

    /** {@link #prewarmFromDisk}'s work, on {@link #sDiskReader}. */
    private static void takeOverOldPictures(Context context) {
        File dir = new File(context.getFilesDir(), "avatars");
        File[] old = dir.listFiles();
        if (old == null) return;
        // With every account on one server, the saved pictures are that server's: moved into
        // its folder, so an update doesn't download them all again at once (a burst gitlab.com
        // refused). Accounts on several servers: they can't be told apart, so removed (#356)
        java.util.Set<String> servers = new java.util.HashSet<>();
        com.gl4a.Gl4Application app = com.gl4a.Gl4Application.get();
        for (String login : app.getAllLogins()) {
            String url = app.getInstanceUrlForLogin(login);
            if (url != null) servers.add(instanceFolder(url));
        }
        File into = servers.size() == 1 ? new File(dir, servers.iterator().next()) : null;
        if (into != null) {
            //noinspection ResultOfMethodCallIgnored
            into.mkdirs();
        }
        for (File file : old) {
            if (!file.isFile() || !file.getName().endsWith(".png")) continue;
            File moved = into != null ? new File(into, file.getName()) : null;
            if (moved == null || moved.exists() || !file.renameTo(moved)) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
        moveLogosIntoAccounts(dir, app);
        // Once: afterwards every picture is saved with its details, so walking every folder
        // on each start found nothing to do
        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PICTURE_PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_KEPT_BEFORE_MARKED, false)) {
            markKeptBefore(context, dir);
            prefs.edit().putBoolean(KEY_KEPT_BEFORE_MARKED, true).apply();
        }
    }

    private static final String PICTURE_PREFS = "pictures";
    /** Pictures from 1.6.6 and before were given their details (#378). */
    private static final String KEY_KEPT_BEFORE_MARKED = "kept_before_marked";

    /**
     * Pictures an older version saved (1.6.6 and before) have no details (PictureStore's
     * .meta): they're given some now, so they're used for a week without asking, as any
     * picture without a version, instead of every one of them being downloaded again on the
     * first start after the update (#378). Only once: a picture with its details is left.
     */
    private static void markKeptBefore(Context context, File dir) {
        PictureStore store = store(context);
        long now = System.currentTimeMillis();
        java.util.ArrayDeque<File> folders = new java.util.ArrayDeque<>();
        folders.add(dir);
        while (!folders.isEmpty()) {
            File folder = folders.poll();
            File[] files = folder.listFiles();
            if (files == null) continue;
            String scope = dir.equals(folder) ? null
                    : dir.toURI().relativize(folder.toURI()).getPath();
            if (scope != null && scope.endsWith("/")) {
                scope = scope.substring(0, scope.length() - 1);
            }
            for (File file : files) {
                if (file.isDirectory()) {
                    folders.add(file);
                    continue;
                }
                String name = file.getName();
                if (scope == null || !name.endsWith(".png")) continue;
                long id;
                try {
                    id = Long.parseLong(name.substring(0, name.length() - ".png".length()));
                } catch (NumberFormatException e) {
                    continue;
                }
                if (!store.hasMeta(scope, id)) {
                    store.putMeta(scope, id, PictureStore.keptBefore(now));
                }
            }
        }
    }

    /**
     * Logos saved before they were kept per account, in their server's folder (#378): with
     * one account on that server, they're that account's, so moved into its folder, and an
     * update doesn't download every logo again at once (the burst GitLab refuses with "too
     * many requests"). With several accounts there, or none, which account could see a
     * private one can't be told: removed, as are those of servers no account is on.
     */
    private static void moveLogosIntoAccounts(File dir, com.gl4a.Gl4Application app) {
        java.util.Map<String, java.util.List<String>> loginsByServer = new java.util.HashMap<>();
        for (String login : app.getAllLogins()) {
            String server = target(login).userScope;
            java.util.List<String> logins = loginsByServer.get(server);
            if (logins == null) {
                logins = new java.util.ArrayList<>();
                loginsByServer.put(server, logins);
            }
            logins.add(login);
        }
        File[] servers = dir.listFiles();
        if (servers == null) return;
        for (File server : servers) {
            if (!server.isDirectory()) continue;
            File[] files = server.listFiles();
            if (files == null) continue;
            java.util.List<String> logins = loginsByServer.get(server.getName());
            File into = logins != null && logins.size() == 1
                    ? new File(dir, logoScope(logins.get(0))) : null;
            for (File file : files) {
                String name = file.getName();
                if (!file.isFile() || !name.endsWith(".png")) continue;
                long id;
                try {
                    id = Long.parseLong(name.substring(0, name.length() - ".png".length()));
                } catch (NumberFormatException e) {
                    continue;
                }
                if (!isLogoId(id)) continue;
                File moved = into != null ? new File(into, name) : null;
                if (moved != null && !moved.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    into.mkdirs();
                    if (file.renameTo(moved)) continue;
                }
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    /** Whether a cache id is a project's or group's logo (its own range, or a looked-up one). */
    static boolean isLogoId(long id) {
        if (id >= GROUP_LOGO_KEYS && id < EMAIL_KEYS) return true;
        long lookupBase = Long.MIN_VALUE / 2;
        return id > lookupBase && id <= lookupBase + KEY_ID_MASK;
    }
    // ── end disk avatar cache ────────────────────────────────────────────────

    private static void shutdownWorker() {
        if (sWorkerThread != null) {
            sWorkerThread.getLooper().quit();
            sWorkerHandler = null;
            sWorkerThread = null;
        }
    }

    private static class WorkerHandler extends Handler {
        public WorkerHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            int requestId = msg.arg1;
            Request req = (Request) msg.obj;
            // Its views show other pictures since: nothing read or asked (#378)
            if (req == null || req.cancelled) return;
            switch (msg.what) {
                case MSG_LOAD: {
                    // The saved copy, read (and shown) by sDiskReader ahead of this; while it's
                    // fresh, nothing is asked (#378)
                    Bitmap diskBitmap = savedCopy(req);
                    if (diskBitmap != null && PictureStore.isFresh(req.meta, req.knownUrl(),
                            System.currentTimeMillis())) {
                        sHandler.obtainMessage(MSG_LOADED, requestId, 0, diskBitmap)
                                .sendToTarget();
                    } else {
                        // Asked for on the main thread, once its rows are laid out
                        sHandler.obtainMessage(MSG_NEEDS_NETWORK, requestId, 0, req)
                                .sendToTarget();
                    }
                    break;
                }
                case MSG_FETCH:
                    fetch(requestId, req);
                    break;
            }
        }

        /**
         * The saved copy, read by sDiskReader; waited for so a download is compared with it,
         * and its placeholder always comes before the result (#343).
         */
        @Nullable
        private static Bitmap savedCopy(Request req) {
            if (req.disk == null) return null;
            try {
                return req.disk.get();
            } catch (Exception e) {
                return null;
            }
        }

        private void fetch(int requestId, Request req) {
            Bitmap diskBitmap = savedCopy(req);
            // Asked conditionally only with a saved copy, as in loadKept
            PictureStore.Meta kept = diskBitmap != null ? req.meta : null;
            String url = req.url;
            // For whom it was bound: its account, server and lookups, never the active (#378)
            PictureTarget target = req.target;
            Fetched got = null;
            if (req.apiFirst && req.projectId > 0) {
                // Project avatar path: fetch via GET /projects/{id}.
                try {
                    String projectAvatarUrl = fetchProjectAvatarUrl(req.projectId, target);
                    if (projectAvatarUrl != null) {
                        got = fetchPicture(projectAvatarUrl, target, kept);
                    }
                } catch (Exception e) {
                    Log.d(TAG, "Project avatar fetch failed for id=" + req.projectId);
                }
            } else if (req.apiFirst && req.email != null) {
                // Email-only path: user search first (returns actual uploaded avatar),
                // then Gravatar (req.url) as fallback.
                try {
                    String userAvatarUrl = fetchUserAvatarByEmail(req.email, target);
                    if (userAvatarUrl != null) {
                        got = fetchPicture(userAvatarUrl, target, kept);
                    }
                } catch (Exception e) {
                    Log.d(TAG, "User search failed for " + req.email + ", trying Gravatar");
                }
                // Not to Gravatar while the server asks to wait (#378)
                if (got == null && req.url != null && waitLeftMs(target.server) == 0) {
                    try {
                        got = fetchPicture(req.url, target, kept);
                    } catch (Exception e2) {
                        Log.d(TAG, "Gravatar fallback also failed for " + req.email);
                    }
                }
            } else {
                try {
                    // As the account it's shown for (a drawer row's own, #378)
                    got = fetchPicture(url, target, kept);
                } catch (Exception e) {
                    // While the server asks to wait (429), no other ways: they fail
                    // too, or go to Gravatar; asked again after the wait (#378)
                    boolean waiting = waitLeftMs(url) > 0;
                    // Tier 2: GitLab Avatar API — GET /api/v4/avatar?email=EMAIL&size=N
                    // Works on instances where /uploads/ rejects token auth.
                    if (!waiting && req.email != null) {
                        try {
                            String apiUrl = fetchAvatarUrlFromApi(req.email, target);
                            if (apiUrl != null && !apiUrl.equals(url)) {
                                got = fetchPicture(apiUrl, target, kept);
                            }
                        } catch (Exception e2) {
                            Log.d(TAG, "Avatar API fallback failed for " + req.email);
                        }
                    }
                    // Tier 3: Gravatar by email hash
                    if (!waiting && got == null && req.fallbackUrl != null) {
                        try {
                            got = fetchPicture(req.fallbackUrl, target, kept);
                        } catch (Exception e3) {
                            Log.d(TAG, "Gravatar fallback also failed");
                        }
                    }
                    if (got == null) {
                        Log.e(TAG, "All avatar sources failed for " + url, e);
                    }
                }
            }
            // The server asked to wait: asked again when it's over, for the views still
            // showing this picture (#378)
            long waitMs = got == null
                    ? waitLeftMs(req.projectId > 0 || (req.apiFirst && req.email != null)
                            ? req.target.server : url)
                    : 0;
            if (waitMs > 0) {
                sHandler.obtainMessage(MSG_DEFERRED, requestId, 0, waitMs).sendToTarget();
                return;
            }
            Bitmap bitmap = got != null
                    ? keep(req.instance, req.id, got, diskBitmap, req.knownUrl()) : null;
            boolean changed = bitmap != null && bitmap != diskBitmap;
            sHandler.obtainMessage(MSG_LOADED, requestId, changed ? 1 : 0, bitmap)
                    .sendToTarget();
        }
    }


    public static class DefaultAvatarDrawable extends Drawable {
        // GitLab's own identicon palette (design.gitlab.com "Avatar" component), reproduced
        // from gitlab-ui's design tokens (--gl-avatar-fallback-background/text-color-*:
        // red, purple, blue, green, orange, neutral). Index 2 duplicates index 1 (purple) —
        // GitLab did this on purpose when retiring indigo for contrast reasons, rather than
        // shrinking the array, since that would reshuffle which color every existing
        // identicon gets (same reasoning applies here, so the duplicate is kept as-is).
        // GitLab's tokens are semi-transparent overlays meant to blend with the page
        // background; these are pre-composited against this app's actual theme_surface
        // colors (#FFFFF5 light / #121212 dark) into opaque equivalents, then WCAG-AA
        // verified (>=4.5:1) against the paired text token for each theme.
        private static final @ColorInt int[] BG_PALETTE_LIGHT = {
            0xfffeede3, 0xfff3eff4, 0xfff3eff4, 0xffe8f2f4, 0xffe5f5e3, 0xfffaefd6, 0xfff0f0e9
        };
        private static final @ColorInt int[] BG_PALETTE_DARK = {
            0xff4a3936, 0xff3e3a48, 0xff3e3a48, 0xff333d47, 0xff304036, 0xff453b29, 0xff3b3b3c
        };
        private static final @ColorInt int[] TEXT_PALETTE_LIGHT = {
            0xff812713, 0xff493c83, 0xff493c83, 0xff284779, 0xff225131, 0xff693c14, 0xff3a383f
        };
        private static final @ColorInt int[] TEXT_PALETTE_DARK = {
            0xfffcb5aa, 0xffcbbbf2, 0xffcbbbf2, 0xff9dc7f1, 0xff91d4a8, 0xffe9be74, 0xffbfbfc3
        };
        private static final float LETTER_TO_TILE_RATIO = 0.67f;

        private final Paint mPaint;
        private final @ColorInt int mColor;
        private final @ColorInt int mTextColor;
        private final char[] mLetter = new char[1];
        private final boolean mIsLogo;
        private final float mLogoInset;
        private final UserNameState mState;
        private static final Rect sRect = new Rect();
        private static final android.graphics.RectF sRectF = new android.graphics.RectF();

        public DefaultAvatarDrawable(String userName, Object identifier) {
            this(userName, identifier, false);
        }

        /**
         * @param isLogo true draws a rounded-square placeholder (20% radius) matching the
         *                shape project/group logos use once loaded, instead of a full circle.
         */
        public DefaultAvatarDrawable(String userName, Object identifier, boolean isLogo) {
            this(userName, identifier, isLogo, null);
        }

        /**
         * @param themed resources whose light/dark mode picks the colours (notifications use
         *               the system's mode); null for the app's own theme.
         */
        DefaultAvatarDrawable(String userName, Object identifier, boolean isLogo,
                @Nullable Resources themed) {
            mIsLogo = isLogo;
            mState = new UserNameState(userName, identifier, isLogo, themed);

            mPaint = new Paint();
            // The letter in GitLab Sans' medium, as before in medium, as the app's text (#379)
            mPaint.setTypeface(AppFonts.medium(com.gl4a.Gl4Application.get()));
            mPaint.setTextAlign(Paint.Align.CENTER);
            mPaint.setAntiAlias(true);

            Resources resources = themed != null
                    ? themed : com.gl4a.Gl4Application.get().getResources();
            // Hairline inset so the tile doesn't render perfectly flush against the row's
            // rounded-square frame background (newLogoFrame) — without it the two
            // rounded-rects visually merge into one hard edge with no framing at all.
            mLogoInset = resources.getDisplayMetrics().density * LOGO_INSET_DP;
            boolean darkTheme = resources.getBoolean(com.gl4a.R.bool.is_dark_theme);
            @ColorInt int[] bgPalette = darkTheme ? BG_PALETTE_DARK : BG_PALETTE_LIGHT;
            @ColorInt int[] textPalette = darkTheme ? TEXT_PALETTE_DARK : TEXT_PALETTE_LIGHT;

            final int colorIndex;
            if (TextUtils.isEmpty(userName)) {
                mLetter[0] = '?';
                if (mState.mIdentifier != null) {
                    colorIndex = Math.abs(mState.mIdentifier.hashCode()) % bgPalette.length;
                } else {
                    colorIndex = (int) (Math.random() * bgPalette.length);
                }
            } else {
                mLetter[0] = Character.toUpperCase(userName.charAt(0));
                colorIndex = Math.abs(userName.hashCode()) % bgPalette.length;
            }

            mColor = bgPalette[colorIndex];
            mTextColor = textPalette[colorIndex];
        }

        @Nullable
        @Override
        public ConstantState getConstantState() {
            return mState;
        }

        @Override
        public void draw(@NonNull final Canvas canvas) {
            final Rect bounds = getBounds();
            if (!isVisible() || bounds.isEmpty()) {
                return;
            }

            mPaint.setColor(mColor);

            final int minDimension = Math.min(bounds.width(), bounds.height());
            if (mIsLogo) {
                sRectF.set(bounds.left + mLogoInset, bounds.top + mLogoInset,
                        bounds.right - mLogoInset, bounds.bottom - mLogoInset);
                float radius = logoCornerRadius(minDimension);
                canvas.drawRoundRect(sRectF, radius, radius, mPaint);
            } else {
                canvas.drawCircle(bounds.centerX(), bounds.centerY(), minDimension / 2, mPaint);
            }

            mPaint.setTextSize(LETTER_TO_TILE_RATIO * minDimension);
            mPaint.getTextBounds(mLetter, 0, 1, sRect);
            mPaint.setColor(mTextColor);

            canvas.drawText(mLetter, 0, 1, bounds.centerX(),
                    bounds.centerY() - sRect.exactCenterY(),
                    mPaint);
        }

        @Override
        public void setAlpha(final int alpha) {
            mPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(final ColorFilter cf) {
            mPaint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.OPAQUE;
        }

        private static class UserNameState extends ConstantState {
            private final String mUserName;
            private final Object mIdentifier;
            private final boolean mIsLogo;
            private final Resources mThemed;

            public UserNameState(String userName, Object identifier, boolean isLogo,
                    @Nullable Resources themed) {
                mUserName = userName;
                mIdentifier = identifier;
                mIsLogo = isLogo;
                mThemed = themed;
            }

            @NonNull
            @Override
            public Drawable newDrawable() {
                return new DefaultAvatarDrawable(mUserName, mIdentifier, mIsLogo, mThemed);
            }

            @Override
            public int getChangingConfigurations() {
                return 0;
            }
        }
    }

    private interface ViewDelegate {
        Context getContext();
        Drawable getDrawable();
        void setDrawable(Drawable d);
        /** Still on screen: its window, on a screen that isn't closing (#378). */
        boolean isShown();
        /** Runs {@code then} once, when it comes on screen (a row bound ahead, #378). */
        void whenShown(Runnable then);
        /** The request it's loading, kept on the view, as delegates are made per call. */
        void setRequest(@Nullable Request request);
        @Nullable
        Request request();
    }

    /** Whether {@code context}'s screen is closing or gone. */
    private static boolean isClosing(Context context) {
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof android.app.Activity) {
                android.app.Activity activity = (android.app.Activity) context;
                return activity.isFinishing() || activity.isDestroyed();
            }
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return false;
    }

    /** A view's one attach listener: runs what waits for it to come on screen, once (#378). */
    private static final class AttachWait
            implements android.view.View.OnAttachStateChangeListener {
        @Nullable Runnable pending;

        @Override
        public void onViewAttachedToWindow(@NonNull android.view.View v) {
            Runnable run = pending;
            pending = null;
            if (run != null) run.run();
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull android.view.View v) {
        }
    }

    private static class ImageViewDelegate implements ViewDelegate {
        private final ImageView mView;
        public ImageViewDelegate(ImageView view) {
            mView = view;
        }
        @Override
        public Context getContext() {
            return mView.getContext();
        }
        @Override
        public Drawable getDrawable() {
            return mView.getDrawable();
        }
        @Override
        public void setDrawable(Drawable d) {
            mView.setImageDrawable(d);
        }
        @Override
        public boolean isShown() {
            return mView.isAttachedToWindow() && !isClosing(mView.getContext());
        }
        @Override
        public void whenShown(Runnable then) {
            // One listener per view, kept on it; only the latest wait runs
            Object tag = mView.getTag(com.gl4a.R.id.avatar_attach);
            AttachWait wait;
            if (tag instanceof AttachWait) {
                wait = (AttachWait) tag;
            } else {
                wait = new AttachWait();
                mView.setTag(com.gl4a.R.id.avatar_attach, wait);
                mView.addOnAttachStateChangeListener(wait);
            }
            wait.pending = then;
        }
        @Override
        public void setRequest(@Nullable Request request) {
            mView.setTag(com.gl4a.R.id.avatar_request, request);
        }
        @Override
        @Nullable
        public Request request() {
            Object request = mView.getTag(com.gl4a.R.id.avatar_request);
            return request instanceof Request ? (Request) request : null;
        }
        @Override
        public boolean equals(Object obj) {
            return obj instanceof ImageViewDelegate && ((ImageViewDelegate) obj).mView == mView;
        }
    }

    private static class MenuItemDelegate implements ViewDelegate {
        private final Context mContext;
        private final MenuItem mItem;
        public MenuItemDelegate(Context context, MenuItem item) {
            mContext = context;
            mItem = item;
        }
        @Override
        public Context getContext() {
            return mContext;
        }
        @Override
        public Drawable getDrawable() {
            return mItem.getIcon();
        }
        @Override
        public void setDrawable(Drawable d) {
            mItem.setIcon(d);
        }
        @Override
        public boolean isShown() {
            return !isClosing(mContext);
        }
        @Override
        public void whenShown(Runnable then) {
            // A menu item is shown while its screen is: a closing one doesn't come back
        }
        @Override
        public void setRequest(@Nullable Request request) {
        }
        @Override
        @Nullable
        public Request request() {
            return null;
        }
        @Override
        public boolean equals(Object obj) {
            return obj instanceof MenuItemDelegate && ((MenuItemDelegate) obj).mItem == mItem;
        }
    }
}