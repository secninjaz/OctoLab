package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.ServiceFactory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.Single;

/**
 * A page of commit rows' tags (#398), for the Commits tab's later pages and a file's history,
 * whose rows come from REST without them: GraphQL's Repository.commits on the same branch (and
 * file), the same 25 commits, picked up after the previous page's last commit, in the page's
 * pipeline status query (one request for both), or alone where the role may not see
 * pipelines. GitLab fills Commit.tags only for commits listed this way (the first page has
 * them from the project's overview).
 * <p>
 * Complexity, the page's 25 statuses with its tags, measured on GitLab 19.6 and gitlab.com:
 * 211 with warnings (signed in, limit 250), 186 without (signed out, limit 200); tags alone
 * 15. The page after a commit is asked with GitLab's own cursor for it ({@link #cursorAfter}:
 * Repository.commits' cursor names the last commit of the page before), so the commits are
 * REST's page's, by SHA; one that isn't gets no tags. A server without Repository.commits (an
 * Experiment since GitLab 18.4), its path or Commit.tags is asked again without the tags,
 * once, and remembered ({@link #CAPABILITY}), so it shows statuses as before. Compare and a
 * merge request's commits are a range Repository.commits can't ask for, so they have none.
 * <p>
 * With the tags, each commit's signature status (Commit.signature), for the rows' Verified or
 * Unverified badge (#398): 5 more, so 216 with warnings and 191 without (gitlab.com, 19 Dec
 * 2026), still within 250 and 200. A server without Commit.signature is asked again without
 * it, once, and remembered (CommitAuthors.SIGNATURE_CAPABILITY, the commit page's).
 */
public final class CommitPages {
    private CommitPages() {
    }

    /** The server capability remembering a server that can't answer the tags part. */
    static final String CAPABILITY = "commit_page_tags";

    /**
     * A page's statuses (as Pipelines.loadCommitStatuses), tags (null: not asked) and
     * signature statuses of its signed commits (null: not asked).
     */
    public static final class Answer {
        public final Map<String, Pipelines.Summary> statuses;
        @Nullable public final Map<String, List<String>> tags;
        @Nullable public final Map<String, String> signatures;

        Answer(Map<String, Pipelines.Summary> statuses,
                @Nullable Map<String, List<String>> tags) {
            this(statuses, tags, null);
        }

        Answer(Map<String, Pipelines.Summary> statuses,
                @Nullable Map<String, List<String>> tags,
                @Nullable Map<String, String> signatures) {
            this.statuses = statuses;
            this.tags = tags;
            this.signatures = signatures;
        }
    }

    /** What the flow needs of the app, so it can be tested without it. */
    interface Seams {
        Single<Map<String, Object>> graphQL(String query, Map<String, Object> variables);

        /** The page's statuses alone, as before (Pipelines.loadCommitStatuses). */
        Single<Map<String, Pipelines.Summary>> statuses(String projectPath, List<String> shas);

        boolean withoutTags();

        void rememberWithoutTags();

        /** A line in the app's debug log. */
        void log(String line);

        /** Whether the request is signed in, so the statuses may carry warnings. */
        boolean signedIn();

        /** Whether the server is remembered without Commit.signature; none asked then. */
        default boolean withoutSignature() {
            return true;
        }

        default void rememberWithoutSignature() {
        }

        /**
         * GitLab refused the page's query with warnings as too complex (the request went
         * without a token): {@link #signedIn} is false from then on.
         */
        default void rememberWithoutWarnings() {
        }
    }

    private static final class AppSeams implements Seams {
        @Override
        public Single<Map<String, Object>> graphQL(String query, Map<String, Object> variables) {
            return WorkItemWidgets.graphQL(query, variables);
        }

        @Override
        public Single<Map<String, Pipelines.Summary>> statuses(String projectPath,
                List<String> shas) {
            return Pipelines.loadCommitStatuses(projectPath, shas);
        }

        @Override
        public boolean withoutTags() {
            return !ServerCapabilities.getBoolean(ServiceFactory.currentServer(), CAPABILITY,
                    true);
        }

