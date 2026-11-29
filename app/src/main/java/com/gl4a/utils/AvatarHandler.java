package com.gl4a.utils;
import com.gl4a.gitlab.model.GitLabUser;

import java.io.File;
import java.io.FileOutputStream;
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
import android.graphics.Typeface;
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
    private static int sNextRequestId = 1;

    private static class Request {
        long id;
        // The GitLab server the picture belongs to (instanceFolder) and its cache key (#356)
        String instance;
        String key;
        String url;
        String email;        // used to call /api/v4/avatar?email= if primary URL fails
        String fallbackUrl;  // Gravatar URL, tried if Avatar API also fails
        boolean apiFirst;    // true → try GitLab Avatar API before url (for email-only lookups)
        long projectId;      // > 0 → fetch avatar via GET /projects/{id} (project avatar path)
        // true → use rounded-rectangle clip (20% radius) instead of full circle.
        // Square org/group logos have content at the corners; full circle clips them.
        boolean isLogo;
        ArrayList<ViewDelegate> views;
        // The copy saved on the phone, read ahead of the download (#343)
        java.util.concurrent.Future<Bitmap> disk;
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
            Bitmap bitmap = ctx != null ? loadAvatarFromDisk(ctx, instance, id) : null;
            if (bitmap != null) {
                sHandler.obtainMessage(MSG_DISK_LOADED, requestId, 0, bitmap).sendToTarget();
            }
            return bitmap;
        });
    }
    private static final LongSparseArray<Request> sRequests = new LongSparseArray<>();
    private static int sMaxImageSizePx = -1;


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
            }
        }

        private void applyDiskPlaceholder(int requestId, Bitmap diskBitmap) {
            Request request = sRequests.get(requestId);
            if (request == null || diskBitmap == null) return;
            // Seed LruCache so same-session requests for this id get an instant hit.
            synchronized (AvatarHandler.class) {
                if (sCache == null) return;
                if (sCache.get(request.key) == null) sCache.put(request.key, diskBitmap);
            }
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
                    synchronized (AvatarHandler.class) {
                        sCache.put(request.key, bitmap);
                    }
                    if (changed) {
                        for (ViewDelegate view : request.views) {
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
                    // Network failed — apply cached bitmap (LruCache or disk) so views never
                    // stay on initials when a cached avatar exists from a previous session.
                    Bitmap fallback;
                    synchronized (AvatarHandler.class) {
                        fallback = (sCache != null) ? sCache.get(request.key) : null;
                    }
                    if (fallback == null) {
                        Context ctx = com.gl4a.Gl4Application.get();
                        fallback = (ctx != null)
                                ? loadAvatarFromDisk(ctx, request.instance, request.id) : null;
                        if (fallback != null) {
                            synchronized (AvatarHandler.class) {
                                if (sCache != null && sCache.get(request.key) == null) {
                                    sCache.put(request.key, fallback);
                                }
                            }
                        }
                    }
                    if (fallback != null) {
                        applyDiskPlaceholder(requestId, fallback);
                    }
                }
            }
            sRequests.remove(requestId);
        }
    };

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
        assignAvatarInternal(new ImageViewDelegate(view), userName, userId, url, null, false);
    }

    /**
     * {@link #assignAvatar(ImageView, String, long, String)} for a picture of another server
     * than the active account's, e.g. an account in an account picker: kept under that
     * server, as its ids are its own (#356). {@code instanceUrl} null → the active server.
     */
    public static void assignAvatar(ImageView view, String userName, long userId, String url,
            @Nullable String instanceUrl) {
        assignAvatarInternal(new ImageViewDelegate(view), userName, userId, url, null, false,
                instanceUrl);
    }

    /**
     * Like {@link #assignAvatar} but uses a rounded-rectangle clip (20% corner radius) instead
     * of a full circle. Use for project/group logos whose content extends to the image corners.
     */
    private static void assignAvatarLogo(ImageView view, String name, long key, String url) {
        assignAvatarInternal(new ImageViewDelegate(view), name, key, url, null, true);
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
            view.setImageDrawable(new DefaultAvatarDrawable(userName, null));
            return;
        }
        // Derive a stable, always-positive cache key so the userId <= 0 guard is bypassed.
        long cacheId = EMAIL_KEYS + ((long) email.toLowerCase(java.util.Locale.ROOT).trim()
                .hashCode() & 0x7FFF_FFFFL) + 1L;

        ImageViewDelegate delegate = new ImageViewDelegate(view);
        removeOldRequest(delegate);

        // The active account's server: the address is looked up there (#356)
        String instance = instanceFolder(null);
        String key = cacheKey(instance, cacheId);
        Bitmap cached = loadBitmapFromCache(view.getContext(), key);
        if (cached != null) {
            applyAvatarToView(delegate, cached, false);
            return;
        }

        view.setImageDrawable(new DefaultAvatarDrawable(userName, email));

        Request existing = getRequestForKey(key);
        if (existing != null) {
            existing.views.add(delegate);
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
        request.views = new ArrayList<>();
        request.views.add(delegate);
        sRequests.put(requestId, request);

        sHandler.removeMessages(MSG_DESTROY);
        if (sWorkerThread == null) {
            sWorkerThread = new HandlerThread("GravatarLoader");
            sWorkerThread.start();
            sWorkerHandler = new WorkerHandler(sWorkerThread.getLooper());
        }
        readFromDisk(requestId, request);
        sWorkerHandler.obtainMessage(MSG_LOAD, requestId, 0, request.url).sendToTarget();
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
        String inlineUrl = inlineProjectLogoUrl(project,
                com.gl4a.Gl4Application.get().getApiBaseUrl());
        if (inlineUrl != null) {
            assignAvatarLogo(view, name, inlineLogoId(project), inlineUrl);
        } else if (needsProjectLogoLookup(project)) {
            assignProjectLogoByLookup(view, name, project.id);
        } else {
            view.setImageDrawable(new DefaultAvatarDrawable(name, null, true));
        }
    }

    /**
     * {@link #assignProjectLogo} as a Bitmap, for notifications. Same decision, same result,
     * drawn as the app draws it on its frame (see {@link #renderLogoTile}).
     * Performs blocking network I/O — call from a background thread only.
     */
    public static Bitmap loadProjectLogoSynchronously(
            @Nullable com.gl4a.gitlab.model.GitLabProject project, int placeholderSizePx,
            @Nullable String accountApiBaseUrl) {
        String name = project != null ? projectLogoName(project) : "GitLab";
        long id = project != null ? project.id : 0;
        // The notification's own account, not the active one: they can be on different
        // instances, and project ids are per instance (#182).
        String apiBase = accountApiBaseUrl != null
                ? accountApiBaseUrl : com.gl4a.Gl4Application.get().getApiBaseUrl();
        if (project != null) {
            try {
                String url = inlineProjectLogoUrl(project, apiBase);
                if (url == null && needsProjectLogoLookup(project)) {
                    url = fetchProjectAvatarUrl(project.id, apiBase);
                }
                if (url != null) {
                    Bitmap bitmap = fetchBitmap(url, instanceOf(apiBase));
                    if (bitmap != null) return renderLogoTile(bitmap, name, id, placeholderSizePx);
                }
            } catch (IOException e) {
                Log.d(TAG, "loadProjectLogoSynchronously failed for id=" + id, e);
            }
        }
        return renderLogoTile(null, name, id, placeholderSizePx);
    }

    /** "https://host/api/v4/" → "https://host" */
    private static String instanceOf(String apiBase) {
        int api = apiBase.indexOf("/api/v4");
        return api > 0 ? apiBase.substring(0, api) : apiBase;
    }

    /** The name the initials tile uses: always the project's own name (#176). */
    private static String projectLogoName(com.gl4a.gitlab.model.GitLabProject project) {
        if (project.name != null && !project.name.isEmpty()) return project.name;
        return project.path != null ? project.path : "";
    }

    /** A logo URL available in the project data itself, or null. */
    @Nullable
    private static String inlineProjectLogoUrl(com.gl4a.gitlab.model.GitLabProject project,
            String apiBase) {
        if (project.avatarUrl != null && !project.avatarUrl.isEmpty()) return project.avatarUrl;
        if (project.namespace != null && "group".equals(project.namespace.kind)
                && project.namespace.avatarUrl != null && !project.namespace.avatarUrl.isEmpty()
                && project.namespace.id > 0) {
            return groupAvatarUrl(apiBase, project.namespace.id);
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
        if (group.avatarUrl != null && !group.avatarUrl.isEmpty() && group.id > 0) {
            String groupAvatarUrl = groupAvatarUrl(
                    com.gl4a.Gl4Application.get().getApiBaseUrl(), group.id);
            assignAvatarLogo(view, group.name, groupLogoKey(group.id), groupAvatarUrl);
        } else {
            view.setImageDrawable(new DefaultAvatarDrawable(group.name, null, true));
        }
    }

    /**
     * THE address of a group's logo: the API's avatar endpoint, which the app's token may read.
     * GitLab refuses a group's /uploads/ address without a browser session, so that one showed
     * the letter instead (#313).
     */
    private static String groupAvatarUrl(String apiBase, long groupId) {
        return apiBase + "groups/" + groupId + "/avatar";
    }

    /** Async GET /projects/:id + ancestor walk for {@link #assignProjectLogo}; cached per project. */
    private static void assignProjectLogoByLookup(ImageView view, String projectName, long projectId) {
        if (projectId <= 0) {
            view.setImageDrawable(new DefaultAvatarDrawable(projectName, null, true));
            return;
        }
        // Use a large negative offset so project IDs don't collide with user IDs in the cache.
        long cacheId = Long.MIN_VALUE / 2 + projectId;

        ImageViewDelegate delegate = new ImageViewDelegate(view);
        removeOldRequest(delegate);

        // Project ids are per server: the active account's (#356)
        String instance = instanceFolder(null);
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

        Request existing = getRequestForKey(key);
        if (existing != null) {
            existing.views.add(delegate);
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
        request.views = new ArrayList<>();
        request.views.add(delegate);
        sRequests.put(requestId, request);

        sHandler.removeMessages(MSG_DESTROY);
        if (sWorkerThread == null) {
            sWorkerThread = new HandlerThread("GravatarLoader");
            sWorkerThread.start();
            sWorkerHandler = new WorkerHandler(sWorkerThread.getLooper());
        }
        readFromDisk(requestId, request);
        sWorkerHandler.obtainMessage(MSG_LOAD, requestId, 0, (Object) null).sendToTarget();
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
        // Kept under the account's own server too: its user id is that server's (#356)
        assignAvatarInternal(new MenuItemDelegate(context, item), userName, userId, avatarUrl,
                null, false, instanceUrl);
    }

    public static Bitmap loadUserAvatarSynchronously(Context context, GitLabUser user) {
        return loadUserAvatarSynchronously(context, user, null);
    }

    /**
     * @param instanceUrl the server {@code user} is on (a notification's own account's), as
     *                    user ids are per server (#356); null → the active account's
     */
    public static Bitmap loadUserAvatarSynchronously(Context context, GitLabUser user,
            @Nullable String instanceUrl) {
        if (user == null) {
            return null;
        }
        String instance = instanceFolder(instanceUrl);
        String key = cacheKey(instance, user.id());
        Bitmap cachedBitmap = loadBitmapFromCache(context, key);
        if (cachedBitmap != null) {
            return cachedBitmap;
        }
        try {
            String avatarUrl = makeUrl(onServer(user.avatarUrl(), instanceUrl), user.id());
            if (avatarUrl == null) return null;
            Bitmap bitmap = fetchBitmap(avatarUrl);
            if (bitmap != null) {
                synchronized (AvatarHandler.class) {
                    sCache.put(key, bitmap);
                }
                saveToDisk(instance, user.id(), bitmap);
            }
            return bitmap;
        } catch (Exception e) {
            return null;
        }
    }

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
    public static Bitmap fetchLargePicture(String avatarUrl, int sizePx) throws IOException {
        String url = largePictureUrl(avatarUrl, sizePx);
        if (url == null) {
            throw new IOException("No picture URL");
        }
        return fetchBitmap(url, com.gl4a.Gl4Application.get().getInstanceUrl(), sizePx);
    }

    /**
     * {@code url} asking for the picture large: GitLab's ?width= (and any s= or size=) dropped,
     * so GitLab sends the uploaded picture as it is; Gravatar asked for {@code sizePx} (#358).
     */
    @Nullable
    static String largePictureUrl(@Nullable String url, int sizePx) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        if (url.startsWith("/")) {
            url = com.gl4a.Gl4Application.get().getInstanceUrl() + url;
        }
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

    private static Bitmap loadBitmapFromCache(Context context, String key) {
        synchronized (AvatarHandler.class) {
            if (sCache == null) {
                initialize(context);
            }
            return sCache.get(key);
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
        assignAvatarInternal(view, userName, userId, url, email, false);
    }

    private static void assignAvatarInternal(ViewDelegate view,
            String userName, long userId, String url, String email, boolean isLogo) {
        assignAvatarInternal(view, userName, userId, url, email, isLogo, null);
    }

    /** @param instanceUrl the server the picture is of; null → the active account's (#356) */
    private static void assignAvatarInternal(ViewDelegate view,
            String userName, long userId, String url, String email, boolean isLogo,
            @Nullable String instanceUrl) {
        removeOldRequest(view);

        String instance = instanceFolder(instanceUrl);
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
        if (userId <= 0) {
            return;
        }

        Request request = getRequestForKey(key);
        if (request != null) {
            request.views.add(view);
            return;
        }

        String resolvedUrl = makeUrl(onServer(url, instanceUrl), userId);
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
        request.views = new ArrayList<>();
        request.views.add(view);
        sRequests.put(requestId, request);

        sHandler.removeMessages(MSG_DESTROY);
        if (sWorkerThread == null) {
            sWorkerThread = new HandlerThread("GravatarLoader");
            sWorkerThread.start();
            sWorkerHandler = new WorkerHandler(sWorkerThread.getLooper());
        }
        readFromDisk(requestId, request);
        Message msg = sWorkerHandler.obtainMessage(MSG_LOAD, requestId, 0, request.url);
        msg.sendToTarget();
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
    }

    /**
     * Fetches the avatar URL for a project, walking up the namespace hierarchy when no avatar
     * is set at the project level:
     *   project avatar → parent group/namespace avatar → grandparent group → … → root namespace.
     * Returns null only when no level has an avatar (caller shows initials).
     * The namespace object is embedded in the project response so the first two levels cost
     * only one API call; each subsequent ancestor level costs one /groups/{id} call (max 5).
     */
    private static String fetchProjectAvatarUrl(long projectId) throws IOException {
        return fetchProjectAvatarUrl(projectId, com.gl4a.Gl4Application.get().getApiBaseUrl());
    }

    private static String fetchProjectAvatarUrl(long projectId, String apiBase)
            throws IOException {
        OkHttpClient client = ServiceFactory.getImageHttpClient();

        String projectJson = fetchJsonString(client, apiBase + "projects/" + projectId);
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
                        ? groupAvatarUrl(apiBase, ns.optLong("id")) : avatarUrl;
            }

            // User namespaces are always root — nothing further to walk.
            if (!isGroup) return null;

            // Levels 3+: walk up ancestor groups via parent_id (bounded to 5 levels)
            long parentId = ns.optLong("parent_id", 0);
            for (int depth = 0; depth < 5 && parentId > 0; depth++) {
                String groupJson = fetchJsonString(client,
                        apiBase + "groups/" + parentId);
                if (groupJson == null) break;
                org.json.JSONObject group = new org.json.JSONObject(groupJson);
                if (jsonAvatarUrl(group) != null) return groupAvatarUrl(apiBase, parentId);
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

    private static String fetchJsonString(OkHttpClient client, String url) throws IOException {
        okhttp3.Request req = PictureRequestGate.pictureRequest().url(url).build();
        try (okhttp3.Response resp = client.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null;
            return resp.body().string();
        }
    }

    /** Returns the unescaped value of {@code "key":"VALUE"}, or null if absent/null/empty. */
    private static String parseJsonString(String json, String key) {
        String search = "\"" + key + "\":\"";
        int idx = json.indexOf(search);
        if (idx < 0) return null;
        int start = idx + search.length();
        int end = json.indexOf("\"", start);
        if (end <= start) return null;
        String v = json.substring(start, end).replace("\\/", "/").replace("\\u0026", "&");
        return (v.isEmpty() || v.equals("null")) ? null : v;
    }

    /** Returns the long value of {@code "key":N}, or 0 if absent or JSON null. */
    private static long parseJsonLong(String json, String key) {
        String search = "\"" + key + "\":";
        int idx = json.indexOf(search);
        if (idx < 0) return 0;
        int start = idx + search.length();
        while (start < json.length() && json.charAt(start) == ' ') start++;
        if (start >= json.length() || json.charAt(start) == 'n') return 0; // null
        int end = start;
        while (end < json.length()
                && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '-')) end++;
        try { return Long.parseLong(json.substring(start, end)); }
        catch (NumberFormatException e) { return 0; }
    }

    /** Returns the raw JSON object string for {@code "key":{...}}, or null if absent. */
    private static String parseJsonObject(String json, String key) {
        String search = "\"" + key + "\":{";
        int idx = json.indexOf(search);
        if (idx < 0) return null;
        int start = idx + search.length() - 1; // position of opening {
        int depth = 1;
        int i = start + 1;
        while (i < json.length() && depth > 0) {
            char c = json.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') depth--;
            i++;
        }
        return depth == 0 ? json.substring(start, i) : null;
    }

    /**
     * Calls GET /api/v4/users?search=EMAIL&per_page=1.
     * Returns the first matching user's avatar_url — this is the actual uploaded profile picture,
     * unlike /api/v4/avatar?email= which ignores uploaded avatars on some instances and returns
     * a Gravatar URL regardless.
     */
    private static String fetchUserAvatarByEmail(String email) throws IOException {
        com.gl4a.Gl4Application app = com.gl4a.Gl4Application.get();
        String apiUrl = app.getApiBaseUrl() + "users?search="
                + android.net.Uri.encode(email) + "&per_page=1";

        OkHttpClient client = ServiceFactory.getImageHttpClient();
        okhttp3.Request request = PictureRequestGate.pictureRequest().url(apiUrl).build();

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
    private static String fetchAvatarUrlFromApi(String email) throws IOException {
        com.gl4a.Gl4Application app = com.gl4a.Gl4Application.get();
        String apiUrl = app.getApiBaseUrl() + "avatar?email="
                + android.net.Uri.encode(email) + "&size=" + sMaxImageSizePx;

        OkHttpClient client = ServiceFactory.getImageHttpClient();
        okhttp3.Request request = PictureRequestGate.pictureRequest().url(apiUrl).build();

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
     * {@code url} made absolute against {@code instanceUrl}, the server the picture is of, when
     * it's relative (/uploads/…); unchanged otherwise, or with no server given (#356): it was
     * completed with the active server's address, so another server's user N got this one's.
     */
    private static String onServer(@Nullable String url, @Nullable String instanceUrl) {
        if (url == null || instanceUrl == null || !url.startsWith("/")) return url;
        String base = instanceUrl.endsWith("/")
                ? instanceUrl.substring(0, instanceUrl.length() - 1) : instanceUrl;
        return base + url;
    }

    private static String makeUrl(String url, long userId) {
        if (url == null) {
            return null;
        }
        // If the URL is relative, prepend the instance base URL.
        if (url.startsWith("/")) {
            url = com.gl4a.Gl4Application.get().getInstanceUrl() + url;
        }
        Uri.Builder builder = Uri.parse(url).buildUpon()
                .appendQueryParameter("s", String.valueOf(sMaxImageSizePx));
        // Auth for instance avatars is handled by the sImageHttpClient interceptor in
        // ServiceFactory which adds PRIVATE-TOKEN header for all requests to the instance host.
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

    private static void removeOldRequest(ViewDelegate view) {
        int count = sRequests.size();
        for (int i = 0; i < count; i++) {
            Request request = sRequests.valueAt(i);
            if (request.views.remove(view)) {
                if (request.views.isEmpty()) {
                    if (sWorkerHandler != null) {
                        sWorkerHandler.removeMessages(MSG_LOAD, request.url);
                    }
                    sRequests.removeAt(i);
                }
                return;
            }
        }
    }

    private static Bitmap fetchBitmap(String url) throws IOException {
        return fetchBitmap(url, com.gl4a.Gl4Application.get().getInstanceUrl());
    }

    private static Bitmap fetchBitmap(String url, @Nullable String instanceBase)
            throws IOException {
        return fetchBitmap(url, instanceBase, 0);
    }

    /** @param maxSizePx > 0: decoded at no less than this, halving a larger picture (#358) */
    private static Bitmap fetchBitmap(String url, @Nullable String instanceBase, int maxSizePx)
            throws IOException {
        // gitlab.com and some self-hosted instances return relative avatar URLs (e.g. /uploads/...).
        // OkHttp requires an absolute URL; prepend the instance base URL when the path is relative.
        if (url != null && url.startsWith("/")) {
            if (instanceBase != null) url = instanceBase + url;
        }
        OkHttpClient client = ServiceFactory.getImageHttpClient();
        okhttp3.Request request = PictureRequestGate.pictureRequest()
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
    // Bitmaps are persisted to filesDir/avatars/{server}/{id}.png (see instanceFolder,
    // #356) as a stale-while-revalidate placeholder. On app restart, assignAvatarInternal()
    // shows the disk bitmap immediately (no initials flash) but still triggers a background
    // network fetch so the avatar is always refreshed from the server each session.

    private static File avatarFile(Context ctx, String instance, long id) {
        File dir = new File(new File(ctx.getFilesDir(), "avatars"), instance);
        dir.mkdirs();
        return new File(dir, id + ".png");
    }

    private static void saveToDisk(String instance, long id, Bitmap bitmap) {
        Context ctx = com.gl4a.Gl4Application.get();
        if (ctx == null || bitmap == null) return;
        try (FileOutputStream fos = new FileOutputStream(avatarFile(ctx, instance, id))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, fos);
        } catch (Exception e) {
            Log.d(TAG, "Failed to save avatar to disk for id=" + id);
        }
    }

    /**
     * Reads the persisted avatar for id on server {@code instance} from disk, or null if none.
     * Does NOT populate the LruCache — the caller decides what to do with it.
     */
    @Nullable
    static Bitmap loadAvatarFromDisk(Context context, String instance, long id) {
        File f = new File(new File(new File(context.getFilesDir(), "avatars"), instance),
                id + ".png");
        if (!f.exists()) return null;
        return BitmapFactory.decodeFile(f.getAbsolutePath());
    }

    /**
     * Called once at app start, off the main thread. Does not pre-load pictures: disk is read
     * on demand in assignAvatarInternal(); pre-loading into the LruCache would suppress the
     * background network refresh that keeps avatars up-to-date.
     *
     * <p>Deletes the pictures saved before they were kept per server, directly in avatars/:
     * which server's they were can't be told, so one could be another account's person (#356).
     * They download again once, with initials until then. Only a list of a few folders after.
     */
    public static void prewarmFromDisk(Context context) {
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
            switch (msg.what) {
                case MSG_LOAD:
                    String url = (String) msg.obj;
                    int requestId = msg.arg1;
                    Request req = sRequests.get(requestId);
                    Bitmap bitmap = null;
                    // The saved copy, read (and shown) by sDiskReader ahead of this download;
                    // waited for so the download is compared with it, and its placeholder
                    // always comes before this result (#343)
                    Bitmap diskBitmap = null;
                    if (req != null && req.disk != null) {
                        try {
                            diskBitmap = req.disk.get();
                        } catch (Exception e) {
                            // No saved copy to compare with
                        }
                    }
                    if (req != null && req.apiFirst && req.projectId > 0) {
                        // Project avatar path: fetch via GET /projects/{id}.
                        try {
                            String projectAvatarUrl = fetchProjectAvatarUrl(req.projectId);
                            if (projectAvatarUrl != null) bitmap = fetchBitmap(projectAvatarUrl);
                        } catch (Exception e) {
                            Log.d(TAG, "Project avatar fetch failed for id=" + req.projectId);
                        }
                    } else if (req != null && req.apiFirst && req.email != null) {
                        // Email-only path: user search first (returns actual uploaded avatar),
                        // then Gravatar (req.url) as fallback.
                        try {
                            String userAvatarUrl = fetchUserAvatarByEmail(req.email);
                            if (userAvatarUrl != null) bitmap = fetchBitmap(userAvatarUrl);
                        } catch (Exception e) {
                            Log.d(TAG, "User search failed for " + req.email + ", trying Gravatar");
                        }
                        if (bitmap == null && req.url != null) {
                            try {
                                bitmap = fetchBitmap(req.url);
                            } catch (Exception e2) {
                                Log.d(TAG, "Gravatar fallback also failed for " + req.email);
                            }
                        }
                    } else {
                        try {
                            bitmap = fetchBitmap(url);
                        } catch (Exception e) {
                            // Tier 2: GitLab Avatar API — GET /api/v4/avatar?email=EMAIL&size=N
                            // Works on instances where /uploads/ rejects token auth.
                            if (req != null && req.email != null) {
                                try {
                                    String apiUrl = fetchAvatarUrlFromApi(req.email);
                                    if (apiUrl != null && !apiUrl.equals(url)) {
                                        bitmap = fetchBitmap(apiUrl);
                                    }
                                } catch (Exception e2) {
                                    Log.d(TAG, "Avatar API fallback failed for " + req.email);
                                }
                            }
                            // Tier 3: Gravatar by email hash
                            if (bitmap == null && req != null && req.fallbackUrl != null) {
                                try {
                                    bitmap = fetchBitmap(req.fallbackUrl);
                                } catch (Exception e3) {
                                    Log.d(TAG, "Gravatar fallback also failed");
                                }
                            }
                            if (bitmap == null) {
                                Log.e(TAG, "All avatar sources failed for " + url, e);
                            }
                        }
                    }
                    boolean changed = bitmap != null
                            && (diskBitmap == null || !bitmap.sameAs(diskBitmap));
                    if (changed && req != null) saveToDisk(req.instance, req.id, bitmap);
                    sHandler.obtainMessage(MSG_LOADED, requestId, changed ? 1 : 0, bitmap)
                            .sendToTarget();
                    break;
            }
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
            mPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
        public boolean equals(Object obj) {
            return obj instanceof MenuItemDelegate && ((MenuItemDelegate) obj).mItem == mItem;
        }
    }
}