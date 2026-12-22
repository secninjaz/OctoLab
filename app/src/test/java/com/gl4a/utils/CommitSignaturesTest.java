package com.gl4a.utils;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * A commit's signature on its page (#398): GitLab web's badge for each verificationStatus
 * (commit/constants.js, CE and EE), and the commit page's one query that asks for it with the
 * commit's linked account, as GitLab 19.6.2-ee and gitlab.com answered it on 19 Dec 2026.
 */
public class CommitSignaturesTest {

    @Test
    public void badgeOf__asGitLabWeb() {
        assertSame(CommitSignatures.Badge.VERIFIED, CommitSignatures.badgeOf("VERIFIED"));
        // Signed by GitLab (commits made on GitLab web), and EE's group CA
        assertSame(CommitSignatures.Badge.VERIFIED, CommitSignatures.badgeOf("VERIFIED_SYSTEM"));
        assertSame(CommitSignatures.Badge.VERIFIED, CommitSignatures.badgeOf("VERIFIED_CA"));
        // A valid signature whose committer email isn't verified: Unverified, never GitLab
        // web's orange Verified (#398, the user's decision)
        assertSame(CommitSignatures.Badge.UNVERIFIED,
                CommitSignatures.badgeOf("UNVERIFIED_AUTHOR_EMAIL"));
        for (String status : new String[] { "UNVERIFIED", "UNVERIFIED_KEY", "UNKNOWN_KEY",
                "OTHER_USER", "SAME_USER_DIFFERENT_EMAIL", "MULTIPLE_SIGNATURES", "REVOKED_KEY",
                "EXPIRED_KEY" }) {
            assertSame(status, CommitSignatures.Badge.UNVERIFIED,
                    CommitSignatures.badgeOf(status));
        }
        // Not signed, or a status GitLab adds later: no badge, as GitLab web
        assertNull(CommitSignatures.badgeOf(null));
        assertNull(CommitSignatures.badgeOf("SOMETHING_NEW"));
    }

    @Test
    public void badge__gitLabsColours() {
        assertEquals(CiStatus.Variant.SUCCESS, CommitSignatures.Badge.VERIFIED.variant);
        assertEquals(CiStatus.Variant.NEUTRAL, CommitSignatures.Badge.UNVERIFIED.variant);
        assertEquals(com.gl4a.R.string.commit_signature_verified,
                CommitSignatures.Badge.VERIFIED.label);
        assertEquals(com.gl4a.R.string.commit_signature_unverified,
                CommitSignatures.Badge.UNVERIFIED.label);
        // Only the two badges: no orange Verified any more (#398)
        assertEquals(2, CommitSignatures.Badge.values().length);
    }

    /**
     * Every status GitLab sends, pinned: its badge (label and colours), its details' title and
     * description, and whether a row draws it on the commit ID (#398). Only
     * UNVERIFIED_AUTHOR_EMAIL changed in #398j: from GitLab web's orange Verified to the
     * app's Unverified, with GitLab's own description kept.
     */
    @Test
    public void fullMappingTable__pinned() {
        final int verified = com.gl4a.R.string.commit_signature_verified;
        final int unverified = com.gl4a.R.string.commit_signature_unverified;
        final CiStatus.Variant green = CiStatus.Variant.SUCCESS;
        final CiStatus.Variant grey = CiStatus.Variant.NEUTRAL;
        final int tVerified = com.gl4a.R.string.commit_signature_title_verified;
        final int tUnverified = com.gl4a.R.string.commit_signature_title_unverified;
        // status, label, variant, title, description, drawn on the row's ID
        Object[][] table = {
            { "VERIFIED", verified, green, tVerified,
                    com.gl4a.R.string.commit_signature_description_verified, true },
            { "VERIFIED_SYSTEM", verified, green, tVerified,
                    com.gl4a.R.string.commit_signature_description_system, true },
            { "VERIFIED_CA", verified, green, tVerified,
                    com.gl4a.R.string.commit_signature_description_ca, true },
            { "UNVERIFIED_AUTHOR_EMAIL", unverified, grey, tUnverified,
                    com.gl4a.R.string.commit_signature_description_unverified_email, false },
            { "UNVERIFIED", unverified, grey, tUnverified,
                    com.gl4a.R.string.commit_signature_description_unverified, false },
            { "UNVERIFIED_KEY", unverified, grey, tUnverified,
                    com.gl4a.R.string.commit_signature_description_unverified, false },
            { "UNKNOWN_KEY", unverified, grey, tUnverified,
                    com.gl4a.R.string.commit_signature_description_unverified, false },
            { "OTHER_USER", unverified, grey,
                    com.gl4a.R.string.commit_signature_title_other_user,
                    com.gl4a.R.string.commit_signature_description_unverified, false },
            { "SAME_USER_DIFFERENT_EMAIL", unverified, grey,
                    com.gl4a.R.string.commit_signature_title_key_mismatch,
                    com.gl4a.R.string.commit_signature_description_key_mismatch, false },
            { "MULTIPLE_SIGNATURES", unverified, grey,
                    com.gl4a.R.string.commit_signature_title_multiple,
                    com.gl4a.R.string.commit_signature_description_multiple, false },
            { "REVOKED_KEY", unverified, grey, tUnverified,
                    com.gl4a.R.string.commit_signature_description_revoked, false },
            { "EXPIRED_KEY", unverified, grey, tUnverified,
                    com.gl4a.R.string.commit_signature_description_expired, false },
        };
        for (Object[] row : table) {
            String status = (String) row[0];
            CommitSignatures.Badge badge = CommitSignatures.badgeOf(status);
            assertEquals(status, row[1], badge.label);
            assertEquals(status, row[2], badge.variant);
            assertEquals(status, row[3], CommitSignatures.titleOf(status));
            assertEquals(status, row[4], CommitSignatures.descriptionOf(status));
            assertEquals(status, row[5], RowMeta.signatureOnId(status));
        }
        // Unsigned, or a value GitLab adds later: nothing anywhere
        for (String status : new String[] { null, "SOMETHING_NEW" }) {
            assertNull(CommitSignatures.badgeOf(status));
            assertEquals(0, CommitSignatures.titleOf(status));
            assertEquals(0, CommitSignatures.descriptionOf(status));
            assertFalse(RowMeta.signatureOnId(status));
        }
    }

