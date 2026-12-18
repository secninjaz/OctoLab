package com.gl4a.utils;

import android.util.Log;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.service.GitLabGraphQLService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Response;

/**
 * THE way to colour the labels of issues and merge requests that GitLab sent as names only
 * (#354): its search API has no with_labels_details, so search results showed every label
 * grey. One GraphQL query per list asks GitLab for those items' labels, by their global ids.
 * Blocking; never throws: what GitLab doesn't answer stays as it was.
 */
public final class LabelColors {
    // GitLab's query complexity limit (250 signed in) allows about 22 items: 25 failed whole,
    // so a full search page stayed grey
    private static final int BATCH = 20;
    /**
     * What one item's labels cost of GitLab's query complexity (an issue's 11, a merge
     * request's 10), and the rest of the query, measured on gitlab.com: 20 issues (222) were
     * refused whole signed out (200), and those labels stayed without colours (#378).
     */
    private static final int LABELS_COST = 11;
    private static final int LABELS_BASE = 2;

    private LabelColors() {}

    public static <T extends List<GitLabIssue>> T attach(T items) {
        if (items == null || items.isEmpty()) return items;
        List<GitLabIssue> missing = new ArrayList<>();
        for (GitLabIssue item : items) {
            if (item != null && item.id > 0 && lacksColours(item)) missing.add(item);
        }
        // As before signed in; fewer signed out, as GitLab takes (#378)
        int perQuery = Math.min(BATCH, GraphQLLimits.aliasesPerQuery(LABELS_COST, LABELS_BASE));
        for (int start = 0; start < missing.size(); start += perQuery) {
            try {
                colour(missing.subList(start, Math.min(start + perQuery, missing.size())));
            } catch (Exception e) {
                Log.d(Gl4Application.LOG_TAG, "Label colours unavailable", e);
            }
        }
        return items;
    }

    private static boolean lacksColours(GitLabIssue item) {
        if (item.labelNames == null) return false;
        for (GitLabLabel label : item.labelNames) {
            if (label != null && label.color == null) return true;
        }
        return false;
    }

    private static boolean isMergeRequest(GitLabIssue item) {
        return item.webUrl != null && item.webUrl.contains("/-/merge_requests/");
    }

    private static void colour(List<GitLabIssue> items) throws Exception {
        StringBuilder query = new StringBuilder("query(");
        StringBuilder fields = new StringBuilder();
        Map<String, Object> variables = new HashMap<>();
        for (int i = 0; i < items.size(); i++) {
            boolean mr = isMergeRequest(items.get(i));
            if (i > 0) query.append(", ");
            query.append("$g").append(i).append(mr ? ": MergeRequestID!" : ": IssueID!");
            fields.append(" i").append(i).append(mr ? ": mergeRequest" : ": issue")
                    .append("(id: $g").append(i)
                    .append(") { labels { nodes { title color textColor } } }");
            variables.put("g" + i, (mr ? "gid://gitlab/MergeRequest/" : "gid://gitlab/Issue/")
                    + items.get(i).id);
        }
        query.append(") {").append(fields).append(" }");
        Map<String, Object> body = new HashMap<>();
        body.put("query", query.toString());
        body.put("variables", variables);
        Response<Map<String, Object>> response = ServiceFactory
                .getGraphQL(GitLabGraphQLService.class).rawQuery(body).blockingGet();
        Map<String, Object> data = child(response.body(), "data");
        Object errors = response.body() != null ? response.body().get("errors") : null;
        if (errors != null) {
            // In the debug log: GitLab refused (part of) the query, e.g. as too complex
            DebugLogger.get().log("API", "Label colours: GitLab answered with errors: "
                    + String.valueOf(errors));
        }
        if (data == null) return;
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> labels = child(child(data, "i" + i), "labels");
            Object nodes = labels != null ? labels.get("nodes") : null;
            if (!(nodes instanceof List)) continue;
            Map<String, Map<?, ?>> byTitle = new HashMap<>();
            for (Object node : (List<?>) nodes) {
                if (node instanceof Map) {
                    Object title = ((Map<?, ?>) node).get("title");
                    if (title instanceof String) byTitle.put((String) title, (Map<?, ?>) node);
                }
            }
            for (GitLabLabel label : items.get(i).labelNames) {
                Map<?, ?> found = label != null ? byTitle.get(label.name) : null;
                if (found == null) continue;
                if (found.get("color") instanceof String) label.color = (String) found.get("color");
                if (found.get("textColor") instanceof String) {
                    label.textColor = (String) found.get("textColor");
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof Map ? (Map<String, Object>) value : null;
    }
}
