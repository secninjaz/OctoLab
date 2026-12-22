package com.gl4a.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import com.gl4a.Gl4Application;
import com.gl4a.gitlab.model.GitLabUser;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * THE git email → GitLab account answers (#322): which account GitLab linked an email's
 * commits to, learnt from commit lists, taps on an author and Contributors' lookups. Kept on
 * the phone per account (its server's answers), for as long as the account is signed in, and
 * deleted when it's logged out. Only the link is kept (id, username, name, avatar address);
 * pictures stay in the shared picture cache. At most {@link #MAX} per account, the least
 * recently used dropped first. Saved once per {@link #put} or {@link #putAll}, and only when
 * what the phone keeps would change (#389).
 */
public final class GitAuthorLinks {
    private static final String PREFS = "git_author_links";
    static final int MAX = 2000;
    private static final String[] NONE = new String[0];
    // Per account key: its links, as kept in memory
    private static final Map<String, Links> sLinks = new LinkedHashMap<>();

    /** An account's links, in use order (least recent first), and what the phone has. */
    private static final class Links {
        final LinkedHashMap<String, GitLabUser> map = new LinkedHashMap<>(16, 0.75f, true);
        // The emails in the order the phone has them (last saved or loaded)
        String[] saved = NONE;
    }

    /**
     * Links found together, e.g. a commit list's authors (#389): kept in the order added, as
     * that many {@link #put}s would, and saved once.
     */
    public static final class Batch {
        final List<String> emails = new ArrayList<>();
        final List<GitLabUser> users = new ArrayList<>();

        public void add(@Nullable String email, @Nullable GitLabUser user) {
            if (email == null || user == null || user.login() == null) return;
            emails.add(email);
            users.add(user);
        }

        public boolean isEmpty() {
            return emails.isEmpty();
        }
    }

    private GitAuthorLinks() {
    }

    private static String normalize(String email) {
        return email.toLowerCase(Locale.ROOT).trim();
    }

    private static SharedPreferences prefs() {
        return Gl4Application.get().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The account's links, loaded from the phone the first time. */
    @Nullable
    private static Links links(@Nullable String account, SharedPreferences prefs) {
        if (account == null) return null;
        Links links = sLinks.get(account);
        if (links != null) return links;
        links = new Links();
        String stored = prefs.getString(account, null);
        if (stored != null) {
            try {
                JSONObject json = new JSONObject(stored);
                Iterator<String> keys = json.keys();
                while (keys.hasNext()) {
                    String email = keys.next();
                    JSONObject u = json.getJSONObject(email);
                    GitLabUser user = GitLabUser.create(u.getString("username"), u.optLong("id"));
                    user.name = u.optString("name", null);
                    user.avatarUrl = u.optString("avatar_url", null);
                    links.map.put(email, user);
                }
                links.saved = links.map.keySet().toArray(NONE);
            } catch (JSONException e) {
                links.map.clear();
            }
        }
        sLinks.put(account, links);
        return links;
    }

    /** The account GitLab linked {@code email} to, for the active account, or null. */
    @Nullable
    public static synchronized GitLabUser get(@Nullable String email) {
        if (email == null) return null;
        return get(Gl4Application.get().getAuthLogin(), prefs(), email);
    }

    @Nullable
    static synchronized GitLabUser get(@Nullable String account, SharedPreferences prefs,
            String email) {
        Links links = links(account, prefs);
        return links != null ? links.map.get(normalize(email)) : null;
    }

    /** Keeps the link for the active account, on the phone until it's logged out. */
    public static synchronized void put(@Nullable String email, @Nullable GitLabUser user) {
        if (email == null || user == null || user.login() == null) return;
        Batch one = new Batch();
        one.add(email, user);
        putAll(Gl4Application.get().getAuthLogin(), prefs(), one);
    }

    /**
     * Keeps every link of {@code batch} for the active account, in its order, as that many
     * {@link #put}s would; saved once, and only when something changed (#389).
     */
    public static synchronized void putAll(@Nullable Batch batch) {
        if (batch == null || batch.isEmpty()) return;
        putAll(Gl4Application.get().getAuthLogin(), prefs(), batch);
    }

    static synchronized void putAll(@Nullable String account, SharedPreferences prefs,
            Batch batch) {
        if (batch.isEmpty()) return;
        Links links = links(account, prefs);
        if (links == null) return;
        boolean changed = false;
        for (int i = 0; i < batch.emails.size(); i++) {
            GitLabUser user = batch.users.get(i);
            GitLabUser before = links.map.put(normalize(batch.emails.get(i)), user);
            if (before == null || !sameStored(before, user)) changed = true;
            while (links.map.size() > MAX) {
                links.map.remove(links.map.keySet().iterator().next());
                changed = true;
            }
        }
        // Uses (gets and puts) move links: saved when the order differs from the phone's too
        if (changed || !sameOrder(links)) save(account, prefs, links);
    }

    /** Whether two links are saved the same (the fields {@link #save} writes). */
    private static boolean sameStored(GitLabUser a, GitLabUser b) {
        return a.id() == b.id() && equal(a.login(), b.login()) && equal(a.name, b.name)
                && equal(a.avatarUrl(), b.avatarUrl());
    }

    private static boolean equal(@Nullable String a, @Nullable String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** Whether the links are in the order the phone has them. */
    private static boolean sameOrder(Links links) {
        if (links.map.size() != links.saved.length) return false;
        int i = 0;
        for (String email : links.map.keySet()) {
            if (!email.equals(links.saved[i++])) return false;
        }
        return true;
    }

    private static void save(String account, SharedPreferences prefs, Links links) {
        JSONObject json = new JSONObject();
        try {
            for (Map.Entry<String, GitLabUser> e : links.map.entrySet()) {
                GitLabUser u = e.getValue();
                JSONObject entry = new JSONObject()
                        .put("username", u.login())
                        .put("id", u.id());
                if (u.name != null) entry.put("name", u.name);
                if (u.avatarUrl() != null) entry.put("avatar_url", u.avatarUrl());
                json.put(e.getKey(), entry);
            }
        } catch (JSONException e) {
            return;
        }
        prefs.edit().putString(account, json.toString()).apply();
        links.saved = links.map.keySet().toArray(NONE);
    }

    /**
     * How many links the active account keeps in memory, for the debug log (#389); -1 when
     * they aren't loaded yet (it never loads them).
     */
    public static synchronized int loadedCount() {
        Links links = sLinks.get(Gl4Application.get().getAuthLogin());
        return links != null ? links.map.size() : -1;
    }

    /** Deletes an account's links, when it's logged out. */
    public static synchronized void deleteAccount(@Nullable String account) {
        if (account == null) return;
        sLinks.remove(account);
        prefs().edit().remove(account).apply();
    }

    /** Forgets what's in memory, as a new start of the app would (tests). */
    static synchronized void forgetLoaded() {
        sLinks.clear();
    }
}
