package com.gl4a.utils;

import android.net.Uri;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.service.GitLabGraphQLService;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import io.reactivex.Single;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;

/**
 * THE subtitle of a project's or group's screens (#157): GitLab's display name ("testG/OctoLab",
 * as the project's own screen and its work items show it), not the path ("testg/octolab").
 * The path shows at once; the name comes from the shared project lookup ({@link ProjectLookup},
 * kept a minute, one request for lookups at the same time, so usually none when coming from
 * the project) and replaces it when it arrives, also on a screen opened straight from a link.
 * A group's full name likewise, from one small GraphQL query kept a minute.
 */
public final class ProjectTitles {
    private static final long KEEP_MS = 60_000;

    // Names known so far, per account and path, so a screen asking again shows them at once
    private static final Map<String, String> sNames = new HashMap<>();
    // Group lookups, kept a minute and shared while on their way
    private static final Map<String, Entry> sGroups = new HashMap<>();

    private static final class Entry {
        final long at;
        final Single<String> answer;

        Entry(long at, Single<String> answer) {
            this.at = at;
            this.answer = answer;
        }
    }

    private ProjectTitles() {
    }

    /** The subtitle for a screen of the project at {@code owner}/{@code repo}. */
    @Nullable
    public static String project(AppCompatActivity activity, @Nullable String owner,
            @Nullable String repo) {
        if (owner == null || repo == null) return null;
        return project(activity, owner + "/" + repo);
    }

    /** The subtitle for a screen of the project at {@code path} ("group/project"). */
    @Nullable
    public static String project(AppCompatActivity activity, @Nullable String path) {
        if (TextUtils.isEmpty(path)) return path;
        String key = key("project", path);
        WeakReference<AppCompatActivity> screen = new WeakReference<>(activity);
        ProjectLookup.byPath(Uri.encode(path), false)
                .map(response -> {
                    if (!response.isSuccessful() || response.body() == null) return "";
                    String name = response.body().displayName();
                    return name != null ? name : "";
                })
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(name -> show(screen, key, path, name), error -> { });
        return known(key, path);
    }

    /** The subtitle for a screen of the group at {@code path} ("parent/child"). */
    @Nullable
    public static String group(AppCompatActivity activity, @Nullable String path) {
        if (TextUtils.isEmpty(path) || !Gl4Application.get().isAuthorized()) return path;
        String key = key("group", path);
        WeakReference<AppCompatActivity> screen = new WeakReference<>(activity);
        groupName(key, path)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(name -> show(screen, key, path, name), error -> { });
        return known(key, path);
    }

    private static String key(String kind, String path) {
        // The account and server its lookups are made as (#378)
        return com.gl4a.ServiceFactory.scopeKey() + "|" + kind + "|"
                + path.toLowerCase(Locale.ROOT);
    }

    private static synchronized String known(String key, String path) {
        String name = sNames.get(key);
        return name != null ? name : path;
    }

    /** The name in place of the path, if the screen still shows one of them. */
    private static void show(WeakReference<AppCompatActivity> screen, String key, String path,
            String name) {
        if (TextUtils.isEmpty(name)) return;
        String previous;
        synchronized (ProjectTitles.class) {
            previous = sNames.put(key, name);
        }
        AppCompatActivity activity = screen.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        ActionBar actionBar = activity.getSupportActionBar();
        if (actionBar == null || actionBar.getSubtitle() == null) return;
        String shown = actionBar.getSubtitle().toString();
        // Only the path or the name known before: a screen's own subtitle stays its own
        if (shown.startsWith(path) || (previous != null && shown.startsWith(previous))) {
            String start = shown.startsWith(path) ? path : previous;
            actionBar.setSubtitle(name + shown.substring(start.length()));
        }
    }

    private static synchronized Single<String> groupName(String key, String path) {
        long now = SystemClock.elapsedRealtime();
        Entry entry = sGroups.get(key);
        if (entry != null && now - entry.at < KEEP_MS) return entry.answer;
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", path);
        Map<String, Object> body = new HashMap<>();
        body.put("query", "query($path: ID!) { group(fullPath: $path) { fullName } }");
        body.put("variables", variables);
        Entry[] mine = new Entry[1];
        Single<String> answer = ServiceFactory.getGraphQL(GitLabGraphQLService.class)
                .rawQuery(body)
                .map(response -> {
                    Object data = response.body() != null ? response.body().get("data") : null;
                    Object group = data instanceof Map ? ((Map<?, ?>) data).get("group") : null;
                    Object name = group instanceof Map ? ((Map<?, ?>) group).get("fullName")
                            : null;
                    // As a project's name: "Parent / Child" as "Parent/Child"
                    return name instanceof String
                            ? ((String) name).replace(" / ", "/") : "";
                })
                .subscribeOn(Schedulers.io())
                // Only an answer is kept: a failure is asked again next time
                .doOnError(error -> forget(key, mine[0]))
                .cache();
        mine[0] = new Entry(now, answer);
        sGroups.put(key, mine[0]);
        return answer;
    }

    private static synchronized void forget(String key, Entry entry) {
        if (sGroups.get(key) == entry) sGroups.remove(key);
    }
}
