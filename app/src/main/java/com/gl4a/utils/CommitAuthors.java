package com.gl4a.utils;

import android.net.Uri;
import android.util.Log;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabGraphQLService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Response;

/**
 * Commits from REST carry only the author's git name and email. GitLab itself links each commit
 * to an account (also by private emails) and shows that on the web; this asks for it, one
 * GraphQL query per batch of commits, and sets {@link GitLabCommit#authorUser}, so commit
 * authors get the same avatar, name and tap as issue authors (#244). Blocking; never throws:
 * commits GitLab links to no account keep their email-only author.
 */
public final class CommitAuthors {
    /**
     * What one commit's author costs of GitLab's query complexity, and the rest of the query,
     * measured on gitlab.com: 50 commits a query (404) were refused whole beyond 30 commits
     * signed in (24 signed out), e.g. a comparison of many commits, or a page of 30 signed
     * out, and those commits showed no linked account (#378).
     */
    private static final int AUTHOR_COST = 8;
    private static final int AUTHOR_BASE = 4;

    private CommitAuthors() {}

    public static <T extends List<GitLabCommit>> T attach(T commits) {
        if (commits == null || commits.isEmpty()) return commits;
        String path = null;
        for (GitLabCommit c : commits) {
            String[] project = ApiHelpers.projectFromWebUrl(c.webUrl);
            if (project != null) {
                path = project[0] + "/" + project[1];
                break;
            }
        }
        if (path == null) return commits;
        // As many as GitLab takes in one query (#378)
        int perQuery = GraphQLLimits.aliasesPerQuery(AUTHOR_COST, AUTHOR_BASE);
        for (int start = 0; start < commits.size(); start += perQuery) {
            attachBatch(path, commits.subList(start, Math.min(start + perQuery,
                    commits.size())));
        }
        return commits;
    }

    private static void attachBatch(String path, List<GitLabCommit> commits) {
        try {
            link(path, commits);
        } catch (Exception e) {
            Log.d(Gl4Application.LOG_TAG, "Commit authors unavailable", e);
        }
    }

    /** The server capability remembering a server without Commit.signature (#398). */
    static final String SIGNATURE_CAPABILITY = "commit_signature";
    /** GitLab's signature status of a commit, as the commit page asks it (#398). */
    static final String SIGNATURE_FIELDS = " signature { verificationStatus }";
    /** The server capability remembering a server without the signatures' key fields. */
    static final String SIGNATURE_KEYS_CAPABILITY = "commit_signature_keys";
    /**
     * The signature with its key, as GitLab web's popover shows it (#398): GPG's key ID, SSH's
     * fingerprint, X.509's certificate and issuer (complexity 23 with the author, GitLab 19.6
     * and gitlab.com). A server without one of them is asked with {@link #SIGNATURE_FIELDS}.
     */
    static final String SIGNATURE_KEY_FIELDS = " signature { __typename verificationStatus"
            + " ... on GpgSignature { gpgKeyPrimaryKeyid }"
            + " ... on SshSignature { keyFingerprintSha256 }"
            + " ... on X509Signature { x509Certificate { subject subjectKeyIdentifier"
            + " x509Issuer { subject subjectKeyIdentifier } } } }";

    /**
     * The commit page's commit (#398): its linked account, as {@link #attach}, and GitLab's
     * signature status ({@link GitLabCommit#signatureStatus}), in the same one query, so the
     * signature costs no request of its own. A server without Commit.signature (an older
     * GitLab) is asked again without it, once, and remembered (ServerCapabilities), so it's
     * asked as before from then on. Blocking; never throws.
     */
    public static GitLabCommit attachWithSignature(GitLabCommit commit) {
        return attach(commit, true);
    }

    /**
     * Only a commit's signature status, for a page that shows its badge but not its author
     * (the release page, #398): the commit page's query ({@link #attachWithSignature}), but a
     * server without Commit.signature, refused or remembered, is asked nothing more, as the
     * author alone isn't wanted there. Blocking; never throws.
     */
    public static GitLabCommit attachSignatureOnly(GitLabCommit commit) {
        return attach(commit, false);
    }

    private static GitLabCommit attach(GitLabCommit commit, boolean authorWithout) {
        if (commit == null) return null;
        String[] project = ApiHelpers.projectFromWebUrl(commit.webUrl);
        if (project == null || commit.id == null) return commit;
        String path = project[0] + "/" + project[1];
        try {
            attachWithSignature(commit, path, new AppSeams(), authorWithout);
        } catch (Exception e) {
            Log.d(Gl4Application.LOG_TAG, "Commit authors unavailable", e);
        }
        return commit;
    }

