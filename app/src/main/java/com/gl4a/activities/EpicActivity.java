package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.fragment.app.FragmentManager;

import com.gl4a.BaseActivity;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.fragment.EpicFragment;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.service.GitLabEpicService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.BookmarkActions;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.BottomSheetCompatibleScrollingViewBehavior;
import com.google.android.material.appbar.AppBarLayout;

import java.util.Locale;

/**
 * An epic (#312), with the issue page's header and timeline: its state and title above, its
 * description, child items and comments below. Read and comment; editing is for later.
 */
public class EpicActivity extends BaseActivity {
    /** @param groupPath the epic's group, e.g. "parent/child" */
    @Nullable
    public static Intent makeIntent(Context context, String groupPath, int iid) {
        return makeIntent(context, groupPath, iid, null);
    }

    @Nullable
    public static Intent makeIntent(Context context, String groupPath, int iid,
            IntentUtils.InitialCommentMarker initialComment) {
        if (groupPath == null) return null;
        return new Intent(context, EpicActivity.class)
                .putExtra("group", groupPath)
                .putExtra("number", iid)
                .putExtra("initial_comment", initialComment);
    }

    private static final int ID_LOADER_EPIC = 0;

    /** Opened from a group's /-/work_items/ link: it may be an epic or another type (#377). */
    public static final String EXTRA_ANY_TYPE = "any_type";
    private static final String STATE_WORK_ITEM_TITLE = "work_item_title";
    private static final String STATE_IS_EPIC = "is_epic";

    private String mGroupPath;
    private int mNumber;
    private IntentUtils.InitialCommentMarker mInitialComment;
    private GitLabIssue mEpic;
    // A group's own work item that isn't an epic, e.g. a group-level issue (#377): its type and
    // GitLab's reference ("Issue #22257"), and whether GitLab lets the user comment on it
    @Nullable
    private String mWorkItemTitle;
    private boolean mWorkItemCanComment;
    // Opened from a /-/work_items/ link, and whether it turned out to be an epic (#377)
    private boolean mAnyType;
    private boolean mIsEpic;
    private ViewGroup mHeader;
    private EpicFragment mFragment;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        // Its title as known before turning, not "Epic" for another type (#377)
        if (savedInstanceState != null) {
            mWorkItemTitle = savedInstanceState.getString(STATE_WORK_ITEM_TITLE);
            mIsEpic = savedInstanceState.getBoolean(STATE_IS_EPIC);
        }
        super.onCreate(savedInstanceState);
        setContentView(R.layout.frame_layout);
        setContentShown(false);

        LayoutInflater inflater =
                LayoutInflater.from(new ContextThemeWrapper(this, R.style.HeaderTheme));
        mHeader = (ViewGroup) inflater.inflate(R.layout.issue_header, null);
        mHeader.setClickable(false);
        mHeader.setVisibility(View.GONE);
        addHeaderView(mHeader, false);

