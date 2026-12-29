/*
 * Copyright 2011 Azwan Adli Abdullah — ported to GitLab by SecNinjaz OctoLab team
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package com.gl4a.activities;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;

import com.gl4a.utils.ActivityResultHelpers;
import com.google.android.material.appbar.AppBarLayout;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.FrameLayout;

import com.gl4a.BaseActivity;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.fragment.LoginModeChooserFragment;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.utils.OAuthLogin;
import com.gl4a.utils.RxUtils;


/**
 * The first screen without an account, and where gitlab.com's answer to "Sign in with
 * gitlab.com" arrives, also when adding an account later (#70, see {@link OAuthLogin}).
 */
public class GitLabLoginActivity extends BaseActivity implements
        View.OnClickListener, LoginModeChooserFragment.ParentCallback {
    private View mContent;
    private View mProgress;
    // An OAuth sign-in was started here (#438): once the screen was left for the browser and
    // comes back without its answer, the welcome screen waits no more. The sign-in itself is
    // kept, so its answer still signs in if it comes later.
    private boolean mOauthStarted;
    private boolean mOauthInBrowser;
    // An answer's code exchange is running: its progress stays until it ends (#438)
    private boolean mOauthExchanging;

    private final ActivityResultLauncher<Void> mSettingsLauncher = registerForActivityResult(
            new ActivityResultHelpers.StartSettingsContract(),
            themeChange -> {
                if (themeChange) {
                    Intent intent = new Intent(getIntent());
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    startActivity(intent);
                    finish();
                }
            });

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Gl4Application app = Gl4Application.get();
        boolean signingIn = OAuthLogin.isCallback(getIntent().getData());
        if (app.isAuthorized() && !signingIn) {
            goToToplevelActivity();
            finish();
        } else {
            setContentView(R.layout.main);

            AppBarLayout abl = findViewById(R.id.header);
            abl.setEnabled(false);

            FrameLayout contentContainer = (FrameLayout) findViewById(R.id.content).getParent();
            contentContainer.setForeground(null);

            findViewById(R.id.login_button).setOnClickListener(this);
            mContent = findViewById(R.id.welcome_container);
            mProgress = findViewById(R.id.login_progress_container);

            if (signingIn) {
                setProgressShown(true);
            }
            handleIntent(getIntent());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        if (!handleIntent(intent)) {
            super.onNewIntent(intent);
        }
    }

    private boolean handleIntent(Intent intent) {
        Uri data = intent.getData();
        if (!OAuthLogin.isCallback(data)) {
            return false;
        }
        // The browser answered: nothing waits for it to come back any more (#438)
        mOauthStarted = false;
        mOauthInBrowser = false;
        if (OAuthLogin.isCanceled(data)) {
            // Nothing of the cancelled sign-in is kept, its custom headers included (#381)
            OAuthLogin.cancel(this);
            onLoginCanceled();
            leaveIfSignedIn();
            return true;
        }
        setProgressShown(true);
        mOauthExchanging = true;
        OAuthLogin.complete(this, data)
                .compose(RxUtils::doInBackground)
                .subscribe(result -> {
                    mOauthExchanging = false;
                    boolean adding = Gl4Application.get().isAuthorized();
                    String key = OAuthLogin.addAccount(result);
                    if (adding) {
                        // The home screen switches to the new account, as after token login
                        startActivity(com.gl4a.activities.home.HomeActivity
                                .makeAccountAddedIntent(this, key));
                    } else {
                        goToToplevelActivity();
                    }
                    finish();
                }, error -> {
                    mOauthExchanging = false;
                    // The sign-in is over: its custom headers aren't kept (#381)
                    Gl4Application.get().setSignInHeaders(null, null);
                    setProgressShown(false);
                    if (Gl4Application.get().isAuthorized()) {
                        // Adding an account: back to the app, saying why
                        android.widget.Toast.makeText(this, R.string.login_oauth_failed,
                                android.widget.Toast.LENGTH_LONG).show();
                        android.util.Log.d(Gl4Application.LOG_TAG, "OAuth sign-in failed", error);
                        leaveIfSignedIn();
                    } else {
                        handleLoadFailure(error);
                    }
                });
        return true;
    }

    /** Back to the app when an account is already signed in; this screen is for none. */
    private void leaveIfSignedIn() {
        if (Gl4Application.get().isAuthorized()) {
            goToToplevelActivity();
            finish();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Leaving for the sign-in page (#438)
        if (mOauthStarted) {
            mOauthInBrowser = true;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back from the browser without its answer (#438): an answer comes in onNewIntent,
        // always before onResume, so none is pending or running here
        if (mOauthInBrowser && !mOauthExchanging) {
            mOauthStarted = false;
            mOauthInBrowser = false;
            setProgressShown(false);
        }
    }

    @Override
    protected int getLeftNavigationDrawerMenuResource() {
        return R.menu.home_nav_drawer;
    }

    @IdRes
    protected int getInitialLeftDrawerSelection(Menu menu) {
        menu.setGroupCheckable(R.id.navigation, false, false);
        menu.setGroupCheckable(R.id.explore, false, false);
        menu.setGroupVisible(R.id.my_items, false);
        return super.getInitialLeftDrawerSelection(menu);
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        super.onNavigationItemSelected(item);
        switch (item.getItemId()) {
            case R.id.settings:
                mSettingsLauncher.launch(null);
                return true;
            case R.id.search:
                startActivity(SearchActivity.makeIntent(this));
                return true;
            case R.id.bookmarks:
                startActivity(new Intent(this, BookmarkListActivity.class));
                return true;
        }
        return false;
    }

    @Override
    protected boolean canSwipeToRefresh() {
        return false;
    }

    @Override
    public void onClick(View view) {
        if (view.getId() == R.id.login_button) {
            // "Authenticating…" only once a sign-in is submitted (#438): onLoginSubmitted
            LoginModeChooserFragment.newInstance().show(getSupportFragmentManager(), "login");
        }
    }

    @Override
    public void onBackPressed() {
        if (mProgress.getVisibility() == View.VISIBLE) {
            setProgressShown(false);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public void onLoginSubmitted() {
        setProgressShown(true);
    }

    @Override
    public void onLoginSubmitFailed() {
        // The dialog says why; nothing is being checked any more (#438)
        setProgressShown(false);
    }

    @Override
    public void onLoginStartOauth(String instanceUrl) {
        mOauthStarted = true;
        OAuthLogin.start(this, instanceUrl);
    }

    @Override
    public void onLoginFinished(String token, GitLabUser user, String server) {
        Gl4Application.get().addAccount(user, token, server);
        goToToplevelActivity();
        finish();
    }

    @Override
    public void onLoginFailed(Throwable error) {
        handleLoadFailure(error);
        setProgressShown(false);
    }

    @Override
    public void onLoginCanceled() {
        // Also the OAuth page answered "cancelled": its custom headers aren't kept (#381)
        Gl4Application.get().setSignInHeaders(null, null);
        setProgressShown(false);
    }

    private void setProgressShown(boolean show) {
        mContent.setVisibility(show ? View.GONE : View.VISIBLE);
        mProgress.setVisibility(show ? View.VISIBLE : View.GONE);
    }
}
