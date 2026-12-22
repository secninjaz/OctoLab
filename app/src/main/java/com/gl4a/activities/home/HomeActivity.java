package com.gl4a.activities.home;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.appcompat.app.ActionBar;

import android.text.TextUtils;
import android.util.SparseArray;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.BaseFragmentPagerActivity;
import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.GitLabLoginActivity;
import com.gl4a.activities.UserActivity;
import com.gl4a.fragment.LoginModeChooserFragment;
import com.gl4a.fragment.NotificationListFragment;
import com.gl4a.fragment.RepositoryListContainerFragment;
import com.gl4a.fragment.SettingsFragment;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabTodoService;
import com.gl4a.gitlab.service.GitLabUserService;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;

import java.util.HashMap;

public class HomeActivity extends BaseFragmentPagerActivity implements
        View.OnClickListener, RepositoryListContainerFragment.Callback,
        NotificationListFragment.ParentCallback, LoginModeChooserFragment.ParentCallback {
    public static final String EXTRA_NOTIFICATION_ACCOUNT = "notification_account";
    /** From a to-do's notification (#178): the to-do's target, opened after the account switch. */
    public static final String EXTRA_OPEN_URL = "open_url";
    /** From a to-do's notification (#178): marked done when opened, as in the To-dos list. */
    public static final String EXTRA_TODO_ID = "todo_id";

    private static final String EXTRA_RELOGIN = "relogin";

    /**
     * The active account's token was refused: the login, for that account's server, so a new
     * token replaces the old one (the same user keeps their account and settings) (#311).
     */
    public static Intent makeReloginIntent(Context context) {
        return new Intent(context, HomeActivity.class)
                .putExtra(EXTRA_RELOGIN, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private static final String EXTRA_ACCOUNT_ADDED = "account_added";

    /** Back from signing in with gitlab.com: the new account, made the active one (#70). */
    public static Intent makeAccountAddedIntent(Context context, String login) {
        return new Intent(context, HomeActivity.class)
                .putExtra(EXTRA_ACCOUNT_ADDED, login)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private void handleAccountAdded(@Nullable Intent intent) {
        String login = intent != null ? intent.getStringExtra(EXTRA_ACCOUNT_ADDED) : null;
        if (login == null) return;
        intent.removeExtra(EXTRA_ACCOUNT_ADDED);
        // Also for the same account signing in again: reloaded with its new token, as after
        // token login
        switchActiveUser(login);
    }

    private void handleRelogin(@Nullable Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_RELOGIN, false)) return;
        intent.removeExtra(EXTRA_RELOGIN);
        if (getSupportFragmentManager().findFragmentByTag("loginmode") == null) {
            LoginModeChooserFragment.newInstance().show(getSupportFragmentManager(), "loginmode");
        }
    }

    public static Intent makeIntent(Context context, @IdRes int initialPageId) {
        String initialPage = START_PAGE_MAPPING.get(initialPageId);
        Intent intent = new Intent(context, HomeActivity.class);
        if (initialPage != null) {
            intent.putExtra("initial_page", initialPage);
        }
        return intent;
    }

    private FragmentFactory mFactory;
    private ImageView mAvatarView;
    private TextView mUserExtraView;
    private TextView mUserNameView;
    private ImageView mDrawerSwitcher;
    private String mUserLogin;
    private GitLabUser mUserInfo;
    private int mSelectedFactoryId;
    private boolean mDrawerInAccountMode;
    private Menu mLeftDrawerMenu;
    // To-dos' pending count at the drawer row's right end (#290)
    private TextView mNotificationsIndicator;
    private boolean mTodoIndicatorVisible;
    private MenuItem mNotificationsMenuItem;
    // To-dos | Participating (#280): GitLab's pending to-do count (-1 unknown), and the unread
    // participating notifications per account, for the bell, the switcher and the tabs
    private int mTodoCount = -1;
    /** An account switch is restarting this screen: its parts are gone, nothing to save (#314). */
    private boolean mSwitchingAccount;
    /** This screen was restarted by an account switch and built fresh (#314). */
    private boolean mRestartedForAccount;
    /** A screen switch is moving the pager: not a tab the user chose (#284). */
    private boolean mSwitchingScreen;
    private java.util.Map<String, Integer> mParticipatingUnread = new java.util.HashMap<>();
    private TextView mParticipatingBadge;
    private View mOtherAccountsDot;
    private View mParticipatingBell;
    private final Runnable mOnParticipatingChanged = this::refreshParticipatingCounts;

    private final ActivityResultLauncher<Void> mSettingsLauncher = registerForActivityResult(
            new ActivityResultHelpers.StartSettingsContract(),
            themeChanged -> {
                if (themeChanged) {
                    goToToplevelActivity();
                    finish();
                }
            });

    private static final String STATE_KEY_FACTORY_ITEM = "factoryItem";
    private static final String STATE_KEY_ACCOUNT_SWITCH = "accountSwitch";

    private static final int ID_LOADER_USER = 0;
    private static final int ID_LOADER_NOTIFICATIONS_INDICATOR = 1;

    private static final int OTHER_ACCOUNTS_GROUP_BASE_ID = 1000;

    private final SparseArray<String> mOtherAccountLogins = new SparseArray<>();

    private static final SparseArray<String> START_PAGE_MAPPING = new SparseArray<>();
    static {
        START_PAGE_MAPPING.put(R.id.news_feed, "newsfeed");
        START_PAGE_MAPPING.put(R.id.notifications, "notifications");
        START_PAGE_MAPPING.put(R.id.my_repos, "repos");
        START_PAGE_MAPPING.put(R.id.my_issues, "issues");
        START_PAGE_MAPPING.put(R.id.my_prs, "prs");
        START_PAGE_MAPPING.put(R.id.my_gists, "gists");
        START_PAGE_MAPPING.put(R.id.pub_timeline, "timeline");
        START_PAGE_MAPPING.put(R.id.bookmarks, "bookmarks");
        START_PAGE_MAPPING.put(R.id.search, "search");
        START_PAGE_MAPPING.put(R.id.trend, "trending");
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleNotificationAccountSwitch(intent);
        handleRelogin(intent);
        handleAccountAdded(intent);
    }

    private void handleNotificationAccountSwitch(android.content.Intent intent) {
        if (intent == null) return;
        String notifAccount = intent.getStringExtra(EXTRA_NOTIFICATION_ACCOUNT);
        if (notifAccount == null) return;
        intent.removeExtra(EXTRA_NOTIFICATION_ACCOUNT);
        String active = com.gl4a.Gl4Application.get().getAuthLogin();
        if (!notifAccount.equals(active)) {
            // The home screen opens again for that account, on To-dos
            switchActiveUser(notifAccount, R.id.notifications);
            openTodoTarget(intent);
            return;
        }
        // Navigate to the notifications tab regardless.
        mSelectedFactoryId = R.id.notifications;
        switchTo(mSelectedFactoryId, getFactoryForItem(mSelectedFactoryId));
        openTodoTarget(intent);
    }

    /**
     * Opens a to-do notification's target in-app, with the to-do's account now active, and
     * marks the to-do done (#178). Without a target URL the To-dos list stays open. Every way
     * in from a notification comes here, the app running or not (#275).
     */
    private void openTodoTarget(android.content.Intent intent) {
        String url = intent.getStringExtra(EXTRA_OPEN_URL);
        long todoId = intent.getLongExtra(EXTRA_TODO_ID, -1);
        intent.removeExtra(EXTRA_OPEN_URL);
        intent.removeExtra(EXTRA_TODO_ID);
        if (todoId > 0) {
            com.gl4a.ServiceFactory.get(com.gl4a.gitlab.service.GitLabTodoService.class, false)
                    .markAsDone(todoId)
                    .subscribeOn(io.reactivex.schedulers.Schedulers.io())
                    .subscribe(response -> { }, error -> android.util.Log.d(
                            Gl4Application.LOG_TAG, "Marking to-do done failed", error));
        } else if (todoId < -1) {
            // A participating comment's notification (#267): not shown again once opened (#275),
            // and read in To-dos | Participating (#280)
            com.gl4a.worker.NotificationsWorker.handleParticipatingOpened(this, todoId);
            String login = Gl4Application.get().getAuthLogin();
            if (login != null) {
                com.gl4a.utils.ParticipatingInbox.get(this).markRead(login, -todoId);
            }
        }
        if (url != null && !url.trim().isEmpty()) {
            com.gl4a.utils.IntentUtils.openLinkInternallyOrExternally(this,
                    android.net.Uri.parse(url));
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        // If launched from a notification for a different account, switch before setting up UI.
        String notifAccount = getIntent() != null
                ? getIntent().getStringExtra(EXTRA_NOTIFICATION_ACCOUNT) : null;
        if (notifAccount != null) {
            getIntent().removeExtra(EXTRA_NOTIFICATION_ACCOUNT);
            String active = com.gl4a.Gl4Application.get().getAuthLogin();
            if (!notifAccount.equals(active)) {
                com.gl4a.Gl4Application.get().setActiveLogin(notifAccount);
            }
        }
        // Re-created (not by its own account switch): the account it had is active again
        // before it's read here, as for every screen (#378)
        if (savedInstanceState != null
                && !savedInstanceState.getBoolean(STATE_KEY_ACCOUNT_SWITCH)) {
            com.gl4a.utils.ScreenAccount.of(savedInstanceState).hold();
        }
        mUserLogin = Gl4Application.get().getAuthLogin();
        if (TextUtils.isEmpty(mUserLogin)) {
            startActivity(new Intent(this, GitLabLoginActivity.class));
            finish();
            return;
        }
        // Before any tab is picked: Assigned moved before Created (#323)
        IssueListFactory.moveRememberedTabs(getPrefs());
        NewsFeedFactory.moveRememberedTabs(getPrefs());
        if (savedInstanceState != null) {
            mSelectedFactoryId = savedInstanceState.getInt(STATE_KEY_FACTORY_ITEM);
        } else {
            mSelectedFactoryId = determineInitialPage();
        }
        mFactory = getFactoryForItem(mSelectedFactoryId);
        // Opened from a GitLab dashboard link (/dashboard/merge_requests/merged…, #375): My
        // issues / My merge requests in its state, then on its tab once the tabs are there
        int linkTab = -1;
        String linkQuery = getIntent() != null
                ? getIntent().getStringExtra(com.gl4a.resolver.ListLinkParams.EXTRA_QUERY) : null;
        if (linkQuery != null) {
            getIntent().removeExtra(com.gl4a.resolver.ListLinkParams.EXTRA_QUERY);
            if (savedInstanceState == null && mFactory instanceof IssueListFactory) {
                linkTab = ((IssueListFactory) mFactory).applyLinkParams(
                        com.gl4a.resolver.ListLinkParams.parse(linkQuery));
            }
        }

        // Restarted by an account switch: built fresh for the new account, as at a cold start,
        // only the screen kept. Android restoring the previous account's parts brought back a
        // Projects list still asking for the previous account's projects (#314).
        mRestartedForAccount = savedInstanceState != null
                && savedInstanceState.getBoolean(STATE_KEY_ACCOUNT_SWITCH);
        super.onCreate(mRestartedForAccount ? null : savedInstanceState);
        if (mRestartedForAccount) {
            // ...and the tab it had, kept for this account (#284)
            int count = getTabTitleResIds() != null ? getTabTitleResIds().length : 0;
            int tab = getPrefs().getInt(lastTabKey(mUserLogin, mSelectedFactoryId), 0);
            mSwitchingScreen = true;
            getPager().setCurrentItem(count > 0 ? Math.min(Math.max(tab, 0), count - 1) : 0,
                    false);
            mSwitchingScreen = false;
        }
        if (linkTab >= 0) {
            // Shown, not kept as the screen's last tab: a link doesn't change what's remembered
            mSwitchingScreen = true;
            selectInitialPage(linkTab);
            mSwitchingScreen = false;
        }

        ActionBar actionBar = getSupportActionBar();
        actionBar.setDisplayShowHomeEnabled(true);
        actionBar.setHomeButtonEnabled(true);

        loadUserInfo(false);
        loadNotificationIndicator(false);
        mFactory.onStartLoadingData();

        // Signed in again to an account already added: say what happened (#317)
        String replaced = Gl4Application.takeReplacedAccount();
        if (replaced != null) {
            com.google.android.material.snackbar.Snackbar.make(getRootLayout(),
                    getString(R.string.account_signed_in_again,
                            ApiHelpers.formatUsername(
                                    Gl4Application.get().getUsernameForLogin(replaced)),
                            android.net.Uri.parse(Gl4Application.get()
                                    .getInstanceUrlForLogin(replaced)).getHost()),
                    com.google.android.material.snackbar.Snackbar.LENGTH_LONG).show();
        }

        // Updated since the last start: say so, once, with What's new (#347)
        com.gl4a.activities.WhatsNewActivity.showBarIfUpdated(this);

        // Opened from a to-do's notification: go to its target (#178)
        if (savedInstanceState == null && getIntent() != null) {
            openTodoTarget(getIntent());
            handleRelogin(getIntent());
        }

        // Request POST_NOTIFICATIONS permission on first launch (Android 13+).
        // Notifications are enabled by default, so we need permission upfront.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 0);
            }
        }
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(mFactory.getTitleResId());
    }

    public void setNotificationsIndicatorVisible(boolean visible) {
        mTodoIndicatorVisible = visible;
        if (mNotificationsIndicator != null) {
            mNotificationsMenuItem.setIcon(visible
                    ? R.drawable.icon_notifications_unread
                    : R.drawable.icon_notifications);
        }
        updateTodoBadge();
    }

    /** To-dos' pending count where its dot was (#290); a dot while the count isn't known. */
    private void updateTodoBadge() {
        if (mNotificationsIndicator == null) return;
        boolean show = mTodoIndicatorVisible && mTodoCount != 0;
        mNotificationsIndicator.setVisibility(show ? View.VISIBLE : View.GONE);
        mNotificationsIndicator.setText(mTodoCount > 0 ? formatCount(mTodoCount) : "");
        mNotificationsIndicator.setContentDescription(mTodoCount > 0
                ? getString(R.string.todo_pending_badge, mTodoCount) : null);
    }

    private static String formatCount(int count) {
        return count > 999 ? "999+" : String.valueOf(count);
    }

    /**
     * Gives each drawer item without its own view at the row's end an empty one: the drawer
     * reuses rows, and a row keeps the previous item's view (e.g. an account's count on
     * Groups) unless the new item brings one (#280, #290).
     */
    private void keepRowEndsApart(Menu menu) {
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            if (item.getActionView() == null) {
                item.setActionView(new android.widget.Space(this));
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_KEY_FACTORY_ITEM, mSelectedFactoryId);
        // Not on an account switch: the screen's parts were just removed, and nothing of the
        // previous account's screen applies to the new one (Projects crashed saving its list)
        if (mSwitchingAccount) {
            outState.putBoolean(STATE_KEY_ACCOUNT_SWITCH, true);
        } else {
            mFactory.onSaveInstanceState(outState);
        }
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        if (mRestartedForAccount) {
            // Nothing of the previous account's screen is restored (#314)
            return;
        }
        super.onRestoreInstanceState(savedInstanceState);
        if (savedInstanceState != null) {
            mFactory.onRestoreInstanceState(savedInstanceState);
        }
    }

    @Override
    public void onClick(View view) {
        updateDrawerMode(!mDrawerInAccountMode);
    }

    @Override
    protected int getLeftNavigationDrawerMenuResource() {
        return R.menu.home_nav_drawer;
    }

    @Override
    protected int getInitialLeftDrawerSelection(Menu menu) {
        mLeftDrawerMenu = menu;

        mNotificationsMenuItem = menu.findItem(R.id.notifications);
        if (mNotificationsMenuItem != null) {
            View actionView = mNotificationsMenuItem.getActionView();
            mNotificationsIndicator = actionView.findViewById(R.id.count_badge);
            updateTodoBadge();
        }
        keepRowEndsApart(menu);

        return mSelectedFactoryId;
    }

    @Override
    protected int[] getRightNavigationDrawerMenuResources() {
        return mFactory.getToolDrawerMenuResIds();
    }

    @Override
    protected int getInitialRightDrawerSelection() {
        return mFactory.getInitialToolDrawerSelection();
    }

    @Override
    protected void onPrepareRightNavigationDrawerMenu(Menu menu) {
        super.onPrepareRightNavigationDrawerMenu(menu);
        mFactory.prepareToolDrawerMenu(menu);
    }

    @Override
    protected void configureLeftDrawerHeader(View header) {
        super.configureLeftDrawerHeader(header);

        mAvatarView = header.findViewById(R.id.avatar);
        mUserExtraView = header.findViewById(R.id.user_extra);
        mUserNameView = header.findViewById(R.id.user_name);

        updateUserInfo();

        mDrawerSwitcher = header.findViewById(R.id.switcher);
        mDrawerSwitcher.setVisibility(View.VISIBLE);

        mDrawerSwitcher.setOnClickListener(this);

        // Participating notifications (#280): the bell and its count, the other accounts' count
        mParticipatingBell = header.findViewById(R.id.participating_bell);
        mParticipatingBadge = header.findViewById(R.id.participating_badge);
        mOtherAccountsDot = header.findViewById(R.id.switcher_dot);
        mParticipatingBell.setVisibility(View.VISIBLE);
        mParticipatingBell.setOnClickListener(v -> openParticipating());
        updateParticipatingBadges();

        View clickableBackground = header.findViewById(R.id.drawer_header);
        clickableBackground.setOnClickListener(this);
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        super.onNavigationItemSelected(item);


        if (mFactory != null && mFactory.onDrawerItemSelected(item)) {
            return true;
        }

        int id = item.getItemId();
        FragmentFactory factory = getFactoryForItem(id);

        if (factory != null) {
            switchTo(id, factory);
            return true;
        }

        switch (id) {
            case R.id.profile:
                startActivity(UserActivity.makeIntent(this, username()));
                return true;
            case R.id.logout:
                Gl4Application.get().logout();
                goToToplevelActivity();
                finish();
                return true;
            case R.id.add_account:
                LoginModeChooserFragment.newInstance().show(getSupportFragmentManager(), "loginmode");
                return true;
            case R.id.custom_headers_item:
                // The active account's custom headers (#381)
                if (mUserLogin != null && getSupportFragmentManager()
                        .findFragmentByTag("custom_headers") == null) {
                    com.gl4a.fragment.CustomHeadersDialogFragment.forAccount(mUserLogin)
                            .show(getSupportFragmentManager(), "custom_headers");
                }
                return true;
            case R.id.settings_item:
                mSettingsLauncher.launch(null);
                return true;
        }

        int accountCount = Gl4Application.get().getAccounts().size();
        if (id >= OTHER_ACCOUNTS_GROUP_BASE_ID && id < OTHER_ACCOUNTS_GROUP_BASE_ID + accountCount) {
            String login = mOtherAccountLogins.get(id);
            if (login != null) {
                switchActiveUser(login);
            }
            return true;
        }

        return false;
    }

    @Override
    protected void onDrawerClosed(boolean right) {
        super.onDrawerClosed(right);
        if (!right) {
            updateDrawerMode(false);
        }
    }

    private void switchActiveUser(String login) {
        switchActiveUser(login, mSelectedFactoryId);
    }

    /**
     * Makes {@code login} the active account, on {@code screenId}. Switching account stays on
     * the screen and tab, which becomes the new account's last tab for the screen (#284).
     *
     * The screen restarts in place, as before, but its tabs are removed first, with their kept
     * results: a restart kept them, a previous account's error too (shown as the new one's
     * "isn't valid"), and the previous tabs stayed behind, reloading on every later switch
     * (#314). Opening a new home screen instead flashed the whole screen.
     */
    private void switchActiveUser(String login, int screenId) {
        if (screenId == mSelectedFactoryId) {
            getPrefs().edit().putInt(lastTabKey(login, screenId),
                    getPager().getCurrentItem()).apply();
        }
        Gl4Application.get().setActiveLogin(login);
        // The screen's own account from now on, so showing it again keeps this one (#378)
        adoptActiveAccount();
        mUserLogin = login;
        closeDrawers();
        // The header and to-do count for the new account, started now: the restart takes
        // over these loads instead of showing the previous account's
        loadUserInfo(true);
        loadNotificationIndicator(true);
        FragmentManager fm = getSupportFragmentManager();
        androidx.fragment.app.FragmentTransaction removal = fm.beginTransaction();
        for (Fragment fragment : fm.getFragments()) {
            removal.remove(fragment);
        }
        removal.commitNowAllowingStateLoss();
        mSelectedFactoryId = screenId;
        mSwitchingAccount = true;
        recreate();
    }

    /** The active account's GitLab username; mUserLogin is its key (#318). */
    private String username() {
        return com.gl4a.utils.Accounts.of(mUserLogin).username;
    }

    private FragmentFactory getFactoryForItem(int id) {
        switch (id) {
            case R.id.news_feed:
                return new NewsFeedFactory(this, username());
            case R.id.notifications:
                return new NotificationListFactory(this);
            case R.id.my_repos:
                return new RepositoryFactory(this, username(), getPrefs());
            case R.id.my_groups:
                return new GroupListFactory(this);
            case R.id.my_issues:
                return new IssueListFactory(this, username(), false, getPrefs());
            case R.id.my_prs:
                return new IssueListFactory(this, username(), true, getPrefs());
            case R.id.my_gists:
                return new GistFactory(this, username());
            case R.id.search:
                return new SearchFactory(this);
            case R.id.bookmarks:
                return new BookmarkFactory(this, username(), getPrefs());
            case R.id.pub_timeline:
                return new TimelineFactory(this);
            case R.id.trend:
                return new TrendingFactory(this);
        }
        return null;
    }

    @Override
    protected CharSequence getTabTitle(int position) {
        return mFactory != null ? mFactory.getTabTitle(position) : super.getTabTitle(position);
    }

    @Override
    protected int getTabBadgeCount(int position) {
        return mFactory != null ? mFactory.getTabBadgeCount(position) : 0;
    }

    @Override
    protected void onStart() {
        super.onStart();
        com.gl4a.utils.ParticipatingInbox.addListener(mOnParticipatingChanged);
        refreshParticipatingCounts();
        // Once: offer to open GitLab links in the app, if Android doesn't yet (#303)
        com.gl4a.utils.LinkHandling.promptOnce(this);
    }

    @Override
    protected void onStop() {
        com.gl4a.utils.ParticipatingInbox.removeListener(mOnParticipatingChanged);
        super.onStop();
    }

    /** Screens here are lists: GitLab refusing one says so in place, never closes it (#304). */
    @Override
    protected boolean closesOnRefusal() {
        return false;
    }

    /**
     * Its account was removed meanwhile (#378): the home screen opens again for the active
     * account, as after signing out, rather than closing the app.
     */
    @Override
    protected void onScreenAccountGone() {
        goToToplevelActivity();
        finish();
    }

    /** GitLab's count of pending to-dos; -1 if not known (yet). */
    int getTodoCount() {
        return mTodoCount;
    }

    /** The active account's unread participating notifications (#280). */
    int getParticipatingUnread() {
        Integer count = mUserLogin != null ? mParticipatingUnread.get(mUserLogin) : null;
        return count != null ? count : 0;
    }

    /** An account's count in the accounts list: its pending to-dos and unread (#290). */
    private int getAccountCount(String login) {
        Integer unread = mParticipatingUnread.get(login);
        int todos = com.gl4a.utils.TodoCounts.get(this, login);
        return (unread != null ? unread : 0) + Math.max(todos, 0);
    }

    /** Whether another account has pending to-dos or unread notifications (#290). */
    private boolean otherAccountsHaveCounts() {
        // Account keys are compared exactly: "Jay" and "jay" can be two accounts (#374)
        for (String login : Gl4Application.get().getAccounts()) {
            if (!login.equals(mUserLogin) && getAccountCount(login) > 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void setTodoCount(int count) {
        // Kept for when this account is one of the others in the accounts list (#290)
        com.gl4a.utils.TodoCounts.set(this, mUserLogin, count);
        if (count == mTodoCount) return;
        mTodoCount = count;
        updateTodoBadge();
        if (mFactory instanceof NotificationListFactory) updateTabBadges();
    }

    @Override
    public void onTodoDone() {
        if (mTodoCount > 0) setTodoCount(mTodoCount - 1);
    }

    private void refreshParticipatingCounts() {
        android.content.Context app = getApplicationContext();
        io.reactivex.Single.fromCallable(
                        () -> com.gl4a.utils.ParticipatingInbox.get(app).unreadCounts())
                .compose(com.gl4a.utils.RxUtils::doInBackground)
                .subscribe(counts -> {
                    mParticipatingUnread = counts;
                    updateParticipatingBadges();
                    if (mFactory instanceof NotificationListFactory) updateTabBadges();
                }, error -> android.util.Log.d(Gl4Application.LOG_TAG,
                        "Participating counts unavailable", error));
    }

    /** The bell's count (this account) and the switcher's (the other accounts) (#280). */
    private void updateParticipatingBadges() {
        if (mParticipatingBadge != null) {
            showBadge(mParticipatingBadge, getParticipatingUnread(),
                    R.string.participating_unread_badge);
        }
        if (mOtherAccountsDot != null) {
            // A dot on the switcher; the counts are in the accounts list (#290)
            mOtherAccountsDot.setVisibility(otherAccountsHaveCounts()
                    ? View.VISIBLE : View.GONE);
        }
        if (mDrawerInAccountMode) updateAccountBadges();
    }

    private void showBadge(TextView badge, int count, int descriptionResId) {
        badge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        badge.setText(count > 999 ? "999+" : String.valueOf(count));
        badge.setContentDescription(getString(descriptionResId, count));
    }

    /**
     * Each other account's count at its row's right end, as To-dos' (#290): its own view on
     * each account's item, so the drawer reusing a row can't leave it on another item (#280).
     */
    private void updateAccountBadges() {
        if (mLeftDrawerMenu == null) return;
        for (int i = 0; i < mOtherAccountLogins.size(); i++) {
            MenuItem item = mLeftDrawerMenu.findItem(mOtherAccountLogins.keyAt(i));
            if (item == null) continue;
            String login = mOtherAccountLogins.valueAt(i);
            int count = getAccountCount(login);
            CharSequence label = ApiHelpers.formatAccountLine(
                    Gl4Application.get().getNameForLogin(login),
                    com.gl4a.utils.Accounts.of(login).label());
            item.setTitle(label);
            if (!(item.getActionView() instanceof android.widget.FrameLayout)) {
                item.setActionView(R.layout.drawer_count_badge);
            }
            TextView badge = item.getActionView().findViewById(R.id.count_badge);
            badge.setBackgroundResource(R.drawable.count_badge_other);
            showBadge(badge, count, R.string.account_count_badge);
            androidx.core.view.MenuItemCompat.setContentDescription(item, count > 0
                    ? label + ", " + getString(R.string.account_count_badge, count)
                    : null);
        }
    }

    /** The bell: To-dos, on its Participating tab (#280). */
    private void openParticipating() {
        closeDrawers();
        if (mSelectedFactoryId != R.id.notifications) {
            MenuItem todos = mLeftDrawerMenu != null
                    ? mLeftDrawerMenu.findItem(R.id.notifications) : null;
            if (todos != null) todos.setChecked(true);
            switchTo(R.id.notifications, getFactoryForItem(R.id.notifications));
        }
        getPager().post(() -> getPager().setCurrentItem(NotificationListFactory.TAB_PARTICIPATING));
    }

    @Override
    protected int[] getTabTitleResIds() {
        return mFactory.getTabTitleResIds();
    }

    @Override
    protected int[] getHeaderColorAttrs() {
        return mFactory.getHeaderColorAttrs();
    }

    @Override
    protected Fragment makeFragment(int position) {
        return mFactory.makeFragment(position);
    }

    @Override
    protected void onFragmentInstantiated(Fragment f, int position) {
        mFactory.onFragmentInstantiated(f, position);
    }

    @Override
    protected void onFragmentDestroyed(Fragment f) {
        mFactory.onFragmentDestroyed(f);
    }

    @Override
    public void onLoginStartOauth(String instanceUrl) {
        com.gl4a.utils.OAuthLogin.start(this, instanceUrl);
    }

    @Override
    public void onLoginFinished(String token, GitLabUser user, String server) {
        // By its key: the username, or with the server when that's taken elsewhere (#318); on
        // the server the token was checked against (#378)
        switchActiveUser(Gl4Application.get().addAccount(user, token, server));
    }

    @Override
    public void onLoginFailed(Throwable error) {
        // TODO
    }

    @Override
    public void onLoginCanceled() {
        // No sign-in under way: its custom headers aren't kept (#381)
        Gl4Application.get().setSignInHeaders(null, null);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (mFactory.onCreateOptionsMenu(menu)) {
            return true;
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (mFactory.onOptionsItemSelected(item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected Intent navigateUp() {
        return getToplevelActivityIntent();
    }

    @Override
    public void onRefresh() {
        loadUserInfo(true);
        loadNotificationIndicator(true);
        mFactory.onRefresh();
        super.onRefresh();
    }

    @Override
    public void supportInvalidateOptionsMenu() {
        //noinspection StatementWithEmptyBody
        if (mFactory instanceof RepositoryFactory) {
            // happens when load is done; we ignore it to avoid closing the IME
        } else {
            super.supportInvalidateOptionsMenu();
        }
    }

    @Override
    public void onBackPressed() {
        // A screen going back within itself first, e.g. Search from a "Show all" to All (#337)
        if (mFactory != null && mFactory.onBackPressed()) {
            return;
        }
        FragmentManager fm = getSupportFragmentManager();
        if (!closeDrawers() && fm.getBackStackEntryCount() > 0) {
            fm.popBackStack();
        } else {
            int initialPage = determineInitialPage();
            if (mSelectedFactoryId != initialPage) {
                switchTo(initialPage, getFactoryForItem(initialPage));
                if (mLeftDrawerMenu != null) {
                    mLeftDrawerMenu.findItem(initialPage).setChecked(true);
                }
            } else {
                super.onBackPressed();
            }
        }
    }

    @Override
    public void initiateFilter() {
        toggleRightSideDrawer();
    }

    @Override
    protected boolean fragmentNeedsRefresh(Fragment object) {
        return true;
    }

    public void doInvalidateOptionsMenuAndToolDrawer() {
        super.supportInvalidateOptionsMenu();
        updateRightNavigationDrawer();
    }

    @Override
    public void invalidateTabs() {
        super.invalidateTabs();
    }

    @Override
    public void invalidateFragments() {
        super.invalidateFragments();
    }

    public void toggleToolDrawer() {
        toggleRightSideDrawer();
    }

    public void invalidateTitle() {
        getSupportActionBar().setTitle(mFactory.getTitleResId());
        // e.g. the current filter of Projects or Groups (#308)
        getSupportActionBar().setSubtitle(mFactory.getSubtitle());
    }

    private int determineInitialPage() {
        final String initialPage;
        if (getIntent().hasExtra("initial_page")) {
            initialPage = getIntent().getStringExtra("initial_page");
            getIntent().removeExtra("initial_page");
        } else {
            final String prefPage = getPrefs().getString(SettingsFragment.KEY_START_PAGE, "notifications");
            initialPage = TextUtils.equals(prefPage, "last")
                    ? getPrefs().getString("last_selected_home_page", "notifications")
                    : prefPage;
        }
        for (int i = 0; i < START_PAGE_MAPPING.size(); i++) {
            if (TextUtils.equals(initialPage, START_PAGE_MAPPING.valueAt(i))) {
                return START_PAGE_MAPPING.keyAt(i);
            }
        }
        return R.id.notifications;
    }

    /** Display name first, then "@username", like GitLab (#225). */
    private void updateHeaderNames(String name) {
        if (mUserNameView == null || mUserExtraView == null) return;
        boolean hasName = !TextUtils.isEmpty(name) && !name.matches("\\*+");
        String label = com.gl4a.utils.Accounts.of(mUserLogin).label();
        mUserNameView.setText(hasName ? name : label);
        mUserExtraView.setText(ApiHelpers.formatUsername(label));
        mUserExtraView.setVisibility(hasName ? View.VISIBLE : View.GONE);
    }

    private void updateUserInfo() {
        if (mUserInfo == null) {
            // Until the profile loads, the name stored for the account
            updateHeaderNames(Gl4Application.get().getNameForLogin(mUserLogin));
            // No user profile yet (network failed or still loading).
            // Use stored avatar URL and userId so the disk cache can show the
            // last-known avatar instead of falling back to initials.
            com.gl4a.Gl4Application app = com.gl4a.Gl4Application.get();
            long userId = app.getUserIdForLogin(mUserLogin);
            String storedUrl = app.getAvatarUrlForLogin(mUserLogin);
            if (mAvatarView != null && userId > 0 && storedUrl != null) {
                AvatarHandler.assignAvatar(mAvatarView, mUserLogin, userId, storedUrl);
            } else if (mAvatarView != null) {
                mAvatarView.setImageDrawable(
                        new AvatarHandler.DefaultAvatarDrawable(mUserLogin, null));
            }
            return;
        }
        if (mAvatarView != null) {
            AvatarHandler.assignAvatar(mAvatarView, mUserInfo);
        }
        updateHeaderNames(mUserInfo.name());
        mFactory.setUserInfo(mUserInfo);
    }

    private void updateDrawerMode(boolean accountMode) {
        mLeftDrawerMenu.setGroupVisible(R.id.my_items, !accountMode);
        mLeftDrawerMenu.setGroupVisible(R.id.navigation, !accountMode);
        mLeftDrawerMenu.setGroupVisible(R.id.explore, !accountMode);
        mLeftDrawerMenu.setGroupVisible(R.id.settings, !accountMode);
        mLeftDrawerMenu.setGroupVisible(R.id.account, accountMode);
        mLeftDrawerMenu.setGroupVisible(R.id.other_accounts, accountMode);
        // The active account's custom headers (#381): not for gitlab.com, which no user's
        // proxy can stand in front of
        MenuItem customHeaders = mLeftDrawerMenu.findItem(R.id.custom_headers_item);
        if (customHeaders != null) {
            customHeaders.setVisible(accountMode && mUserLogin != null
                    && !com.gl4a.utils.InstanceUrls.isGitLabCom(
                            Gl4Application.get().getInstanceUrlForLogin(mUserLogin)));
        }

        if (accountMode) {
            for (int i = 0; ; i++) {
                MenuItem item = mLeftDrawerMenu.findItem(OTHER_ACCOUNTS_GROUP_BASE_ID + i);
                if (item == null) {
                    break;
                }
                mLeftDrawerMenu.removeItem(item.getItemId());
            }
            mOtherAccountLogins.clear();

            int id = OTHER_ACCOUNTS_GROUP_BASE_ID;
            // Every account by its key, with its own user id: ids are per server, so two
            // accounts can have the same one; keys are compared exactly (#374)
            for (String login : Gl4Application.get().getAccounts()) {
                if (login.equals(mUserLogin)) {
                    continue;
                }

                CharSequence label = ApiHelpers.formatAccountLine(
                        Gl4Application.get().getNameForLogin(login),
                    com.gl4a.utils.Accounts.of(login).label());
                MenuItem item = mLeftDrawerMenu.add(R.id.other_accounts, id, Menu.NONE, label);
                mOtherAccountLogins.put(id, login);
                id++;
                AvatarHandler.assignAvatar(this, item, login,
                        Gl4Application.get().getUserIdForLogin(login));
            }
            updateAccountBadges();
        }

        mDrawerSwitcher.setImageResource(accountMode
                ? R.drawable.drop_up_arrow_white : R.drawable.drop_down_arrow_white);
        mDrawerInAccountMode = accountMode;
    }

    private void switchTo(int itemId, FragmentFactory factory) {
        if (mFactory != null) {
            mFactory.onDestroy();
        }
        mFactory = factory;
        mSelectedFactoryId = itemId;
        mFactory.setUserInfo(mUserInfo);
        mFactory.onStartLoadingData();

        getPrefs().edit()
                .putString("last_selected_home_page", START_PAGE_MAPPING.get(mSelectedFactoryId))
                .apply();

        setErrorViewVisibility(false, null);
        updateRightNavigationDrawer();
        super.supportInvalidateOptionsMenu();
        getSupportFragmentManager().popBackStackImmediate(null,
                FragmentManager.POP_BACK_STACK_INCLUSIVE);
        invalidateTitle();
        // The screen's own last tab for this account, not the previous screen's tab (#284)
        mSwitchingScreen = true;
        invalidateTabs();
        int count = getTabTitleResIds() != null ? getTabTitleResIds().length : 0;
        int tab = getPrefs().getInt(lastTabKey(mUserLogin, itemId), 0);
        getPager().setCurrentItem(count > 0 ? Math.min(Math.max(tab, 0), count - 1) : 0, false);
        mSwitchingScreen = false;
    }

    /** Where a screen's last tab is kept, per account (#284). */
    private String lastTabKey(String login, int itemId) {
        String screen;
        try {
            screen = getResources().getResourceEntryName(itemId);
        } catch (android.content.res.Resources.NotFoundException e) {
            screen = String.valueOf(itemId);
        }
        return "last_tab_" + login + "_" + screen;
    }

    @Override
    public void onPageSelected(int position) {
        super.onPageSelected(position);
        // Remembered as the screen's last tab for the account, also across restarts (#284);
        // not while a screen switch moves the pager
        if (!mSwitchingScreen && mUserLogin != null && mFactory != null) {
            getPrefs().edit().putInt(lastTabKey(mUserLogin, mSelectedFactoryId), position)
                    .apply();
        }
    }

    private void loadUserInfo(boolean force) {
        GitLabUserService service = ServiceFactory.get(GitLabUserService.class, force);
        // The account asked for: its answer is kept for it, not for whichever account is
        // active when it arrives (#374), and, as the to-do count, isn't shown for another
        String login = mUserLogin;
        service.getCurrentUser()
                .map(ApiHelpers::throwOnFailure)
                .compose(makeLoaderSingle(ID_LOADER_USER, force))
                .subscribe(result -> {
                    Gl4Application.get().setAccountInfo(login, result);
                    if (login == null || !login.equals(mUserLogin)) return;
                    mUserInfo = result;
                    updateUserInfo();
                }, this::handleLoadFailure);
    }

    private void loadNotificationIndicator(boolean force) {
        // Use GitLabTodoService to check for pending todos (equivalent to unread notifications)
        GitLabTodoService service = ServiceFactory.get(GitLabTodoService.class, force, 1);
        // The account asked for: its count isn't kept for another after a switch (#282, #290)
        String login = mUserLogin;
        // GitLab's own count of them comes with the answer, for the To-dos tab (#280)
        service.listTodosByState("pending", 1, 1)
                .map(response -> com.gl4a.utils.TodoCounts.fromResponse(response,
                        ApiHelpers.throwOnFailure(response)))
                .compose(makeLoaderSingle(ID_LOADER_NOTIFICATIONS_INDICATOR, force))
                .subscribe(count -> {
                    if (login == null || !login.equals(mUserLogin)) return;
                    setTodoCount(count);
                    setNotificationsIndicatorVisible(count != 0);
                }, this::handleLoadFailure);
    }
}
