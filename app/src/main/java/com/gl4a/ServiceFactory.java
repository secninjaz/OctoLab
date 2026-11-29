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
    private static final HashMap<String, Object> sCache = new HashMap<>();

    public static <S> S get(Class<S> serviceClass, boolean bypassCache) {
        return get(serviceClass, bypassCache, null, null, null);
    }

    public static <S> S get(Class<S> serviceClass, boolean bypassCache, Integer pageSize) {
        return get(serviceClass, bypassCache, null, null, pageSize);
    }

    public static <S> S getForFullPagedLists(Class<S> serviceClass, boolean bypassCache) {
        return get(serviceClass, bypassCache, MAX_PER_PAGE);
    }

    public static <S> S get(Class<S> serviceClass, boolean bypassCache, String ignored,
            String token, Integer pageSize) {
        String key = String.format(Locale.US, "%s-%d-%s-%d",
                serviceClass.getSimpleName(), bypassCache ? 1 : 0,
                token != null ? token : "", pageSize != null ? pageSize : 0);
        S service = (S) sCache.get(key);
        if (service == null) {
            service = createService(serviceClass, bypassCache, token, pageSize);
            sCache.put(key, service);
        }
        return service;
    }

    public static <S> S getOAuthService(Class<S> serviceClass) {
        String baseUrl = Gl4Application.get().getInstanceBaseUrl();
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .addCallAdapterFactory(RxJava2CallAdapterFactory.create())
                .addConverterFactory(MoshiConverterFactory.create(MOSHI))
                .client(sApiHttpClient)
                .build()
                .create(serviceClass);
    }

    private static <S> S createService(Class<S> serviceClass, boolean bypassCache,
            String token, Integer pageSize) {
        int perPage = pageSize != null ? pageSize : DEFAULT_PER_PAGE;
        final String createdForBase = Gl4Application.get().getApiBaseUrl();
        OkHttpClient.Builder cb = sApiHttpClient.newBuilder()
                .addInterceptor(new GitLabPaginationInterceptor(perPage))
                .addNetworkInterceptor(CACHE_MAX_AGE_INTERCEPTOR)
                .addInterceptor(chain -> {
                    Request original = chain.request();
                    Request.Builder rb = original.newBuilder()
                            .method(original.method(), original.body());
                    if (token == null) {
                        // The active account's server, chosen now together with its token: a
                        // request set up before an account switch and sent after it went to the
                        // previous account's server with the new token, and got 401 (#260)
                        String currentBase = Gl4Application.get().getApiBaseUrl();
                        String url = original.url().toString();
                        if (!currentBase.equals(createdForBase) && url.startsWith(createdForBase)) {
                            rb.url(currentBase + url.substring(createdForBase.length()));
                        }
                    }
                    if (token != null) {
                        // A token being checked at login, not yet an account's
                        com.gl4a.utils.AccountAuth.apply(rb, token, inferTokenType(token));
                        return chain.proceed(rb.build());
                    }
                    return proceedAsAccount(chain, rb, Gl4Application.get().getAuthLogin());
                });
        if (BuildConfig.DEBUG) cb.addInterceptor(LOGGING_INTERCEPTOR);
        cb.addInterceptor(new com.gl4a.utils.DebugLoggingInterceptor());
        if (bypassCache) cb.addInterceptor(CACHE_BYPASS_INTERCEPTOR);
        return new Retrofit.Builder()
                .baseUrl(Gl4Application.get().getApiBaseUrl())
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
     * run out, and once more after a renewal if GitLab rejected it as expired (#70).
     */
    private static okhttp3.Response proceedAsAccount(okhttp3.Interceptor.Chain chain,
            Request.Builder rb, String login) throws java.io.IOException {
        if (login == null) return chain.proceed(rb.build());
        String tok = com.gl4a.utils.AccountAuth.accessToken(login);
        String type = Gl4Application.get().getTokenTypeForLogin(login);
        com.gl4a.utils.AccountAuth.apply(rb, tok, type);
        okhttp3.Response response = chain.proceed(rb.build());
        if (response.code() == 401 && tok != null) {
            String renewed = com.gl4a.utils.AccountAuth.refreshAfterRejection(login, tok);
            if (renewed != null) {
                response.close();
                com.gl4a.utils.AccountAuth.apply(rb, renewed, type);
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
                        chain.request().newBuilder(), login))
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
        return getForAccount(serviceClass, Gl4Application.get().getInstanceUrl() + "/api/",
                Gl4Application.get().getAuthLogin());
    }

    /**
     * An uncached service sending {@code token} of the given kind, for a token that isn't an
     * account's yet: asking who signed in with OAuth (#70).
     */
    public static <S> S getForToken(Class<S> serviceClass, String apiBaseUrl, String token,
            String tokenType) {
        OkHttpClient client = sApiHttpClient.newBuilder()
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .addInterceptor(chain -> chain.proceed(com.gl4a.utils.AccountAuth.apply(
                        chain.request().newBuilder(), token, tokenType).build()))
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
    public static OkHttpClient getImageHttpClient() { return sImageHttpClient; }

    static void initClient(Context context) {
        int twentyMB = 20 * 1024 * 1024;
        sApiHttpClient = new OkHttpClient.Builder()
                .cache(new Cache(new File(context.getCacheDir(), "api-http"), twentyMB))
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
        // A new folder (#356): the old one could hold refusals kept for good; it's removed in
        // the background, so no request at start-up can still be answered from it
        Cache imageCache = new Cache(new File(context.getCacheDir(), "image-http-2"), twentyMB);
        sImageHttpClient = sApiHttpClient.newBuilder()
                .cache(imageCache)
                // Before anything else: no request to a server still asking to wait, nor for
                // a picture just refused to the same account (#356)
                .addInterceptor(new com.gl4a.utils.PictureRequestGate(
                        ServiceFactory::imageAccountFor))
                .addInterceptor(chain -> {
                    okhttp3.Request req = chain.request();
                    String login = imageAccountFor(req);
                    if (login != null) {
                        return proceedAsAccount(chain, req.newBuilder(), login);
                    }
                    return chain.proceed(req);
                })
                // Pictures and logos in the debug log too, with GitLab's answer: their
                // downloads were missing from it, so a failing one couldn't be told apart
                .addInterceptor(new com.gl4a.utils.DebugLoggingInterceptor())
                // Only pictures are kept, never a refusal or an error (#356): the store is by
                // address, whichever account asked, and GitLab answers "not changed" (304) to
                // a later check by the file's date, so a 404 kept once was shown for good,
                // to every account, though the logo was readable
                .addNetworkInterceptor(chain -> {
                    okhttp3.Response response = chain.proceed(chain.request());
                    if (response.isSuccessful() || response.code() == 304) return response;
                    return response.newBuilder()
                            .header("Cache-Control", "no-store")
                            .removeHeader("Expires")
                            .build();
                })
                .build();
        removeOldImageAnswers(context);
    }

    /** Removes the image client's previous answers folder, if still there (#356). */
    private static void removeOldImageAnswers(Context context) {
        File old = new File(context.getCacheDir(), "image-http");
        if (!old.exists()) return;
        new Thread(() -> deleteTree(old), "ImageCacheClear").start();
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
     * The account a picture request goes as: the active one on its server, else the first
     * account on that server, since the drawer shows every account's picture; null when none.
     */
    static String imageAccountFor(okhttp3.Request req) {
        String host = req.url().host();
        String activeInstanceHost = android.net.Uri.parse(
                Gl4Application.get().getInstanceUrl()).getHost();
        if (host == null) return null;
        if (host.equals(activeInstanceHost)) {
            return Gl4Application.get().getAuthLogin();
        }
        // Image requests aren't only for the active account — the drawer
        // shows avatars for every logged-in account, which may be on a
        // different instance than whichever one is currently active.
        java.util.List<String> matches = Gl4Application.get().getLoginsForInstanceHost(host);
        return matches.isEmpty() ? null : matches.get(0);
    }
}
