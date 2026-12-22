package com.gl4a.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * THE memory of what a GitLab server can answer (#377), kept for good, per server (by its
 * address's host, with its port and path if it has them), for every account on it: e.g. that
 * it has no {@code WorkItem.features} yet, or no names for CI statuses. Learnt from a real
 * request's answer, never from a probe, so an older server pays at most one request asked
 * again, once, instead of on every screen and every app run; asked the remembered way from
 * then on, and learnt again only when that way fails too (e.g. after the server is upgraded).
 * A remembered way that only leaves something out (the paid tiers' widgets, the milestone's
 * burnup report, a group work item's fields) doesn't fail after an upgrade, so it is kept until
 * the app's data is cleared. So is a server remembered without Commit.signature (the commit
 * page's signature badge, CommitAuthors.SIGNATURE_CAPABILITY, #398): asked without it, the
 * query doesn't fail after an upgrade, so the badge stays off on that server until the app's
 * data is cleared; learning it again is #396's relearn item.
 * <p>
 * Stored in the app's own preferences; plain Java with a memory store where there is no app
 * (tests).
 */
public final class ServerCapabilities {
    /** Where the choices are kept. */
    public interface Store {
        @Nullable
        String get(String key);

        /** {@code value} null: forget it. */
        void put(String key, @Nullable String value);
    }

    private static final String PREFS = "server_capabilities";

    private static volatile Store sStore;

    private ServerCapabilities() {
    }

    /** A choice remembered for {@code server} (its address), or null if none yet. */
    @Nullable
    public static String get(String server, String capability) {
        return store().get(keyOf(server, capability));
    }

    /** Whether {@code server} is remembered with {@code value} for {@code capability}. */
    public static boolean is(String server, String capability, String value) {
        return value.equals(get(server, capability));
    }

    public static void put(String server, String capability, @Nullable String value) {
        store().put(keyOf(server, capability), value);
    }

    public static void forget(String server, String capability) {
        put(server, capability, null);
    }

    /** A boolean choice, or {@code fallback} if none was remembered. */
    public static boolean getBoolean(String server, String capability, boolean fallback) {
        String value = get(server, capability);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    public static void putBoolean(String server, String capability, boolean value) {
        put(server, capability, String.valueOf(value));
    }

    /**
     * Whether a GraphQL error (one of an answer's "errors", or its message) says the server's
     * schema hasn't what was asked, the only kind of error worth remembering for good (#377):
     * a field ("Field 'x' doesn't exist on type 'Y'", undefinedField), an argument ("Field 'x'
     * doesn't accept argument 'y'", argumentNotAccepted, "has no argument"), a type ("No such
     * type", undefinedType) or an enum value (the {@code type} argument "has an invalid value",
     * e.g. no {@code WORKITEM} to-do type). Not a timeout, GitLab's own error or a query's
     * complexity: those pass, and are asked the usual way again next time. Messages as GitLab
     * 19.6.2-ee answered them on 11 Dec 2026.
     */
    public static boolean isSchemaError(@Nullable Object error) {
        String message = null;
        Object code = null;
        Object argument = null;
        if (error instanceof String) {
            message = (String) error;
        } else if (error instanceof Map) {
            Object m = ((Map<?, ?>) error).get("message");
            message = m instanceof String ? (String) m : null;
            Object extensions = ((Map<?, ?>) error).get("extensions");
            if (extensions instanceof Map) {
                code = ((Map<?, ?>) extensions).get("code");
                argument = ((Map<?, ?>) extensions).get("argumentName");
            }
        }
        if ("undefinedField".equals(code) || "argumentNotAccepted".equals(code)
                || "undefinedType".equals(code)) {
            return true;
        }
        if ("argumentLiteralsIncompatible".equals(code) && "type".equals(argument)) return true;
        if (message == null) return false;
        return message.contains("doesn't exist on type")
                || message.contains("doesn't accept argument")
                || message.contains("has no argument")
                || message.contains("No such type")
                || (message.contains("Argument 'type'") && message.contains("invalid value"))
                || (message.contains("WORKITEM") && message.contains("invalid value"));
    }

    /**
     * The key for a server's choice: "host[:port][/path]|capability", the host in lower case,
     * so "https://GitLab.example.com/" and "https://gitlab.example.com" are one server.
     */
    static String keyOf(@Nullable String server, String capability) {
        return serverKey(server) + "|" + capability;
    }

    static String serverKey(@Nullable String server) {
        if (server == null) return "";
        String trimmed = server.trim();
        try {
            URI uri = URI.create(trimmed);
            if (uri.getHost() != null) {
                StringBuilder key = new StringBuilder(uri.getHost().toLowerCase(Locale.US));
                if (uri.getPort() > 0 && uri.getPort() != 443 && uri.getPort() != 80) {
                    key.append(':').append(uri.getPort());
                }
                String path = uri.getPath();
                if (path != null) {
                    while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
                    key.append(path);
                }
                return key.toString();
            }
        } catch (IllegalArgumentException ignored) {
            // as it is
        }
        return trimmed.toLowerCase(Locale.US);
    }

    private static Store store() {
        Store store = sStore;
        if (store != null) return store;
        synchronized (ServerCapabilities.class) {
            if (sStore == null) {
                SharedPreferences prefs = null;
                try {
                    com.gl4a.Gl4Application app = com.gl4a.Gl4Application.get();
                    if (app != null) prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                } catch (Throwable ignored) {
                    // no app (tests): in memory
                }
                sStore = prefs != null ? new PrefsStore(prefs) : new MemoryStore();
            }
            return sStore;
        }
    }

    /** For tests: choices kept in memory only, none at first. */
    static void useMemoryStore() {
        sStore = new MemoryStore();
    }

    private static final class PrefsStore implements Store {
        private final SharedPreferences mPrefs;

        PrefsStore(SharedPreferences prefs) {
            mPrefs = prefs;
        }

        @Nullable
        @Override
        public String get(String key) {
            return mPrefs.getString(key, null);
        }

        @Override
        public void put(String key, @Nullable String value) {
            if (value == null) {
                mPrefs.edit().remove(key).apply();
            } else {
                mPrefs.edit().putString(key, value).apply();
            }
        }
    }

    private static final class MemoryStore implements Store {
        private final Map<String, String> mValues = new ConcurrentHashMap<>();

        @Nullable
        @Override
        public String get(String key) {
            return mValues.get(key);
        }

        @Override
        public void put(String key, @Nullable String value) {
            if (value == null) {
                mValues.remove(key);
            } else {
                mValues.put(key, value);
            }
        }
    }
}