    @Test
    public void linkQuery_list__asBefore() {
        // The commit lists' query is unchanged (rule 27)
        assertEquals("query($p: ID!, $r0: String!, $r2: String!) { project(fullPath: $p) {"
                + " repository {"
                + " c0: commit(ref: $r0) { author { id username name avatarUrl webUrl } }"
                + " c2: commit(ref: $r2) { author { id username name avatarUrl webUrl } }"
                + " } } }", CommitAuthors.linkQuery(Arrays.asList(0, 2), false));
    }

    @Test
    public void linkQuery_commitPage__signatureInTheSameQuery() {
        assertEquals("query($p: ID!, $r0: String!) { project(fullPath: $p) { repository {"
                + " c0: commit(ref: $r0) { author { id username name avatarUrl webUrl }"
                + " signature { verificationStatus } } } } }",
                CommitAuthors.linkQuery(Collections.singletonList(0), true));
    }

    @Test
    public void signatureOf__gitLabsStatusOrNone() {
        Map<String, Object> signature = new HashMap<>();
        signature.put("verificationStatus", "VERIFIED_SYSTEM");
        Map<String, Object> commit = new HashMap<>();
        commit.put("signature", signature);
        assertEquals("VERIFIED_SYSTEM", CommitAuthors.signatureOf(commit));
        // Not signed: GitLab answers null
        commit.put("signature", null);
        assertNull(CommitAuthors.signatureOf(commit));
        assertNull(CommitAuthors.signatureOf(null));
    }

    @Test
    public void refusedForSchema__onlyAServerWithoutTheField() {
        Map<String, Object> error = new HashMap<>();
        error.put("message", "Field 'signature' doesn't exist on type 'Commit'");
        Map<String, Object> extensions = new HashMap<>();
        extensions.put("code", "undefinedField");
        error.put("extensions", extensions);
        Map<String, Object> refused = new HashMap<>();
        refused.put("errors", Collections.singletonList(error));
        assertTrue(CommitAuthors.refusedForSchema(refused));

        // An answer with data, or another kind of error: not remembered
        Map<String, Object> answered = new HashMap<>(refused);
        answered.put("data", new HashMap<>());
        assertFalse(CommitAuthors.refusedForSchema(answered));
        Map<String, Object> timeout = new HashMap<>();
        Map<String, Object> other = new HashMap<>();
        other.put("message", "Timeout on validation of query");
        List<Object> errors = Collections.singletonList(other);
        timeout.put("errors", errors);
        assertFalse(CommitAuthors.refusedForSchema(timeout));
        assertFalse(CommitAuthors.refusedForSchema(null));
    }

    // ---------------------------------------------------------------------------------------
    // The badge's details, as GitLab web's signature popover
    // ---------------------------------------------------------------------------------------

