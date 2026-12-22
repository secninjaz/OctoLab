package com.gl4a.utils;
import com.gl4a.gitlab.model.GitLabRelease;

import android.Manifest;
import android.app.DownloadManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import com.gl4a.BaseActivity;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;

import java.io.IOException;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class DownloadUtils {
    public static void enqueueDownloadWithPermissionCheck(final BaseActivity activity,
            final GitLabRelease.Asset asset) {
        // Asset URLs (GitLab Generic Packages registry) support PRIVATE-TOKEN directly.
        // The packages API URL returns the file with Content-Length in one request — no redirect.
        // DownloadManager with PRIVATE-TOKEN header handles this correctly.
        // A link to another site is downloaded from there, without the token: its GitLab
        // permalink (direct_asset_url) only sends on to it (#378)
        String url = asset.url != null && !TokenScope.isOnServer(asset.url, activity.screenServer())
                ? asset.url : asset.browserDownloadUrl();
        if (url == null) return;
        handleDownloadPermissionCheck(activity, () ->
            enqueueDownload(activity, android.net.Uri.parse(url),
                    asset.name(), null, "application/vnd.android.package-archive",
                    null, false, true /* addAuthHeader */));
    }

    public static void enqueueDownloadWithPermissionCheck(final BaseActivity activity,
            final String url, final String mimeType, final String fileName, final String description) {
        handleDownloadPermissionCheck(activity,
                () -> enqueueDownload(activity, url, fileName, description, mimeType, null, false));
    }

    /**
     * A GitLab file saved to Downloads with the account token, e.g. an attachment or a
     * repository file the app can't open itself; shows the system's download notification,
     * from which it opens (#245).
     */
    public static void enqueueAuthenticatedDownload(final BaseActivity activity,
            final String url, final String fileName, final String mimeType,
            @androidx.annotation.Nullable final Runnable afterEnqueue) {
        // No address while a screen closes for a gone account: nothing is downloaded (#378)
        if (url == null) return;
        handleDownloadPermissionCheck(activity, () -> {
            enqueueDownload(activity, Uri.parse(url), fileName, null, mimeType, null, false,
                    true /* addAuthHeader */);
            android.widget.Toast.makeText(activity,
                    activity.getString(R.string.downloading_file, fileName),
                    android.widget.Toast.LENGTH_SHORT).show();
            if (afterEnqueue != null) afterEnqueue.run();
        });
    }

    /**
     * The API link to a repository file's content, which works with the account token, on the
     * server of {@code login}, the screen's account (#378): the project id is that server's.
     * Null for a screen whose account is gone: nothing is built on another account's server
     * (ScreenAccount.serverFor).
     */
    @androidx.annotation.Nullable
    public static String repositoryFileUrl(@androidx.annotation.Nullable String login,
            long projectId, String path, String ref) {
        String server = com.gl4a.utils.ScreenAccount.serverFor(login);
        if (server == null) return null;
        return server + "/api/v4/projects/" + projectId
                + "/repository/files/" + Uri.encode(path) + "/raw?ref="
                + Uri.encode(ref != null ? ref : "HEAD");
    }

    /**
     * The server a download is signed in on: {@code login}'s (ScreenAccount.serverFor); none
     * without an account, as there's no sign-in to send (#378).
     */
    @androidx.annotation.Nullable
    private static String serverOf(@androidx.annotation.Nullable String login) {
        return login != null ? ScreenAccount.serverFor(login) : null;
    }

    private static void handleDownloadPermissionCheck(final BaseActivity activity, Runnable func) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // API 29+ doesn't require WRITE_EXTERNAL_STORAGE permission anymore,
            // since we're writing to a pre-defined public directory only
            func.run();
            return;
        }
        final ActivityCompat.OnRequestPermissionsResultCallback cb =
                (requestCode, permissions, grantResults) -> {
                    if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                        func.run();
                    }
                };
        activity.requestPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE, cb,
                R.string.download_permission_rationale);
    }

    private static void enqueueDownload(Context context, Uri uri, String fileName,
            String description, String mimeType, String mediaType,
            boolean wifiOnly, boolean addAuthHeader) {
        // As the account of the screen it's started on, taken now (#378)
        final String login = ScreenAccount.loginOf(context);
        // A screen whose account is gone sends nothing
        if (AccountScope.isNone(login)) return;
        // With the token as before; a download that never had it goes, behind a proxy that
        // needs the account's custom headers, with those only, never the token (#381)
        DownloadAddress.Sending sending = DownloadAddress.sendingFor(addAuthHeader,
                TokenScope.isOnServer(uri.toString(), serverOf(login)),
                AccountAuth.hasCustomHeaders(login));
        if (sending == DownloadAddress.Sending.NOTHING) {
            enqueueResolved(context, uri, fileName, description, mimeType, mediaType, wifiOnly,
                    null, null);
            return;
        }
        boolean withToken = sending == DownloadAddress.Sending.TOKEN_AND_HEADERS;
        // The download manager sends its headers on every redirect: GitLab's redirects are
        // followed first, and the token only goes with an address on the server (#378)
        final Context app = context.getApplicationContext();
        io.reactivex.Single.fromCallable(
                        () -> DownloadAddress.resolve(uri.toString(), login, withToken))
                .subscribeOn(io.reactivex.schedulers.Schedulers.io())
                .observeOn(io.reactivex.android.schedulers.AndroidSchedulers.mainThread())
                .subscribe(resolved -> enqueueResolved(app, Uri.parse(resolved.url), fileName,
                                description, mimeType, mediaType, wifiOnly, resolved.headers(),
                                login),
                        // Never without the token from the server: it could only fail later
                        error -> android.widget.Toast.makeText(app,
                                R.string.load_failure_explanation,
                                android.widget.Toast.LENGTH_LONG).show());
    }

    private static void enqueueResolved(Context context, Uri uri, String fileName,
            String description, String mimeType, String mediaType,
            boolean wifiOnly,
            @androidx.annotation.Nullable java.util.Map<String, String> signInHeaders,
            @androidx.annotation.Nullable String login) {
        final DownloadManager dm = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request request = new DownloadManager.Request(uri)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                .setDescription(description)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverRoaming(false);

        if (mediaType != null) {
            request.addRequestHeader("Accept", mediaType);
        }
        // Only the screen's account's, and only to its own server: a release's link can be on
        // another site (#378); in the header its kind needs (#70); the token and custom
        // headers, or the custom headers only (#381), as resolved
        if (signInHeaders != null && TokenScope.isOnServer(uri.toString(), serverOf(login))) {
            for (java.util.Map.Entry<String, String> header : signInHeaders.entrySet()) {
                request.addRequestHeader(header.getKey(), header.getValue());
            }
        }
        if (mimeType != null) {
            request.setMimeType(mimeType);
        }
        if (wifiOnly) {
            request.setAllowedOverMetered(false);
        }

        dm.enqueue(request);
    }

    private static void enqueueDownload(final Context context, final GitLabRelease.Asset asset) {
        // Ugly workaround for #972 (see #976 for analysis), suggested by GH support:
        // "First, you make an API call to the endpoint for fetching an asset and you pass in the
        //  token via the Authorization header. You make this call using an HTTP library (not via
        //  the Android Object Manager) and you disable automatic following of redirects when you
        //  make that call (in case that's enabled by default). The result of that call will be a
        //  redirect response with a Location header.
        //  Second, you use the Android Object Manager to download the asset from the URL that's
        //  provided in the Location header from the response of the first step. You would not
        //  provide an Authorization header here since the required authorization is already a
        //  part of the URL."
        final OkHttpClient client = ServiceFactory.getHttpClientBuilder()
                .followRedirects(false)
                .build();
        final Request.Builder requestBuilder = new Request.Builder()
                .url(asset.browserDownloadUrl())
                .header("Accept", "application/octet-stream");
        // The screen's account's, only to its own server (#378)
        final String login = ScreenAccount.loginOf(context);
        final String server = serverOf(login);
        if (server != null) {
            AccountAuth.grant(requestBuilder, server,
                    Gl4Application.get().getTokenForLogin(login),
                    Gl4Application.get().getTokenTypeForLogin(login),
                    AccountAuth.customHeaders(login));
        }

        final Handler handler = new Handler(Looper.getMainLooper());

        client.newCall(requestBuilder.build()).enqueue(new Callback() {
            private void completeDownload(final String url) {
                handler.post(() -> {
                    enqueueDownload(context, url, asset.name(), null, null,
                            "application/octet-stream", false);
                });
            }
            @Override
            public void onFailure(Call call, IOException e) {
                completeDownload(asset.browserDownloadUrl());
            }

            @Override
            public void onResponse(Call call, Response response) {
                completeDownload(response.isRedirect()
                        ? response.header("Location")
                        : call.request().url().toString());
            }
        });
    }

    private static void enqueueDownload(final Context context, String url, final String fileName,
            final String description, final String mimeType,
            final String mediaType, final boolean addAuthHeader) {
        if (url == null) {
            return;
        }

        final Uri uri = Uri.parse(url);
        if (!downloadNeedsWarning(context)) {
            enqueueDownload(context, uri, fileName, description, mimeType, mediaType, false, addAuthHeader);
            return;
        }

        DialogInterface.OnClickListener buttonListener = (dialog, which) -> {
            boolean wifiOnly = which == DialogInterface.BUTTON_NEUTRAL;
            enqueueDownload(context, uri, fileName, description, mimeType, mediaType, wifiOnly, addAuthHeader);
        };

        new AlertDialog.Builder(context)
                .setTitle(R.string.download_mobile_warning_title)
                .setMessage(R.string.download_mobile_warning_message)
                .setPositiveButton(R.string.download_now_button, buttonListener)
                .setNeutralButton(R.string.download_wifi_button, buttonListener)
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public static boolean downloadNeedsWarning(Context context) {
        ConnectivityManager cm =
                (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        return cm.isActiveNetworkMetered();
    }
}
