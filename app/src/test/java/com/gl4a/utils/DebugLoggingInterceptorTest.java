package com.gl4a.utils;

import org.junit.Test;

import okhttp3.HttpUrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Addresses as the debug log shows them (#378): a file store's signed link is never logged
 * in full. Plain JUnit.
 */
public class DebugLoggingInterceptorTest {
    private static final String SERVER = "https://gitlab.example.com";

    private static String log(String url) {
        return DebugLoggingInterceptor.sanitizeUrl(HttpUrl.get(url),
                u -> TokenScope.isOnServer(u, SERVER));
    }

    @Test
    public void offTheServer_everyValueMasked() {
        assertEquals("https://bucket.s3.example.com/clip.mp4?X-Amz-Algorithm=***"
                        + "&X-Amz-Credential=***&X-Amz-Signature=***&response-content-type=***",
                log("https://bucket.s3.example.com/clip.mp4?X-Amz-Algorithm=AWS4"
                        + "&X-Amz-Credential=AKIA%2F1&X-Amz-Signature=abc"
                        + "&response-content-type=video%2Fmp4"));
        assertEquals("https://store.example/f?***",
                log("https://store.example/f?opaque-token-without-name"));
    }

    @Test
    public void onTheServer_tokensAndSignaturesMasked_restAsItIs() {
        assertEquals(SERVER + "/api/v4/projects?private_token=***&page=2",
                log(SERVER + "/api/v4/projects?private_token=glpat-x&page=2"));
        // A signed link's parts on the server too
        assertEquals("https://gitlab.example.com/api/v4/x?Signature=***&Expires=***"
                        + "&Key-Pair-Id=***&ref=main",
                log(SERVER + "/api/v4/x?Signature=s&Expires=1&Key-Pair-Id=k&ref=main"));
    }

    @Test
    public void serverUnderAPath_aStoreOnItsHostCountsAsElsewhere() {
        String server = "https://example.org/gitlab";
        DebugLoggingInterceptor.AccountServer onServer = u -> TokenScope.isOnServer(u, server);
        assertEquals("https://example.org/minio/b/f.mp4?X-Amz-Date=***&part=***",
                DebugLoggingInterceptor.sanitizeUrl(
                        HttpUrl.get("https://example.org/minio/b/f.mp4?X-Amz-Date=1&part=2"),
                        onServer));
        assertEquals("https://example.org/gitlab/api/v4/x?page=2",
                DebugLoggingInterceptor.sanitizeUrl(
                        HttpUrl.get("https://example.org/gitlab/api/v4/x?page=2"), onServer));
    }

    @Test
    public void noQuery_asItIs() {
        assertEquals(SERVER + "/api/v4/user", log(SERVER + "/api/v4/user"));
    }

    @Test
    public void secrets_signedLinksOfTheUsualStores() {
        for (String name : new String[] { "X-Amz-Signature", "x-goog-signature",
                "X-Goog-Credential", "Signature", "Expires", "Policy", "Key-Pair-Id", "sig",
                "se", "sp", "private_token", "access_token", "token" }) {
            assertTrue(name, DebugLoggingInterceptor.isSecret(name));
        }
        assertFalse(DebugLoggingInterceptor.isSecret("page"));
        assertFalse(DebugLoggingInterceptor.isSecret("ref"));
    }

    // ── Who said "too many requests" (#378) ─────────────────────────────────

    private static okhttp3.Response tooMany(okhttp3.Headers headers, String body) {
        return new okhttp3.Response.Builder()
                .request(new okhttp3.Request.Builder().url(SERVER + "/uploads/a.png").build())
                .protocol(okhttp3.Protocol.HTTP_1_1).code(429).message("Too Many Requests")
                .headers(headers)
                .body(okhttp3.ResponseBody.create(body,
                        okhttp3.MediaType.get("text/html; charset=utf-8")))
                .build();
    }

    @Test
    public void tooManyRequests_itsLayersHeaders_andItsPageStart_pathsMasked() {
        StringBuilder page = new StringBuilder("<!DOCTYPE html>\n<html>  <head><title>"
                + "Too many requests</title></head><body><a href=\"/group/project/-/x\">"
                + " see group/project/wiki</a>");
        while (page.length() < 1000) page.append("padding ");
        String details = DebugLoggingInterceptor.tooManyRequestsDetails(tooMany(
                new okhttp3.Headers.Builder()
                        .add("Server", "cloudflare").add("CF-RAY", "8f1a2b3c4d5e6f70-AMS")
                        .add("Via", "1.1 varnish").add("Content-Type", "text/html")
                        .add("RateLimit-Name", "throttle_unauthenticated_web")
                        .add("RateLimit-Remaining", "0").add("Retry-After", "60")
                        .add("Set-Cookie", "secret=1").build(),
                page.toString()));
        assertTrue(details, details.startsWith("Server: cloudflare, CF-RAY: 8f1a2b3c4d5e6f70-AMS,"
                + " Via: 1.1 varnish, Content-Type: text/html,"
                + " RateLimit-Name: throttle_unauthenticated_web, RateLimit-Remaining: 0,"
                + " Retry-After: 60; body: <!DOCTYPE html> <html> <head><title>Too many"));
        // Neither other headers nor paths, nor more than the page's start
        assertFalse(details, details.contains("secret"));
        assertFalse(details, details.contains("group/project"));
        assertTrue(details, details.contains("<path>"));
        assertTrue(details, details.length() < 500);
    }

    @Test
    public void tooManyRequests_noneOfThoseHeaders_saysSo() {
        String details = DebugLoggingInterceptor.tooManyRequestsDetails(
                tooMany(new okhttp3.Headers.Builder().build(), ""));
        assertEquals("no such headers", details);
    }

    // ── Where an answer came from (#378) ──────────────────────────────────────

    private static okhttp3.Response.Builder answer(int code) {
        return new okhttp3.Response.Builder()
                .request(new okhttp3.Request.Builder().url(SERVER + "/uploads/a.png").build())
                .protocol(okhttp3.Protocol.HTTP_1_1).code(code).message("");
    }

    @Test
    public void sentKeptOrNotModified_toldApart() {
        // Sent by the server
        assertEquals("", DebugLoggingInterceptor.storeNote(
                answer(200).networkResponse(answer(200).build()).build()));
        // Asked, "not modified": the copy on the phone shown
        assertEquals(" (not modified)", DebugLoggingInterceptor.storeNote(
                answer(200).networkResponse(answer(304).build())
                        .cacheResponse(answer(200).build()).build()));
        // Shown from the phone without asking
        assertEquals(" (kept)", DebugLoggingInterceptor.storeNote(
                answer(200).cacheResponse(answer(200).build()).build()));
        // Neither (an answer the app made itself)
        assertEquals("", DebugLoggingInterceptor.storeNote(answer(504).build()));
    }

    /**
     * The GraphQL errors check the interceptor runs on a 200 answer (#389): it reads the answer
     * again only for GitLab's "errors" key, never for a commit message saying "error".
     */
    @Test
    public void errorsCheck_onTheErrorsKeyOnly() {
        String refused = "{\"errors\":[{\"message\":\"Too many requests\"}]}";
        assertTrue(GraphQLErrors.mayHaveErrors(refused));
        assertEquals("Too many requests", GraphQLErrors.errors(refused));
        // In a mutation's payload, with spaces as some servers send it
        String payload = "{\"data\": {\"awardEmojiAdd\": {\"errors\" : [\"Not allowed\"]}}}";
        assertTrue(GraphQLErrors.mayHaveErrors(payload));
        assertEquals("Not allowed", GraphQLErrors.errors(payload));
        // Commit messages and titles mentioning errors: not read again
        String commits = "{\"data\":{\"project\":{\"repository\":{\"commits\":{\"nodes\":["
                + "{\"title\":\"fix: error handling\",\"message\":\"Handle \\\"errors\\\" and"
                + " error_count\"}]}}}}}";
        assertFalse(GraphQLErrors.mayHaveErrors(commits));
        assertNull(GraphQLErrors.errors(commits));
        assertFalse(GraphQLErrors.mayHaveErrors(null));
    }
}