    @Test
    public void fromGraphQL__eachTypesKey() {
        Map<String, Object> gpg = new HashMap<>();
        gpg.put("__typename", "GpgSignature");
        gpg.put("verificationStatus", "VERIFIED");
        gpg.put("gpgKeyPrimaryKeyid", "00065DEC13E374A9");
        CommitSignatures.Details d = CommitSignatures.fromGraphQL(gpg);
        assertEquals("VERIFIED", d.status);
        assertEquals(CommitSignatures.GPG, d.type);
        assertEquals("00065DEC13E374A9", CommitSignatures.keyOf(d));
        assertEquals(com.gl4a.R.string.commit_signature_gpg_key,
                CommitSignatures.keyLabelOf(d.type));

        Map<String, Object> ssh = new HashMap<>();
        ssh.put("__typename", "SshSignature");
        ssh.put("verificationStatus", "VERIFIED_SYSTEM");
        ssh.put("keyFingerprintSha256", "ylvmNrhpOBqBQRVi0S8xv2meWLs/QnN7AztQlZY5UPE");
        d = CommitSignatures.fromGraphQL(ssh);
        assertEquals("ylvmNrhpOBqBQRVi0S8xv2meWLs/QnN7AztQlZY5UPE", CommitSignatures.keyOf(d));
        assertEquals(com.gl4a.R.string.commit_signature_ssh_key,
                CommitSignatures.keyLabelOf(d.type));

        Map<String, Object> issuer = new HashMap<>();
        issuer.put("subject", "CN=PKI,OU=Example,O=World");
        issuer.put("subjectKeyIdentifier", "AB:AB:AB");
        Map<String, Object> certificate = new HashMap<>();
        certificate.put("subject", "CN=someone@example.org,OU=Example,O=World");
        certificate.put("subjectKeyIdentifier", "BC:BC:BC");
        certificate.put("x509Issuer", issuer);
        Map<String, Object> x509 = new HashMap<>();
        x509.put("__typename", "X509Signature");
        x509.put("verificationStatus", "UNVERIFIED");
        x509.put("x509Certificate", certificate);
        d = CommitSignatures.fromGraphQL(x509);
        assertNull(CommitSignatures.keyOf(d));
        assertEquals(0, CommitSignatures.keyLabelOf(d.type));
        assertEquals("CN=PKI,OU=Example,O=World", d.issuerSubject);
        assertEquals(Arrays.asList("CN=someone@example.org", "OU=Example", "O=World"),
                CommitSignatures.subjectLines(d.certificateSubject));
        assertEquals("BC BC BC", CommitSignatures.keyIdentifier(d.certificateKeyIdentifier));

        assertNull(CommitSignatures.fromGraphQL(null));
    }

    @Test
    public void titleAndDescription__forEveryStatus() {
        assertEquals(com.gl4a.R.string.commit_signature_title_verified,
                CommitSignatures.titleOf("VERIFIED_SYSTEM"));
        assertEquals(com.gl4a.R.string.commit_signature_description_system,
                CommitSignatures.descriptionOf("VERIFIED_SYSTEM"));
        // Unverified's title, as its badge; GitLab's own description says why (#398)
        assertEquals(com.gl4a.R.string.commit_signature_title_unverified,
                CommitSignatures.titleOf("UNVERIFIED_AUTHOR_EMAIL"));
        assertEquals(com.gl4a.R.string.commit_signature_description_unverified_email,
                CommitSignatures.descriptionOf("UNVERIFIED_AUTHOR_EMAIL"));
        assertEquals(com.gl4a.R.string.commit_signature_title_other_user,
                CommitSignatures.titleOf("OTHER_USER"));
        assertEquals(com.gl4a.R.string.commit_signature_description_unverified,
                CommitSignatures.descriptionOf("OTHER_USER"));
        assertEquals(com.gl4a.R.string.commit_signature_description_revoked,
                CommitSignatures.descriptionOf("REVOKED_KEY"));
        // Every status with a badge has a title and a description
        for (String status : new String[] { "VERIFIED", "VERIFIED_SYSTEM", "VERIFIED_CA",
                "UNVERIFIED_AUTHOR_EMAIL", "UNVERIFIED", "UNVERIFIED_KEY", "UNKNOWN_KEY",
                "OTHER_USER", "SAME_USER_DIFFERENT_EMAIL", "MULTIPLE_SIGNATURES",
                "REVOKED_KEY", "EXPIRED_KEY" }) {
            assertTrue(status, CommitSignatures.titleOf(status) != 0);
            assertTrue(status, CommitSignatures.descriptionOf(status) != 0);
        }
        assertEquals(0, CommitSignatures.titleOf("SOMETHING_NEW"));
        assertEquals(0, CommitSignatures.descriptionOf(null));
    }

    @Test
    public void helpLink__thePageForTheType() {
        assertEquals("help/user/project/repository/signed_commits/_index.md",
                CommitSignatures.helpPathOf(CommitSignatures.GPG));
        assertEquals("help/user/project/repository/signed_commits/ssh.md",
                CommitSignatures.helpPathOf(CommitSignatures.SSH));
        assertEquals("help/user/project/repository/signed_commits/x509.md",
                CommitSignatures.helpPathOf(CommitSignatures.X509));
        assertEquals(com.gl4a.R.string.commit_signature_help_gpg,
                CommitSignatures.helpLabelOf(null));
    }
}
