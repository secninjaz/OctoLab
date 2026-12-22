package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * THE custom HTTP headers of an account (#381): name/value pairs
 * an authenticating proxy in front of a self-hosted GitLab needs on every request (Cloudflare
 * Access service tokens, Google IAP, …), as glab's per-host {@code custom_headers}. Secrets,
 * like the token: kept in SecureTokenStore, and only ever sent by {@link TokenScope#PER_HOP}
 * on a hop to the account's own server, next to the token.
 * <p>
 * Written and stored as text, one {@code Name: value} per line. {@link #parse} is the only
 * way to make one, so every header the app sends passed its checks: a name that is an HTTP
 * token and not one the app or the sign-in sets itself, and a value of printable characters
 * only (no line breaks, so nothing can be injected). Plain Java (OkHttp only), tested without
 * a phone.
 */
public final class CustomHeaders {
    public static final CustomHeaders EMPTY = new CustomHeaders(Collections.emptyList());

    /** At most this many headers, and this long a value. */
    static final int MAX_HEADERS = 20;
    static final int MAX_VALUE_LENGTH = 8192;

    /**
     * Names the app or the sign-in set themselves, or that describe the connection or the
     * body: a custom one would replace or break them (lower case).
     */
    private static final Set<String> REFUSED = new HashSet<>(Arrays.asList(
            "host", "authorization", "private-token", "job-token", "cookie",
            "content-length", "content-type", "content-encoding", "transfer-encoding",
            "connection", "keep-alive", "upgrade", "te", "trailer", "proxy-connection",
            "expect", "accept", "accept-encoding", "range", "cache-control", "pragma",
            "user-agent",
            // GitLab's own: acting as another user, or another method than the one sent
            "sudo", "x-http-method-override"));

    /** Why a text can't be used: which line (1-based, 0 for the whole text) and why. */
    public enum Problem {
        NO_COLON, BAD_NAME, REFUSED_NAME, DUPLICATE_NAME, EMPTY_VALUE, BAD_VALUE,
        VALUE_TOO_LONG, TOO_MANY
    }

    /** {@link #parse}'s answer: the headers, or the first problem and its line. */
    public static final class Parsed {
        @Nullable public final CustomHeaders headers;
        @Nullable public final Problem problem;
        public final int line;
        /** The header name the problem is about, when there is one. */
        @Nullable public final String name;

        private Parsed(@Nullable CustomHeaders headers, @Nullable Problem problem, int line,
                @Nullable String name) {
            this.headers = headers;
            this.problem = problem;
            this.line = line;
            this.name = name;
        }

        public boolean ok() {
            return headers != null;
        }
    }

    private final List<String[]> mHeaders;

    private CustomHeaders(List<String[]> headers) {
        mHeaders = headers;
    }

    /**
     * Reads {@code text}, one {@code Name: value} per line; blank lines are skipped, spaces
     * around the name and the value trimmed. Null or blank text: no headers.
     */
    public static Parsed parse(@Nullable String text) {
        if (text == null || text.trim().isEmpty()) return new Parsed(EMPTY, null, 0, null);
        List<String[]> headers = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // Split on any line break, so a stray CR is a line break, never part of a value
        String[] lines = text.split("\r\n|\r|\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.trim().isEmpty()) continue;
            int lineNo = i + 1;
            int colon = line.indexOf(':');
            if (colon < 0) return problem(Problem.NO_COLON, lineNo, null);
            String name = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (!isToken(name)) return problem(Problem.BAD_NAME, lineNo, name);
            String lower = name.toLowerCase(Locale.ROOT);
            if (REFUSED.contains(lower) || lower.startsWith("if-")) {
                return problem(Problem.REFUSED_NAME, lineNo, name);
            }
            if (!seen.add(lower)) return problem(Problem.DUPLICATE_NAME, lineNo, name);
            if (value.isEmpty()) return problem(Problem.EMPTY_VALUE, lineNo, name);
            if (value.length() > MAX_VALUE_LENGTH) {
                return problem(Problem.VALUE_TOO_LONG, lineNo, name);
            }
            if (!isPrintable(value)) return problem(Problem.BAD_VALUE, lineNo, name);
            headers.add(new String[] { name, value });
            if (headers.size() > MAX_HEADERS) return problem(Problem.TOO_MANY, lineNo, null);
        }
        return new Parsed(headers.isEmpty() ? EMPTY
                : new CustomHeaders(Collections.unmodifiableList(headers)), null, 0, null);
    }

    /**
     * Stored text back as headers; anything that no longer passes the checks gives none,
     * rather than a header sent unchecked.
     */
    public static CustomHeaders fromStored(@Nullable String text) {
        Parsed parsed = parse(text);
        return parsed.ok() ? parsed.headers : EMPTY;
    }

    private static Parsed problem(Problem problem, int line, @Nullable String name) {
        return new Parsed(null, problem, line, name);
    }

    /** An HTTP token (RFC 9110 tchar): what a header name may be. */
    static boolean isToken(String name) {
        if (name.isEmpty()) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
            if (!ok) return false;
        }
        return true;
    }

    /** Printable ASCII and tab only, as OkHttp takes in a value: no CR, LF or NUL. */
    static boolean isPrintable(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\t' && (c < 0x20 || c > 0x7e)) return false;
        }
        return true;
    }

    public boolean isEmpty() {
        return mHeaders.isEmpty();
    }

    public int size() {
        return mHeaders.size();
    }

    /** The headers' names, as entered. */
    public List<String> names() {
        List<String> names = new ArrayList<>();
        for (String[] header : mHeaders) names.add(header[0]);
        return names;
    }

    /** The headers' values: secrets, e.g. for the log's redaction. */
    public List<String> values() {
        List<String> values = new ArrayList<>();
        for (String[] header : mHeaders) values.add(header[1]);
        return values;
    }

    /** Name → value, in order, for players and downloads that take a map. */
    public Map<String, String> asMap() {
        Map<String, String> map = new LinkedHashMap<>();
        for (String[] header : mHeaders) map.put(header[0], header[1]);
        return map;
    }

    /** Sets every header on {@code builder}. Only {@link TokenScope} calls it, per hop. */
    void setOn(okhttp3.Request.Builder builder) {
        for (String[] header : mHeaders) builder.header(header[0], header[1]);
    }

    /** Removes every header's name from {@code builder}. */
    void removeFrom(okhttp3.Request.Builder builder) {
        for (String[] header : mHeaders) builder.removeHeader(header[0]);
    }

    /** As written and stored: one {@code Name: value} per line. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        for (String[] header : mHeaders) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(header[0]).append(": ").append(header[1]);
        }
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CustomHeaders && ((CustomHeaders) o).toText().equals(toText());
    }

    @Override
    public int hashCode() {
        return toText().hashCode();
    }

    /** Never the values: a header list must not end up in a log by accident. */
    @Override
    public String toString() {
        return "CustomHeaders" + names();
    }
}
