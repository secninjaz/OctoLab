package com.gl4a.utils;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Content is only signed in on the server of the account it's shown for, on every hop; on any
 * other server, another of the user's accounts' too, it loads without sign-in; a request
 * naming no account gets no token (#378). Each request goes through the image client's steps:
 * a screen's client names its account ({@link ViewingAccount#naming}), the account named
 * ({@link ViewingAccount#of}, as ServiceFactory.imageAccountFor), its token granted to that
 * account's server only, then {@link TokenScope#forHop}. Plain JUnit.
 */
public class ViewingAccountTest {
    private static final String SERVER_A = "https://gitlab.example.com";
    private static final String SERVER_B = "https://git.example.org";
    private static final Map<String, String> SERVERS = new HashMap<>();
    private static final Map<String, String> TOKENS = new HashMap<>();

    static {
        SERVERS.put("a", SERVER_A);
        SERVERS.put("b", SERVER_B);
        TOKENS.put("a", "glpat-a");
        TOKENS.put("b", "glpat-b");
    }

    /** The image client's sign-in step: as the account named, granted to its server. */
    private static Request signedIn(Request request) {
        String login = ViewingAccount.of(request);
        if (login == null) return request;
        return TokenScope.grant(request.newBuilder(), SERVERS.get(login), "PRIVATE-TOKEN",
                TOKENS.get(login)).build();
    }

    /** The headers as the request leaves on its first hop. */
    private static Request firstHop(Request request) {
        return TokenScope.forHop(signedIn(request));
    }

    /** A request of a screen of account "a" (its image client names it). */
    private static Request asA(String url) {
        return ViewingAccount.as(new Request.Builder(), "a").url(url).build();
    }

    @Test
    public void pictureOnAnotherAccountsServer_viewedAsA_noToken() {
        // A picture in an issue viewed as account a, kept on account b's server
        Request hop = firstHop(asA(SERVER_B + "/uploads/-/system/user/avatar/7/avatar.png"));
        assertNull(hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
        // Also an attachment there
        hop = firstHop(asA(SERVER_B + "/-/project/3/uploads/0123456789abcdef/clip.gif"));
        assertNull(hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
    }

    @Test
    public void anotherProjectOnTheViewingAccountsServer_staysSignedIn() {
        Request hop = firstHop(asA(SERVER_A + "/-/project/999/uploads/0123456789abcdef/s.png"));
        assertEquals("glpat-a", hop.header("PRIVATE-TOKEN"));
    }

    @Test
    public void thirdPartySite_noToken() {
        Request hop = firstHop(asA("https://www.gravatar.com/avatar/abc?s=96&d=404"));
        assertNull(hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
    }

    @Test
    public void namedAccount_itsOwnTokenOnItsOwnServerOnly() {
        // A drawer row or notification of account b
        Request onB = firstHop(ViewingAccount.as(new Request.Builder(), "b")
                .url(SERVER_B + "/uploads/-/system/user/avatar/7/avatar.png").build());
        assertEquals("glpat-b", onB.header("PRIVATE-TOKEN"));
        Request onA = firstHop(ViewingAccount.as(new Request.Builder(), "b")
                .url(SERVER_A + "/uploads/-/system/user/avatar/1/avatar.png").build());
        assertNull(onA.header("PRIVATE-TOKEN"));
        assertNull(onA.header("Authorization"));
    }

    @Test
    public void noAccountNamed_noToken_neverByHostNorTheActiveOne() {
        Request request = new Request.Builder().url(SERVER_A + "/x.png").build();
        assertNull(ViewingAccount.of(request));
        Request hop = firstHop(request);
        assertNull(hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
        assertNull(ViewingAccount.of(ViewingAccount.as(new Request.Builder(), null)
                .url(SERVER_A + "/x.png").build()));
    }

    @Test
    public void redirectFromTheViewingServerToAnotherAccountsServer_noToken() {
        Request granted = signedIn(asA(SERVER_A + "/-/project/1/uploads/0123456789abcdef/a.png"));
        Request redirected = granted.newBuilder()
                .url(HttpUrl.get(SERVER_B + "/uploads/a.png")).build();
        Request hop = TokenScope.forHop(redirected);
        assertNull(hop.header("PRIVATE-TOKEN"));
        assertNull(hop.header("Authorization"));
    }

    @Test
    public void aScreensClient_namesItsAccount_andAnExplicitOneWins() throws IOException {
        // A screen's image client made once with account a (ServiceFactory.getImageHttpClient)
        List<Request> sent = new ArrayList<>();
        Interceptor rebuild = chain -> chain.proceed(chain.request().newBuilder()
                .header("Accept", "image/*").build());
        Interceptor signIn = chain -> chain.proceed(signedIn(chain.request()));
        Interceptor network = chain -> {
            Request hop = TokenScope.forHop(chain.request());
            sent.add(hop);
            return new Response.Builder().request(hop).protocol(Protocol.HTTP_1_1).code(200)
                    .message("OK").body(ResponseBody.create("", (okhttp3.MediaType) null))
                    .build();
        };
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(ViewingAccount.naming("a")).addInterceptor(rebuild)
                .addInterceptor(signIn).addInterceptor(network).build();
        client.newCall(new Request.Builder().url(SERVER_A + "/-/project/1/uploads/0123456789/a.png")
                .build()).execute().close();
        client.newCall(new Request.Builder().url(SERVER_B + "/uploads/b.png").build())
                .execute().close();
        client.newCall(ViewingAccount.as(new Request.Builder(), "b")
                .url(SERVER_B + "/uploads/b.png").build()).execute().close();
        assertEquals("glpat-a", sent.get(0).header("PRIVATE-TOKEN"));
        assertNull(sent.get(1).header("PRIVATE-TOKEN"));
        assertEquals("glpat-b", sent.get(2).header("PRIVATE-TOKEN"));
    }
}
