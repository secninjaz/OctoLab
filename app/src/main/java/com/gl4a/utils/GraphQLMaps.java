package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.Map;

/**
 * THE reading of GitLab's GraphQL answers as maps (#389): a field's object and a field's text,
 * null where GitLab gave none or something else. One copy for every reader (Pipelines,
 * CommitPages, CommitSignatures, TagSignatures, BookmarkAuthors). Plain Java, no Android.
 */
public final class GraphQLMaps {
    private GraphQLMaps() {
    }

    /** {@code map}'s field {@code key} as an object; null without one, or for a null map. */
    @SuppressWarnings("unchecked")
    @Nullable
    public static Map<String, Object> child(@Nullable Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    /** {@code map}'s field {@code key} as text; null without one, or for a null map. */
    @Nullable
    public static String string(@Nullable Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof String ? (String) value : null;
    }
}
