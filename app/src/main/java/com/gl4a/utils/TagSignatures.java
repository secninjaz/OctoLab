package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.service.GitLabReleaseService;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.reactivex.Single;
import retrofit2.Response;

import static com.gl4a.utils.GraphQLMaps.child;
import static com.gl4a.utils.GraphQLMaps.string;

/**
 * A tag's signature status, for the release page's tag badge (#398), read so it shows by itself
 * whenever GitLab says more about tag signatures, and never errs when it doesn't:
 * <ul>
 * <li>GraphQL first, while the server may have it: {@code Tag.signature { verificationStatus }}
 * (not on GitLab 19.6 or gitlab.com yet). A server whose schema refuses it is remembered
 * (ServerCapabilities, {@link #CAPABILITY}) and asked by REST from then on, so it learns once,
 * on a real request, never by a probe. {@code Repository.tags} itself is an Experiment field
 * in GitLab's GraphQL (introduced in GitLab 19.5), so it may change or go: a server without it,
 * before 19.5 or after a removal, refuses the query for its schema the same way and is asked
 * by REST, so its removal only degrades the badge to REST. The query also asks the
 * signature's type and key, as the commit page ({@link #GRAPHQL_QUERY_WITH_KEYS}); a server
 * that refuses only a key field, or a key fragment that "can't be spread", is remembered
 * ({@link #KEYS_CAPABILITY}) and asked again without the keys, still by GraphQL.</li>
 * <li>REST: {@code GET projects/:id/repository/tags/:tag/signature}, documented today for X.509;
 * read generically: {@code verification_status} (as the commits' signature endpoint sends it
 * for GPG and SSH), else the X.509 certificate's {@code verification_status}; a status only
 * GitLab gives, never one read from other fields. GitLab 19.6 answers a
 * GPG-signed tag with only {@code {"signature_type":"PGP"}}: no status, so no badge.</li>
 * </ul>
 * A status is GitLab's verificationStatus name (upper case), shown through
 * CommitSignatures' mapping, so an unknown one shows nothing. No signature (404), no status or
 * any failure: "" (nothing to show). One request; the learning request on a server without
 * the GraphQL field happens once per server.
 */
public final class TagSignatures {
    private TagSignatures() {
    }

    /** The server capability remembering a server without Tag.signature in GraphQL. */
    static final String CAPABILITY = "tag_signature_graphql";

    /** As many tags as the name search lists; the tag itself is picked by its exact name. */
    static final int SEARCH_FIRST = 100;

    /** The server capability remembering a server without the key fields on Tag.signature. */
    static final String KEYS_CAPABILITY = "tag_signature_keys";

    static final String GRAPHQL_QUERY = "query($p: ID!, $t: String!) { project(fullPath: $p) {"
            + " repository { tags(search: $t, first: " + SEARCH_FIRST + ") {"
            + " nodes { name signature { verificationStatus } } } } } }";

    /**
     * {@link #GRAPHQL_QUERY} with the signature's type and key, as the commit page asks them
     * (CommitAuthors.SIGNATURE_KEY_FIELDS), for the badge's details (#398).
     */
    static final String GRAPHQL_QUERY_WITH_KEYS = GRAPHQL_QUERY.replace(
            " signature { verificationStatus }", CommitAuthors.SIGNATURE_KEY_FIELDS);

    /**
     * Whether GitLab refused the tag query because it has no Tag.signature (or no tags list)
     * at all, as opposed to one of the key fields: only that sends the server to REST for
     * good; a key field's refusal is asked again without the keys, still by GraphQL.
     */
    static boolean tagSignatureMissing(@Nullable String message) {
        return message != null && (message.contains("on type 'Tag'")
                || message.contains("on type 'Repository'") || message.contains("'tags'"));
    }

    /** What the flow needs of the app, so it can be tested without it. */
    interface Seams {
        /** GitLab's GraphQL answer; fails with GitLab's error messages when it has no data. */
        Single<Map<String, Object>> graphQL(String query, Map<String, Object> variables);

