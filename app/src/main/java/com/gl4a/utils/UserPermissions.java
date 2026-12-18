package com.gl4a.utils;

import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.service.GitLabGraphQLService;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;
import retrofit2.Response;

/**
 * THE user's permissions on a project or group as GitLab itself answers them (#157): GraphQL
 * userPermissions, which GitLab computes from every way the user has access (their role
 * through the project, its groups, groups shared with them, instance administrators, custom
 * roles) and every state that limits it (archived, features turned off). Memberships alone
 * missed instance admins who aren't members and access through shared groups.
 * <p>
 * One small query per project or group, kept 5 minutes per account; a refresh asks again.
 * Never fails: without an answer (logged out, GitLab refusing, an older GitLab), every
 * permission is false, so nothing is offered that GitLab would refuse.
 */
public final class UserPermissions {
    private static final long KEEP_MS = 5 * 60 * 1000;

    /** What the user may do in a project, and in the group the project belongs to. */
    public static final class Project {
        /** Create labels: granted exactly as milestones (Planner, Reporter and up). */
        public final boolean createLabel;
        /** Manage the project's work items. */
        public final boolean adminIssue;
        /** Manage the work items of the group the project is in; false in a user's space. */
        public final boolean groupAdminIssue;

        Project(boolean createLabel, boolean adminIssue, boolean groupAdminIssue) {
            this.createLabel = createLabel;
            this.adminIssue = adminIssue;
            this.groupAdminIssue = groupAdminIssue;
        }
    }

    /** What the user may do in a group. */
    public static final class Group {
        /** Manage the group's work items. */
        public final boolean adminIssue;

        Group(boolean adminIssue) {
            this.adminIssue = adminIssue;
        }
    }

    private static final String PROJECT_QUERY = "query($path: ID!) {"
            + " project(fullPath: $path) { userPermissions { adminIssue createLabel }"
            + " group { userPermissions { adminIssue } } } }";
    private static final String GROUP_QUERY = "query($path: ID!) {"
            + " group(fullPath: $path) { userPermissions { adminIssue } } }";

    private static final class Entry {
        final long at;
        final Single<?> answer;

        Entry(long at, Single<?> answer) {
            this.at = at;
            this.answer = answer;
        }
    }

    private static final Map<String, Entry> sEntries = new HashMap<>();

    private UserPermissions() {
    }

    /** The user's permissions in the project at {@code fullPath}. */
    public static Single<Project> project(String fullPath, boolean force) {
        return cached("project|" + fullPath, force, () -> {
            Map<String, Object> project = ask(PROJECT_QUERY, fullPath, "project");
            Map<String, Object> permissions = child(project, "userPermissions");
            Map<String, Object> group = child(child(project, "group"), "userPermissions");
            return new Project(flag(permissions, "createLabel"), flag(permissions, "adminIssue"),
                    flag(group, "adminIssue"));
        }, new Project(false, false, false));
    }

    /** The user's permissions in the group at {@code fullPath}. */
    public static Single<Group> group(String fullPath, boolean force) {
        return cached("group|" + fullPath, force, () -> {
            Map<String, Object> group = ask(GROUP_QUERY, fullPath, "group");
            return new Group(flag(child(group, "userPermissions"), "adminIssue"));
        }, new Group(false));
    }

    private static synchronized <T> Single<T> cached(String what, boolean force,
            java.util.concurrent.Callable<T> load, T none) {
        Gl4Application app = Gl4Application.get();
        if (!app.isAuthorized()) return Single.just(none);
        // The account and server its request is made as (#378)
        String key = com.gl4a.ServiceFactory.scopeKey() + "|" + what.toLowerCase(Locale.ROOT);
        long now = SystemClock.elapsedRealtime();
        Entry entry = sEntries.get(key);
        if (!force && entry != null && now - entry.at < KEEP_MS) {
            @SuppressWarnings("unchecked")
            Single<T> answer = (Single<T>) entry.answer;
            return answer;
        }
        Entry[] mine = new Entry[1];
        Single<T> answer = Single.fromCallable(load)
                .subscribeOn(Schedulers.io())
                // Only an answer is kept: a failure is asked again next time
                .doOnError(error -> forget(key, mine[0]))
                .onErrorReturnItem(none)
                .cache();
        mine[0] = new Entry(now, answer);
        sEntries.put(key, mine[0]);
        return answer;
    }

    private static synchronized void forget(String key, Entry entry) {
        if (sEntries.get(key) == entry) sEntries.remove(key);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> ask(String query, String fullPath, String field)
            throws java.io.IOException {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", fullPath);
        Map<String, Object> body = new HashMap<>();
        body.put("query", query);
        body.put("variables", variables);
        Response<Map<String, Object>> response =
                ServiceFactory.getGraphQL(GitLabGraphQLService.class).rawQuery(body).blockingGet();
        Map<String, Object> data = child(response.body(), "data");
        if (!response.isSuccessful() || data == null) {
            throw new java.io.IOException("No permissions from GitLab: HTTP " + response.code());
        }
        // null when GitLab doesn't show it to the user: no permissions
        return child(data, field);
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static Map<String, Object> child(@Nullable Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    private static boolean flag(@Nullable Map<String, Object> map, String key) {
        return map != null && Boolean.TRUE.equals(map.get(key));
    }
}
