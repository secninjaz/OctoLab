package com.gl4a.utils;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Custom headers kept in the token's encrypted store (#381):
 * per account, round trip, removed with the account; a sign-in's only for its server.
 * Plain JUnit, on an in-memory SharedPreferences (the encryption is the store's own).
 */
public class SecureTokenStoreCustomHeadersTest {
    private static final CustomHeaders CF = CustomHeaders.parse(
            "CF-Access-Client-Id: abc123.access\nCF-Access-Client-Secret: s3cr3t-value").headers;
    private static final String SERVER = "https://git.example.org";

    @Test
    public void account_roundTrip_perAccount() {
        MemoryPrefs prefs = new MemoryPrefs();
        SecureTokenStore store = new SecureTokenStore(prefs);
        store.putToken("alice", "fake-token", "pat");
        store.putCustomHeaders("alice", SERVER, CF);
        // Read back as a new store would, from what was written
        SecureTokenStore again = new SecureTokenStore(prefs);
        assertEquals(CF, again.getCustomHeaders("alice", SERVER));
        assertEquals("s3cr3t-value",
                again.getCustomHeaders("alice", SERVER).asMap().get("CF-Access-Client-Secret"));
        assertSame(CustomHeaders.EMPTY, again.getCustomHeaders("bob", SERVER));
        assertSame(CustomHeaders.EMPTY, again.getCustomHeaders(null, SERVER));
        // Kept in the token's store, not as anything readable elsewhere
        assertTrue(prefs.map.containsKey("custom_headers_alice"));
    }

    @Test
    public void account_noneRemoves_andRemovedWithTheAccount() {
        MemoryPrefs prefs = new MemoryPrefs();
        SecureTokenStore store = new SecureTokenStore(prefs);
        store.putCustomHeaders("alice", SERVER, CF);
        store.putCustomHeaders("alice", SERVER, CustomHeaders.EMPTY);
        assertFalse(prefs.map.containsKey("custom_headers_alice"));
        assertFalse(prefs.map.containsKey("custom_headers_server_alice"));
        store.putCustomHeaders("alice", SERVER, CF);
        store.putToken("alice", "fake-token", "pat");
        store.removeToken("alice");
        assertFalse(prefs.map.containsKey("custom_headers_alice"));
        assertFalse(prefs.map.containsKey("custom_headers_server_alice"));
        assertSame(CustomHeaders.EMPTY, store.getCustomHeaders("alice", SERVER));
    }

    @Test
    public void signIn_onlyForItsServer_andCleared() {
        SecureTokenStore store = new SecureTokenStore(new MemoryPrefs());
        assertFalse(store.hasPendingSignInHeaders());
        store.putSignInHeaders("https://git.example.org", CF);
        assertTrue(store.hasPendingSignInHeaders());
        assertEquals(CF, store.getSignInHeaders("https://git.example.org"));
        // Another server is never given them
        assertSame(CustomHeaders.EMPTY, store.getSignInHeaders("https://other.example.org"));
        assertSame(CustomHeaders.EMPTY, store.getSignInHeaders(null));
        // For the log's redaction, whichever server
        assertEquals(CF, store.getPendingSignInHeaders());
        store.putSignInHeaders(null, null);
        assertSame(CustomHeaders.EMPTY, store.getSignInHeaders("https://git.example.org"));
        assertSame(CustomHeaders.EMPTY, store.getPendingSignInHeaders());
        assertFalse(store.hasPendingSignInHeaders());
    }

    @Test
    public void addAccount_entered_becomeTheAccounts() {
        SecureTokenStore store = new SecureTokenStore(new MemoryPrefs());
        store.putSignInHeaders("https://git.example.org", CF);
        store.adoptSignInHeaders("alice", "https://git.example.org");
        assertEquals(CF, store.getCustomHeaders("alice", SERVER));
        assertSame(CustomHeaders.EMPTY, store.getSignInHeaders("https://git.example.org"));
    }

    @Test
    public void addAccount_noneEntered_keepsExisting() {
        SecureTokenStore store = new SecureTokenStore(new MemoryPrefs());
        store.putCustomHeaders("alice", SERVER, CF);
        // Signing in again without entering any
        store.adoptSignInHeaders("alice", "https://git.example.org");
        assertEquals(CF, store.getCustomHeaders("alice", SERVER));
        // Entered for another server: not taken, existing kept, the pending ones forgotten
        CustomHeaders other = CustomHeaders.parse("X-Other: 1").headers;
        store.putSignInHeaders("https://other.example.net", other);
        store.adoptSignInHeaders("alice", "https://git.example.org");
        assertEquals(CF, store.getCustomHeaders("alice", SERVER));
        assertSame(CustomHeaders.EMPTY, store.getSignInHeaders("https://other.example.net"));
    }

    @Test
    public void sameServer_restoresTheHeaders() {
        SecureTokenStore store = new SecureTokenStore(new MemoryPrefs());
        store.putCustomHeaders("alice", "https://git.example.org/gitlab", CF);
        // The same server, however it's written
        assertEquals(CF, store.getCustomHeaders("alice", "https://git.example.org/gitlab"));
        assertEquals(CF, store.getCustomHeaders("alice", "https://git.example.org/gitlab/"));
        assertEquals(CF, store.getCustomHeaders("alice", "HTTPS://Git.Example.org:443/gitlab"));
        assertEquals(CF, store.getCustomHeaders("alice", "git.example.org/gitlab"));
        // Signed in on it again without entering any: still its headers
        store.adoptSignInHeaders("alice", "https://git.example.org/gitlab");
        assertEquals(CF, store.getCustomHeaders("alice", "https://git.example.org/gitlab"));
    }

    @Test
    public void anotherPortOrPath_doesNotGetTheHeaders() {
        SecureTokenStore store = new SecureTokenStore(new MemoryPrefs());
        store.putCustomHeaders("alice", SERVER, CF);
        // The same host on another port, path or scheme is another server
        assertSame(CustomHeaders.EMPTY, store.getCustomHeaders("alice",
                "https://git.example.org:8443"));
        assertSame(CustomHeaders.EMPTY, store.getCustomHeaders("alice",
                "https://git.example.org/other"));
        assertSame(CustomHeaders.EMPTY, store.getCustomHeaders("alice",
                "http://git.example.org"));
        // The account (same username, same host: the same key) signed in on another port
        // without entering any: its headers aren't taken there
        store.adoptSignInHeaders("alice", "https://git.example.org:8443");
        assertSame(CustomHeaders.EMPTY, store.getCustomHeaders("alice",
                "https://git.example.org:8443"));
        // ...and come back when it's on their own server again
        store.adoptSignInHeaders("alice", SERVER);
        assertEquals(CF, store.getCustomHeaders("alice", SERVER));
    }

    @Test
    public void keptBeforeTheUpdate_boundToTheAccountsServer() {
        MemoryPrefs prefs = new MemoryPrefs();
        // As an earlier version kept them: no server
        prefs.map.put("custom_headers_alice", CF.toText());
        SecureTokenStore store = new SecureTokenStore(prefs);
        store.bindCustomHeaders("alice", "https://git.example.org/");
        assertEquals("https://git.example.org", prefs.map.get("custom_headers_server_alice"));
        // Still working on that server, and only there
        assertEquals(CF, store.getCustomHeaders("alice", SERVER));
        assertSame(CustomHeaders.EMPTY, store.getCustomHeaders("alice",
                "https://git.example.org:8443"));
        // Binding again changes nothing
        store.bindCustomHeaders("alice", "https://git.example.org:8443");
        assertEquals(CF, store.getCustomHeaders("alice", SERVER));
        // None kept: nothing written
        store.bindCustomHeaders("bob", SERVER);
        assertFalse(prefs.map.containsKey("custom_headers_server_bob"));
    }

    @Test
    public void keptBeforeTheUpdate_readFirst_forTheServerAskedOnly() {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.map.put("custom_headers_alice", CF.toText());
        SecureTokenStore store = new SecureTokenStore(prefs);
        assertEquals(CF, store.getCustomHeaders("alice", SERVER));
        assertSame(CustomHeaders.EMPTY, store.getCustomHeaders("alice",
                "https://git.example.org/other"));
    }

    /** Just enough SharedPreferences, in memory. */
    private static final class MemoryPrefs implements SharedPreferences {
        final Map<String, Object> map = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(map); }
        @Override public String getString(String key, String def) {
            Object v = map.get(key);
            return v instanceof String ? (String) v : def;
        }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String key, Set<String> def) {
            Object v = map.get(key);
            return v instanceof Set ? (Set<String>) v : def;
        }
        @Override public int getInt(String key, int def) {
            Object v = map.get(key);
            return v instanceof Integer ? (Integer) v : def;
        }
        @Override public long getLong(String key, long def) {
            Object v = map.get(key);
            return v instanceof Long ? (Long) v : def;
        }
        @Override public float getFloat(String key, float def) {
            Object v = map.get(key);
            return v instanceof Float ? (Float) v : def;
        }
        @Override public boolean getBoolean(String key, boolean def) {
            Object v = map.get(key);
            return v instanceof Boolean ? (Boolean) v : def;
        }
        @Override public boolean contains(String key) { return map.containsKey(key); }
        @Override public Editor edit() { return new MemoryEditor(); }
        @Override public void registerOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener l) { }
        @Override public void unregisterOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener l) { }

        private final class MemoryEditor implements Editor {
            private final Map<String, Object> puts = new HashMap<>();
            private final java.util.List<String> removes = new java.util.ArrayList<>();
            private boolean clear;

            @Override public Editor putString(String k, String v) { puts.put(k, v); return this; }
            @Override public Editor putStringSet(String k, Set<String> v) { puts.put(k, v); return this; }
            @Override public Editor putInt(String k, int v) { puts.put(k, v); return this; }
            @Override public Editor putLong(String k, long v) { puts.put(k, v); return this; }
            @Override public Editor putFloat(String k, float v) { puts.put(k, v); return this; }
            @Override public Editor putBoolean(String k, boolean v) { puts.put(k, v); return this; }
            @Override public Editor remove(String k) { removes.add(k); return this; }
            @Override public Editor clear() { clear = true; return this; }
            @Override public boolean commit() { apply(); return true; }
            @Override public void apply() {
                if (clear) map.clear();
                for (String k : removes) map.remove(k);
                for (Map.Entry<String, Object> e : puts.entrySet()) {
                    if (e.getValue() == null) map.remove(e.getKey());
                    else map.put(e.getKey(), e.getValue());
                }
            }
        }
    }
}