        /** REST's answer for the tag's signature. */
        Single<Response<Map<String, Object>>> rest(long projectId, String tag);

        boolean withoutGraphQL();

        void rememberWithoutGraphQL();

        /** Whether the server is remembered without the signatures' key fields on Tag. */
        boolean withoutKeys();

        void rememberWithoutKeys();
    }

    /** The app's: GitLab's GraphQL and REST, and ServerCapabilities for the current server. */
    private static final class AppSeams implements Seams {
        @Override
        public Single<Map<String, Object>> graphQL(String query, Map<String, Object> variables) {
            return WorkItemWidgets.graphQL(query, variables);
        }

        @Override
        public Single<Response<Map<String, Object>>> rest(long projectId, String tag) {
            return ServiceFactory.get(GitLabReleaseService.class, false)
                    .getTagSignature(projectId, tag);
        }

        @Override
        public boolean withoutGraphQL() {
            return !ServerCapabilities.getBoolean(ServiceFactory.currentServer(), CAPABILITY,
                    true);
        }

        @Override
        public boolean withoutKeys() {
            return !ServerCapabilities.getBoolean(ServiceFactory.currentServer(),
                    KEYS_CAPABILITY, true);
        }

        @Override
        public void rememberWithoutKeys() {
            ServerCapabilities.putBoolean(ServiceFactory.currentServer(), KEYS_CAPABILITY,
                    false);
        }

        @Override
        public void rememberWithoutGraphQL() {
            ServerCapabilities.putBoolean(ServiceFactory.currentServer(), CAPABILITY, false);
        }
    }

    /**
     * The tag's signature status (GitLab's verificationStatus name), "" for none; never fails.
     */
    public static Single<String> load(String projectPath, long projectId, String tag) {
        return load(projectPath, projectId, tag, new AppSeams());
    }

    static Single<String> load(String projectPath, long projectId, String tag, Seams seams) {
        return loadDetails(projectPath, projectId, tag, seams)
                .map(d -> d.status != null ? d.status : "");
    }

    /**
     * The tag's signature with what GitLab says of its key, for the badge's details (#398);
     * its status null for none. Never fails.
     */
    public static Single<CommitSignatures.Details> loadDetails(String projectPath,
            long projectId, String tag) {
        return loadDetails(projectPath, projectId, tag, new AppSeams());
    }

    static Single<CommitSignatures.Details> loadDetails(String projectPath, long projectId,
            String tag, Seams seams) {
        if (seams.withoutGraphQL()) return rest(projectId, tag, seams);
        return graphQL(projectPath, projectId, tag, !seams.withoutKeys(), seams);
    }

