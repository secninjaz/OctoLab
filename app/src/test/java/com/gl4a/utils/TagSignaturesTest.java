package com.gl4a.utils;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import okhttp3.MediaType;
import okhttp3.ResponseBody;
import retrofit2.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The release page's tag signature (#398), read so it shows by itself whenever GitLab says more
 * about tag signatures: REST's answer read generically (X.509 as documented today, GPG- and
 * SSH-shaped answers as the commits' signature endpoint sends them, GitLab 19.6's bare
 * {"signature_type":"PGP"}), a 404, an unknown status, and GraphQL's Tag.signature asked
 * first, learnt once per server when its schema hasn't it. Plain JUnit with a fake GitLab.
 */
public class TagSignaturesTest {

    // ---------------------------------------------------------------------------------------
    // REST's answer, read generically
    // ---------------------------------------------------------------------------------------

    private static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }

    @Test
    public void fromRest_x509__asDocumentedToday() {
        Map<String, Object> issuer = map("id", 1, "subject", "CN=PKI,OU=Example,O=World",
                "subject_key_identifier", "AB:AB:AB", "crl_url", "http://example.com/pki.crl");
        Map<String, Object> certificate = map("id", 1, "subject", "CN=gitlab@example.org",
                "subject_key_identifier", "BC:BC:BC", "email", "gitlab@example.org",
                "serial_number", 278969561018901340486471282831158785578.0,
                "certificate_status", "good", "x509_issuer", issuer);
        Map<String, Object> answer = map("signature_type", "X509",
                "verification_status", "unverified", "x509_certificate", certificate);
        assertEquals("UNVERIFIED", TagSignatures.fromRest(answer));
        assertSame(CommitSignatures.Badge.UNVERIFIED,
                CommitSignatures.badgeOf(TagSignatures.fromRest(answer)));

        answer.put("verification_status", "verified");
        assertSame(CommitSignatures.Badge.VERIFIED,
                CommitSignatures.badgeOf(TagSignatures.fromRest(answer)));
    }

    @Test
    public void fromRest_x509StatusOnTheCertificate__readThere() {
        Map<String, Object> answer = map("signature_type", "X509",
                "x509_certificate", map("verification_status", "verified"));
        assertEquals("VERIFIED", TagSignatures.fromRest(answer));
        // Only the certificate's own state, good or revoked: not GitLab's verification, no badge
        answer = map("signature_type", "X509",
                "x509_certificate", map("certificate_status", "revoked"));
        assertNull(TagSignatures.fromRest(answer));
        answer = map("signature_type", "X509", "x509_certificate",
                map("certificate_status", "good"));
        assertNull(TagSignatures.fromRest(answer));
    }

    @Test
    public void fromRest_gpgAndSshShaped__asTheCommitsEndpoint() {
        Map<String, Object> gpg = map("signature_type", "PGP", "verification_status",
                "verified", "gpg_key_primary_keyid", "00065DEC13E374A9",
                "gpg_key_user_name", "Someone");
        assertSame(CommitSignatures.Badge.VERIFIED,
                CommitSignatures.badgeOf(TagSignatures.fromRest(gpg)));
        Map<String, Object> ssh = map("signature_type", "SSH", "verification_status",
                "other_user", "key", map("id", 1, "title", "laptop"));
        assertSame(CommitSignatures.Badge.UNVERIFIED,
                CommitSignatures.badgeOf(TagSignatures.fromRest(ssh)));
        Map<String, Object> system = map("signature_type", "SSH", "verification_status",
                "verified_system");
        assertSame(CommitSignatures.Badge.VERIFIED,
                CommitSignatures.badgeOf(TagSignatures.fromRest(system)));
    }

    @Test
    public void fromRest_noStatusOrUnknown__nothing() {
        // GitLab 19.6 for a GPG-signed tag, as answered on 19 Dec 2026
        assertNull(TagSignatures.fromRest(map("signature_type", "PGP")));
        // A status GitLab adds later: read, but no badge
        assertEquals("SOMETHING_NEW", TagSignatures.fromRest(map("signature_type", "PGP",
                "verification_status", "something_new")));
        assertNull(CommitSignatures.badgeOf("SOMETHING_NEW"));
        // Unexpected shapes
        assertNull(TagSignatures.fromRest(map("verification_status", 3)));
        assertNull(TagSignatures.fromRest(map("x509_certificate", "not an object")));
        assertNull(TagSignatures.fromRest(null));
    }

    // ---------------------------------------------------------------------------------------
    // GraphQL first, REST after a server's schema says it hasn't Tag.signature
    // ---------------------------------------------------------------------------------------

    private static class FakeGitLab implements TagSignatures.Seams {
        Single<Map<String, Object>> graphQL = Single.just(new HashMap<>());
        Single<Response<Map<String, Object>>> rest =
                Single.just(Response.success(new HashMap<>()));
        final List<String> asked = new ArrayList<>();
        boolean withoutGraphQL;

        @Override
        public Single<Map<String, Object>> graphQL(String query,
                Map<String, Object> variables) {
            asked.add("graphql " + variables.get("t"));
            queries.add(query);
            return graphQL;
        }

        @Override
        public Single<Response<Map<String, Object>>> rest(long projectId, String tag) {
            asked.add("rest " + projectId + " " + tag);
            return rest;
        }

        @Override
        public boolean withoutGraphQL() {
            return withoutGraphQL;
        }

        @Override
        public void rememberWithoutGraphQL() {
            withoutGraphQL = true;
        }

        boolean withoutKeys;
        final List<String> queries = new ArrayList<>();

        @Override
        public boolean withoutKeys() {
            return withoutKeys;
        }

        @Override
        public void rememberWithoutKeys() {
            withoutKeys = true;
        }
    }

    private final FakeGitLab mGitLab = new FakeGitLab();

    private static Map<String, Object> tags(Map<String, Object>... nodes) {
        return map("data", map("project", map("repository",
                map("tags", map("nodes", Arrays.asList(nodes))))));
    }

    private static Response<Map<String, Object>> notFound() {
        return Response.error(404, ResponseBody.create(MediaType.parse("application/json"),
                "{\"message\":\"404 Signature Not Found\"}"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void graphQL_serverWithTheField__usedAndExactTagPicked() {
        mGitLab.graphQL = Single.just(tags(
                map("name", "v1.6.7-test-386m", "signature", map("verificationStatus",
                        "UNVERIFIED")),
                map("name", "v1.6.7", "signature", map("verificationStatus", "VERIFIED"))));
        assertEquals("VERIFIED", TagSignatures.load("g/p", 290, "v1.6.7", mGitLab)
                .blockingGet());
        assertEquals(Arrays.asList("graphql v1.6.7"), mGitLab.asked);
        assertFalse(mGitLab.withoutGraphQL);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void graphQL_unsignedTag__nothingAndNoRest() {
        mGitLab.graphQL = Single.just(tags(map("name", "v1.6.7", "signature", null)));
        assertEquals("", TagSignatures.load("g/p", 290, "v1.6.7", mGitLab).blockingGet());
        assertEquals(1, mGitLab.asked.size());
    }

    @Test
    public void graphQL_schemaWithoutIt__rememberedThenRest() {
        // GitLab 19.6 and gitlab.com, 19 Dec 2026
        mGitLab.graphQL = Single.error(new RuntimeException(
                "Field 'signature' doesn't exist on type 'Tag'"));
        mGitLab.rest = Single.just(Response.success(map("signature_type", "X509",
                "verification_status", "verified")));
        assertEquals("VERIFIED", TagSignatures.load("g/p", 290, "v1.6.7", mGitLab)
                .blockingGet());
        assertEquals(Arrays.asList("graphql v1.6.7", "rest 290 v1.6.7"), mGitLab.asked);
        assertTrue(mGitLab.withoutGraphQL);

        // From then on: REST only, one request
        mGitLab.asked.clear();
        TagSignatures.load("g/p", 290, "v1.6.7", mGitLab).blockingGet();
        assertEquals(Arrays.asList("rest 290 v1.6.7"), mGitLab.asked);
    }

    @Test
    public void graphQL_otherFailure__nothingAndNotRemembered() {
        mGitLab.graphQL = Single.error(new RuntimeException("Timeout on validation"));
        assertEquals("", TagSignatures.load("g/p", 290, "v1.6.7", mGitLab).blockingGet());
        assertEquals(1, mGitLab.asked.size());
        assertFalse(mGitLab.withoutGraphQL);
    }

    @Test
    public void rest_notSigned404__nothing() {
        mGitLab.withoutGraphQL = true;
        mGitLab.rest = Single.just(notFound());
        assertEquals("", TagSignatures.load("g/p", 290, "v1.6.7", mGitLab).blockingGet());
    }

    @Test
    public void rest_failureOrNoProject__nothingNeverAnError() {
        mGitLab.withoutGraphQL = true;
        mGitLab.rest = Single.error(new java.io.IOException("offline"));
        assertEquals("", TagSignatures.load("g/p", 290, "v1.6.7", mGitLab).blockingGet());
        mGitLab.asked.clear();
        assertEquals("", TagSignatures.load("g/p", 0, "v1.6.7", mGitLab).blockingGet());
        assertTrue(mGitLab.asked.isEmpty());
    }

    // ---------------------------------------------------------------------------------------
    // REST's key, for the badge's details
    // ---------------------------------------------------------------------------------------

    @Test
    public void detailsFromRest__eachTypesKey() {
        CommitSignatures.Details x509 = TagSignatures.detailsFromRest(map(
                "signature_type", "X509", "verification_status", "verified",
                "x509_certificate", map("subject", "CN=someone@example.org",
                        "subject_key_identifier", "BC:BC:BC",
                        "x509_issuer", map("subject", "CN=PKI", "subject_key_identifier",
                                "AB:AB:AB"))));
        assertEquals(CommitSignatures.X509, x509.type);
        assertEquals("VERIFIED", x509.status);
        assertEquals("CN=someone@example.org", x509.certificateSubject);
        assertEquals("AB:AB:AB", x509.issuerKeyIdentifier);

        CommitSignatures.Details gpg = TagSignatures.detailsFromRest(map(
                "signature_type", "PGP", "verification_status", "verified",
                "gpg_key_primary_keyid", "00065DEC13E374A9"));
        assertEquals(CommitSignatures.GPG, gpg.type);
        assertEquals("00065DEC13E374A9", CommitSignatures.keyOf(gpg));

        CommitSignatures.Details ssh = TagSignatures.detailsFromRest(map(
                "signature_type", "SSH", "verification_status", "verified",
                "key", map("fingerprint_sha256", "abc")));
        assertEquals("abc", CommitSignatures.keyOf(ssh));

        // The bare answer of 19.6: a type, no status, so no badge
        CommitSignatures.Details bare = TagSignatures.detailsFromRest(
                map("signature_type", "PGP"));
        assertNull(bare.status);
        assertNull(TagSignatures.detailsFromRest(null).status);
    }

    // ---------------------------------------------------------------------------------------
    // GraphQL's keys, for the badge's details
    // ---------------------------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    public void graphQL__withTheKeysAsTheCommitPage() {
        mGitLab.graphQL = Single.just(tags(map("name", "v1.6.7", "signature", map(
                "__typename", "GpgSignature", "verificationStatus", "VERIFIED",
                "gpgKeyPrimaryKeyid", "00065DEC13E374A9"))));
        CommitSignatures.Details d = TagSignatures.loadDetails("g/p", 290, "v1.6.7", mGitLab)
                .blockingGet();
        assertTrue(mGitLab.queries.get(0).contains(CommitAuthors.SIGNATURE_KEY_FIELDS));
        assertEquals("VERIFIED", d.status);
        assertEquals("00065DEC13E374A9", CommitSignatures.keyOf(d));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void graphQL_keyFieldRefused__rememberedAndAskedWithoutKeysStillByGraphQL() {
        FakeGitLab gitLab = new FakeGitLab() {
            int calls;

            @Override
            public Single<Map<String, Object>> graphQL(String query,
                    Map<String, Object> variables) {
                super.graphQL(query, variables);
                return calls++ == 0 ? Single.error(new RuntimeException(
                        "Field 'keyFingerprintSha256' doesn't exist on type 'SshSignature'"))
                        : Single.just(tags(map("name", "v1", "signature",
                                map("verificationStatus", "VERIFIED"))));
            }
        };
        CommitSignatures.Details d = TagSignatures.loadDetails("g/p", 290, "v1", gitLab)
                .blockingGet();
        assertEquals("VERIFIED", d.status);
        assertTrue(gitLab.withoutKeys);
        assertFalse(gitLab.withoutGraphQL);
        assertEquals(2, gitLab.queries.size());
        assertFalse(gitLab.queries.get(1).contains("__typename"));
    }

    @Test
    public void tagSignatureMissing__onlyTagOrItsList() {
        assertTrue(TagSignatures.tagSignatureMissing(
                "Field 'signature' doesn't exist on type 'Tag'"));
        assertTrue(TagSignatures.tagSignatureMissing(
                "Field 'tags' doesn't exist on type 'Repository'"));
        assertTrue(TagSignatures.tagSignatureMissing(
                "Field 'tags' doesn't accept argument 'search'"));
        assertFalse(TagSignatures.tagSignatureMissing(
                "Field 'keyFingerprintSha256' doesn't exist on type 'SshSignature'"));
        assertFalse(TagSignatures.tagSignatureMissing(null));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void graphQL_fragmentCantBeSpread__rememberedAndAskedWithoutKeys() {
        FakeGitLab gitLab = new FakeGitLab() {
            int calls;

            @Override
            public Single<Map<String, Object>> graphQL(String query,
                    Map<String, Object> variables) {
                super.graphQL(query, variables);
                return calls++ == 0 ? Single.error(new RuntimeException(
                        "Fragment on SshSignature can't be spread inside CommitSignature"))
                        : Single.just(tags(map("name", "v1", "signature",
                                map("verificationStatus", "VERIFIED"))));
            }
        };
        CommitSignatures.Details d = TagSignatures.loadDetails("g/p", 290, "v1", gitLab)
                .blockingGet();
        assertTrue(gitLab.withoutKeys);
        assertFalse(gitLab.withoutGraphQL);
        assertEquals(2, gitLab.queries.size());
        assertEquals("VERIFIED", d.status);
    }
}
