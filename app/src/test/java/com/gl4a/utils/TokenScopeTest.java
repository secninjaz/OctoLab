package com.gl4a.utils;

import org.junit.Test;

import okhttp3.HttpUrl;
import okhttp3.Request;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Sign-in details only go to the account's own GitLab server, hop by hop (#378). Plain JUnit.
 */
public class TokenScopeTest {
    private static final String SERVER = "https://gitlab.example.com";

    @Test
    public void isOnServer__sameSchemeHostAndPortOnly() {
        assertTrue(TokenScope.isOnServer("https://gitlab.example.com/api/v4/projects/290/avatar",
                SERVER));
        assertTrue(TokenScope.isOnServer("https://GITLAB.example.com/x", SERVER + "/"));
        assertTrue(TokenScope.isOnServer("https://gitlab.example.com:443/x", SERVER));
        assertFalse(TokenScope.isOnServer("https://gitlab.example.com:8443/x", SERVER));
        assertFalse(TokenScope.isOnServer("http://gitlab.example.com/x", SERVER));
        assertFalse(TokenScope.isOnServer("https://example.com/x", SERVER));
        assertFalse(TokenScope.isOnServer("https://gitlab.example.com.evil.example/x", SERVER));
        assertFalse(TokenScope.isOnServer("https://s3.amazonaws.com/bucket/file", SERVER));
        assertFalse(TokenScope.isOnServer((String) null, SERVER));
        assertFalse(TokenScope.isOnServer("https://gitlab.example.com/x", null));
        // A server under a path is still that host
        assertTrue(TokenScope.isOnServer("https://example.org/gitlab/api/v4/user",
                "https://example.org/gitlab"));
    }

    @Test
    public void isOnServer__httpServer_alsoItsHttpsAddress() {
        // GitLab sends an http server's requests on to https on the same host
        assertTrue(TokenScope.isOnServer("https://git.example/x", "http://git.example"));
        assertTrue(TokenScope.isOnServer("http://git.example/x", "http://git.example"));
        // Never the other way round, nor another port
        assertFalse(TokenScope.isOnServer("http://git.example/x", "https://git.example"));
        assertFalse(TokenScope.isOnServer("https://git.example:8443/x", "http://git.example"));
    }

