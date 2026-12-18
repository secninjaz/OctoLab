package com.gl4a.utils;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A group's own work item that isn't an epic, e.g. a group-level issue (#377), shown on the
 * epic page. GitLab has no REST API for it, so it's read with GraphQL's {@code group.workItem},
 * its widgets through {@link WorkItemFeatures}, and turned into the REST-shaped JSON the epic
 * page's models read (issue, discussions), so the page shows it as it shows an epic. Plain
 * Java, no Android, but for {@link #load}.
 */
public final class GroupWorkItems {
    private GroupWorkItems() {
    }

    private static final String USER = "id username name avatarUrl webUrl";

    /** Who reacted with what, on each of the work item's notes (#377). */
    private static final String AWARD_EMOJI = "awardEmoji { nodes { name user { username } } }";

    /**
     * Who reacted with what on the work item, 100 a page, as GitLab answers at most: an item
     * with more has the rest asked after (#377), so its counts are all of them.
     */
    private static final String ITEM_AWARD_EMOJI = "awardEmoji(first: 100%s) {"
            + " pageInfo { hasNextPage endCursor } nodes { name user { username } } }";

    /**
     * How much {@link #itemQuery} asks, from most to least; a server that can't answer one is
     * asked the next, and the one it answers is remembered for it (#377).
     */
    public static final int LEVEL_FULL = 3;
    /** Without the paid tiers' widgets (status, weight, iteration, health). */
    public static final int LEVEL_FREE = 2;
    /** Also without its reference and the user's permissions (older servers). */
    public static final int LEVEL_BASIC = 1;
    /** Only what it is and where it lives, for opening a project's in the issue screen. */
    public static final int LEVEL_WHERE = 0;

    /** What's remembered per server: the level it answers (ServerCapabilities). */
    public static final String CAPABILITY = "group_work_item_query";

    /**
     * The work item, asked when GitLab has no epic of that number: what it is and where it
     * lives (a project's opens the issue screen, as before), and what the page shows of it:
     * its rows (status, parent, weight, iteration, dates, health) as the issue page asks them
     * (WorkItemWidgets), so nothing more is asked for them.
     */
    public static String itemQuery(boolean features, int level) {
        StringBuilder q = new StringBuilder("query($path: ID!, $iid: String!) {"
                + " group(fullPath: $path) { workItem(iid: $iid) {"
                + " workItemType { name iconName } webUrl project { fullPath }");
        if (level >= LEVEL_BASIC) {
            q.append(" id iid title state confidential createdAt updatedAt closedAt")
                    .append(" author { ").append(USER).append(" }");
            if (level >= LEVEL_FREE) {
                q.append(" reference(full: false) userPermissions { createNote }");
            }
            List<WorkItemFeatures.Part> parts = new ArrayList<>();
            parts.add(WorkItemFeatures.description("description"));
            parts.add(WorkItemFeatures.labels("labels { nodes { title color textColor } }"));
            parts.add(WorkItemFeatures.assignees("assignees { nodes { " + USER + " } }"));
            if (level >= LEVEL_FREE) {
                // Its reactions, in this answer as its notes' are in theirs (#377)
                parts.add(WorkItemFeatures.awardEmoji(String.format(ITEM_AWARD_EMOJI, "")));
            }
            java.util.Collections.addAll(parts, WorkItemWidgets.rowParts(level >= LEVEL_FULL));
            q.append(' ').append(WorkItemFeatures.select(features, true,
                    parts.toArray(new WorkItemFeatures.Part[0])));
        }
        return q.append(" } } }").toString();
    }

    /** The work item's reactions after {@code $after}, for one with more than 100. */
    public static String awardEmojiQuery(boolean features) {
        return "query($path: ID!, $iid: String!, $after: String) {"
                + " group(fullPath: $path) { workItem(iid: $iid) { "
                + WorkItemFeatures.select(features, false, WorkItemFeatures.awardEmoji(
                        String.format(ITEM_AWARD_EMOJI, ", after: $after")))
                + " } } }";
    }

    /** The notes asked of each, with what the timeline shows of them (#162, #151, #199). */
    // Within GitLab's query complexity limit for a signed-in user (250), measured on gitlab.com
    // on 13 Dec 2026, so nothing the timeline doesn't show. "internal": an internal note, as
    // REST's notes say it (none of these fields is deprecated)
    private static final String NOTE = "id body bodyHtml system internal createdAt"
            + " lastEditedAt lastEditedBy { username name }"
            + " " + AWARD_EMOJI
            + " author { id username name avatarUrl }";

    /**
     * Whether the user may edit and delete a note, and resolve its thread, as GitLab says (not
     * deprecated).
     */
    private static final String NOTE_PERMISSIONS = "userPermissions { adminNote resolveNote }";

    /** A thread's state, as the issue page's threads have it (#378; not deprecated). */
    private static final String THREAD = "id resolvable resolved resolvedAt"
            + " resolvedBy { username name }";

    /**
     * A page of the work item's threads, oldest first, each with its first 100 notes and the
     * cursor before it ({@code $first} threads after {@code $after}); with {@code $notesAfter},
     * a thread's notes after that, for a thread of more than 100 ({@code $first} 1).
     */
    public static String notesQuery(boolean features) {
        return notesQuery(features, false);
    }

    /**
     * {@link #notesQuery}, with {@code withPermissions} what GitLab lets the user do with each
     * note ({@code userPermissions.adminNote}: edit and delete it, #377; {@code resolveNote}:
     * resolve its thread, #378), asked only signed in, where it can be used. Each thread
     * comes with its state (resolvable, resolved, by whom and when, #378). See
     * {@link #threadsPerPage} for its size.
     */
    public static String notesQuery(boolean features, boolean withPermissions) {
        String note = withPermissions ? NOTE + " " + NOTE_PERMISSIONS : NOTE;
        return "query($path: ID!, $iid: String!, $first: Int, $after: String,"
                + " $notesAfter: String) { group(fullPath: $path) { workItem(iid: $iid) { "
                + WorkItemFeatures.select(features, false, WorkItemFeatures.notes(
                        "discussions(first: $first, after: $after) {"
                                + " pageInfo { hasNextPage endCursor }"
                                + " edges { cursor node { " + THREAD
                                + " notes(first: 100, after: $notesAfter) {"
                                + " pageInfo { hasNextPage endCursor }"
                                + " nodes { " + note + " } } } } }"))
                + " } } }";
    }

    /**
     * Threads asked per page, within GitLab's query complexity limit (250 signed in, 200
     * without), which refuses a query over it whole. The complexity grows about 2.25 a thread
     * (measured on gitlab.com on 15 Dec 2026, with each thread's state, #378): signed in, with
     * the note permissions, 228 at 80 (273 at 100); signed out 213 at 80, so 70 (about 190).
     */
    public static int threadsPerPage(boolean signedIn) {
        return signedIn ? 80 : 70;
    }

    /** The notes query's measured complexity at {@code threads} threads (see above). */
    static double complexity(int threads, boolean withPermissions) {
        return (withPermissions ? 48 : 33) + 2.25 * threads;
    }

    /**
     * The work item as the server answers it, the most it can, from the level remembered for
     * it (#377): a level it can't answer (a field or type it doesn't have) is asked once more
     * at the next, and the one answered remembered. Null data: GitLab has no such work item.
     * Remembered for good, as every capability is, so no request is added to find it again
     * (the app has no server version to notice an upgrade by).
     */
    public static io.reactivex.Single<Map<String, Object>> load(String path, int iid) {
        String server = com.gl4a.ServiceFactory.currentServer();
        String known = ServerCapabilities.get(server, CAPABILITY);
        return loadFrom(path, iid, startLevel(known), server, known);
    }

    /** The level to ask first: the remembered one, full when none. */
    static int startLevel(@Nullable String known) {
        int level = LEVEL_FULL;
        try {
            if (known != null) level = Integer.parseInt(known);
        } catch (NumberFormatException ignored) {
        }
        return Math.max(LEVEL_WHERE, Math.min(LEVEL_FULL, level));
    }

    private static io.reactivex.Single<Map<String, Object>> loadFrom(String path, int iid,
            int level, String server, @Nullable String known) {
        Map<String, Object> variables = new java.util.HashMap<>();
        variables.put("path", path);
        variables.put("iid", String.valueOf(iid));
        return WorkItemWidgets.withWidgets(features -> WorkItemWidgets.graphQL(
                        itemQuery(features, level), variables), answer -> answer.get("errors"))
                .flatMap(answer -> withAllAwardEmoji(path, iid, answer))
                .doOnSuccess(answer -> {
                    if (!String.valueOf(level).equals(known)) {
                        ServerCapabilities.put(server, CAPABILITY,
                                level == LEVEL_FULL ? null : String.valueOf(level));
                    }
                })
                .onErrorResumeNext(error -> level > LEVEL_WHERE
                        && ServerCapabilities.isSchemaError(error.getMessage())
                        ? loadFrom(path, iid, level - 1, server, known)
                        : io.reactivex.Single.error(error));
    }

    /**
     * {@code answer} with all of its work item's reactions: those after its first 100 asked,
     * 100 a query, only for an item with more; those GitLab couldn't give are left out.
     */
    private static io.reactivex.Single<Map<String, Object>> withAllAwardEmoji(String path,
            int iid, Map<String, Object> answer) {
        Map<String, Object> connection = awardEmojiConnection(workItem(answer));
        String after = connection != null ? endCursor(connection) : null;
        if (after == null) return io.reactivex.Single.just(answer);
        Map<String, Object> variables = new java.util.HashMap<>();
        variables.put("path", path);
        variables.put("iid", String.valueOf(iid));
        variables.put("after", after);
        return WorkItemWidgets.withWidgets(features -> WorkItemWidgets.graphQL(
                        awardEmojiQuery(features), variables), page -> page.get("errors"))
                .map(page -> {
                    Map<String, Object> more = awardEmojiConnection(workItem(page));
                    if (more == null || endCursor(more) != null && after.equals(endCursor(more))) {
                        connection.put("pageInfo", null);
                        return false;
                    }
                    addAwardEmoji(connection, more);
                    return true;
                })
                .onErrorReturnItem(false)
                .flatMap(added -> added ? withAllAwardEmoji(path, iid, answer)
                        : io.reactivex.Single.just(answer));
    }

    /** The work item's reactions connection, as GitLab answered it (not a copy), or null. */
    @SuppressWarnings("unchecked")
    @Nullable
    static Map<String, Object> awardEmojiConnection(@Nullable Map<String, Object> item) {
        for (Map<String, Object> widget : WorkItemFeatures.widgetsOf(item)) {
            Object connection = widget.get("awardEmoji");
            if (connection instanceof Map) return (Map<String, Object>) connection;
        }
        return null;
    }

    /** Where a reactions connection's next page starts, or null on its last. */
    @Nullable
    static String endCursor(Map<String, Object> connection) {
        Object pageInfo = connection.get("pageInfo");
        if (!(pageInfo instanceof Map)) return null;
        Object cursor = ((Map<?, ?>) pageInfo).get("endCursor");
        return Boolean.TRUE.equals(((Map<?, ?>) pageInfo).get("hasNextPage"))
                && cursor instanceof String ? (String) cursor : null;
    }

    /** {@code more}'s reactions added to {@code connection}, and its page info taken. */
    static void addAwardEmoji(Map<String, Object> connection, Map<String, Object> more) {
        List<Object> nodes = new ArrayList<>();
        Object known = connection.get("nodes");
        if (known instanceof List) nodes.addAll((List<?>) known);
        Object added = more.get("nodes");
        if (added instanceof List) nodes.addAll((List<?>) added);
        connection.put("nodes", nodes);
        connection.put("pageInfo", more.get("pageInfo"));
    }

    /** The work item node of a query's answer, or null. */
    @SuppressWarnings("unchecked")
    @Nullable
    public static Map<String, Object> workItem(@Nullable Map<String, Object> response) {
        Object node = response;
        for (String key : new String[] { "data", "group", "workItem" }) {
            node = node instanceof Map ? ((Map<String, Object>) node).get(key) : null;
        }
        return node instanceof Map ? (Map<String, Object>) node : null;
    }

    /**
     * Whether GitLab lets the user comment on it (its userPermissions.createNote); where the
     * server didn't say (an older one), the comment box shows and GitLab decides on sending.
     */
    public static boolean canComment(@Nullable Map<String, Object> item) {
        Object permissions = item != null ? item.get("userPermissions") : null;
        if (!(permissions instanceof Map)) return item != null;
        return Boolean.TRUE.equals(((Map<?, ?>) permissions).get("createNote"));
    }

    /** Whether the answer has what the page shows (not only where the item lives). */
    public static boolean canShow(@Nullable Map<String, Object> item) {
        return item != null && item.get("iid") != null && item.get("title") != null;
    }

    /** GitLab's own reference for it ("#22257"), else the work item prefix and its number. */
    public static String reference(Map<String, Object> item) {
        Object reference = item.get("reference");
        if (reference instanceof String && !((String) reference).isEmpty()) {
            return (String) reference;
        }
        return TargetTypes.referencePrefix(TargetTypes.WORK_ITEM) + item.get("iid");
    }

    /** Its type's name as GitLab gives it, e.g. "Issue"; null without one. */
    @Nullable
    public static String typeName(Map<String, Object> item) {
        Object type = item.get("workItemType");
        Object name = type instanceof Map ? ((Map<?, ?>) type).get("name") : null;
        return name instanceof String ? (String) name : null;
    }

    /** The work item as the REST issue JSON the page reads (GitLabIssue). */
    public static Map<String, Object> toIssueJson(Map<String, Object> item) {
        Map<String, Object> json = new LinkedHashMap<>();
        long id = numericId(item.get("id"));
        json.put("id", id);
        json.put("work_item_id", id);
        json.put("iid", toInt(item.get("iid")));
        json.put("title", item.get("title"));
        json.put("state", ItemStates.fromGraphQl(
                item.get("state") instanceof String ? (String) item.get("state") : null));
        json.put("confidential", Boolean.TRUE.equals(item.get("confidential")));
        json.put("created_at", item.get("createdAt"));
        json.put("updated_at", item.get("updatedAt"));
        json.put("closed_at", item.get("closedAt"));
        json.put("web_url", item.get("webUrl"));
        json.put("author", toUserJson(item.get("author")));
        for (Map<String, Object> widget : WorkItemFeatures.widgetsOf(item)) {
            if (widget.containsKey("description")) {
                json.put("description", widget.get("description"));
            }
            Object labels = nodes(widget.get("labels"));
            if (labels instanceof List) {
                List<Object> list = new ArrayList<>();
                for (Object node : (List<?>) labels) {
                    if (!(node instanceof Map)) continue;
                    Map<?, ?> label = (Map<?, ?>) node;
                    // Only what GitLab gave: the label reader takes strings, not nulls
                    Map<String, Object> l = new LinkedHashMap<>();
                    putIfString(l, "name", label.get("title"));
                    putIfString(l, "color", label.get("color"));
                    putIfString(l, "text_color", label.get("textColor"));
                    if (l.containsKey("name")) list.add(l);
                }
                json.put("labels", list);
            }
            Object assignees = nodes(widget.get("assignees"));
            if (assignees instanceof List) {
                List<Object> list = new ArrayList<>();
                for (Object node : (List<?>) assignees) {
                    Map<String, Object> user = toUserJson(node);
                    if (user != null) list.add(user);
                }
                json.put("assignees", list);
            }
            if (widget.containsKey("startDate") || widget.containsKey("dueDate")) {
                json.put("start_date", widget.get("startDate"));
                json.put("due_date", widget.get("dueDate"));
            }
        }
        return json;
    }

    /**
     * The work item's reactions as the REST award emoji JSON the page reads (GitLabAwardEmoji),
     * from the answer it was opened with, so they aren't asked again (#377); none where the
     * server didn't say (an older one). GraphQL gives them no ID.
     */
    public static List<Map<String, Object>> awardEmojiJson(@Nullable Map<String, Object> item) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> widget : WorkItemFeatures.widgetsOf(item)) {
            Object emoji = nodes(widget.get("awardEmoji"));
            if (!(emoji instanceof List)) continue;
            for (Object node : (List<?>) emoji) {
                Object name = node instanceof Map ? ((Map<?, ?>) node).get("name") : null;
                if (!(name instanceof String)) continue;
                Map<String, Object> json = new LinkedHashMap<>();
                json.put("name", name);
                Object user = ((Map<?, ?>) node).get("user");
                if (user instanceof Map) {
                    Map<String, Object> u = new LinkedHashMap<>();
                    u.put("username", ((Map<?, ?>) user).get("username"));
                    json.put("user", u);
                }
                result.add(json);
            }
        }
        return result;
    }

    /** One thread of a page: its notes so far, and where the rest are if it has more. */
    public static final class Thread {
        /** Its notes as GitLab answered them (for reactions and stored renderings too). */
        public final List<Map<String, Object>> notes = new ArrayList<>();
        public final String id;
        /** The page cursor just before it, to ask it alone; null: the first of all. */
        @Nullable
        public final String cursorBefore;
        /** Where its next notes start, or null when it has no more. */
        @Nullable
        public String notesAfter;
        /** Whether it can be resolved, and is, as GitLab answered (#378). */
        boolean resolvable;
        boolean resolved;
        @Nullable
        Object resolvedAt;
        @Nullable
        Object resolvedBy;

        Thread(String id, @Nullable String cursorBefore) {
            this.id = id;
            this.cursorBefore = cursorBefore;
        }
    }

    /** A page's threads, {@code after} the cursor the page was asked after. */
    @SuppressWarnings("unchecked")
    public static List<Thread> threads(@Nullable Map<String, Object> item,
            @Nullable String after) {
        List<Thread> result = new ArrayList<>();
        Object edges = discussions(item) instanceof Map
                ? ((Map<?, ?>) discussions(item)).get("edges") : null;
        if (!(edges instanceof List)) return result;
        String before = after;
        for (Object e : (List<?>) edges) {
            if (!(e instanceof Map)) continue;
            Object node = ((Map<?, ?>) e).get("node");
            Object cursor = ((Map<?, ?>) e).get("cursor");
            if (node instanceof Map) {
                Map<?, ?> n = (Map<?, ?>) node;
                Thread thread = new Thread(lastSegment(n.get("id")), before);
                thread.resolvable = Boolean.TRUE.equals(n.get("resolvable"));
                thread.resolved = Boolean.TRUE.equals(n.get("resolved"));
                thread.resolvedAt = n.get("resolvedAt");
                thread.resolvedBy = n.get("resolvedBy");
                addNotes(thread, n.get("notes"));
                result.add(thread);
            }
            before = cursor instanceof String ? (String) cursor : before;
        }
        return result;
    }

    /** The further notes of a thread asked alone (first 1 after its cursor), into it. */
    public static void addMoreNotes(Thread thread, @Nullable Map<String, Object> item) {
        List<Thread> alone = threads(item, thread.cursorBefore);
        Thread answer = alone.isEmpty() ? null : alone.get(0);
        if (answer == null || !answer.id.equals(thread.id)) {
            thread.notesAfter = null;
            return;
        }
        thread.notes.addAll(answer.notes);
        thread.notesAfter = answer.notesAfter;
    }

    @SuppressWarnings("unchecked")
    private static void addNotes(Thread thread, @Nullable Object connection) {
        Object notes = nodes(connection);
        if (notes instanceof List) {
            for (Object n : (List<?>) notes) {
                if (n instanceof Map) thread.notes.add((Map<String, Object>) n);
            }
        }
        Object pageInfo = connection instanceof Map ? ((Map<?, ?>) connection).get("pageInfo")
                : null;
        Object cursor = pageInfo instanceof Map ? ((Map<?, ?>) pageInfo).get("endCursor") : null;
        thread.notesAfter = pageInfo instanceof Map
                && Boolean.TRUE.equals(((Map<?, ?>) pageInfo).get("hasNextPage"))
                && cursor instanceof String ? (String) cursor : null;
    }

    /** Threads as the REST discussions JSON the page reads (GitLabDiscussion). */
    public static List<Map<String, Object>> toDiscussionsJson(List<Thread> threads) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Thread t : threads) {
            List<Object> restNotes = new ArrayList<>();
            boolean thread = t.notes.size() > 1;
            for (Map<String, Object> note : t.notes) {
                Map<String, Object> rest = new LinkedHashMap<>();
                rest.put("id", numericId(note.get("id")));
                rest.put("type", thread ? "DiscussionNote" : null);
                rest.put("body", note.get("body"));
                rest.put("system", Boolean.TRUE.equals(note.get("system")));
                rest.put("internal", Boolean.TRUE.equals(note.get("internal")));
                rest.put("created_at", note.get("createdAt"));
                rest.put("updated_at", note.get("updatedAt"));
                rest.put("author", toUserJson(note.get("author")));
                // Its thread's state, as REST gives it on each note of a thread (#378)
                rest.put("resolvable", t.resolvable);
                rest.put("resolved", t.resolved);
                if (t.resolved) {
                    rest.put("resolved_at", t.resolvedAt);
                    rest.put("resolved_by", toUserJson(t.resolvedBy));
                }
                // GitLab's word on editing and deleting it, and resolving its thread, where it
                // was asked (#377, #378)
                Object permissions = note.get("userPermissions");
                if (permissions instanceof Map) {
                    rest.put("user_can_admin",
                            Boolean.TRUE.equals(((Map<?, ?>) permissions).get("adminNote")));
                    rest.put("user_can_resolve",
                            Boolean.TRUE.equals(((Map<?, ?>) permissions).get("resolveNote")));
                }
                restNotes.add(rest);
            }
            Map<String, Object> discussion = new LinkedHashMap<>();
            discussion.put("id", t.id);
            discussion.put("individual_note", !thread);
            discussion.put("notes", restNotes);
            result.add(discussion);
        }
        return result;
    }

    /** The cursor of the next page of threads, or null on the last. */
    @Nullable
    public static String nextCursor(@Nullable Map<String, Object> item) {
        Object discussions = discussions(item);
        Object pageInfo = discussions instanceof Map ? ((Map<?, ?>) discussions).get("pageInfo")
                : null;
        if (!(pageInfo instanceof Map)) return null;
        Object cursor = ((Map<?, ?>) pageInfo).get("endCursor");
        return Boolean.TRUE.equals(((Map<?, ?>) pageInfo).get("hasNextPage"))
                && cursor instanceof String ? (String) cursor : null;
    }

    @Nullable
    private static Object discussions(@Nullable Map<String, Object> item) {
        for (Map<String, Object> widget : WorkItemFeatures.widgetsOf(item)) {
            if (widget.get("discussions") != null) return widget.get("discussions");
        }
        return null;
    }

    private static void putIfString(Map<String, Object> json, String key, @Nullable Object value) {
        if (value instanceof String) json.put(key, value);
    }

    @Nullable
    private static Object nodes(@Nullable Object connection) {
        return connection instanceof Map ? ((Map<?, ?>) connection).get("nodes") : null;
    }

    @Nullable
    private static Map<String, Object> toUserJson(@Nullable Object node) {
        if (!(node instanceof Map)) return null;
        Map<?, ?> user = (Map<?, ?>) node;
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", numericId(user.get("id")));
        json.put("username", user.get("username"));
        json.put("name", user.get("name"));
        json.put("avatar_url", user.get("avatarUrl"));
        json.put("web_url", user.get("webUrl"));
        return json;
    }

    /** The number at the end of a global ID ("gid://gitlab/Note/12" → 12), else 0. */
    static long numericId(@Nullable Object gid) {
        String last = lastSegment(gid);
        try {
            return last != null ? Long.parseLong(last) : 0L;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    @Nullable
    private static String lastSegment(@Nullable Object gid) {
        if (gid == null) return null;
        String s = gid.toString();
        int slash = s.lastIndexOf('/');
        return slash >= 0 ? s.substring(slash + 1) : s;
    }

    private static int toInt(@Nullable Object value) {
        if (value instanceof Number) return ((Number) value).intValue();
        try {
            return value != null ? Integer.parseInt(value.toString()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
