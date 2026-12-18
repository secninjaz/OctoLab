/*
 * Copyright 2011 Azwan Adli Abdullah
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.gl4a;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.assist.AssistContent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.CallSuper;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.gl4a.activities.IssueActivity;
import com.gl4a.activities.IssueEditActivity;
import com.google.android.material.appbar.AppBarLayout;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import com.google.android.material.navigation.NavigationView;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.snackbar.Snackbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.graphics.drawable.DrawerArrowDrawable;
import androidx.appcompat.view.SupportMenuInflater;
import androidx.appcompat.widget.Toolbar;
import androidx.loader.app.LoaderManager;

import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.widget.TextView;

import com.gl4a.activities.GitLabLoginActivity;
import com.gl4a.activities.SearchActivity;
import com.gl4a.activities.home.HomeActivity;
import com.gl4a.fragment.SettingsFragment;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.SwipeRefreshLayout;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.widget.ToggleableAppBarLayoutBehavior;
import com.philosophicalhacker.lib.RxLoader;
import com.squareup.moshi.JsonDataException;

import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.List;

import fr.castorflex.android.smoothprogressbar.SmoothProgressBar;
import io.reactivex.SingleTransformer;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;

public abstract class BaseActivity extends AppCompatActivity implements
        SwipeRefreshLayout.OnRefreshListener,
        ActivityCompat.OnRequestPermissionsResultCallback,
        NavigationView.OnNavigationItemSelectedListener, com.gl4a.utils.ScreenAccount.Holder {
    public interface RefreshableChild {
        void onRefresh();
    }

    private ViewGroup mContentContainer;
    private TextView mEmptyView;
    private boolean mContentShown;
    private boolean mContentEmpty;
    private boolean mErrorShown;
    // The error shown is the network's, so it may load again on its own (#326)
    private boolean mConnectionErrorShown;
    private final com.gl4a.utils.NetworkReload mNetworkReload =
            new com.gl4a.utils.NetworkReload(this, new com.gl4a.utils.NetworkReload.Screen() {
                @Override
                public boolean showsConnectionError() {
                    return mErrorShown && mConnectionErrorShown && !isFinishing();
                }

                @Override
                public void reload() {
                    setErrorViewVisibility(false, null);
                    onRefresh();
                }
            });
    private boolean mCanSwipeToRefresh = true;

    private AppBarLayout mHeader;
    private ToggleableAppBarLayoutBehavior mHeaderBehavior;
    private SmoothProgressBar mProgress;
    private SwipeRefreshLayout mSwipeLayout;
    private DrawerLayout mDrawerLayout;
    private CoordinatorLayout mCoordinatorLayout;
    private Toolbar mToolbar;
    private NavigationView mRightDrawer;
    private View mLeftDrawerHeader;
    private View mRightDrawerHeader;
    private SupportMenuInflater mMenuInflater;

    private boolean mAppBarLocked = false;
    private boolean mAppBarScrollable = true;

    private ActivityCompat.OnRequestPermissionsResultCallback mPendingPermissionCb;

    private final List<MaterialShapeDrawable> mHeaderDrawables = new ArrayList<>();
    private final List<MaterialShapeDrawable> mStatusBarDrawables = new ArrayList<>();
    private final int[] mProgressColors = new int[2];
    private Animator mHeaderTransition;
    private final Handler mHandler = new Handler();
    // GitLab asked to wait (429): when the screen loads again by itself, 0 when it won't (#350)
    private long mRateLimitRetryAt;
    private final Runnable mRateLimitTick = this::onRateLimitTick;

    private final ActivityResultLauncher<Intent> mIssueReportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    Snackbar.make(mCoordinatorLayout, R.string.issue_reported, Snackbar.LENGTH_LONG)
                            .setAction(R.string.view, v -> {
                                GitLabIssue createdIssue = result.getData().getParcelableExtra("issue");
                                Intent intent = IssueActivity.makeIntent(this, createdIssue, -1L);
                                startActivity(intent);
                            })
                            .show();
                }
            }
    );

    private RxLoader mRxLoader;
    private final CompositeDisposable mDisposeOnStop = new CompositeDisposable();

    // The account this screen was opened with, kept across a re-creation (#378). Opening a
    // link can switch the active account (see BrowseFilter); this screen makes its own the
    // active one again whenever it's shown, so it keeps loading with the account it belongs to.
    private com.gl4a.utils.ScreenAccount mScreenAccount;

    private final Runnable mUpdateTaskDescriptionRunnable = () -> {
        String label = IntentUtils.isNewTaskIntent(getIntent()) ? getActionBarTitle() : null;
        setTaskDescription(new ActivityManager.TaskDescription(label, null,
                mProgressColors[0]));
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Before anything is restored or loaded: a screen re-created while another account was
        // active loaded its own project from the other account's server (#378)
        mScreenAccount = com.gl4a.utils.ScreenAccount.of(savedInstanceState);
        boolean keepsAccount = mScreenAccount.hold();
        if (!keepsAccount) {
            stopLoadsForGoneAccount();
        }
        Bundle extras = getIntent().getExtras();
        if (extras != null) {
            onInitExtras(extras);
        }
        super.onCreate(savedInstanceState);

        mRxLoader = new RxLoader(this, LoaderManager.getInstance(this));

        super.setContentView(R.layout.base_activity);

        setupSwipeToRefresh();
        setupNavigationDrawer();
        setupHeaderDrawable();

        boolean showHomeAsUp =
                // if NO_HISTORY is set, we can't navigate up, since launching a new activity
                // will kill our activity. Hide the icon in that case.
                (getIntent().getFlags() & Intent.FLAG_ACTIVITY_NO_HISTORY) == 0
                // new task intents we started ourselves also should not show home as up
                && !IntentUtils.isNewTaskIntent(getIntent());

        ActionBar actionBar = getSupportActionBar();
        actionBar.setTitle(getActionBarTitle());
        actionBar.setSubtitle(getActionBarSubtitle());
        actionBar.setDisplayHomeAsUpEnabled(showHomeAsUp);

        scheduleTaskDescriptionUpdate();
        if (!keepsAccount) {
            onScreenAccountGone();
        }
    }

    /**
     * The account this screen was opened with was removed, or its key is now on another server
     * (#378): the screen closes rather than load as another account.
     */
    protected void onScreenAccountGone() {
        finish();
    }

    /**
     * This screen now belongs to the active account: the home screen switched account in
     * place (#378).
     */
    protected void adoptActiveAccount() {
        mScreenAccount.adoptActive();
    }

    /** The account this screen's requests are made as (#378). */
    @Nullable
    @Override
    public String screenLogin() {
        if (mAccountGone) return com.gl4a.utils.AccountScope.NONE;
        return mScreenAccount != null ? mScreenAccount.login()
                : Gl4Application.get().getAuthLogin();
    }

    /**
     * The server of this screen's account, for its pictures, files, videos and links (#378);
     * null when it's gone, then nothing is built or signed in (ScreenAccount.serverFor).
     */
    @Nullable
    public String screenServer() {
        // Signed out, no server: public attachments and videos keep their web addresses,
        // as in 1.6.6 (#378)
        String login = screenLogin();
        return login != null ? com.gl4a.utils.ScreenAccount.serverFor(login) : null;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mScreenAccount != null) {
            mScreenAccount.save(outState);
        }
    }

    /**
     * In split screen both windows stay resumed (Android 10 and later): the one the user turns
     * to makes its account the active one again (#378).
     */
    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
        super.onTopResumedActivityChanged(isTopResumedActivity);
        if (isTopResumedActivity) {
            holdScreenAccount();
        }
    }

    /**
     * Makes this screen's account the active one again if another became active while it
     * wasn't shown (#378); closes it if that account is gone.
     */
    private void holdScreenAccount() {
        if (mScreenAccount != null && !mAccountGone && !mScreenAccount.hold()) {
            stopLoadsForGoneAccount();
            onScreenAccountGone();
        }
    }

    // The screen's account is gone: it's closing, and sends nothing (#378)
    private boolean mAccountGone;

    /**
     * Nothing this screen starts from now is sent, in this class or a subclass, before it has
     * closed: its own and its fragments' loads do nothing, and any service made during the
     * rest of this step (e.g. a subclass's onCreate after this one) refuses to send, as do the
     * steps it schedules (#378). One account's paths never go to another account's server.
     */
    private void stopLoadsForGoneAccount() {
        mAccountGone = true;
        com.gl4a.utils.ScreenAccount.sendNothingForThisStep();
    }

    @Nullable
    protected String getActionBarTitle() {
        return null;
    }

    @Nullable
    protected String getActionBarSubtitle() {
        return null;
    }

    public void handleLoadFailure(Throwable e) {
        handleFailure("Loading data failed", e);
        if (com.gl4a.utils.ProjectAccess.isRefused(e) && closesOnRefusal()) {
            // As links that can't open: a short message, back where you were, the same
            // everywhere (#308)
            android.widget.Toast.makeText(this,
                    com.gl4a.utils.ProjectAccess.refusedMessage(this, e),
                    android.widget.Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        setErrorViewVisibility(true, e);
    }

    /**
     * Whether a screen GitLab refuses for the user's role, or says doesn't exist, closes with a
     * message (#308). Screens that are themselves lists (home) keep the message in place.
     */
    protected boolean closesOnRefusal() {
        return true;
    }

    public void handleActionFailure(String text, Throwable e) {
        handleFailure(text, e);
    }

    private void handleFailure(String text, Throwable e) {
        ApiRequestException are = e instanceof ApiRequestException ? (ApiRequestException) e : null;
        boolean isAuthError = are != null && are.getStatus() == HttpURLConnection.HTTP_UNAUTHORIZED;
        if (isAuthError) {
            // Names the account, and "Log in" asks for a new token for it: going back to the
            // start only showed the same screen and message again (#311)
            String login = Gl4Application.get().getAuthLogin();
            Snackbar.make(mCoordinatorLayout, login != null
                            ? getString(R.string.load_auth_failure_notice_account,
                                    com.gl4a.utils.ApiHelpers.formatUsername(
                                            com.gl4a.utils.Accounts.of(login).username),
                                    android.net.Uri.parse(Gl4Application.get().getInstanceUrl())
                                            .getHost())
                            : getString(R.string.load_auth_failure_notice),
                    Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.login, v -> startActivity(
                            login != null
                                    ? com.gl4a.activities.home.HomeActivity.makeReloginIntent(this)
                                    : getToplevelActivityIntent()))
                    .show();
            Log.d(Gl4Application.LOG_TAG, text, e);
            return;
        }

        boolean exceptionMustBeHandled = e instanceof ApiRequestException || e instanceof JsonDataException
                // Not found or refused for the role: a message, not a crash (#304, #307)
                || com.gl4a.utils.ProjectAccess.isRefused(e);
        if (!exceptionMustBeHandled && e instanceof RuntimeException) {
            // If this happens, it means Rx catched a programming error of us. Crash the app
            // in that case, as that's what would have happened without Rx as well.
            // In doing so, don't just throw the exception (but instead delegate it right to the
            // uncaught exception handler) to make sure RX doesn't add its composite exception
            // which obscures the actual stack trace.
            Thread currentThread = Thread.currentThread();
            Thread.UncaughtExceptionHandler handler = currentThread.getUncaughtExceptionHandler();
            handler.uncaughtException(currentThread, e);
        }
        Log.e(Gl4Application.LOG_TAG, text, e);
    }

    protected void registerTemporarySubscription(Disposable disposable) {
        mDisposeOnStop.add(disposable);
    }

    protected int getLeftNavigationDrawerMenuResource() {
        return 0;
    }

    @IdRes
    protected int getInitialLeftDrawerSelection(Menu menu) {
        return 0;
    }

    protected int[] getRightNavigationDrawerMenuResources() {
        return null;
    }

    @IdRes
    protected int getInitialRightDrawerSelection() {
        return 0;
    }

    protected boolean closeDrawers() {
        boolean result = false;
        if (mDrawerLayout.isDrawerOpen(Gravity.LEFT)) {
            mDrawerLayout.closeDrawer(Gravity.LEFT);
            result = true;
        }
        if (mDrawerLayout.isDrawerOpen(Gravity.RIGHT)) {
            mDrawerLayout.closeDrawer(Gravity.RIGHT);
            result = true;
        }
        return result;
    }

    protected void toggleRightSideDrawer() {
        if (mDrawerLayout.isDrawerOpen(Gravity.RIGHT)) {
            mDrawerLayout.closeDrawer(Gravity.RIGHT);
        } else {
            mDrawerLayout.openDrawer(Gravity.RIGHT);
        }
    }

    protected void configureLeftDrawerHeader(View header) {
        ViewCompat.setOnApplyWindowInsetsListener(header, (view, insets) -> {
            int statusBarHeight = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top;
            view.setPadding(0, statusBarHeight, 0, 0);
            return insets;
        });
    }

    protected boolean canSwipeToRefresh() {
        return mCanSwipeToRefresh;
    }

    public void setCanSwipeToRefresh(boolean canSwipeToRefresh) {
        mCanSwipeToRefresh = canSwipeToRefresh;
        updateSwipeToRefreshState();
    }

    protected void setChildScrollDelegate(SwipeRefreshLayout.ChildScrollDelegate delegate) {
        mSwipeLayout.setChildScrollDelegate(delegate);
    }

    protected void setContentShown(boolean shown) {
        mContentShown = shown;
        updateSwipeToRefreshState();
        updateViewVisibility(true);
    }

    protected void setContentEmpty(boolean isEmpty) {
        mContentEmpty = isEmpty;
        updateViewVisibility(false);
    }

    protected Intent navigateUp() {
        return null;
    }

    public CoordinatorLayout getRootLayout() {
        ensureContent();
        return mCoordinatorLayout;
    }

    protected void onInitExtras(Bundle extras) {

    }

    public int getCurrentHeaderColor() {
        return mProgressColors[0];
    }

    protected void setHeaderColor(int color, int statusBarColor) {
        cancelHeaderTransition();

        for (MaterialShapeDrawable d : mHeaderDrawables) {
            d.setTint(color);
        }
        for (MaterialShapeDrawable d : mStatusBarDrawables) {
            d.setTint(statusBarColor);
        }
        mProgressColors[0] = color;
        mProgressColors[1] = statusBarColor;
        mProgress.invalidate();
        scheduleTaskDescriptionUpdate();
    }

    protected void transitionHeaderToColor(int colorAttrId, int statusBarColorAttrId) {
        final AnimatorSet animation = new AnimatorSet();
        List<Animator> animators = new ArrayList<>();
        int color = UiUtils.resolveColor(this, colorAttrId);
        int statusBarColor = UiUtils.resolveColor(this, statusBarColorAttrId);

        for (MaterialShapeDrawable d : mHeaderDrawables) {
            animators.add(createTintTransition(d, color));
        }
        for (MaterialShapeDrawable d : mStatusBarDrawables) {
            animators.add(createTintTransition(d, statusBarColor));
        }

        final ValueAnimator progressAnimator1 = ValueAnimator.ofInt(mProgressColors[0], color);
        progressAnimator1.setEvaluator(new ArgbEvaluator());
        animators.add(progressAnimator1);
        final ValueAnimator progressAnimator2 = ValueAnimator.ofInt(mProgressColors[1], statusBarColor);
        progressAnimator2.setEvaluator(new ArgbEvaluator());
        animators.add(progressAnimator2);

        progressAnimator1.addUpdateListener(anim -> {
            mProgressColors[0] = (int) progressAnimator1.getAnimatedValue();
            mProgressColors[1] = (int) progressAnimator2.getAnimatedValue();
            mProgress.invalidate();
        });

        cancelHeaderTransition();

        animation.playTogether(animators);
        animation.setDuration(200);
        animation.start();
        mHeaderTransition = animation;
        scheduleTaskDescriptionUpdate();
    }

    private void cancelHeaderTransition() {
        if (mHeaderTransition != null && mHeaderTransition.isRunning()) {
            mHeaderTransition.cancel();
        }
        mHeaderTransition = null;
    }

    private void scheduleTaskDescriptionUpdate() {
        mHandler.removeCallbacks(mUpdateTaskDescriptionRunnable);
        mHandler.postDelayed(mUpdateTaskDescriptionRunnable, 500);
    }

    protected void updateRightNavigationDrawer() {
        mRightDrawer.getMenu().clear();
        int[] drawerMenuResIds = getRightNavigationDrawerMenuResources();
        if (drawerMenuResIds != null) {
            for (int id : drawerMenuResIds) {
                mRightDrawer.inflateMenu(id);
            }
            mRightDrawer.setNavigationItemSelectedListener(this);

            int initialRightDrawerSelection = getInitialRightDrawerSelection();
            if (initialRightDrawerSelection != 0) {
                mRightDrawer.setCheckedItem(initialRightDrawerSelection);
            }

            onPrepareRightNavigationDrawerMenu(mRightDrawer.getMenu());

            mDrawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, Gravity.RIGHT);
        } else {
            mDrawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, Gravity.RIGHT);
        }
    }

    protected void onPrepareRightNavigationDrawerMenu(Menu menu) {

    }

    protected void goToToplevelActivity() {
        Intent intent = getToplevelActivityIntent();
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
    }

    protected Intent getToplevelActivityIntent() {
        Gl4Application app = Gl4Application.get();
        if (app.isAuthorized()) {
            return new Intent(this, HomeActivity.class);
        } else {
            return new Intent(this, GitLabLoginActivity.class);
        }
    }

    protected SharedPreferences getPrefs() {
        return getSharedPreferences(SettingsFragment.PREF_NAME, MODE_PRIVATE);
    }

    public void addAppBarOffsetListener(AppBarLayout.OnOffsetChangedListener l) {
        mHeader.addOnOffsetChangedListener(l);
    }

    public int getAppBarTotalScrollRange() {
        return mHeader.getTotalScrollRange();
    }

    public void removeAppBarOffsetListener(AppBarLayout.OnOffsetChangedListener l) {
        mHeader.removeOnOffsetChangedListener(l);
    }

    public void collapseAppBar() {
        mHeader.setExpanded(false);
    }

    /**
     * Shows or hides the whole app bar, e.g. for a full-screen video (#259). Hidden by giving
     * it no height: when GONE, the content was still laid out below where it had been.
     */
    protected void setAppBarShown(boolean shown) {
        ViewGroup.LayoutParams lp = mHeader.getLayoutParams();
        lp.height = shown ? ViewGroup.LayoutParams.WRAP_CONTENT : 0;
        mHeader.setLayoutParams(lp);
        mHeader.setVisibility(shown ? View.VISIBLE : View.INVISIBLE);
    }

    public void setAppBarLocked(boolean locked) {
        mAppBarLocked = locked;
        updateAppBarEnabledState();
    }

    protected void addHeaderView(View view, boolean scrollable) {
        mHeader.addView(view, 1, new AppBarLayout.LayoutParams(
                AppBarLayout.LayoutParams.MATCH_PARENT,
                AppBarLayout.LayoutParams.WRAP_CONTENT));
        setAppBarChildScrollable(view, scrollable);
    }

    protected void setToolbarScrollable(boolean scrollable) {
        setAppBarChildScrollable(mToolbar, scrollable);
        mAppBarScrollable = scrollable;
        updateAppBarEnabledState();
    }

    private void updateAppBarEnabledState() {
        mHeaderBehavior.setEnabled(mAppBarScrollable && !mAppBarLocked);
    }

    private void setAppBarChildScrollable(View view, boolean scrollable) {
        AppBarLayout.LayoutParams lp = (AppBarLayout.LayoutParams) view.getLayoutParams();
        if (scrollable) {
            lp.setScrollFlags(AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS
                    | AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL);
        } else {
            lp.setScrollFlags(0);
        }
        view.setLayoutParams(lp);
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Before its parts start loading again
        holdScreenAccount();
    }

    @Override
    protected void onStart() {
        super.onStart();
        ensureContent();
        if (mContentContainer.getChildCount() == 0) {
            throw new IllegalStateException("Content view must be initialized before");
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        mDisposeOnStop.clear();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Also when only covered meanwhile: a link's account chooser switched the account and
        // then opened nothing in the app (#378)
        holdScreenAccount();
        // A connection error on view loads again once the network is back (#326)
        mNetworkReload.start();
        // The wait GitLab asked for goes on, and ends in a reload if it ended meanwhile (#350)
        if (mRateLimitRetryAt > 0) {
            mHandler.removeCallbacks(mRateLimitTick);
            mHandler.post(mRateLimitTick);
        }
    }

    @Override
    protected void onPause() {
        mNetworkReload.stop();
        mHandler.removeCallbacks(mRateLimitTick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        // Its pictures still queued aren't asked for any more (#378)
        com.gl4a.utils.AvatarHandler.forgetScreen(this);
        super.onDestroy();
    }

    @NonNull
    @Override
    public MenuInflater getMenuInflater() {
        if (mMenuInflater == null) {
            mMenuInflater = new SupportMenuInflater(
                    new ContextThemeWrapper(this, R.style.HeaderTheme));
        }
        return mMenuInflater;
    }

    @Override
    @CallSuper
    public boolean onCreateOptionsMenu(Menu menu) {
        if (!IntentUtils.isNewTaskIntent(getIntent()) && displayDetachAction()) {
            menu.add(Menu.NONE, R.id.detach, Menu.NONE, R.string.detach);
        }

        return super.onCreateOptionsMenu(menu);
    }

    public boolean displayDetachAction() {
        return false;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            Intent intent = navigateUp();
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(intent);
            } else {
                finish();
            }
            return true;
        }

        if (item.getItemId() == R.id.detach) {
            IntentUtils.startNewTask(this, getIntent());
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    @Override
    public void setContentView(int layoutResId) {
        ensureContent();
        LayoutInflater layoutInflater = LayoutInflater.from(this);
        View contentView = layoutInflater.inflate(layoutResId, mContentContainer, false);
        setContentView(contentView);
    }

    @Override
    public void setContentView(View view) {
        ensureContent();
        if (view == null) {
            throw new IllegalArgumentException("Content view can't be null");
        }

        mContentContainer.removeAllViews();
        mContentContainer.addView(view);
    }

    @Override
    public boolean onSearchRequested() {
        startActivity(SearchActivity.makeIntent(this));
        return true;
    }

    @Override
    public void onRefresh() {
        supportInvalidateOptionsMenu();
        mSwipeLayout.setRefreshing(false);
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        mDrawerLayout.closeDrawers();
        return false;
    }

    public void setRightDrawerLockedClosed(boolean locked) {
        if (!mRightDrawer.getMenu().hasVisibleItems()) {
            // right drawer isn't populated, so keep locked in any case
            locked = true;
        }
        mDrawerLayout.setDrawerLockMode(
                locked ? DrawerLayout.LOCK_MODE_LOCKED_CLOSED : DrawerLayout.LOCK_MODE_UNLOCKED,
                Gravity.RIGHT);
    }

    public void requestPermission(final String permission,
            ActivityCompat.OnRequestPermissionsResultCallback cb,
            int rationaleTextResId) {
        if (mPendingPermissionCb != null) {
            throw new IllegalStateException();
        }
        int grantResult = ActivityCompat.checkSelfPermission(this, permission);
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            cb.onRequestPermissionsResult(0, new String[] { permission }, new int[] { grantResult });
        } else {
            mPendingPermissionCb = cb;
            if (ActivityCompat.shouldShowRequestPermissionRationale(this, permission)) {
                Snackbar.make(getRootLayout(), rationaleTextResId, Snackbar.LENGTH_INDEFINITE)
                        .setAction(R.string.ok, v -> ActivityCompat.requestPermissions(
                                BaseActivity.this, new String[] { permission }, 0))
                        .show();
            } else {
                ActivityCompat.requestPermissions(this, new String[] { permission }, 0);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (mPendingPermissionCb != null) {
            mPendingPermissionCb.onRequestPermissionsResult(0, permissions, grantResults);
            mPendingPermissionCb = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (closeDrawers()) {
            return;
        }
        boolean wasStartedAsNewTask = (getIntent().getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0;
        if (wasStartedAsNewTask) {
            finishAndRemoveTask();
        } else {
            super.onBackPressed();
        }
    }

    public <T> SingleTransformer<T, T> makeLoaderSingle(int id, boolean force) {
        // Nothing loads for a screen whose account is gone (#378)
        if (mAccountGone) return upstream -> io.reactivex.Single.never();
        // Started as this screen's account: its later steps and pages too (#378)
        return upstream -> com.gl4a.utils.AccountScope.as(screenLogin(),
                        upstream.compose(RxUtils::doInBackground))
                .compose(mRxLoader.makeSingleTransformer(id, force));
    }

    /** Longest wait shown, whatever GitLab's Retry-After says (#350). */
    private static final long RATE_LIMIT_MAX_WAIT_S = 120;
    private static final long RATE_LIMIT_DEFAULT_WAIT_S = 60;

    /** Counts down the wait GitLab asked for, then loads again as Try again does (#350). */
    private void startRateLimitCountdown(ApiRequestException e) {
        Long retryAfter = e.getRetryAfterSeconds();
        long seconds = retryAfter != null ? retryAfter : RATE_LIMIT_DEFAULT_WAIT_S;
        seconds = Math.max(1, Math.min(RATE_LIMIT_MAX_WAIT_S, seconds));
        long retryAt = android.os.SystemClock.elapsedRealtime() + seconds * 1000L;
        // Several requests may be refused at once: the longest wait is kept
        mRateLimitRetryAt = Math.max(mRateLimitRetryAt, retryAt);
        mHandler.removeCallbacks(mRateLimitTick);
        onRateLimitTick();
    }

    private void stopRateLimitCountdown() {
        mRateLimitRetryAt = 0;
        mHandler.removeCallbacks(mRateLimitTick);
    }

    private void onRateLimitTick() {
        if (mRateLimitRetryAt == 0 || !mErrorShown || isFinishing()) return;
        // Counted on screen only; onResume goes on (or reloads) when it's shown again
        boolean resumed = getLifecycle().getCurrentState()
                .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED);
        long left = mRateLimitRetryAt - android.os.SystemClock.elapsedRealtime();
        if (left <= 0) {
            if (resumed) {
                setErrorViewVisibility(false, null);
                onRefresh();
            }
            return;
        }
        View error = findViewById(R.id.error);
        TextView messageView = error != null ? error.findViewById(R.id.error_message) : null;
        if (messageView != null) {
            int seconds = (int) ((left + 999) / 1000);
            messageView.setText(getString(R.string.load_failure_rate_limited_retrying, seconds));
        }
        if (resumed) {
            // On the next whole second
            long delay = left % 1000;
            mHandler.postDelayed(mRateLimitTick, delay > 0 ? delay : 1000);
        }
    }

    protected void setErrorViewVisibility(boolean visible, Throwable e) {
        View content = findViewById(R.id.content);
        View error = findViewById(R.id.error);

        // Only GitLab's "wait" is counted down; anything else shown or hidden ends it (#350)
        if (!visible || !(e instanceof ApiRequestException)
                || !((ApiRequestException) e).isRateLimited()) {
            stopRateLimitCountdown();
        }
        content.setVisibility(visible ? View.GONE : View.VISIBLE);
        mErrorShown = visible;
        mConnectionErrorShown = visible && com.gl4a.utils.NetworkReload.isConnectionError(e);
        updateSwipeToRefreshState();
        if (mConnectionErrorShown) mNetworkReload.onErrorShown(e);

        if (error == null) {
            if (!visible) {
                // It's not inflated yet and we don't want it
                // to be visible, so there's nothing to do
                return;
            }
            ViewStub errorStub = findViewById(R.id.error_stub);
            error = errorStub.inflate();

            error.findViewById(R.id.retry_button).setOnClickListener(v -> {
                setErrorViewVisibility(false, null);
                onRefresh();
            });
        }

        if (visible) {
            View retryButton = error.findViewById(R.id.retry_button);
            TextView messageView = error.findViewById(R.id.error_message);

            ApiRequestException re = e instanceof ApiRequestException ? (ApiRequestException) e : null;

            if (com.gl4a.utils.ProjectAccess.isRefused(e)) {
                // Not an error to retry: GitLab doesn't allow this for the user's role, or
                // there's nothing there for them (#304)
                messageView.setText(com.gl4a.utils.ProjectAccess.refusedMessage(this, e));
                retryButton.setVisibility(View.GONE);
            } else if (re != null && re.isRateLimited()) {
                // GitLab limits how many requests (e.g. searches) come in a short time (#294):
                // its wait is counted down, then the screen loads again; Try again stays (#350)
                retryButton.setVisibility(View.VISIBLE);
                startRateLimitCountdown(re);
            } else if (re != null && re.getMessage() != null) {
                messageView.setText(
                        getString(R.string.load_failure_explanation_with_reason, re.getMessage()));
                retryButton.setVisibility(View.VISIBLE);
            } else if (e instanceof JsonDataException) {
                messageView.setText(getString(R.string.load_failure_explanation_parsing));
                retryButton.setVisibility(View.GONE);
                View reportIssueButton = error.findViewById(R.id.report_button);
                reportIssueButton.setVisibility(View.VISIBLE);
                reportIssueButton.setOnClickListener(v -> launchIssueCreationForError(e));
            } else {
                messageView.setText(R.string.load_failure_explanation);
                retryButton.setVisibility(View.VISIBLE);
            }
            error.setVisibility(View.VISIBLE);
        } else {
            error.setVisibility(View.GONE);
        }
    }

    private void launchIssueCreationForError(Throwable e) {
        // Copy the error details to clipboard so the user can paste them into
        // any issue tracker — GitLab, GitHub, or elsewhere.
        // Hardcoding an instance URL is not appropriate for a public app where
        // different deployments use different trackers.
        String issueBody = new StringBuilder()
                .append("### Error stack trace\n")
                .append("```\n")
                .append(Log.getStackTraceString(e))
                .append("\n```")
                .toString();
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(
                    android.content.ClipData.newPlainText("OctoLab error", issueBody));
            android.widget.Toast.makeText(this,
                    R.string.error_copied_to_clipboard, android.widget.Toast.LENGTH_LONG).show();
        }
    }

    protected void onDrawerOpened(boolean right) {
    }

    protected void onDrawerClosed(boolean right) {
    }

    private void updateSwipeToRefreshState() {
        ensureContent();
        mSwipeLayout.setEnabled(mContentShown && !mErrorShown && canSwipeToRefresh());
    }

    private void setupHeaderDrawable() {
        ensureContent();

        int primaryColor = UiUtils.resolveColor(this, androidx.appcompat.R.attr.colorPrimary);
        assignBackground(mLeftDrawerHeader, primaryColor);
        assignBackground(mRightDrawerHeader, primaryColor);
        assignBackground(mHeader, primaryColor);

        int primaryDarkColor = UiUtils.resolveColor(this, androidx.appcompat.R.attr.colorPrimaryDark);
        MaterialShapeDrawable d = MaterialShapeDrawable.createWithElevationOverlay(this);
        d.setTint(primaryDarkColor);
        mDrawerLayout.setStatusBarBackground(d);
        mStatusBarDrawables.add(d);
    }

    private ObjectAnimator createTintTransition(MaterialShapeDrawable drawable, int color) {
        final ObjectAnimator animation = ObjectAnimator.ofInt(drawable,
                "tint", drawable.getTintList().getDefaultColor(), color);
        animation.setEvaluator(new ArgbEvaluator());
        return animation;
    }

    private void assignBackground(View view, int color) {
        if (view == null) {
            return;
        }
        MaterialShapeDrawable background = MaterialShapeDrawable.createWithElevationOverlay(this);
        background.setTint(color);
        view.setBackground(background);
        mHeaderDrawables.add(background);
    }

    private void setupSwipeToRefresh() {
        mSwipeLayout = findViewById(R.id.swipe_container);
        if (canSwipeToRefresh()) {
            mSwipeLayout.setOnRefreshListener(this);
            // Use accent (brand orange) for pull-to-refresh — colorPrimary is now light grey (invisible).
            mSwipeLayout.setColorSchemeColors(
                    UiUtils.resolveColor(this, R.attr.colorFab),
                    UiUtils.resolveColor(this, androidx.appcompat.R.attr.colorAccent)
            );
        }

        CoordinatorLayout.LayoutParams lp =
                (CoordinatorLayout.LayoutParams) mSwipeLayout.getLayoutParams();
        lp.setBehavior(onCreateSwipeLayoutBehavior());

        updateSwipeToRefreshState();
    }

    protected AppBarLayout.ScrollingViewBehavior onCreateSwipeLayoutBehavior() {
        return new AppBarLayout.ScrollingViewBehavior();
    }

    private void setupNavigationDrawer() {
        NavigationView leftDrawer = findViewById(R.id.left_drawer);
        applyHighlightColor(leftDrawer);
        // Rows added when it switches to the account list fade in with the rest (#316)
        if (leftDrawer != null && leftDrawer.getChildCount() > 0
                && leftDrawer.getChildAt(0) instanceof androidx.recyclerview.widget.RecyclerView) {
            ((androidx.recyclerview.widget.RecyclerView) leftDrawer.getChildAt(0))
                    .setItemAnimator(new com.gl4a.widget.TogetherItemAnimator());
        }
        mRightDrawer = findViewById(R.id.right_drawer);
        applyHighlightColor(mRightDrawer);

        mDrawerLayout = findViewById(R.id.drawer_container);
        mDrawerLayout.addDrawerListener(new DrawerLayout.DrawerListener() {
            @Override
            public void onDrawerSlide(View drawerView, float slideOffset) {
            }
            @Override
            public void onDrawerOpened(View drawerView) {
                BaseActivity.this.onDrawerOpened(drawerView == mRightDrawer);
            }
            @Override
            public void onDrawerClosed(View drawerView) {
                BaseActivity.this.onDrawerClosed(drawerView == mRightDrawer);
            }

            @Override
            public void onDrawerStateChanged(int newState) {
            }
        });

        Toolbar toolBar = findViewById(R.id.toolbar);
        setSupportActionBar(toolBar);

        int drawerMenuResId = getLeftNavigationDrawerMenuResource();
        if (drawerMenuResId != 0) {
            leftDrawer.inflateMenu(drawerMenuResId);
            leftDrawer.setNavigationItemSelectedListener(this);

            int initialLeftDrawerSelection = getInitialLeftDrawerSelection(leftDrawer.getMenu());
            if (initialLeftDrawerSelection != 0) {
                leftDrawer.setCheckedItem(initialLeftDrawerSelection);
            }

            ActionBar supportActionBar = getSupportActionBar();
            if (supportActionBar != null) {
                supportActionBar.setDisplayHomeAsUpEnabled(true);
            }

            toolBar.setNavigationIcon(new DrawerArrowDrawable(toolBar.getContext()));
            toolBar.setNavigationOnClickListener(v -> {
                int drawerLockMode = mDrawerLayout.getDrawerLockMode(GravityCompat.START);
                if (drawerLockMode != DrawerLayout.LOCK_MODE_LOCKED_CLOSED) {
                    mDrawerLayout.openDrawer(GravityCompat.START);
                }
            });

            mLeftDrawerHeader = leftDrawer.inflateHeaderView(R.layout.drawer_header_left);
            configureLeftDrawerHeader(mLeftDrawerHeader);
        } else {
            mDrawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, Gravity.LEFT);
        }

        mDrawerLayout.setDrawerShadow(R.drawable.drawer_shadow_left, Gravity.LEFT);
        mDrawerLayout.setDrawerShadow(R.drawable.drawer_shadow_right, Gravity.RIGHT);
        mDrawerLayout.setScrimColor(ContextCompat.getColor(this, R.color.drawer_scrim));

        mRightDrawerHeader = mRightDrawer.inflateHeaderView(R.layout.drawer_header_right);

        updateRightNavigationDrawer();
    }

    private void applyHighlightColor(NavigationView view) {
        ColorStateList iconTint =
                createDefaultNavigationColorStateList(android.R.attr.textColorSecondary);
        if (iconTint != null) {
            view.setItemIconTintList(iconTint);
        }
        ColorStateList textColor =
                createDefaultNavigationColorStateList(android.R.attr.textColorPrimary);
        if (textColor != null) {
            view.setItemTextColor(textColor);
        }
    }

    // similar to what NavigationView does by default,
    // but uses accent color instead of primary color
    private ColorStateList createDefaultNavigationColorStateList(int baseColorThemeAttr) {
        TypedValue value = new TypedValue();
        if (!getTheme().resolveAttribute(baseColorThemeAttr, value, true)) {
            return null;
        }
        ColorStateList baseColor = ContextCompat.getColorStateList(this, value.resourceId);
        if (!getTheme().resolveAttribute(androidx.appcompat.R.attr.colorAccent, value, true)) {
            return null;
        }
        int colorAccent = value.data;
        int defaultColor = baseColor.getDefaultColor();
        final int[] disabledStateSet = { -android.R.attr.state_enabled };
        final int[] checkedStateSet = { android.R.attr.state_checked };
        final int[][] states = { disabledStateSet, checkedStateSet, { 0 } };
        final int[] colors = {
            baseColor.getColorForState(disabledStateSet, defaultColor),
            colorAccent,
            defaultColor
        };

        return new ColorStateList(states, colors);
    }

    private void updateViewVisibility(boolean animate) {
        ensureContent();
        UiUtils.updateViewVisibility(mProgress, animate, !mContentShown);
        UiUtils.updateViewVisibility(mEmptyView, animate, mContentEmpty && mContentShown);
        UiUtils.updateViewVisibility(mContentContainer, animate, !mContentEmpty && mContentShown);
    }

    private void ensureContent() {
        if (mContentContainer != null && mProgress != null) {
            return;
        }
        mProgress = findViewById(R.id.progress);
        // Use link/interactive colour for progress bar — colorPrimary is now light grey (invisible).
        mProgressColors[0] = UiUtils.resolveColor(this, android.R.attr.textColorLink);
        mProgressColors[1] = UiUtils.resolveColor(this, android.R.attr.textColorLink);
        mProgress.setSmoothProgressDrawableColors(mProgressColors);

        mCoordinatorLayout = findViewById(R.id.coordinator_layout);
        mContentContainer = findViewById(R.id.content_container);
        mEmptyView = findViewById(android.R.id.empty);

        mHeader = findViewById(R.id.header);
        mToolbar = findViewById(R.id.toolbar);

        mHeaderBehavior = new ToggleableAppBarLayoutBehavior();
        CoordinatorLayout.LayoutParams lp =
                (CoordinatorLayout.LayoutParams) mHeader.getLayoutParams();
        lp.setBehavior(mHeaderBehavior);

        mSwipeLayout.setAppBarLayout(mHeader);

        mContentShown = true;
    }

    @Override
    public void onProvideAssistContent(AssistContent outContent) {
        Uri activityUri = getActivityUri();
        if (activityUri != null) {
            outContent.setWebUri(activityUri);
        }
    }

    protected @Nullable Uri getActivityUri() {
        return null;
    }
}
