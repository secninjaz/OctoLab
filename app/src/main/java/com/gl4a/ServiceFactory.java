package com.gl4a;

import android.content.Context;

import com.gl4a.gitlab.core.GitLabPaginationInterceptor;
import com.squareup.moshi.Moshi;
import com.squareup.moshi.adapters.Rfc3339DateJsonAdapter;

import java.io.File;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.Cache;
import okhttp3.CacheControl;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.adapter.rxjava2.RxJava2CallAdapterFactory;
import retrofit2.converter.moshi.MoshiConverterFactory;

public class ServiceFactory {
    private static final int DEFAULT_PER_PAGE = 30;
    private static final int MAX_PER_PAGE = 100;

    private static final Moshi MOSHI = new Moshi.Builder()
            .add(Date.class, new Rfc3339DateJsonAdapter().nullSafe())
            // Treat JSON null for any primitive boolean field as false.
            // GitLab EE omits boolean fields that are null/not-applicable
            // (e.g. force_remove_source_branch, is_admin, bot, resolved).
            // Without this adapter Moshi throws JsonDataException on those fields.
            .add(boolean.class, new com.squareup.moshi.JsonAdapter<Boolean>() {
                @androidx.annotation.NonNull @Override
                public Boolean fromJson(@androidx.annotation.NonNull com.squareup.moshi.JsonReader reader)
                        throws java.io.IOException {
                    if (reader.peek() == com.squareup.moshi.JsonReader.Token.NULL) {
                        reader.nextNull();
                        return false;
                    }
                    return reader.nextBoolean();
                }
                @Override
                public void toJson(@androidx.annotation.NonNull com.squareup.moshi.JsonWriter writer,
                        Boolean value) throws java.io.IOException {
                    writer.value(value != null && value);
                }
            })
            // Treat JSON null for any primitive int field as 0.
            // GitLab EE omits int fields that are null (e.g. push_data.ref_count).
            // Without this adapter Moshi throws JsonDataException on those fields.
            .add(int.class, new com.squareup.moshi.JsonAdapter<Integer>() {
                @androidx.annotation.NonNull @Override
                public Integer fromJson(@androidx.annotation.NonNull com.squareup.moshi.JsonReader reader)
                        throws java.io.IOException {
                    if (reader.peek() == com.squareup.moshi.JsonReader.Token.NULL) {
                        reader.nextNull();
                        return 0;
                    }
                    return reader.nextInt();
                }
                @Override
                public void toJson(@androidx.annotation.NonNull com.squareup.moshi.JsonWriter writer,
                        Integer value) throws java.io.IOException {
                    writer.value(value != null ? value : 0);
                }
            })
            // Treat JSON null for any primitive long field as 0 (e.g. noteable_id in activity events)
            .add(long.class, new com.squareup.moshi.JsonAdapter<Long>() {
                @androidx.annotation.NonNull @Override
                public Long fromJson(@androidx.annotation.NonNull com.squareup.moshi.JsonReader reader)
                        throws java.io.IOException {
                    if (reader.peek() == com.squareup.moshi.JsonReader.Token.NULL) {
                        reader.nextNull();
                        return 0L;
                    }
                    return reader.nextLong();
                }
                @Override
                public void toJson(@androidx.annotation.NonNull com.squareup.moshi.JsonWriter writer,
                        Long value) throws java.io.IOException {
                    writer.value(value != null ? value : 0L);
                }
            })
            // Parse GitLabLabel lists that may be either string arrays (Todos API, no
            // with_labels_details) or object arrays (issue endpoints with with_labels_details=true).
            .add(
                com.squareup.moshi.Types.newParameterizedType(java.util.List.class,
                        com.gl4a.gitlab.model.GitLabLabel.class),
                new com.squareup.moshi.JsonAdapter<java.util.List<com.gl4a.gitlab.model.GitLabLabel>>() {
                    @androidx.annotation.NonNull @Override
                    public java.util.List<com.gl4a.gitlab.model.GitLabLabel> fromJson(
                            @androidx.annotation.NonNull com.squareup.moshi.JsonReader reader)
                            throws java.io.IOException {
                        java.util.List<com.gl4a.gitlab.model.GitLabLabel> result = new java.util.ArrayList<>();
                        reader.beginArray();
                        while (reader.hasNext()) {
                            com.squareup.moshi.JsonReader.Token token = reader.peek();
                            if (token == com.squareup.moshi.JsonReader.Token.STRING) {
                                com.gl4a.gitlab.model.GitLabLabel label =
                                        new com.gl4a.gitlab.model.GitLabLabel();
                                label.name = reader.nextString();
                                result.add(label);
                            } else if (token == com.squareup.moshi.JsonReader.Token.BEGIN_OBJECT) {
                                reader.beginObject();
                                com.gl4a.gitlab.model.GitLabLabel label =
                                        new com.gl4a.gitlab.model.GitLabLabel();
                                while (reader.hasNext()) {
                                    String key = reader.nextName();
                                    switch (key) {
                                        case "name": label.name = reader.nextString(); break;
                                        case "color": label.color = reader.nextString(); break;
                                        case "text_color": label.textColor = reader.nextString(); break;
                                        default: reader.skipValue(); break;
                                    }
                                }
                                reader.endObject();
                                result.add(label);
                            } else {
                                reader.skipValue();
                            }
                        }
                        reader.endArray();
                        return result;
                    }
                    @Override
                    public void toJson(
                            @androidx.annotation.NonNull com.squareup.moshi.JsonWriter writer,
                            java.util.List<com.gl4a.gitlab.model.GitLabLabel> value)
                            throws java.io.IOException {
                        writer.beginArray();
                        if (value != null) {
                            for (com.gl4a.gitlab.model.GitLabLabel l : value) {
                                writer.value(l.name);
                            }
                        }
                        writer.endArray();
                    }
                })
            // A to-do's target is an issue/MR, except for commit to-dos (mentions in commit
            // comments), where it is a commit whose id is the SHA string. Parsing that as
            // GitLabIssue failed the whole to-do list (#166), so split commit targets out.
            .add(new com.squareup.moshi.JsonAdapter.Factory() {
              @Override
              public com.squareup.moshi.JsonAdapter<?> create(java.lang.reflect.Type type,
                      java.util.Set<? extends java.lang.annotation.Annotation> annotations,
                      Moshi moshi) {
                if (type != com.gl4a.gitlab.model.GitLabTodo.class) return null;
                final com.squareup.moshi.JsonAdapter<com.gl4a.gitlab.model.GitLabTodo> delegate =
                        moshi.nextAdapter(this, type, annotations);
                return new com.squareup.moshi.JsonAdapter<com.gl4a.gitlab.model.GitLabTodo>() {
                    @Override
                    public com.gl4a.gitlab.model.GitLabTodo fromJson(
                            @androidx.annotation.NonNull com.squareup.moshi.JsonReader reader)
                            throws java.io.IOException {
                        Object value = reader.readJsonValue();
                        if (!(value instanceof java.util.Map)) return delegate.fromJsonValue(value);
                        @SuppressWarnings("unchecked")
                        java.util.Map<String, Object> json = (java.util.Map<String, Object>) value;
                        Object commit = null;
                        if (com.gl4a.gitlab.model.GitLabTodo.TYPE_COMMIT.equals(
                                json.get("target_type"))) {
                            commit = json.remove("target");
                        }
                        com.gl4a.gitlab.model.GitLabTodo todo = delegate.fromJsonValue(json);
                        if (todo != null && commit instanceof java.util.Map) {
                            java.util.Map<?, ?> c = (java.util.Map<?, ?>) commit;
                            todo.commitSha = c.get("id") instanceof String
                                    ? (String) c.get("id") : null;
                            todo.commitTitle = c.get("title") instanceof String
                                    ? (String) c.get("title") : null;
                        }
                        return todo;
                    }
                    @Override
                    public void toJson(
                            @androidx.annotation.NonNull com.squareup.moshi.JsonWriter writer,
                            com.gl4a.gitlab.model.GitLabTodo value) throws java.io.IOException {
                        delegate.toJson(writer, value);
                    }
                };
              }
            })
            .build();

