package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabUser;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The commit page's one query for its commit's linked account and signature (#398), on a
 * server that has Commit.signature and on one that hasn't (an older GitLab): refused, it's
 * remembered and asked again without the signature, the account still set; remembered, the
 * signature isn't asked for again. With a fake GitLab and capability store; answers in the
 * shape GitLab 19.6.2-ee sent them on 19 Dec 2026.
 */
public class CommitSignatureFallbackTest {

    /** A fake GitLab: answers in turn, the queries it was sent, and the remembered state. */
    private static final class FakeSeams implements CommitAuthors.Seams {
        final List<Map<String, Object>> answers = new ArrayList<>();
        final List<String> queries = new ArrayList<>();
        boolean withoutSignature;
        boolean withoutSignatureKeys;
        int remembered;
        int rememberedKeys;
        final Map<String, GitLabUser> linked = new HashMap<>();

        @Override
        @SuppressWarnings("unchecked")
        public Response<Map<String, Object>> query(Map<String, Object> body) {
            queries.add((String) body.get("query"));
            return Response.success(answers.remove(0));
        }

        @Override
        public boolean withoutSignature() {
            return withoutSignature;
        }

        @Override
        public void rememberWithoutSignature() {
            withoutSignature = true;
            remembered++;
        }

        @Override
        public boolean withoutSignatureKeys() {
            return withoutSignatureKeys;
        }

        @Override
        public void rememberWithoutSignatureKeys() {
            withoutSignatureKeys = true;
            rememberedKeys++;
        }

        @Override
        public void rememberGitAuthors(GitAuthorLinks.Batch links) {
            for (int i = 0; i < links.emails.size(); i++) {
                linked.put(links.emails.get(i), links.users.get(i));
            }
        }
    }

    private final FakeSeams mGitLab = new FakeSeams();

    private static GitLabCommit commit() {
        GitLabCommit commit = new GitLabCommit();
        commit.id = "9e24512ab5162eb3d078b537c0399f130f6fc4e6";
        commit.authorEmail = "someone@example.com";
        return commit;
    }

    private static Map<String, Object> answer(boolean withSignature) {
        Map<String, Object> author = new HashMap<>();
        author.put("id", "gid://gitlab/User/61");
        author.put("username", "someone");
        author.put("name", "Some One");
        author.put("avatarUrl", "https://example.com/a.png");
        author.put("webUrl", "https://example.com/someone");
        Map<String, Object> c0 = new HashMap<>();
        c0.put("author", author);
        if (withSignature) {
            Map<String, Object> signature = new HashMap<>();
            signature.put("verificationStatus", "VERIFIED");
            c0.put("signature", signature);
        }
        Map<String, Object> repository = new HashMap<>();
        repository.put("c0", c0);
        Map<String, Object> project = new HashMap<>();
        project.put("repository", repository);
        Map<String, Object> data = new HashMap<>();
        data.put("project", project);
        Map<String, Object> response = new HashMap<>();
        response.put("data", data);
        return response;
    }

    /** GitLab before Commit.signature: the query refused whole. */
    private static Map<String, Object> refused() {
        Map<String, Object> extensions = new HashMap<>();
        extensions.put("code", "undefinedField");
        Map<String, Object> error = new HashMap<>();
        error.put("message", "Field 'signature' doesn't exist on type 'Commit'");
        error.put("extensions", extensions);
        Map<String, Object> response = new HashMap<>();
        response.put("errors", Collections.singletonList(error));
        return response;
    }

    @Test
    public void currentServer__oneQueryWithBoth() throws Exception {
        mGitLab.answers.add(answer(true));
        GitLabCommit commit = commit();
        CommitAuthors.attachWithSignature(commit, "g/p", mGitLab);

        assertEquals(1, mGitLab.queries.size());
        // With the key, for the badge's details (#398)
        assertTrue(mGitLab.queries.get(0).contains(CommitAuthors.SIGNATURE_KEY_FIELDS));
        assertEquals("VERIFIED", commit.signatureStatus);
        assertEquals("VERIFIED", commit.signature.status);
        assertEquals("someone", commit.authorUser.username);
        assertEquals(0, mGitLab.remembered);
        assertEquals(0, mGitLab.rememberedKeys);
    }

    @Test
    public void serverWithoutKeyFields__rememberedAndAskedWithTheStatusOnly() throws Exception {
        mGitLab.answers.add(refused());
        mGitLab.answers.add(answer(true));
        GitLabCommit commit = commit();
        CommitAuthors.attachWithSignature(commit, "g/p", mGitLab);

        assertEquals(2, mGitLab.queries.size());
        assertTrue(mGitLab.queries.get(1).contains(" signature { verificationStatus } }"));
        assertEquals(1, mGitLab.rememberedKeys);
        assertEquals(0, mGitLab.remembered);
        assertEquals("VERIFIED", commit.signatureStatus);

        // Remembered: the status only, one query
        mGitLab.queries.clear();
        mGitLab.answers.add(answer(true));
        CommitAuthors.attachWithSignature(commit(), "g/p", mGitLab);
        assertEquals(1, mGitLab.queries.size());
        assertFalse(mGitLab.queries.get(0).contains("__typename"));
    }

    @Test
    public void olderServer__refusedRememberedAndAskedAgainWithout() throws Exception {
        // Without the key fields, then without Commit.signature: each learnt once
        mGitLab.answers.add(refused());
        mGitLab.answers.add(refused());
        mGitLab.answers.add(answer(false));
        GitLabCommit commit = commit();
        CommitAuthors.attachWithSignature(commit, "g/p", mGitLab);

        assertEquals(3, mGitLab.queries.size());
        assertTrue(mGitLab.queries.get(0).contains("signature"));
        assertTrue(mGitLab.queries.get(1).contains("signature"));
        assertFalse(mGitLab.queries.get(2).contains("signature"));
        assertEquals(1, mGitLab.rememberedKeys);
        assertEquals(1, mGitLab.remembered);
        assertTrue(mGitLab.withoutSignature);
        // The account is still linked, as before the badge; no badge
        assertEquals("someone", commit.authorUser.username);
        assertEquals("Some One", commit.authorUser.name);
        assertEquals(commit.authorUser, mGitLab.linked.get("someone@example.com"));
        assertNull(commit.signatureStatus);
    }

    @Test
    public void rememberedServer__asksWithoutTheSignatureOnly() throws Exception {
        mGitLab.withoutSignature = true;
        mGitLab.answers.add(answer(false));
        GitLabCommit commit = commit();
        CommitAuthors.attachWithSignature(commit, "g/p", mGitLab);

        assertEquals(1, mGitLab.queries.size());
        assertFalse(mGitLab.queries.get(0).contains("signature"));
        assertEquals("someone", commit.authorUser.username);
        assertEquals(0, mGitLab.remembered);
    }

    @Test
    public void unsignedCommit__noBadgeNothingRemembered() throws Exception {
        Map<String, Object> unsigned = answer(true);
        // GitLab answers null for an unsigned commit's signature
        @SuppressWarnings("unchecked")
        Map<String, Object> c0 = (Map<String, Object>) ((Map<String, Object>) ((Map<String,
                Object>) ((Map<String, Object>) unsigned.get("data")).get("project"))
                .get("repository")).get("c0");
        c0.put("signature", null);
        mGitLab.answers.add(unsigned);
        GitLabCommit commit = commit();
        CommitAuthors.attachWithSignature(commit, "g/p", mGitLab);

        assertEquals(1, mGitLab.queries.size());
        assertNull(commit.signatureStatus);
        assertEquals(0, mGitLab.remembered);
    }

    // ---------------------------------------------------------------------------------------
    // The release page: the signature only
    // ---------------------------------------------------------------------------------------

    @Test
    public void signatureOnly_olderServer__rememberedAndNotAskedAgain() throws Exception {
        mGitLab.withoutSignatureKeys = true;
        mGitLab.answers.add(refused());
        GitLabCommit commit = commit();
        CommitAuthors.attachWithSignature(commit, "g/p", mGitLab, false);

        assertEquals(1, mGitLab.queries.size());
        assertEquals(1, mGitLab.remembered);
        assertNull(commit.signatureStatus);
    }

    @Test
    public void signatureOnly_rememberedServer__nothingAsked() throws Exception {
        mGitLab.withoutSignature = true;
        GitLabCommit commit = commit();
        CommitAuthors.attachWithSignature(commit, "g/p", mGitLab, false);

        assertTrue(mGitLab.queries.isEmpty());
        assertNull(commit.signatureStatus);
    }

    @Test
    public void signatureOnly_currentServer__oneQuery() throws Exception {
        mGitLab.answers.add(answer(true));
        GitLabCommit commit = commit();
        CommitAuthors.attachWithSignature(commit, "g/p", mGitLab, false);

        assertEquals(1, mGitLab.queries.size());
        assertEquals("VERIFIED", commit.signatureStatus);
    }
}