        @Override
        public void log(String line) {
            DebugLogger.get().log(com.gl4a.Gl4Application.LOG_TAG, line);
        }

        @Override
        public void rememberWithoutTags() {
            DebugLogger.get().log(com.gl4a.Gl4Application.LOG_TAG,
                    "Commit page tags: not on this server");
            ServerCapabilities.putBoolean(ServiceFactory.currentServer(), CAPABILITY, false);
        }

        @Override
        public boolean signedIn() {
            return Pipelines.commitStatusesWithWarnings();
        }

        @Override
        public void rememberWithoutWarnings() {
            Pipelines.rememberCommitStatusesWithoutWarnings();
        }

        @Override
        public boolean withoutSignature() {
            return !ServerCapabilities.getBoolean(ServiceFactory.currentServer(),
                    CommitAuthors.SIGNATURE_CAPABILITY, true);
        }

        @Override
        public void rememberWithoutSignature() {
            DebugLogger.get().log(com.gl4a.Gl4Application.LOG_TAG,
                    "Commit page signatures: not on this server");
            ServerCapabilities.putBoolean(ServiceFactory.currentServer(),
                    CommitAuthors.SIGNATURE_CAPABILITY, false);
        }
    }

    /**
     * GitLab's Repository.commits cursor for the page after the commit {@code sha}: base64 of
     * base64 of {"commit_id":"…"}, as GitLab answers endCursor (19.6, gitlab.com).
     */
    static String cursorAfter(String sha) {
        String json = "{\"commit_id\":\"" + sha + "\"}";
        String inner = okio.ByteString.encodeUtf8(json).base64();
        return okio.ByteString.encodeUtf8(inner).base64();
    }

    /** The tags part: the branch's (and file's) next {@code first} commits, their tags. */
    static String tagsPart(int first, boolean withPath) {
        return tagsPart(first, withPath, false);
    }

    /** {@link #tagsPart(int, boolean)}, with each commit's signature status where asked. */
    static String tagsPart(int first, boolean withPath, boolean signature) {
        return " repository { commits(ref: $ref" + (withPath ? ", path: $file" : "")
                + ", first: " + first + ", after: $after) { nodes { sha tags"
                + (signature ? CommitAuthors.SIGNATURE_FIELDS : "") + " } } }";
    }

    private static String tagsVariables(boolean withPath) {
        return ", $ref: String!" + (withPath ? ", $file: String" : "") + ", $after: String";
    }

    /** The page's status query (Pipelines.commitStatusesQuery) with its tags in it. */
    static String combinedQuery(int count, boolean withWarnings, boolean withPath) {
        return combinedQuery(count, withWarnings, withPath, false);
    }

    /** {@link #combinedQuery(int, boolean, boolean)}, with the signatures where asked. */
    static String combinedQuery(int count, boolean withWarnings, boolean withPath,
            boolean signature) {
        String statuses = Pipelines.commitStatusesQuery(count, withWarnings);
        String head = "query($path: ID!";
        String withVariables = head + tagsVariables(withPath)
                + statuses.substring(head.length());
        // Before the project's and the query's closing braces
        return withVariables.substring(0, withVariables.length() - " } }".length())
                + tagsPart(count, withPath, signature) + " } }";
    }

    /** The tags alone, for a role that may not see pipelines. */
    static String tagsOnlyQuery(int first, boolean withPath) {
        return tagsOnlyQuery(first, withPath, false);
    }

    /** {@link #tagsOnlyQuery(int, boolean)}, with the signatures where asked. */
    static String tagsOnlyQuery(int first, boolean withPath, boolean signature) {
        return "query($path: ID!" + tagsVariables(withPath) + ") { project(fullPath: $path) {"
                + tagsPart(first, withPath, signature) + " } }";
    }

    static Map<String, Object> variables(String projectPath, @Nullable List<String> shas,
            String ref, @Nullable String file, @Nullable String afterSha) {
        Map<String, Object> variables = shas != null
                ? Pipelines.commitStatusesVariables(projectPath, shas) : new HashMap<>();
        variables.put("path", projectPath);
        variables.put("ref", ref);
        if (file != null) variables.put("file", file);
        variables.put("after", afterSha != null ? cursorAfter(afterSha) : null);
        return variables;
    }