    private static final HttpLoggingInterceptor LOGGING_INTERCEPTOR =
            new HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC);

    private static final Interceptor CACHE_MAX_AGE_INTERCEPTOR = chain -> {
        Response response = chain.proceed(chain.request());
        CacheControl origCacheControl = CacheControl.parse(response.headers());
        if (origCacheControl.maxAgeSeconds() <= 2) return response;
        CacheControl.Builder nb = new CacheControl.Builder().maxAge(2, TimeUnit.SECONDS);
        if (origCacheControl.noCache()) nb.noCache();
        if (origCacheControl.noStore()) nb.noStore();
        return response.newBuilder()
                .header("Cache-Control", nb.build().toString()).build();
    };

    private static final Interceptor CACHE_BYPASS_INTERCEPTOR = chain ->
            chain.proceed(chain.request().newBuilder()
                    .addHeader("Cache-Control", "no-cache").build());

    private static OkHttpClient sApiHttpClient;
    private static OkHttpClient sImageHttpClient;
    private static OkHttpClient sPictureHttpClient;
    /** The image client's store of pictures and files kept on the phone (#378). */
    static final long IMAGE_CACHE_BYTES = 100L * 1024 * 1024;
    private static final HashMap<String, Object> sCache = new HashMap<>();

    /**
     * A service made as {@code login}'s, on its server, whatever is active (#378): for work
     * that keeps its screen's account, such as formatting a comment or a Markdown preview.
     */
    public static <S> S getAs(Class<S> serviceClass, boolean bypassCache,
            @androidx.annotation.Nullable String login) {
        Object[] service = new Object[1];
        com.gl4a.utils.AccountScope.run(login,
                () -> service[0] = get(serviceClass, bypassCache));
        @SuppressWarnings("unchecked") S s = (S) service[0];
        return s;
    }

    public static <S> S get(Class<S> serviceClass, boolean bypassCache) {
        return get(serviceClass, bypassCache, null);
    }

    public static <S> S getForFullPagedLists(Class<S> serviceClass, boolean bypassCache) {
        return get(serviceClass, bypassCache, MAX_PER_PAGE);
    }

    public static synchronized <S> S get(Class<S> serviceClass, boolean bypassCache,
            Integer pageSize) {
        // Per account too: a service is bound to the account of the work it's made for, the
        // one that work began as (AccountScope), not whichever is active by then (#378)
        String login = com.gl4a.utils.AccountScope.current();
        String key = String.format(Locale.US, "%s-%d-%d-%s",
                serviceClass.getSimpleName(), bypassCache ? 1 : 0,
                pageSize != null ? pageSize : 0, login != null ? login : "");
        S service = (S) sCache.get(key);
        if (service == null) {
            service = createService(serviceClass, bypassCache, pageSize, login);
            sCache.put(key, service);
        }
        return service;
    }

    private static <S> S createService(Class<S> serviceClass, boolean bypassCache,
            Integer pageSize, String login) {
        int perPage = pageSize != null ? pageSize : DEFAULT_PER_PAGE;
        // The account, with its server, for every request of this service (#378). A screen's
        // work is made as its account (AccountScope, ScreenAccount), so its requests stay on its
        // server, also when sent after another account became active. They used to follow the
        // active account at sending: a screen of one server sent its project's path and ids to
        // another account's server. Its token goes with it, so a request made before a switch
        // no longer gets 401 (#260). Signed out (no account): the server last signed in to.
        final String server = login != null ? serverOf(login)
                : Gl4Application.get().getSignInInstanceUrl();
        final String createdForBase = server + "/api/v4/";
        OkHttpClient.Builder cb = sApiHttpClient.newBuilder()
                .addInterceptor(new GitLabPaginationInterceptor(perPage))
                .addNetworkInterceptor(CACHE_MAX_AGE_INTERCEPTOR)
                .addInterceptor(chain -> {
                    Request original = chain.request();
                    Request.Builder rb = original.newBuilder()
                            .method(original.method(), original.body());
                    if (com.gl4a.utils.AccountScope.isNone(login)) {
                        // A screen whose account is gone: nothing is sent for it (#378)
                        throw new java.io.IOException("The screen's account was removed");
                    }
                    return proceedAsAccount(chain, rb, login, server);
                });
        if (BuildConfig.DEBUG) cb.addInterceptor(LOGGING_INTERCEPTOR);
        cb.addInterceptor(new com.gl4a.utils.DebugLoggingInterceptor());
        if (bypassCache) cb.addInterceptor(CACHE_BYPASS_INTERCEPTOR);
        return new Retrofit.Builder()
                .baseUrl(createdForBase)
                .addCallAdapterFactory(RxJava2CallAdapterFactory.create())
                .addConverterFactory(MoshiConverterFactory.create(MOSHI))
                .client(cb.build())
                .build()
                .create(serviceClass);
    }

    /** Sniff token type from its format. glpat-/glgat-/gldt- prefixes = PAT, else assume OAuth2. */
    private static String inferTokenType(String token) {
        if (token == null) return Gl4Application.TOKEN_TYPE_PAT;
        if (token.startsWith("glpat-") || token.startsWith("glgat-")
                || token.startsWith("gldt-") || token.startsWith("glsoat-")) {
            return Gl4Application.TOKEN_TYPE_PAT;
        }
        // GitLab OAuth2 access tokens are 20 random alphanumeric characters (no prefix).
        // Legacy PATs (pre-14.0) have no prefix but are typically longer.
        if (token.length() == 20 && token.matches("[a-zA-Z0-9]+")) {
            return Gl4Application.TOKEN_TYPE_OAUTH;
        }
        // Default to PAT since that's what the token login screen is for.
        return Gl4Application.TOKEN_TYPE_PAT;
    }

    /**
     * Sends a request as {@code login}, its token renewed first if it's an OAuth one about to
     * run out, and once more after a renewal if GitLab rejected it as expired (#70). The token
     * only goes to {@code server}, the account's own (#378).
     */
    private static okhttp3.Response proceedAsAccount(okhttp3.Interceptor.Chain chain,
            Request.Builder rb, String login, String server) throws java.io.IOException {
        if (com.gl4a.utils.AccountScope.isNone(login)) {
            // A screen whose account is gone: nothing is sent for it (#378)
            throw new java.io.IOException("The screen's account was removed");
        }
        if (login == null) return chain.proceed(rb.build());
        String tok = com.gl4a.utils.AccountAuth.accessToken(login);
        String type = Gl4Application.get().getTokenTypeForLogin(login);
        // With its custom headers, where its token goes (#381)
        com.gl4a.utils.CustomHeaders custom = com.gl4a.utils.AccountAuth.customHeaders(login);
        com.gl4a.utils.AccountAuth.grant(rb, server, tok, type, custom);
        okhttp3.Response response = chain.proceed(rb.build());
        // Renewed only when the account's own server refused it, not another site (#378)
        if (response.code() == 401 && tok != null
                && com.gl4a.utils.TokenScope.isOnServer(response.request().url(), server)) {
            String renewed = com.gl4a.utils.AccountAuth.refreshAfterRejection(login, tok);
            if (renewed != null) {
                response.close();
                com.gl4a.utils.AccountAuth.grant(rb, server, renewed, type, custom);
                return chain.proceed(rb.build());
            }
        }
        return response;
    }

    /**
     * Creates an uncached Retrofit service for a specific account's base URL, sent as that
     * account. Used by NotificationsWorker to poll todos for each logged-in account
     * independently.
     */
    public static <S> S getForAccount(Class<S> serviceClass, String apiBaseUrl, String login) {
        OkHttpClient client = sApiHttpClient.newBuilder()
                // One limit for the whole request, finding the server's address included,
                // which the connect and read limits don't cover: a background check waited
                // without end on a network that went away (#325)
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .addInterceptor(chain -> proceedAsAccount(chain,
                        chain.request().newBuilder(), login, apiBaseUrl))
                // Background checks in the debug log too (#277)
                .addInterceptor(new com.gl4a.utils.DebugLoggingInterceptor())
                .build();
        return new Retrofit.Builder()
                .baseUrl(apiBaseUrl)
                .addCallAdapterFactory(RxJava2CallAdapterFactory.create())
                .addConverterFactory(MoshiConverterFactory.create(MOSHI))
                .client(client)
                .build()
                .create(serviceClass);
    }

    /**
     * Creates an uncached service against the instance's GraphQL endpoint, authenticated as the
     * current account. Used only where the REST API has no equivalent (see GitLabGraphQLService).
     */
    public static <S> S getGraphQL(Class<S> serviceClass) {
        // The account of the work it's made for, as for REST services (#378)
        String login = com.gl4a.utils.AccountScope.current();
        if (com.gl4a.utils.AccountScope.isNone(login)) {
            return getForAccount(serviceClass, Gl4Application.get().getInstanceUrl() + "/api/",
                    login);
        }
        String server = login != null ? serverOf(login) : Gl4Application.get().getInstanceUrl();
        return getForAccount(serviceClass, server + "/api/", login);
    }

    /**
     * An uncached service checking {@code token} at sign-in, on {@code server}, the one typed
     * for it, and only there (#378).
     */
    public static <S> S getForTokenCheck(Class<S> serviceClass, String server, String token) {
        // A proxy's refusal is told apart only here, the token check (#381)
        return getForToken(serviceClass, server + "/api/v4/", token, inferTokenType(token),
                true);
    }

    /**
     * An uncached service sending {@code token} of the given kind, for a token that isn't an
     * account's yet: asking who signed in with OAuth (#70).
     */
    public static <S> S getForToken(Class<S> serviceClass, String apiBaseUrl, String token,
            String tokenType) {
        // Asking who signed in with OAuth: its failures keep the generic message (#381)
        return getForToken(serviceClass, apiBaseUrl, token, tokenType, false);
    }

    private static <S> S getForToken(Class<S> serviceClass, String apiBaseUrl, String token,
            String tokenType, boolean tellProxyRefusals) {
        // The whole server signed in to, as for an account (#378)
        String server = com.gl4a.utils.TokenScope.serverOfApiBase(apiBaseUrl);
        // With the custom headers entered for this sign-in, if any (#381)
        com.gl4a.utils.CustomHeaders custom = Gl4Application.get().getSignInHeaders(server);
        OkHttpClient.Builder builder = sApiHttpClient.newBuilder()
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (tellProxyRefusals && !custom.isEmpty()) {
            // A proxy's refusal, not GitLab's, said as such (#381), only when this sign-in
            // sent custom headers: every other sign-in's messages stay as they were.
            // Outermost, so it sees the final answer after redirects, as logged below
            builder.addInterceptor(com.gl4a.utils.ProxyRefusal.SIGN_IN_CHECK);
        }
        OkHttpClient client = builder
                .addInterceptor(chain -> chain.proceed(com.gl4a.utils.AccountAuth.grant(
                        chain.request().newBuilder(), server, token, tokenType, custom)
                        .build()))
                .addInterceptor(new com.gl4a.utils.DebugLoggingInterceptor())
                .build();
        return new Retrofit.Builder()
                .baseUrl(apiBaseUrl)
                .addCallAdapterFactory(RxJava2CallAdapterFactory.create())
                .addConverterFactory(MoshiConverterFactory.create(MOSHI))
                .client(client)
                .build()
                .create(serviceClass);
    }

    /** The JSON reader and writer the API uses, e.g. to keep a model locally. */
    public static Moshi moshi() { return MOSHI; }

    public static void invalidateCache() { sCache.clear(); }
    public static OkHttpClient.Builder getHttpClientBuilder() { return sApiHttpClient.newBuilder(); }

    /** The most a request sent as an account, or a token request, may take in all (#325). */
    public static final int CALL_TIMEOUT_SECONDS = 60;
    // The image client per account it's made as (#378)
    private static final HashMap<String, OkHttpClient> sImageClients = new HashMap<>();

    /**
     * THE image client of a screen or loader, made once with its account (#378): every request
     * it sends that names no other account (ViewingAccount) is made as {@code login}'s, signed
     * in on that account's server only; {@code login} null → no sign-in at all, and
     * AccountScope.NONE → nothing sent. Take the account from the screen
     * (ScreenAccount.loginOf / screenLogin), or AccountScope.current() where there's none.
     */
    public static synchronized OkHttpClient getImageHttpClient(
            @androidx.annotation.Nullable String login) {
        if (login == null) return sImageHttpClient;
        OkHttpClient client = sImageClients.get(login);
        if (client == null) {
            OkHttpClient.Builder builder = sImageHttpClient.newBuilder();
            // First, so every later step (the gate, the API address) sees the account
            builder.interceptors().add(0, com.gl4a.utils.ViewingAccount.naming(login));
            client = builder.build();
            sImageClients.put(login, client);
        }
        return client;
    }

    /**
     * The image client without its store, for AvatarHandler's own (#378); its requests name
     * their account themselves.
     */
    public static OkHttpClient getPictureHttpClient() { return sPictureHttpClient; }

    static void initClient(Context context) {
        int twentyMB = 20 * 1024 * 1024;
        sApiHttpClient = new OkHttpClient.Builder()
                .cache(new Cache(new File(context.getCacheDir(), "api-http"), twentyMB))
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                // The account's header added hop by hop, only on its own server, for every
                // client made from this one (#378)
                .addNetworkInterceptor(com.gl4a.utils.TokenScope.PER_HOP)
                .build();
        // A new folder (#356, #378): the old ones could hold refusals kept for good, or copies
        // not stamped with the account they were asked for (PictureRequestGate), which can't
        // be told apart; they're removed in the background, so no request at start-up can
        // still be answered from them. Pictures download again once
        // 100 MB: one issue with many large GIFs (70 MB) pushed every other kept picture out of
        // 20 MB, so a wiki page had none to show while GitLab asked to wait (#378)
        Cache imageCache = new Cache(new File(context.getCacheDir(), "image-http-3"),
                IMAGE_CACHE_BYTES);
        sImageHttpClient = sApiHttpClient.newBuilder()
                .cache(imageCache)
                // Before anything else: no request to a server still asking to wait, nor for
                // a picture just refused to the same account (#356)
                .addInterceptor(new com.gl4a.utils.PictureRequestGate(
                        ServiceFactory::imageAccountFor, ServiceFactory::imageStampFor))
                // A picture or attachment on its server asked for at its API address,
                // which takes the token (#378)
                .addInterceptor(com.gl4a.utils.PictureAddresses.interceptor(
                        ServiceFactory::imageServerFor))
                .addInterceptor(chain -> {
                    okhttp3.Request req = chain.request();
                    String login = imageAccountFor(req);
                    if (com.gl4a.utils.AccountScope.isNone(login)) {
                        // A screen whose account is gone: nothing is sent for it (#378)
                        throw new java.io.IOException("The screen's account was removed");
                    }
                    if (login != null) {
                        return proceedAsAccount(chain, req.newBuilder(), login,
                                serverOf(login));
                    }
                    return chain.proceed(req);
                })
                // Pictures and logos in the debug log too, with GitLab's answer: their
                // downloads were missing from it, so a failing one couldn't be told apart
                .addInterceptor(new com.gl4a.utils.DebugLoggingInterceptor())
                // A few at a time per host, per hop, after the phone's store: THE queue of
                // every picture and file the app shows (#378)
                .addNetworkInterceptor(com.gl4a.utils.PictureRequestGate.TURNS)
                // Only pictures are kept, never a refusal or an error (#356): the store is by
                // address, whichever account asked, and GitLab answers "not changed" (304) to
                // a later check by the file's date, so a 404 kept once was shown for good,
                // to every account, though the logo was readable
                .addNetworkInterceptor(chain -> {
                    okhttp3.Response response = chain.proceed(chain.request());
                    // A versioned logo kept on the phone for a week (#378)
                    if (response.isSuccessful() || response.code() == 304) {
                        // Kept so that it can still be shown while GitLab asks to wait
                        // (PictureRequestGate.keptAnswer), stamped with the account
                        // it was asked for with, so only that account is shown it (#378)
                        return com.gl4a.utils.PictureAddresses.keepVersionedLogo(
                                com.gl4a.utils.PictureRequestGate.keptAnswer(response,
                                        chain.request(), imageStampFor(chain.request())));
                    }
                    return response.newBuilder()
                            .header("Cache-Control", "no-store")
                            .removeHeader("Expires")
                            .build();
                })
                .build();
        // Profile pictures and logos: the image client's steps without its store; they're
        // kept in AvatarHandler's own store (PictureStore), so they don't push pictures in
        // items out of this one, nor are kept twice (#378)
        sPictureHttpClient = sImageHttpClient.newBuilder().cache(null).build();
        removeOldImageAnswers(context);
    }

    /** Removes the image client's previous answers folders, if still there (#356, #378). */
    private static void removeOldImageAnswers(Context context) {
        File[] old = {
                new File(context.getCacheDir(), "image-http"),
                new File(context.getCacheDir(), "image-http-2") };
        if (!old[0].exists() && !old[1].exists()) return;
        new Thread(() -> {
            for (File folder : old) deleteTree(folder);
        }, "ImageCacheClear").start();
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    /**
     * The key of the account the work on this thread is made as, with its server, for what's
     * kept per account (#378): the same account its services are made as (AccountScope), not
     * whichever is active by then.
     */
    public static String scopeKey() {
        return currentServer() + "|" + com.gl4a.utils.AccountScope.current();
    }

    /** The server the work on this thread is made for: its account's (#378). */
    public static String currentServer() {
        String login = com.gl4a.utils.AccountScope.current();
        return login != null && !com.gl4a.utils.AccountScope.isNone(login)
                ? serverOf(login) : Gl4Application.get().getInstanceUrl();
    }

    /**
     * The server of {@code login}: always its own setting, never the sign-in screen's, which
     * may hold a server being typed for a new account (#378).
     */
    public static String serverOf(String login) {
        return Gl4Application.get().getInstanceUrlForLogin(login);
    }

    /** The server of the account a picture request goes as, or null when none (#378). */
    static String imageServerFor(okhttp3.Request req) {
        String login = imageAccountFor(req);
        return login != null && !com.gl4a.utils.AccountScope.isNone(login)
                ? serverOf(login) : null;
    }

    /**
     * The stamp of the account a picture request goes as (PictureRequestGate.accountStamp:
     * a hash of its key and server), or null when none (#378).
     */
    @androidx.annotation.Nullable
    static String imageStampFor(okhttp3.Request req) {
        String login = imageAccountFor(req);
        if (login == null || com.gl4a.utils.AccountScope.isNone(login)) return null;
        return com.gl4a.utils.PictureRequestGate.accountStamp(login, serverOf(login));
    }

    /**
     * Removes every picture and file the image client kept on the phone, in the background:
     * an account was removed, and none of its pictures may be shown to another (#378).
     */
    public static void clearImageCache() {
        okhttp3.Cache cache = sImageHttpClient != null ? sImageHttpClient.cache() : null;
        if (cache == null) return;
        new Thread(() -> {
            try {
                cache.evictAll();
            } catch (java.io.IOException e) {
                // Kept until next time; never shown to another account during a wait anyway
            }
        }, "ImageCacheClear").start();
    }

    /**
     * The account a picture, file or video request goes as: the one named on it
     * (ViewingAccount), its screen's or its work's, taken when the screen's image client or
     * the picture's load was made; null when none, then it goes without sign-in. Its token
     * only goes to that account's server, so content on another server, another account's
     * too, loads without sign-in (#378). It was the first account on the address's host, then
     * the active one at sending: a picture on another account's server went with that
     * account's token, and a logo queued before an account switch went as the new account.
     */
    static String imageAccountFor(okhttp3.Request req) {
        return com.gl4a.utils.ViewingAccount.of(req);
    }
}