    /**
     * What the queries need of the app, so the flow can be tested without it: GitLab's answer,
     * the server's remembered capability and where linked accounts are remembered.
     */
    interface Seams {
        Response<Map<String, Object>> query(Map<String, Object> body) throws Exception;

        /** Whether the server is remembered without Commit.signature. */
        boolean withoutSignature();

        void rememberWithoutSignature();

        /** Whether the server is remembered without the signatures' key fields. */
        boolean withoutSignatureKeys();

        void rememberWithoutSignatureKeys();

        /** The links found by one query, in their order, saved once (#389). */
        void rememberGitAuthors(GitAuthorLinks.Batch links);
    }

    /** The app's: GitLab's GraphQL, ServerCapabilities and AvatarHandler. */
    private static final class AppSeams implements Seams {

        @Override
        public Response<Map<String, Object>> query(Map<String, Object> body) {
            return ServiceFactory.getGraphQL(GitLabGraphQLService.class).rawQuery(body)
                    .blockingGet();
        }

        @Override
        public boolean withoutSignature() {
            return !ServerCapabilities.getBoolean(ServiceFactory.currentServer(),
                    SIGNATURE_CAPABILITY, true);
        }

        @Override
        public void rememberWithoutSignature() {
            Log.d(Gl4Application.LOG_TAG, "Commit signature: not on this server");
            ServerCapabilities.putBoolean(ServiceFactory.currentServer(), SIGNATURE_CAPABILITY,
                    false);
        }

        @Override
        public boolean withoutSignatureKeys() {
            return !ServerCapabilities.getBoolean(ServiceFactory.currentServer(),
                    SIGNATURE_KEYS_CAPABILITY, true);
        }

        @Override
        public void rememberWithoutSignatureKeys() {
            Log.d(Gl4Application.LOG_TAG, "Commit signature keys: not on this server");
            ServerCapabilities.putBoolean(ServiceFactory.currentServer(),
                    SIGNATURE_KEYS_CAPABILITY, false);
        }

        @Override
        public void rememberGitAuthors(GitAuthorLinks.Batch links) {
            // Every git author with these emails shows their account too (#319)
            AvatarHandler.rememberGitAuthors(links);
        }
    }

    /** {@link #attachWithSignature(GitLabCommit)}'s flow, for the project at {@code path}. */
    static void attachWithSignature(GitLabCommit commit, String path, Seams seams)
            throws Exception {
        attachWithSignature(commit, path, seams, true);
    }

    /**
     * {@code authorWithout}: on a server without Commit.signature, the author alone is asked
     * for (the commit page); else nothing more (the release page).
     */
    static void attachWithSignature(GitLabCommit commit, String path, Seams seams,
            boolean authorWithout) throws Exception {
        List<GitLabCommit> one = new java.util.ArrayList<>();
        one.add(commit);
        if (!seams.withoutSignature()) {
            // With the key for the badge's details; a server without those fields, then
            // without Commit.signature, each remembered once (#398)
            if (!seams.withoutSignatureKeys()) {
                if (!link(path, one, SIGNATURE_KEY_FIELDS, seams)) return;
                seams.rememberWithoutSignatureKeys();
            }
            if (!link(path, one, SIGNATURE_FIELDS, seams)) return;
            seams.rememberWithoutSignature();
        }
        if (authorWithout) link(path, one, null, seams);
    }

    /**
     * Sets the linked account on each of {@code commits} (one GraphQL query), and
     * remembers it for their emails. Throws {@link AvatarHandler.RateLimitedException} when
     * GitLab says too many requests, so callers that look up many can wait (#322).
     */
    static void link(String path, List<GitLabCommit> commits) throws Exception {
        link(path, commits, null, new AppSeams());
    }

    /**
     * The query asking about the commits at {@code indexes} of a list: $p and $r(index), each
     * commit's linked account and, {@code withSignature}, its signature status.
     */
    static String linkQuery(List<Integer> indexes, boolean withSignature) {
        return linkQuery(indexes, withSignature ? SIGNATURE_FIELDS : null);
    }

    /** {@link #linkQuery(List, boolean)} with these signature fields; null for none. */
    static String linkQuery(List<Integer> indexes, @androidx.annotation.Nullable String signature) {
        StringBuilder query = new StringBuilder("query($p: ID!");
        StringBuilder fields = new StringBuilder();
        for (int i : indexes) {
            query.append(", $r").append(i).append(": String!");
            fields.append(" c").append(i).append(": commit(ref: $r").append(i)
                    .append(") { author { id username name avatarUrl webUrl }")
                    .append(signature != null ? signature : "").append(" }");
        }
        return query.append(") { project(fullPath: $p) { repository {").append(fields)
                .append(" } } }").toString();
    }