    @Test
    public void forHop__onItsServer_theGrantedHeader() {
        Request request = TokenScope.grant(new Request.Builder()
                        .url(SERVER + "/api/v4/projects/290/avatar"),
                SERVER, "PRIVATE-TOKEN", "glpat-x").build();
        // Not on the request itself: only added per hop
        assertNull(request.header("PRIVATE-TOKEN"));
        Request hop = TokenScope.forHop(request);
        assertEquals("glpat-x", hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
    }

    @Test
    public void forHop__redirectedElsewhere_noHeaderAtAll() {
        Request request = TokenScope.grant(new Request.Builder()
                        .url(SERVER + "/-/project/290/uploads/abc/file.png"),
                SERVER, "Authorization", "Bearer t").build();
        // A redirect is a new hop with the same tags, at another address
        Request redirected = request.newBuilder()
                .url(HttpUrl.get("https://files.example.net/bucket/file.png"))
                .header("PRIVATE-TOKEN", "leftover")
                .header("Authorization", "leftover")
                .build();
        Request hop = TokenScope.forHop(redirected);
        assertNull(hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
    }

    @Test
    public void forHop__noGrant_noHeader() {
        Request request = new Request.Builder().url("https://www.gravatar.com/avatar/x")
                .header("PRIVATE-TOKEN", "glpat-x").build();
        assertNull(TokenScope.forHop(request).header("PRIVATE-TOKEN"));
        Request noToken = TokenScope.grant(new Request.Builder().url(SERVER + "/x"), SERVER,
                "PRIVATE-TOKEN", null).build();
        assertNull(TokenScope.forHop(noToken).header("PRIVATE-TOKEN"));
    }

    @Test
    public void grant__survivesAFollowUp_headerOnlyOnTheServer() throws java.io.IOException {
        // OkHttp builds a redirect's follow-up with newBuilder(): the grant goes along, and
        // PER_HOP decides per hop
        Request first = TokenScope.grant(new Request.Builder()
                        .url(SERVER + "/api/v4/projects/290/uploads/a/b.png"),
                SERVER, "PRIVATE-TOKEN", "glpat-x").build();
        Request sameServer = first.newBuilder().url(SERVER + "/-/project/290/uploads/a/b.png")
                .build();
        Request elsewhere = first.newBuilder()
                .url("https://bucket.s3.example.com/b.png?X-Amz-Signature=1").build();
        assertEquals("glpat-x", hop(sameServer).header("PRIVATE-TOKEN"));
        Request off = hop(elsewhere);
        assertNull(off.header("PRIVATE-TOKEN"));
        assertNull(off.header("Authorization"));
    }

    /** The request PER_HOP sends on for {@code request}. */
    private static Request hop(Request request) throws java.io.IOException {
        final Request[] sent = new Request[1];
        TokenScope.PER_HOP.intercept(new okhttp3.Interceptor.Chain() {
            @Override public Request request() { return request; }
            @Override public okhttp3.Response proceed(Request r) {
                sent[0] = r;
                return new okhttp3.Response.Builder().request(r)
                        .protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("").build();
            }
            @Override public okhttp3.Connection connection() { return null; }
            @Override public okhttp3.Call call() { throw new UnsupportedOperationException(); }
            @Override public int connectTimeoutMillis() { return 0; }
            @Override public okhttp3.Interceptor.Chain withConnectTimeout(int t,
                    java.util.concurrent.TimeUnit u) { return this; }
            @Override public int readTimeoutMillis() { return 0; }
            @Override public okhttp3.Interceptor.Chain withReadTimeout(int t,
                    java.util.concurrent.TimeUnit u) { return this; }
            @Override public int writeTimeoutMillis() { return 0; }
            @Override public okhttp3.Interceptor.Chain withWriteTimeout(int t,
                    java.util.concurrent.TimeUnit u) { return this; }
        });
        return sent[0];
    }

    @Test
    public void isOnServer__serverUnderAPath_onlyBelowThatPath() {
        String server = "https://example.org/gitlab";
        assertTrue(TokenScope.isOnServer("https://example.org/gitlab", server));
        assertTrue(TokenScope.isOnServer("https://example.org/gitlab/", server));
        assertTrue(TokenScope.isOnServer("https://example.org/gitlab/api/v4/user?x=1", server));
        assertTrue(TokenScope.isOnServer("https://example.org/gitlab/api/v4/user",
                server + "/"));
        // Another app on the same host: a file store, another path
        assertFalse(TokenScope.isOnServer("https://example.org/minio/bucket/f.mp4", server));
        assertFalse(TokenScope.isOnServer("https://example.org/gitlabx/api/v4/user", server));
        assertFalse(TokenScope.isOnServer("https://example.org/", server));
        assertFalse(TokenScope.isOnServer("https://example.org/api/v4/user", server));
        // Also for an http server's https address
        assertTrue(TokenScope.isOnServer("https://example.org/gitlab/x", "http://example.org/gitlab"));
        assertFalse(TokenScope.isOnServer("https://example.org/minio/x", "http://example.org/gitlab"));
        // A server given with a deeper path: below it only
        assertTrue(TokenScope.isOnServer("https://example.org/gitlab/api/v4/user",
                "https://example.org/gitlab/api/v4/"));
    }

    @Test
    public void isOnServer__serverAtTheRoot_itsWholeHost() {
        assertTrue(TokenScope.isOnServer(SERVER + "/", SERVER));
        assertTrue(TokenScope.isOnServer(SERVER, SERVER + "/"));
        assertTrue(TokenScope.isOnServer(SERVER + "/minio/bucket/f.mp4", SERVER));
    }

    @Test
    public void forHop__serverUnderAPath_otherPathOnItsHost_noHeader() {
        String server = "https://example.org/gitlab";
        Request request = TokenScope.grant(new Request.Builder()
                .url(server + "/api/v4/projects/1/uploads/a/f.mp4"), server, "PRIVATE-TOKEN",
                "glpat-x").build();
        assertEquals("glpat-x", TokenScope.forHop(request).header("PRIVATE-TOKEN"));
        Request redirected = request.newBuilder()
                .url("https://example.org/minio/bucket/f.mp4?X-Amz-Signature=1").build();
        assertNull(TokenScope.forHop(redirected).header("PRIVATE-TOKEN"));
    }

    @Test
    public void serverOfApiBase__theWholeServer() {
        assertEquals(SERVER, TokenScope.serverOfApiBase(SERVER + "/api/v4/"));
        assertEquals(SERVER, TokenScope.serverOfApiBase(SERVER + "/api/v4"));
        assertEquals(SERVER, TokenScope.serverOfApiBase(SERVER + "/api/"));
        assertEquals("https://example.org/gitlab",
                TokenScope.serverOfApiBase("https://example.org/gitlab/api/v4/"));
        assertEquals(SERVER, TokenScope.serverOfApiBase(SERVER + "/"));
    }

    @Test
    public void signInCheck_sameHostRedirectToAnotherPath_keepsTheToken() {
        // A token checked at sign-in goes to the server signed in to, as in 1.6.6, also after
        // GitLab sends the request on to another of its own addresses
        String server = TokenScope.serverOfApiBase("https://example.org/gitlab/api/v4/");
        Request request = TokenScope.grant(new Request.Builder()
                .url("https://example.org/gitlab/api/v4/user"), server, "PRIVATE-TOKEN",
                "glpat-x").build();
        Request redirected = request.newBuilder()
                .url("https://example.org/gitlab/-/user_settings/x").build();
        assertEquals("glpat-x", TokenScope.forHop(redirected).header("PRIVATE-TOKEN"));
        Request elsewhere = request.newBuilder().url("https://example.org/minio/x").build();
        assertNull(TokenScope.forHop(elsewhere).header("PRIVATE-TOKEN"));
    }

    @Test
    public void forHop__keepsOtherHeaders() {
        Request request = TokenScope.grant(new Request.Builder().url(SERVER + "/x")
                .header("Range", "bytes=0-"), SERVER, "PRIVATE-TOKEN", "glpat-x").build();
        assertEquals("bytes=0-", TokenScope.forHop(request).header("Range"));
    }
}
