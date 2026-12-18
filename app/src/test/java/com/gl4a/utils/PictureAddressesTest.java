package com.gl4a.utils;

import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Connection;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pictures and attachments asked for at their API address, which takes the token (#378).
 * Addresses as GitLab 19.6.2-ee answered them on 11 Dec 2026. Plain JUnit.
 */
public class PictureAddressesTest {
    private static final String SERVER = "https://gitlab.example.com";
    private static final String API = SERVER + "/api/v4/projects/";

    @Before
    public void setUp() {
        ServerCapabilities.useMemoryStore();
    }

    @Test
    public void projectLogo__projectAvatarApi_byTheIdInItsAddress() {
        assertEquals(API + "290/avatar?v=1797020303&s=96", PictureAddresses.toApi(
                SERVER + "/uploads/-/system/project/avatar/290/octolab-mark.png?v=1797020303&s=96",
                SERVER));
    }

    @Test
    public void userPicture__asItIs_thereIsNoApiAddress() {
        String user = SERVER + "/uploads/-/system/user/avatar/5/avatar.png?s=96";
        assertEquals(user, PictureAddresses.toApi(user, SERVER));
    }

    @Test
    public void groupLogo__groupAvatarApi() {
        assertEquals(SERVER + "/api/v4/groups/5/avatar?v=1781274492", PictureAddresses.toApi(
                SERVER + "/uploads/-/system/group/avatar/5/signal.png?v=1781274492", SERVER));
    }

    @Test
    public void groupAttachment__byIdOrPath() {
        String secret = "0123456789abcdef0123456789abcdef";
        assertEquals(SERVER + "/api/v4/groups/5/uploads/" + secret + "/x.png",
                PictureAddresses.toApi(SERVER + "/-/group/5/uploads/" + secret + "/x.png",
                        SERVER));
        assertEquals(SERVER + "/api/v4/groups/group%2Fsubgroup/uploads/" + secret + "/x.png",
                PictureAddresses.toApi(SERVER + "/groups/group/subgroup/-/uploads/" + secret
                        + "/x.png", SERVER));
    }

    @Test
    public void attachment__byProjectId() {
        assertEquals(API + "290/uploads/393f155907e52b09638edf0fae22a4f0/Screenshot.png",
                PictureAddresses.toApi(SERVER
                        + "/-/project/290/uploads/393f155907e52b09638edf0fae22a4f0/Screenshot.png",
                        SERVER));
    }

    @Test
    public void attachment__byProjectPath_nestedGroupsToo() {
        assertEquals(API + "testg%2Foctolab/uploads/393f155907e52b09638edf0fae22a4f0/a%20b.png",
                PictureAddresses.toApi(SERVER
                        + "/testg/octolab/uploads/393f155907e52b09638edf0fae22a4f0/a%20b.png",
                        SERVER));
        assertEquals(API + "group%2Fsubgroup%2Fteam%2Fproject/uploads/0123456789abcdef0123456789abcdef/x.png",
                PictureAddresses.toApi(SERVER + "/group/subgroup/team/project/uploads/"
                        + "0123456789abcdef0123456789abcdef/x.png", SERVER));
    }

    @Test
    public void rawFile__splitAtTheFirstDash_nestedGroupsToo() {
        assertEquals(API + "group%2Fsubgroup%2Fteam%2Fproject/repository/files/docs%2Fimg%2Flogo.png"
                        + "/raw?ref=main&lfs=true",
                PictureAddresses.toApi(SERVER
                        + "/group/subgroup/team/project/-/raw/main/docs/img/logo.png?inline=false",
                        SERVER));
        assertEquals(API + "testg%2Foctolab/repository/files/README.md/raw?ref=HEAD&lfs=true",
                PictureAddresses.toApi(SERVER + "/testg/octolab/-/raw/HEAD/README.md", SERVER));
        // The branch encoded as a query value
        assertEquals(API + "testg%2Foctolab/repository/files/a.png/raw?ref=v1%2B2&lfs=true",
                PictureAddresses.toApi(SERVER + "/testg/octolab/-/raw/v1+2/a.png", SERVER));
    }

    @Test
    public void notAPicture_orAnotherServer__asItIs() {
        for (String url : new String[] {
                SERVER + "/testg/octolab/-/issues/1",
                SERVER + "/testg/octolab/-/blob/main/README.md",
                SERVER + "/groups/testg/-/milestones/1",
                SERVER + "/uploads/-/system/note/attachment/1/x.png",
                SERVER + "/api/v4/projects/290/uploads/0123456789abcdef0123456789abcdef/x.png",
                SERVER + "/api/v4/projects/290/avatar",
                "https://gitlab.com/uploads/-/system/project/avatar/1/x.png",
                "https://gitlab.com/-/project/1/uploads/0123456789abcdef0123456789abcdef/x.png",
                "https://www.gravatar.com/avatar/abc?s=80&d=404",
        }) {
            assertEquals(url, PictureAddresses.toApi(url, SERVER));
        }
        String url = SERVER + "/uploads/-/system/project/avatar/290/x.png";
        assertEquals(url, PictureAddresses.toApi(url, null));
    }

    @Test
    public void serverUnderAPath__apiUnderItToo() {
        String server = "https://example.org/gitlab";
        assertEquals(server + "/api/v4/projects/7/avatar", PictureAddresses.toApi(
                server + "/uploads/-/system/project/avatar/7/x.png", server));
        String outside = "https://example.org/uploads/-/system/project/avatar/7/x.png";
        assertEquals(outside, PictureAddresses.toApi(outside, server));
    }

    @Test
    public void rememberedWithoutTheApi__webAddress() {
        String logo = SERVER + "/uploads/-/system/project/avatar/290/x.png";
        String upload = SERVER + "/-/project/290/uploads/0123456789abcdef0123456789abcdef/x.png";
        ServerCapabilities.putBoolean(SERVER, PictureAddresses.AVATAR_CAPABILITY, false);
        assertEquals(logo, PictureAddresses.toApi(logo, SERVER));
        assertTrue(PictureAddresses.toApi(upload, SERVER).startsWith(API));
        ServerCapabilities.putBoolean(SERVER, PictureAddresses.UPLOADS_CAPABILITY, false);
        assertEquals(upload, PictureAddresses.toApi(upload, SERVER));
        // Another server isn't affected
        assertEquals("https://gitlab.com/api/v4/projects/1/avatar", PictureAddresses.toApi(
                "https://gitlab.com/uploads/-/system/project/avatar/1/x.png", "https://gitlab.com"));
    }

    @Test
    public void missingRoute__onlyGitLabsNoSuchAddressAnswer() {
        assertTrue(PictureAddresses.isMissingRoute(404, "{\"error\":\"404 Not Found\"}"));
        // A project without a logo, a project not found, a missing file: the API is there
        assertFalse(PictureAddresses.isMissingRoute(404, "{\"message\":\"404 Avatar Not Found\"}"));
        assertFalse(PictureAddresses.isMissingRoute(404, "{\"message\":\"404 Project Not Found\"}"));
        assertFalse(PictureAddresses.isMissingRoute(404, "{\"message\":\"404 Not Found\"}"));
        assertFalse(PictureAddresses.isMissingRoute(404, ""));
        assertFalse(PictureAddresses.isMissingRoute(401, "{\"error\":\"404 Not Found\"}"));
    }

    @Test
    public void interceptor__oneRequest_atTheApiAddress() throws IOException {
        FakeChain chain = new FakeChain(SERVER + "/uploads/-/system/project/avatar/290/x.png",
                200, "png");
        Response response = PictureAddresses.interceptor(r -> SERVER).intercept(chain);
        assertEquals(200, response.code());
        assertEquals(1, chain.sent.size());
        assertEquals(API + "290/avatar", chain.sent.get(0).url().toString());
    }

    @Test
    public void interceptor__oldServer_webAddressOnce_thenRemembered() throws IOException {
        String logo = SERVER + "/uploads/-/system/project/avatar/290/x.png";
        FakeChain chain = new FakeChain(logo, 404, "{\"error\":\"404 Not Found\"}");
        PictureAddresses.interceptor(r -> SERVER).intercept(chain);
        assertEquals(2, chain.sent.size());
        assertEquals(API + "290/avatar", chain.sent.get(0).url().toString());
        assertEquals(logo, chain.sent.get(1).url().toString());
        // Next time: straight to the web address, one request
        FakeChain next = new FakeChain(logo, 200, "png");
        PictureAddresses.interceptor(r -> SERVER).intercept(next);
        assertEquals(1, next.sent.size());
        assertEquals(logo, next.sent.get(0).url().toString());
    }

    @Test
    public void interceptor__noLogo_notRemembered() throws IOException {
        String logo = SERVER + "/uploads/-/system/project/avatar/290/x.png";
        FakeChain chain = new FakeChain(logo, 404, "{\"message\":\"404 Avatar Not Found\"}");
        PictureAddresses.interceptor(r -> SERVER).intercept(chain);
        assertEquals(1, chain.sent.size());
        assertTrue(ServerCapabilities.getBoolean(SERVER, PictureAddresses.AVATAR_CAPABILITY,
                true));
    }

    @Test
    public void interceptor__noAccountForTheServer_asItIs() throws IOException {
        String logo = "https://other.example/uploads/-/system/project/avatar/1/x.png";
        FakeChain chain = new FakeChain(logo, 200, "png");
        PictureAddresses.interceptor(r -> null).intercept(chain);
        assertEquals(logo, chain.sent.get(0).url().toString());
    }

    @Test
    public void interceptor__attachmentRefusedByTheApi_webAddressOnce_notRemembered()
            throws IOException {
        String upload = SERVER + "/-/project/290/uploads/0123456789abcdef0123456789abcdef/x.png";
        for (int code : new int[] { 401, 403, 404 }) {
            FakeChain chain = new FakeChain(upload, code, "{\"message\":\"" + code + " Forbidden\"}");
            PictureAddresses.interceptor(r -> SERVER).intercept(chain);
            assertEquals(2, chain.sent.size());
            assertEquals(upload, chain.sent.get(1).url().toString());
        }
        assertTrue(ServerCapabilities.getBoolean(SERVER, PictureAddresses.UPLOADS_CAPABILITY,
                true));
    }

    @Test
    public void interceptor__logoRefusedByTheApi_noWebRequest() throws IOException {
        // The web address never takes the token: asking it would only add a request
        FakeChain chain = new FakeChain(SERVER + "/uploads/-/system/project/avatar/290/x.png",
                403, "{\"message\":\"403 Forbidden\"}");
        PictureAddresses.interceptor(r -> SERVER).intercept(chain);
        assertEquals(1, chain.sent.size());
    }

    @Test
    public void interceptor__rememberedWithout_webFails_apiAskedOnce_forgottenIfItAnswers()
            throws IOException {
        String upload = SERVER + "/-/project/7/uploads/0123456789abcdef0123456789abcdef/x.png";
        ServerCapabilities.putBoolean(SERVER, PictureAddresses.UPLOADS_CAPABILITY, false);
        FakeChain chain = new FakeChain(upload, 200, "png") {
            @Override
            public Response proceed(Request request) {
                sent.add(request);
                // The web address refuses, the upgraded server's API answers
                return answer(request, request.url().encodedPath().startsWith("/api/")
                        ? 200 : 401, "");
            }
        };
        Response response = PictureAddresses.interceptor(r -> SERVER).intercept(chain);
        assertEquals(200, response.code());
        assertEquals(2, chain.sent.size());
        assertTrue(ServerCapabilities.getBoolean(SERVER, PictureAddresses.UPLOADS_CAPABILITY,
                true));
    }

    @Test
    public void interceptor__rememberedWithout_apiFailsToo_webAskedAgain_stillRemembered()
            throws IOException {
        String upload = SERVER + "/-/project/8/uploads/0123456789abcdef0123456789abcdef/x.png";
        ServerCapabilities.putBoolean("https://old.example", PictureAddresses.UPLOADS_CAPABILITY,
                false);
        String old = upload.replace(SERVER, "https://old.example");
        FakeChain chain = new FakeChain(old, 401, "");
        Response response = PictureAddresses.interceptor(r -> "https://old.example")
                .intercept(chain);
        assertEquals(401, response.code());
        // web, API, web again
        assertEquals(3, chain.sent.size());
        assertEquals(old, chain.sent.get(2).url().toString());
        assertFalse(ServerCapabilities.getBoolean("https://old.example",
                PictureAddresses.UPLOADS_CAPABILITY, true));
    }

    @Test
    public void keepVersionedLogo__aWeek_onlyForVersionedLogos() {
        Response logo = PictureAddresses.keepVersionedLogo(FakeChain.answer(
                new Request.Builder().url(API + "290/avatar?v=1797020303&s=96").build(),
                200, "png"));
        assertEquals(PictureAddresses.LOGO_CACHE_CONTROL, logo.header("Cache-Control"));
        Response notModified = PictureAddresses.keepVersionedLogo(FakeChain.answer(
                new Request.Builder().url(SERVER + "/api/v4/groups/5/avatar?v=1").build(),
                304, ""));
        assertEquals(PictureAddresses.LOGO_CACHE_CONTROL, notModified.header("Cache-Control"));
        for (String url : new String[] { API + "290/avatar", API + "290/uploads/a/b.png?v=1" }) {
            Response other = PictureAddresses.keepVersionedLogo(FakeChain.answer(
                    new Request.Builder().url(url).build(), 200, ""));
            assertEquals("no-cache", other.header("Cache-Control"));
        }
        Response refused = PictureAddresses.keepVersionedLogo(FakeChain.answer(
                new Request.Builder().url(API + "290/avatar?v=1").build(), 404, ""));
        assertEquals("no-cache", refused.header("Cache-Control"));
    }

    /** Answers every request with the same code and body, keeping what was sent. */
    private static class FakeChain implements Interceptor.Chain {
        final List<Request> sent = new ArrayList<>();
        private final Request mRequest;
        private final int mCode;
        private final String mBody;

        FakeChain(String url, int code, String body) {
            mRequest = new Request.Builder().url(url).build();
            mCode = code;
            mBody = body;
        }

        @Override
        public Request request() {
            return mRequest;
        }

        @Override
        public Response proceed(Request request) {
            sent.add(request);
            return answer(request, mCode, mBody);
        }

        /** GitLab's answer as its API gives it: "no-cache". */
        static Response answer(Request request, int code, String body) {
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(code).message("")
                    .header("Cache-Control", "no-cache")
                    .body(ResponseBody.create(body, MediaType.get("application/json")))
                    .build();
        }

        @Override
        public Connection connection() {
            return null;
        }

        @Override
        public Call call() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int connectTimeoutMillis() {
            return 0;
        }

        @Override
        public Interceptor.Chain withConnectTimeout(int timeout, TimeUnit unit) {
            return this;
        }

        @Override
        public int readTimeoutMillis() {
            return 0;
        }

        @Override
        public Interceptor.Chain withReadTimeout(int timeout, TimeUnit unit) {
            return this;
        }

        @Override
        public int writeTimeoutMillis() {
            return 0;
        }

        @Override
        public Interceptor.Chain withWriteTimeout(int timeout, TimeUnit unit) {
            return this;
        }
    }
}