    /**
     * {@link #link(String, List)}; {@code withSignature}, every commit asked about, with its
     * signature status too. Returns whether GitLab refused the query for its schema (a server
     * without Commit.signature), so nothing was set.
     */
    @SuppressWarnings("unchecked")
    static boolean link(String path, List<GitLabCommit> commits,
            @androidx.annotation.Nullable String signature, Seams seams) throws Exception {
        boolean withSignature = signature != null;
        List<Integer> indexes = new java.util.ArrayList<>();
        Map<String, Object> variables = new HashMap<>();
        variables.put("p", path);
        for (int i = 0; i < commits.size(); i++) {
            if (commits.get(i).id == null
                    || (!withSignature && commits.get(i).authorUser != null)) {
                continue;
            }
            indexes.add(i);
            variables.put("r" + i, commits.get(i).id);
        }
        if (indexes.isEmpty()) return false;
        String query = linkQuery(indexes, signature);
        Map<String, Object> body = new HashMap<>();
        body.put("query", query);
        body.put("variables", variables);
        Response<Map<String, Object>> response = seams.query(body);
        if (response.code() == 429) {
            throw new AvatarHandler.RateLimitedException(
                    AvatarHandler.retryAfterMs(response));
        }
        if (withSignature && refusedForSchema(response.body())) return true;
        Map<String, Object> repository = child(child(child(response.body(), "data"),
                "project"), "repository");
        if (repository == null) return false;
        // Remembered together once every commit is read, saved once (#389)
        GitAuthorLinks.Batch found = new GitAuthorLinks.Batch();
        boolean read = false;
        try {
            for (int i : indexes) {
                if (withSignature) {
                    commits.get(i).signatureStatus = signatureOf(child(repository, "c" + i));
                    commits.get(i).signature = CommitSignatures.fromGraphQL(
                            child(child(repository, "c" + i), "signature"));
                }
                Map<String, Object> author = child(child(repository, "c" + i), "author");
                if (author != null && commits.get(i).authorUser == null) {
                    GitLabCommit commit = commits.get(i);
                    commit.authorUser = toUser(author);
                    found.add(commit.authorEmail, commit.authorUser);
                }
            }
            read = true;
        } finally {
            if (!found.isEmpty()) {
                try {
                    seams.rememberGitAuthors(found);
                } catch (RuntimeException e) {
                    // Never in place of the loop's own failure
                    if (read) throw e;
                }
            }
        }
        return false;
    }

    /** GitLab's verificationStatus of a commit in the answer; null when it isn't signed. */
    @androidx.annotation.Nullable
    static String signatureOf(@androidx.annotation.Nullable Map<String, Object> commit) {
        Map<String, Object> signature = child(commit, "signature");
        Object status = signature != null ? signature.get("verificationStatus") : null;
        return status instanceof String ? (String) status : null;
    }

    /** Whether GitLab refused the query whole for its schema (ServerCapabilities). */
    static boolean refusedForSchema(@androidx.annotation.Nullable Map<String, Object> answer) {
        if (answer == null || answer.get("data") != null) return false;
        Object errors = answer.get("errors");
        if (!(errors instanceof List)) return false;
        for (Object error : (List<?>) errors) {
            if (ServerCapabilities.isSchemaError(error)) return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    /** A commit's linked account as GraphQL gives it; also used by ProjectOverview (#350). */
    static GitLabUser toUser(Map<String, Object> author) {
        GitLabUser user = new GitLabUser();
        String gid = (String) author.get("id");
        if (gid != null) {
            try {
                user.id = Long.parseLong(gid.substring(gid.lastIndexOf('/') + 1));
            } catch (NumberFormatException ignored) {
            }
        }
        user.username = (String) author.get("username");
        user.name = (String) author.get("name");
        user.webUrl = (String) author.get("webUrl");
        String avatar = (String) author.get("avatarUrl");
        // GraphQL gives uploaded avatars as a path on the instance
        if (avatar != null && avatar.startsWith("/") && user.webUrl != null) {
            Uri web = Uri.parse(user.webUrl);
            avatar = web.getScheme() + "://" + web.getAuthority() + avatar;
        }
        user.avatarUrl = avatar;
        return user;
    }
}