    /** The tags of the page's commits, by SHA; a commit not in the answer gets none. */
    @SuppressWarnings("unchecked")
    static Map<String, List<String>> tagsFrom(@Nullable Map<String, Object> response,
            List<String> shas) {
        Map<String, List<String>> out = new HashMap<>();
        Set<String> page = new HashSet<>(shas);
        Map<String, Object> commits = GraphQLMaps.child(GraphQLMaps.child(GraphQLMaps.child(
                GraphQLMaps.child(response, "data"), "project"), "repository"), "commits");
        Object nodes = commits != null ? commits.get("nodes") : null;
        if (!(nodes instanceof List)) return out;
        for (Object node : (List<?>) nodes) {
            if (!(node instanceof Map)) continue;
            Map<String, Object> commit = (Map<String, Object>) node;
            Object sha = commit.get("sha");
            if (!(sha instanceof String) || !page.contains(sha)) continue;
            out.put((String) sha, ProjectOverview.tagsOf(commit));
        }
        return out;
    }

    /**
     * The signature statuses of the page's signed commits, by SHA; an unsigned commit, or one
     * not in the answer, isn't in it.
     */
    @SuppressWarnings("unchecked")
    static Map<String, String> signaturesFrom(@Nullable Map<String, Object> response,
            List<String> shas) {
        Map<String, String> out = new HashMap<>();
        Set<String> page = new HashSet<>(shas);
        Map<String, Object> commits = GraphQLMaps.child(GraphQLMaps.child(GraphQLMaps.child(
                GraphQLMaps.child(response, "data"), "project"), "repository"), "commits");
        Object nodes = commits != null ? commits.get("nodes") : null;
        if (!(nodes instanceof List)) return out;
        for (Object node : (List<?>) nodes) {
            if (!(node instanceof Map)) continue;
            Map<String, Object> commit = (Map<String, Object>) node;
            Object sha = commit.get("sha");
            String status = ProjectOverview.signatureStatusOf(commit);
            if (sha instanceof String && page.contains(sha) && status != null) {
                out.put((String) sha, status);
            }
        }
        return out;
    }

    /**
     * A page's statuses ({@code statuses}: the role may see pipelines) and tags, in one
     * request where both are asked. {@code ref} the list's branch, {@code file} a file
     * history's path, {@code afterSha} the previous page's last commit (null: the first page).
     */
    public static Single<Answer> load(String projectPath, List<String> shas, @Nullable String ref,
            @Nullable String file, @Nullable String afterSha, boolean statuses) {
        return load(projectPath, shas, ref, file, afterSha, statuses, new AppSeams());
    }

    static Single<Answer> load(String projectPath, List<String> shas, @Nullable String ref,
            @Nullable String file, @Nullable String afterSha, boolean statuses,
            Seams seams) {
        boolean tags = ref != null && !shas.isEmpty()
                && shas.size() <= Pipelines.COMMIT_STATUS_BATCH && !seams.withoutTags();
        if (!tags) {
            return statuses
                    ? seams.statuses(projectPath, shas).map(s -> new Answer(s, null))
                    : Single.just(new Answer(new HashMap<>(), null));
        }
        boolean signature = !seams.withoutSignature();
        return ask(projectPath, shas, ref, file, afterSha, statuses, signature, seams)
                .onErrorResumeNext(error -> {
                    // A server without Commit.signature: remembered, the page asked once
                    // more without it, so its tags and statuses come as before
                    if (signature && refusedForSignature(error.getMessage())) {
                        seams.rememberWithoutSignature();
                        return ask(projectPath, shas, ref, file, afterSha, statuses, false,
                                seams);
                    }
                    // Refused as too complex with warnings, so the request went without a
                    // token: remembered, asked once more without them, which fits
                    if (statuses && seams.signedIn() && Pipelines.refusedAsTooComplex(error)) {
                        seams.rememberWithoutWarnings();
                        return ask(projectPath, shas, ref, file, afterSha, statuses, signature,
                                seams);
                    }
                    return Single.error(error);
                })
                .onErrorResumeNext(error -> {
                    String message = error.getMessage();
                    if (!ServerCapabilities.isSchemaError(message)) {
                        // GitLab refused the query itself (its reasons, no data, e.g. a
                        // validation timeout): this page as before, nothing remembered. A
                        // failure to reach GitLab or a refused sign-in fails as before
                        if (isGraphQLRefusal(error)) return asBefore(projectPath, shas,
                                statuses, seams);
                        return Single.error(error);
                    }
                    // A server without the tags part: remembered, asked as before. Any other
                    // part refused (e.g. a status field): this page only, as before, nothing
                    // remembered
                    if (refusedForTags(message)) seams.rememberWithoutTags();
                    return statuses
                            ? seams.statuses(projectPath, shas).map(s -> new Answer(s, null))
                            : Single.just(new Answer(new HashMap<>(), null));
                });
    }