    private static Single<CommitSignatures.Details> graphQL(String projectPath, long projectId,
            String tag, boolean keys, Seams seams) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("p", projectPath);
        variables.put("t", tag);
        return seams.graphQL(keys ? GRAPHQL_QUERY_WITH_KEYS : GRAPHQL_QUERY, variables)
                .map(answer -> detailsFromGraphQL(answer, tag))
                .onErrorResumeNext(error -> {
                    // GitLab's reasons (ApiRequestException), or a failure's own words, which
                    // never read as a schema's
                    String message = error.getMessage();
                    if (keys && message != null && message.contains("can't be spread")) {
                        // A key fragment's type the server's signature can't be (an older
                        // signature type): as a key field it lacks, asked without the keys
                        seams.rememberWithoutKeys();
                        return graphQL(projectPath, projectId, tag, false, seams);
                    }
                    if (!ServerCapabilities.isSchemaError(message)) {
                        return Single.just(new CommitSignatures.Details());
                    }
                    if (keys && !tagSignatureMissing(message)) {
                        // Only a key field it lacks: remembered, asked without the keys
                        seams.rememberWithoutKeys();
                        return graphQL(projectPath, projectId, tag, false, seams);
                    }
                    // A server without it: by REST, now and from then on
                    seams.rememberWithoutGraphQL();
                    return rest(projectId, tag, seams);
                });
    }

    /** The tag's signature from the GraphQL answer, by its exact name; status null for none. */
    @SuppressWarnings("unchecked")
    static CommitSignatures.Details detailsFromGraphQL(@Nullable Map<String, Object> answer,
            String tag) {
        Map<String, Object> tags = child(child(child(child(answer, "data"), "project"),
                "repository"), "tags");
        Object nodes = tags != null ? tags.get("nodes") : null;
        if (nodes instanceof List) {
            for (Object node : (List<?>) nodes) {
                if (!(node instanceof Map)) continue;
                Map<String, Object> t = (Map<String, Object>) node;
                if (!tag.equals(t.get("name"))) continue;
                CommitSignatures.Details d = CommitSignatures.fromGraphQL(child(t, "signature"));
                if (d != null) {
                    d.status = upper(d.status);
                    return d;
                }
            }
        }
        return new CommitSignatures.Details();
    }

    private static Single<CommitSignatures.Details> rest(long projectId, String tag,
            Seams seams) {
        if (projectId <= 0) return Single.just(new CommitSignatures.Details());
        return seams.rest(projectId, tag)
                .map(response -> {
                    // 404: not signed
                    if (!response.isSuccessful() || response.body() == null) {
                        return new CommitSignatures.Details();
                    }
                    return detailsFromRest(response.body());
                })
                .onErrorReturnItem(new CommitSignatures.Details());
    }

    /**
     * REST's answer read generically, its key as far as it carries one: signature_type
     * (X509, PGP or GPG, SSH), GPG's gpg_key_primary_keyid, SSH's key fingerprint
     * (key_fingerprint_sha256, or the key's fingerprint_sha256), X.509's certificate and
     * issuer subject and subject key identifier.
     */
    static CommitSignatures.Details detailsFromRest(@Nullable Map<String, Object> answer) {
        CommitSignatures.Details d = new CommitSignatures.Details();
        if (answer == null) return d;
        d.status = fromRest(answer);
        String type = string(answer, "signature_type");
        if (type != null) {
            switch (type.toUpperCase(Locale.ROOT)) {
                case "X509": d.type = CommitSignatures.X509; break;
                case "PGP":
                case "GPG": d.type = CommitSignatures.GPG; break;
                case "SSH": d.type = CommitSignatures.SSH; break;
                default: break;
            }
        }
        d.gpgKeyId = string(answer, "gpg_key_primary_keyid");
        d.sshFingerprint = string(answer, "key_fingerprint_sha256");
        if (d.sshFingerprint == null) {
            d.sshFingerprint = string(child(answer, "key"), "fingerprint_sha256");
        }
        Map<String, Object> certificate = child(answer, "x509_certificate");
        d.certificateSubject = string(certificate, "subject");
        d.certificateKeyIdentifier = string(certificate, "subject_key_identifier");
        Map<String, Object> issuer = child(certificate, "x509_issuer");
        d.issuerSubject = string(issuer, "subject");
        d.issuerKeyIdentifier = string(issuer, "subject_key_identifier");
        return d;
    }

    /** The status in REST's answer, as GitLab's verificationStatus name; null for none. */
    @Nullable
    static String fromRest(@Nullable Map<String, Object> answer) {
        if (answer == null) return null;
        String status = string(answer, "verification_status");
        if (status != null) return upper(status);
        Map<String, Object> certificate = child(answer, "x509_certificate");
        status = string(certificate, "verification_status");
        return status != null ? upper(status) : null;
    }

    @Nullable
    private static String upper(@Nullable String status) {
        if (status == null || status.trim().isEmpty()) return null;
        return status.trim().toUpperCase(Locale.ROOT);
    }
}
