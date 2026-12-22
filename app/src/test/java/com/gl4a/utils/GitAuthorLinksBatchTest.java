package com.gl4a.utils;

import android.content.SharedPreferences;

import com.gl4a.gitlab.model.GitLabUser;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The git author links saved once per list, and only when they change (#389): a project's
 * opening remembered its 25 commits' authors one by one, each rewriting up to 2000 links.
 * What the phone keeps is the same as with one save per link. Robolectric for org.json.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class GitAuthorLinksBatchTest {
    private static final String ACCOUNT = "user1";

    private CountingPrefs mPrefs;

    @Before
    public void setUp() {
        GitAuthorLinks.forgetLoaded();
        mPrefs = new CountingPrefs();
    }

    @After
    public void tearDown() {
        GitAuthorLinks.forgetLoaded();
    }

    private static GitLabUser user(int n, String avatar) {
        GitLabUser user = GitLabUser.create("user" + n, n);
        user.name = "User " + n;
        user.avatarUrl = avatar;
        return user;
    }

    private static String email(int n) {
        return "user" + n + "@example.com";
    }

    @Test
    public void aBatchOfLinks_savedOnce() {
        GitAuthorLinks.Batch batch = new GitAuthorLinks.Batch();
        for (int i = 0; i < 25; i++) batch.add(email(i), user(i, "https://a.example/" + i));
        GitAuthorLinks.putAll(ACCOUNT, mPrefs, batch);
        assertEquals(1, mPrefs.writes);
        assertEquals(25, links(mPrefs.values.get(ACCOUNT)).length());
    }

    @Test
    public void unchangedLinks_nothingSaved() {
        GitAuthorLinks.Batch batch = new GitAuthorLinks.Batch();
        for (int i = 0; i < 25; i++) batch.add(email(i % 7), user(i % 7, null));
        GitAuthorLinks.putAll(ACCOUNT, mPrefs, batch);
        assertEquals(1, mPrefs.writes);

        // The last link used again (a new copy of it): nothing written
        put(email(3), user(3, null));
        assertEquals(1, mPrefs.writes);
        // The same list again, as a project opened again: nothing written
        GitAuthorLinks.putAll(ACCOUNT, mPrefs, batch);
        assertEquals(1, mPrefs.writes);
        // Kept after a new start too
        GitAuthorLinks.forgetLoaded();
        GitAuthorLinks.putAll(ACCOUNT, mPrefs, batch);
        assertEquals(1, mPrefs.writes);

        // A changed avatar is saved
        put(email(6), user(6, "https://a.example/new"));
        assertEquals(2, mPrefs.writes);
        // A link used again moves it (least recently used dropped first): saved, as before
        put(email(0), user(0, null));
        assertEquals(3, mPrefs.writes);
    }

    @Test
    public void ignoredLinks_nothingLoadedOrSaved() {
        put(null, user(1, null));
        put(email(1), null);
        put(email(1), GitLabUser.create(null, 1));
        GitAuthorLinks.putAll(null, mPrefs, batchOf(email(1), user(1, null)));
        assertEquals(0, mPrefs.writes);
        assertEquals(0, mPrefs.reads);
    }

    /**
     * The same uses (gets, puts, lists) leave the phone with what one save per link left:
     * the same links, in the same order, the least recently used dropped past 2000.
     */
    @Test
    public void storedAsWithOneSavePerLink() throws JSONException {
        Random random = new Random(389);
        OldLinks old = new OldLinks();
        for (int round = 0; round < 400; round++) {
            int kind = random.nextInt(10);
            if (kind < 3) {
                // Looked up (moves a link)
                String email = email(random.nextInt(2600)).toUpperCase(Locale.ROOT);
                GitLabUser expected = old.get(email);
                GitLabUser got = GitAuthorLinks.get(ACCOUNT, mPrefs, email);
                assertEquals(expected == null, got == null);
                continue;
            }
            if (kind == 3) {
                // A new start: read again from the phone
                GitAuthorLinks.forgetLoaded();
                old.forgetLoaded();
                continue;
            }
            GitAuthorLinks.Batch batch = new GitAuthorLinks.Batch();
            int size = kind < 6 ? 1 : 1 + random.nextInt(40);
            for (int i = 0; i < size; i++) {
                // Mostly links already kept, some new ones, some changed
                int n = random.nextInt(4) == 0 ? 2000 + random.nextInt(600)
                        : random.nextInt(2100);
                String avatar = random.nextInt(8) == 0 ? "https://a.example/" + round : null;
                String email = (random.nextBoolean() ? " " : "") + email(n);
                batch.add(email, user(n, avatar));
                old.put(email, user(n, avatar));
            }
            // Many first, to reach the 2000 cap early
            if (round < 60) {
                for (int i = 0; i < 40; i++) {
                    int n = round * 40 + i;
                    batch.add(email(n), user(n, null));
                    old.put(email(n), user(n, null));
                }
            }
            GitAuthorLinks.putAll(ACCOUNT, mPrefs, batch);
            assertEquals(old.stored, mPrefs.values.get(ACCOUNT));
        }
        assertEquals(GitAuthorLinks.MAX, links(mPrefs.values.get(ACCOUNT)).length());
        assertTrue(mPrefs.writes < old.writes);
    }

    @Test
    public void manyThreads_keptWhole() throws Exception {
        List<Thread> threads = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            int from = t * 300;
            threads.add(new Thread(() -> {
                for (int i = 0; i < 300; i += 10) {
                    GitAuthorLinks.Batch batch = new GitAuthorLinks.Batch();
                    for (int j = i; j < i + 10; j++) {
                        batch.add(email(from + j), user(from + j, null));
                    }
                    GitAuthorLinks.putAll(ACCOUNT, mPrefs, batch);
                    GitAuthorLinks.get(ACCOUNT, mPrefs, email(from + i));
                }
            }));
        }
        for (Thread thread : threads) thread.start();
        for (Thread thread : threads) thread.join();
        JSONObject stored = links(mPrefs.values.get(ACCOUNT));
        assertEquals(GitAuthorLinks.MAX, stored.length());
        GitAuthorLinks.forgetLoaded();
        assertNotNull(GitAuthorLinks.get(ACCOUNT, mPrefs, stored.keys().next()));
        assertNull(GitAuthorLinks.get(ACCOUNT, mPrefs, "nobody@example.com"));
    }

    private void put(String email, GitLabUser user) {
        GitAuthorLinks.putAll(ACCOUNT, mPrefs, batchOf(email, user));
    }

    private static GitAuthorLinks.Batch batchOf(String email, GitLabUser user) {
        GitAuthorLinks.Batch batch = new GitAuthorLinks.Batch();
        batch.add(email, user);
        return batch;
    }

    private static JSONObject links(String stored) {
        try {
            return new JSONObject(stored);
        } catch (JSONException e) {
            throw new AssertionError(e);
        }
    }

    /** GitAuthorLinks as it was before #389: every put saved, changed or not. */
    private final class OldLinks {
        LinkedHashMap<String, GitLabUser> links;
        String stored;
        int writes;

        private LinkedHashMap<String, GitLabUser> links() throws JSONException {
            if (links != null) return links;
            links = new LinkedHashMap<>(16, 0.75f, true);
            if (stored != null) {
                JSONObject json = new JSONObject(stored);
                java.util.Iterator<String> keys = json.keys();
                while (keys.hasNext()) {
                    String email = keys.next();
                    JSONObject u = json.getJSONObject(email);
                    GitLabUser user = GitLabUser.create(u.getString("username"), u.optLong("id"));
                    user.name = u.optString("name", null);
                    user.avatarUrl = u.optString("avatar_url", null);
                    links.put(email, user);
                }
            }
            return links;
        }

        void forgetLoaded() {
            links = null;
        }

        GitLabUser get(String email) throws JSONException {
            return links().get(email.toLowerCase(Locale.ROOT).trim());
        }

        void put(String email, GitLabUser user) throws JSONException {
            LinkedHashMap<String, GitLabUser> links = links();
            links.put(email.toLowerCase(Locale.ROOT).trim(), user);
            while (links.size() > GitAuthorLinks.MAX) {
                links.remove(links.keySet().iterator().next());
            }
            JSONObject json = new JSONObject();
            for (Map.Entry<String, GitLabUser> e : links.entrySet()) {
                GitLabUser u = e.getValue();
                JSONObject entry = new JSONObject()
                        .put("username", u.login())
                        .put("id", u.id());
                if (u.name != null) entry.put("name", u.name);
                if (u.avatarUrl() != null) entry.put("avatar_url", u.avatarUrl());
                json.put(e.getKey(), entry);
            }
            stored = json.toString();
            writes++;
        }
    }

    /** Preferences in memory, counting what's read and written. */
    static final class CountingPrefs implements SharedPreferences {
        final Map<String, String> values = new HashMap<>();
        int writes;
        int reads;

        @Override
        public Map<String, ?> getAll() {
            return new HashMap<>(values);
        }

        @Override
        public String getString(String key, String defValue) {
            reads++;
            return values.containsKey(key) ? values.get(key) : defValue;
        }

        @Override
        public Set<String> getStringSet(String key, Set<String> defValues) {
            return defValues;
        }

        @Override
        public int getInt(String key, int defValue) {
            return defValue;
        }

        @Override
        public long getLong(String key, long defValue) {
            return defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            return defValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            return defValue;
        }

        @Override
        public boolean contains(String key) {
            return values.containsKey(key);
        }

        @Override
        public Editor edit() {
            return new Editor() {
                final Map<String, String> puts = new HashMap<>();

                @Override
                public Editor putString(String key, String value) {
                    puts.put(key, value);
                    return this;
                }

                @Override
                public Editor putStringSet(String key, Set<String> values) {
                    return this;
                }

                @Override
                public Editor putInt(String key, int value) {
                    return this;
                }

                @Override
                public Editor putLong(String key, long value) {
                    return this;
                }

                @Override
                public Editor putFloat(String key, float value) {
                    return this;
                }

                @Override
                public Editor putBoolean(String key, boolean value) {
                    return this;
                }

                @Override
                public Editor remove(String key) {
                    puts.put(key, null);
                    return this;
                }

                @Override
                public Editor clear() {
                    return this;
                }

                @Override
                public boolean commit() {
                    apply();
                    return true;
                }

                @Override
                public void apply() {
                    synchronized (CountingPrefs.this) {
                        writes++;
                        values.putAll(puts);
                    }
                }
            };
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener listener) {
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener listener) {
        }
    }
}