    /** The page's one query: statuses (where the role may see them), tags and signatures. */
    private static Single<Answer> ask(String projectPath, List<String> shas, String ref,
            @Nullable String file, @Nullable String afterSha, boolean statuses,
            boolean signature, Seams seams) {
        boolean withPath = file != null;
        Map<String, Object> variables = variables(projectPath, statuses ? shas : null, ref, file,
                afterSha);
        String query = statuses
                ? combinedQuery(shas.size(), seams.signedIn(), withPath, signature)
                : tagsOnlyQuery(shas.size(), withPath, signature);
        return seams.graphQL(query, variables)
                .map(response -> new Answer(statuses
                        ? Pipelines.commitStatusesFrom(response, shas) : new HashMap<>(),
                        tagsOrLog(response, shas, seams),
                        signature ? signaturesFrom(response, shas) : null));
    }

    /** Whether a schema refusal names Commit.signature (a server without it). */
    static boolean refusedForSignature(@Nullable String message) {
        return message != null && message.contains("'signature'")
                && ServerCapabilities.isSchemaError(message);
    }

    /** The page's statuses alone, as before the tags (none for a role without pipelines). */
    private static Single<Answer> asBefore(String projectPath, List<String> shas,
            boolean statuses, Seams seams) {
        return statuses
                ? seams.statuses(projectPath, shas).map(s -> new Answer(s, null))
                : Single.just(new Answer(new HashMap<>(), null));
    }

    /**
     * GitLab's GraphQL refusal of a query (WorkItemWidgets.graphQL: an answer without data,
     * with GitLab's reasons, status 422), not a failure to reach GitLab or a refused sign-in.
     */
    static boolean isGraphQLRefusal(Throwable error) {
        return error instanceof com.gl4a.ApiRequestException
                && ((com.gl4a.ApiRequestException) error).getStatus() == 422;
    }

    /**
     * Whether a schema refusal names the tags part (Repository.commits, Commit.tags, or the
     * commits' path argument), as ProjectOverview.refusedForTags: only that is remembered.
     */
    static boolean refusedForTags(@Nullable String message) {
        return message != null && (message.contains("'commits'") || message.contains("'tags'")
                || message.contains("argument 'path'"));
    }

    /**
     * {@link #tagsFrom}, with a debug log line when GitLab answered but without the commits
     * (e.g. its cursor's format changed, so the page after a commit wasn't found).
     */
    private static Map<String, List<String>> tagsOrLog(Map<String, Object> response,
            List<String> shas, Seams seams) {
        if (commitsMissing(response)) {
            seams.log("Commit page tags: GitLab answered without the commits");
        }
        return tagsFrom(response, shas);
    }

    /** Whether the answer has data but no Repository.commits in it. */
    static boolean commitsMissing(@Nullable Map<String, Object> response) {
        Map<String, Object> data = GraphQLMaps.child(response, "data");
        if (data == null) return false;
        return GraphQLMaps.child(GraphQLMaps.child(GraphQLMaps.child(data, "project"),
                "repository"), "commits") == null;
    }
}