        setToolbarScrollable(true);
        // Its formatted description, alongside the epic itself rather than once the page is
        // built (#366)
        EpicFragment.prefetchDescriptionEdit("group", mGroupPath, mNumber);
        loadEpic(false);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mGroupPath = extras.getString("group");
        mNumber = extras.getInt("number");
        mInitialComment = extras.getParcelable("initial_comment");
        extras.remove("initial_comment");
        mAnyType = extras.getBoolean(EXTRA_ANY_TYPE);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_WORK_ITEM_TITLE, mWorkItemTitle);
        outState.putBoolean(STATE_IS_EPIC, mIsEpic);
    }

    @NonNull
    @Override
    protected String getActionBarTitle() {
        if (mWorkItemTitle != null) return mWorkItemTitle;
        // From a /-/work_items/ link: no type until GitLab says which (#377)
        if (mAnyType && !mIsEpic) return "";
        return getString(R.string.epic) + " &" + mNumber;
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's name for the group, as on its own screen (#157)
        return com.gl4a.utils.ProjectTitles.group(this, mGroupPath);
    }

    @Override
    protected AppBarLayout.ScrollingViewBehavior onCreateSwipeLayoutBehavior() {
        return new BottomSheetCompatibleScrollingViewBehavior();
    }

    @Override
    protected Intent navigateUp() {
        return EpicListActivity.makeIntent(this, mGroupPath);
    }

    private void showUi() {
        FragmentManager fm = getSupportFragmentManager();
        EpicFragment fragment = (EpicFragment) fm.findFragmentById(R.id.details);
        if (fragment == null) {
            fragment = mWorkItemTitle != null
                    ? EpicFragment.newInstance(mEpic, mInitialComment, mWorkItemCanComment)
                    : EpicFragment.newInstance(mEpic, mInitialComment);
            fm.beginTransaction().add(R.id.details, fragment).commitAllowingStateLoss();
            mInitialComment = null;
        }
        mFragment = fragment;
        setChildScrollDelegate(fragment);

        TextView tvState = mHeader.findViewById(R.id.tv_state);
        boolean closed = "closed".equals(mEpic.state());
        tvState.setText(getString(closed ? R.string.closed : R.string.open)
                .toUpperCase(Locale.getDefault()));
        tvState.setTextColor(UiUtils.resolveColor(this,
                closed ? R.attr.colorIssueClosed : R.attr.colorIssueOpen));
        ((TextView) mHeader.findViewById(R.id.tv_title)).setText(mEpic.title());
        mHeader.setVisibility(View.VISIBLE);
        setContentShown(true);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.issue_menu, menu);
        // Closing, reopening and subscribing come later (#312 phase 2)
        menu.removeItem(R.id.issue_close);
        menu.removeItem(R.id.issue_reopen);
        menu.removeItem(R.id.subscription);
        if (mEpic == null) {
            menu.removeItem(R.id.browser);
            menu.removeItem(R.id.share);
            menu.removeItem(R.id.copy_number);
        }
        BookmarkActions.prepareMenu(this, menu, bookmarkTarget());
        return super.onCreateOptionsMenu(menu);
    }

    @Nullable
    private BookmarkActions.Target bookmarkTarget() {
        // A group work item's bookmark comes with its full support (#380)
        if (mEpic == null || mEpic.htmlUrl() == null || mWorkItemTitle != null) return null;
        // With its author, for their picture in the bookmark list, at no request (#379)
        return BookmarkActions.Target.epic(mEpic.htmlUrl(), mEpic.title(), mGroupPath, mNumber)
                .withAuthor(mEpic.user());
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (BookmarkActions.onMenuItemSelected(this, item, bookmarkTarget())) {
            return true;
        }
        int itemId = item.getItemId();
        if (itemId == R.id.share) {
            IntentUtils.share(this, mWorkItemTitle != null
                    ? getString(R.string.share_issue_subject, mNumber, mEpic.title(), mGroupPath)
                    : getString(R.string.share_epic_subject, mNumber, mEpic.title(), mGroupPath),
                    Uri.parse(mEpic.htmlUrl()));
            return true;
        } else if (itemId == R.id.browser) {
            IntentUtils.launchBrowser(this, Uri.parse(mEpic.htmlUrl()));
            return true;
        } else if (itemId == R.id.copy_number) {
            IntentUtils.copyToClipboard(this, getActionBarTitle(), String.valueOf(mNumber));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onRefresh() {
        mEpic = null;
        mWorkItemTitle = null;
        setContentShown(false);
        mHeader.setVisibility(View.GONE);
        if (mFragment != null) {
            getSupportFragmentManager().beginTransaction().remove(mFragment).commit();
            mFragment = null;
            setChildScrollDelegate(null);
        }
        supportInvalidateOptionsMenu();
        EpicFragment.prefetchDescriptionEdit("group", mGroupPath, mNumber);
        loadEpic(true);
        super.onRefresh();
    }

    @Override
    public void onBackPressed() {
        if (mFragment != null && mFragment.onBackPressed()) {
            return;
        }
        super.onBackPressed();
    }

    /**
     * What a group's /-/epics/ or /-/work_items/ number is (#377): an epic, a group's own work
     * item (its answer), or a project's work item (its project's path).
     */
    private static final class Loaded {
        @Nullable
        final GitLabIssue epic;
        @Nullable
        final java.util.Map<String, Object> workItem;

        Loaded(@Nullable GitLabIssue epic, @Nullable java.util.Map<String, Object> workItem) {
            this.epic = epic;
            this.workItem = workItem;
        }
    }

    private void loadEpic(boolean force) {
        ServiceFactory.get(GitLabEpicService.class, force)
                .getEpic(Uri.encode(mGroupPath), mNumber)
                .map(ApiHelpers::throwOnFailure)
                .map(epic -> new Loaded(epic, null))
                // A group's /-/work_items/ link may be its own issue or other work item, not an
                // epic: asked in the same load, so it's kept with it, e.g. when turned (#377);
                // a refused /-/epics/ link is one request, as before (#378)
                .onErrorResumeNext(error -> mAnyType
                        && com.gl4a.utils.ProjectAccess.isRefused(error)
                        ? notAnEpic(error) : io.reactivex.Single.error(error))
                .compose(makeLoaderSingle(ID_LOADER_EPIC, force))
                .subscribe(loaded -> {
                    if (loaded.workItem != null) {
                        openNotAnEpic(loaded.workItem);
                        return;
                    }
                    GitLabIssue epic = loaded.epic;
                    mEpic = epic;
                    boolean typeWasUnknown = mAnyType && !mIsEpic;
                    mIsEpic = true;
                    if (typeWasUnknown && getSupportActionBar() != null) {
                        getSupportActionBar().setTitle(getActionBarTitle());
                    }
                    // Its group's current path, e.g. after a move
                    String current = epic.groupPath();
                    if (current != null && !current.equals(mGroupPath)) {
                        mGroupPath = current;
                        if (getSupportActionBar() != null) {
                            getSupportActionBar().setSubtitle(getActionBarSubtitle());
                        }
                    }
                    showUi();
                    supportInvalidateOptionsMenu();
                }, this::handleLoadFailure);
    }

    /**
     * When GitLab has no such epic, what the group's work item is, the most the server can
     * say (GroupWorkItems.load); the epic's refusal when it's an epic after all or not there.
     */
    private io.reactivex.Single<Loaded> notAnEpic(Throwable epicError) {
        return com.gl4a.utils.GroupWorkItems.load(mGroupPath, mNumber)
                .map(response -> {
                    java.util.Map<String, Object> workItem =
                            com.gl4a.utils.GroupWorkItems.workItem(response);
                    if (workItem == null
                            || com.gl4a.resolver.IssueLinks.notAnEpic(response) == null) {
                        throw epicError instanceof Exception ? (Exception) epicError
                                : new RuntimeException(epicError);
                    }
                    return new Loaded(null, workItem);
                })
                .onErrorResumeNext(error -> io.reactivex.Single.error(epicError));
    }

    /**
     * A project's work item opens the issue screen; a group's own (e.g. a group-level issue)
     * shows here, with its own type and reference (#377); one a server can't say enough of
     * opens its page, as before.
     */
    private void openNotAnEpic(java.util.Map<String, Object> workItem) {
        java.util.Map<String, Object> response = java.util.Collections.singletonMap("data",
                java.util.Collections.singletonMap("group",
                        java.util.Collections.singletonMap("workItem", workItem)));
        com.gl4a.resolver.IssueLinks.NotAnEpic item =
                com.gl4a.resolver.IssueLinks.notAnEpic(new java.util.HashMap<>(response));
        int slash = item != null && item.projectPath != null
                ? item.projectPath.lastIndexOf('/') : -1;
        if (slash > 0) {
            startActivity(IssueActivity.makeIntent(this,
                    item.projectPath.substring(0, slash),
                    item.projectPath.substring(slash + 1), mNumber, mInitialComment));
            finish();
            return;
        }
        if (!com.gl4a.utils.GroupWorkItems.canShow(workItem)) {
            if (item != null && item.webUrl != null) {
                IntentUtils.openInCustomTabOrBrowser(this, Uri.parse(item.webUrl));
            }
            finish();
            return;
        }
        showGroupWorkItem(workItem);
    }

    // A group's own work item's rows, from the answer it was opened with (#377)
    @Nullable
    private com.gl4a.utils.WorkItemWidgets.Fields mWorkItemRows;

    /** A group's own work item's rows, for its page; null for an epic (#377). */
    @Nullable
    public com.gl4a.utils.WorkItemWidgets.Fields groupWorkItemRows() {
        return mWorkItemRows;
    }

    // A group's own work item's reactions, from the answer it was opened with (#377)
    @Nullable
    private java.util.List<com.gl4a.gitlab.model.GitLabAwardEmoji> mWorkItemReactions;

    /** A group's own work item's reactions, for its page; null for an epic (#377). */
    @Nullable
    public java.util.List<com.gl4a.gitlab.model.GitLabAwardEmoji> groupWorkItemReactions() {
        return mWorkItemReactions;
    }

    /** A group's own work item, e.g. a group-level issue, on this page (#377). */
    private void showGroupWorkItem(java.util.Map<String, Object> workItem) {
        mEpic = com.gl4a.ServiceFactory.moshi().adapter(GitLabIssue.class)
                .fromJsonValue(com.gl4a.utils.GroupWorkItems.toIssueJson(workItem));
        if (mEpic == null) return;
        mWorkItemRows = com.gl4a.utils.WorkItemWidgets.fieldsOfWorkItem(workItem);
        mWorkItemReactions = com.gl4a.ServiceFactory.moshi()
                .<java.util.List<com.gl4a.gitlab.model.GitLabAwardEmoji>>adapter(
                        com.squareup.moshi.Types.newParameterizedType(java.util.List.class,
                                com.gl4a.gitlab.model.GitLabAwardEmoji.class))
                .fromJsonValue(com.gl4a.utils.GroupWorkItems.awardEmojiJson(workItem));
        String type = com.gl4a.utils.GroupWorkItems.typeName(workItem);
        String reference = com.gl4a.utils.GroupWorkItems.reference(workItem);
        mWorkItemTitle = type != null ? type + " " + reference : reference;
        mWorkItemCanComment = com.gl4a.utils.GroupWorkItems.canComment(workItem);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(mWorkItemTitle);
        }
        showUi();
        // A page kept from before turning: its rows now that they're known
        if (mFragment != null) mFragment.showGroupWorkItemRows();
        supportInvalidateOptionsMenu();
    }

    @Nullable
    @Override
    protected Uri getActivityUri() {
        return mEpic != null && mEpic.htmlUrl() != null ? Uri.parse(mEpic.htmlUrl()) : null;
    }
}
