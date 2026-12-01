package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.fragment.app.Fragment;

import com.gl4a.BaseFragmentPagerActivity;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.fragment.ConfirmationDialogFragment;
import com.gl4a.fragment.MilestoneTabFragment;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.service.GitLabMilestoneService;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.Milestones;
import com.gl4a.utils.PathResolver;
import com.gl4a.utils.RxUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;

/**
 * A project or group milestone's page (#157, #327): GitLab web's content, laid out and
 * scrolling as the issue page: "Milestone %3" and the project in the toolbar, which scrolls
 * away; the status and title in the issue page's header line with its edit button, which
 * stays, as do the tabs; the dates, progress, counts, description and burn charts at the top
 * of Work items, as the issue page's description at the top of its list. In ⋯ the issue
 * page's items and GitLab's milestone actions for those who may. Opened by the milestone's
 * number (iid) where it lives, as its web address has it, for project and group milestones.
 */
public class MilestoneActivity extends BaseFragmentPagerActivity implements
        ConfirmationDialogFragment.Callback {
    /**
     * @param group whether it's a group's milestone
     * @param path the project's or group's full path
     * @param iid the milestone's number there, as in its web address (/-/milestones/3)
     */
    public static Intent makeIntent(Context context, boolean group, String path, int iid) {
        return new Intent(context, MilestoneActivity.class)
                .putExtra("group", group)
                .putExtra("path", path)
                .putExtra("iid", iid);
    }

    private static final int[] TITLES = {
        R.string.milestone_tab_work_items, R.string.milestone_tab_merge_requests,
        R.string.milestone_tab_participants, R.string.milestone_tab_labels
    };

    private static final int ID_LOADER_MILESTONE = 0;
    private static final String TAG_DELETE = "delete";
    private static final String TAG_PROMOTE = "promote";
    private static final String TAG_STATE = "opencloseconfirm";

    private final ActivityResultLauncher<Intent> mEditLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(() -> {
                setResult(RESULT_OK);
                onRefresh();
            }));

    private Milestones.Ref mRef;
    private int mIid;
    private GitLabMilestone mMilestone;
    // What GitLab lets the user do here (Milestones.canManage / canPromote)
    private boolean mCanManage;
    private boolean mCanPromote;
    private View mHeader;
    // Edit, as the issue page's edit button by the header
    private com.gl4a.widget.IssueStateTrackingFloatingActionButton mEditFab;
    // Everything the tabs show, loaded with the page (#157): the tabs take it from here, so
    // they show at once; tabs made before it arrives (e.g. restored) wait for it
    private final io.reactivex.subjects.BehaviorSubject<Milestones.PageData> mPageData =
            io.reactivex.subjects.BehaviorSubject.create();

    /** What the page shows, with the user's role there. */
    private static final class Data {
        final Milestones.PageData page;
        final boolean canManage;
        final boolean canPromote;

        Data(Milestones.PageData page, boolean canManage, boolean canPromote) {
            this.page = page;
            this.canManage = canManage;
            this.canPromote = canPromote;
        }
    }

    /** The page's data, now if loaded and again after each refresh. */
    public io.reactivex.Observable<Milestones.PageData> pageData() {
        return mPageData;
    }

    /** Whether GitLab lets the user manage this milestone (Milestones.canManage). */
    public boolean canManage() {
        return mCanManage;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The issue page's header line: the status and the title, which stays, as the tabs
        // below it; the toolbar above scrolls away, as the issue page's
        mHeader = LayoutInflater.from(new ContextThemeWrapper(this, R.style.HeaderTheme))
                .inflate(R.layout.issue_header, null);
        mHeader.setClickable(false);
        mHeader.setVisibility(View.GONE);
        addHeaderView(mHeader, false);
        setToolbarScrollable(true);
        setContentShown(false);
        loadMilestone(false);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mRef = new Milestones.Ref(extras.getBoolean("group", false), extras.getString("path"));
        mIid = extras.getInt("iid");
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        // As the issue page's "Issue #12": the milestone's number, as in its address
        return getString(R.string.milestone_kind) + " %" + mIid;
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's name for the project or group, as on its own screens (#157)
        return mRef.group ? com.gl4a.utils.ProjectTitles.group(this, mRef.path)
                : com.gl4a.utils.ProjectTitles.project(this, mRef.path);
    }

    @Override
    protected int[] getTabTitleResIds() {
        return mMilestone != null ? TITLES : null;
    }

    @Override
    protected Fragment makeFragment(int position) {
        return MilestoneTabFragment.newInstance(position, mRef, mMilestone.title());
    }

    @Override
    protected boolean fragmentNeedsRefresh(Fragment object) {
        // Made again when the milestone's title changed (an edit)
        Bundle args = object.getArguments();
        return mMilestone == null || args == null
                || !TextUtils.equals(args.getString("title"), mMilestone.title());
    }

    @Override
    protected Intent navigateUp() {
        if (mRef.group) {
            return IssueMilestoneListActivity.makeGroupIntent(this, mRef.path);
        }
        String[] ownerAndRepo = mRef.ownerAndRepo();
        return ownerAndRepo != null ? IssueMilestoneListActivity.makeIntent(this,
                ownerAndRepo[0], ownerAndRepo[1], false) : null;
    }

    @Override
    public void onRefresh() {
        loadMilestone(true);
        super.onRefresh();
    }

    private GitLabMilestoneService service(boolean force) {
        return ServiceFactory.get(GitLabMilestoneService.class, force);
    }

    private void loadMilestone(boolean force) {
        Single<Milestones.PageData> milestone = service(force)
                .list(mRef.restScope(), null, null, null, null, mIid, 1, 1)
                .map(response -> {
                    List<GitLabMilestone> found = ApiHelpers.throwOnFailure(response);
                    if (found == null || found.isEmpty()) {
                        throw new PathResolver.NotFoundException(
                                mRef.path + "/-/milestones/" + mIid);
                    }
                    return found.get(0);
                })
                // Then everything the page shows, in two GraphQL requests sent together
                .flatMap(m -> Milestones.loadPage(mRef, m));
        Single.zip(milestone, Milestones.canManage(mRef, force),
                        Milestones.canPromote(mRef, force), Data::new)
                .compose(makeLoaderSingle(ID_LOADER_MILESTONE, force))
                .subscribe(data -> {
                    boolean first = mMilestone == null;
                    mMilestone = data.page.milestone;
                    mCanManage = data.canManage;
                    mCanPromote = data.canPromote;
                    bindHeader();
                    updateFabVisibility();
                    if (first) {
                        invalidateTabs();
                    } else {
                        invalidateFragments();
                    }
                    if (getSupportActionBar() != null) {
                        getSupportActionBar().setTitle(getActionBarTitle());
                    }
                    supportInvalidateOptionsMenu();
                    setContentShown(true);
                    // After the tabs are made, so new ones and kept ones take it alike
                    mPageData.onNext(data.page);
                }, this::handleLoadFailure);
    }

    /** The header line as the issue page's: the status, as its OPEN / CLOSED, and the title. */
    private void bindHeader() {
        GitLabMilestone m = mMilestone;
        TextView state = mHeader.findViewById(R.id.tv_state);
        state.setText(Milestones.statusText(this, m).toUpperCase(java.util.Locale.getDefault()));
        // Coloured as the issue page colours its state; Expired / Upcoming as GitLab's badges
        state.setTextColor(Milestones.statusColor(this, m));
        ((TextView) mHeader.findViewById(R.id.tv_title)).setText(m.title());
        mHeader.setVisibility(View.VISIBLE);
    }

    /** The edit button for those who may edit, as the issue page's (issue_edit_fab). */
    private void updateFabVisibility() {
        boolean shouldHaveFab = mMilestone != null && mCanManage;
        androidx.coordinatorlayout.widget.CoordinatorLayout rootLayout = getRootLayout();
        if (shouldHaveFab && mEditFab == null) {
            mEditFab = (com.gl4a.widget.IssueStateTrackingFloatingActionButton)
                    getLayoutInflater().inflate(R.layout.issue_edit_fab, rootLayout, false);
            mEditFab.setOnClickListener(v -> mEditLauncher.launch(
                    IssueMilestoneEditActivity.makeEditIntent(this, mRef.group, mRef.path,
                            mMilestone)));
            rootLayout.addView(mEditFab);
        } else if (!shouldHaveFab && mEditFab != null) {
            rootLayout.removeView(mEditFab);
            mEditFab = null;
        }
        if (mEditFab != null) {
            mEditFab.setState(mMilestone.state());
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (mMilestone != null) {
            getMenuInflater().inflate(R.menu.milestone_menu, menu);
            boolean manage = mCanManage;
            // As the issue page: removed, not hidden, when not offered
            if (!manage || mMilestone.isClosed()) menu.removeItem(R.id.milestone_close);
            if (!manage || !mMilestone.isClosed()) menu.removeItem(R.id.milestone_reopen);
            if (!manage || !mCanPromote || mRef.group) menu.removeItem(R.id.milestone_promote);
            if (!manage) menu.removeItem(R.id.delete);
            if (mMilestone.webUrl == null) {
                menu.removeItem(R.id.browser);
                menu.removeItem(R.id.share);
            }
            com.gl4a.utils.BookmarkActions.prepareMenu(this, menu, bookmarkTarget());
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (mMilestone == null) return super.onOptionsItemSelected(item);
        if (com.gl4a.utils.BookmarkActions.onMenuItemSelected(this, item, bookmarkTarget())) {
            return true;
        }
        int id = item.getItemId();
        if (id == R.id.milestone_close || id == R.id.milestone_reopen) {
            // Asked first, as 1.6.4's milestone screen and the issue page's reopen
            boolean reopen = id == R.id.milestone_reopen;
            Bundle data = new Bundle();
            data.putBoolean("reopen", reopen);
            ConfirmationDialogFragment.show(this, reopen
                            ? R.string.issue_milestone_reopen_message
                            : R.string.issue_milestone_close_message,
                    reopen ? R.string.pull_request_reopen : R.string.pull_request_close,
                    data, TAG_STATE);
            return true;
        } else if (id == R.id.share) {
            IntentUtils.share(this, getString(R.string.share_milestone_subject,
                    mMilestone.title(), mRef.path), Uri.parse(mMilestone.webUrl));
            return true;
        } else if (id == R.id.milestone_promote) {
            String group = mRef.ownerAndRepo() != null ? mRef.ownerAndRepo()[0] : "";
            ConfirmationDialogFragment.show(this, getString(R.string.milestone_promote_title,
                    mMilestone.title()) + "\n\n" + getString(R.string.milestone_promote_message,
                    mMilestone.title(), group), R.string.milestone_promote_button, null,
                    TAG_PROMOTE);
            return true;
        } else if (id == R.id.delete) {
            ConfirmationDialogFragment.show(this, deleteMessage(),
                    R.string.milestone_delete_button, true, null, TAG_DELETE);
            return true;
        } else if (id == R.id.browser) {
            IntentUtils.launchBrowser(this, Uri.parse(mMilestone.webUrl));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * Bookmarked by GitLab's address for it, with its project or group below, as the issue
     * page bookmarks an issue (#157).
     */
    @Nullable
    private com.gl4a.utils.BookmarkActions.Target bookmarkTarget() {
        if (mMilestone == null || mMilestone.webUrl == null) return null;
        return com.gl4a.utils.BookmarkActions.Target.milestone(mMilestone.webUrl,
                mMilestone.title(), mRef.path);
    }

    /** GitLab's delete question, naming what the milestone is removed from. */
    private String deleteMessage() {
        String title = mMilestone.title();
        String question = getString(R.string.milestone_delete_title, title);
        int issues = mMilestone.totalIssuesCount != null ? mMilestone.totalIssuesCount : -1;
        int mergeRequests = mMilestone.mergeRequestsCount != null
                ? mMilestone.mergeRequestsCount : -1;
        String body;
        if (issues == 0 && mergeRequests == 0) {
            body = getString(R.string.milestone_delete_unused, title);
        } else if (issues >= 0 && mergeRequests >= 0) {
            body = getString(R.string.milestone_delete_used, title,
                    getResources().getQuantityString(R.plurals.milestone_delete_issues,
                            issues, issues),
                    getResources().getQuantityString(R.plurals.pull_request,
                            mergeRequests, mergeRequests));
        } else {
            body = getString(R.string.milestone_delete_unknown, title);
        }
        return question + "\n\n" + body;
    }

    @Override
    public void onConfirmed(String tag, Parcelable data) {
        if (mMilestone == null) return;
        if (TAG_STATE.equals(tag)) {
            setState(data instanceof Bundle && ((Bundle) data).getBoolean("reopen"));
        } else if (TAG_DELETE.equals(tag)) {
            deleteMilestone();
        } else if (TAG_PROMOTE.equals(tag)) {
            promoteMilestone();
        }
    }

    /** Close or reopen: state_event, never the state (#360). */
    private void setState(boolean reopen) {
        Map<String, Object> body = new HashMap<>();
        body.put("state_event", reopen ? "activate" : "close");
        String error = getString(reopen ? R.string.issue_milestone_reopen_error
                : R.string.issue_milestone_close_error);
        service(false).edit(mRef.restScope(), mMilestone.id(), body)
                .map(ApiHelpers::throwOnFailure)
                .compose(RxUtils.wrapForBackgroundTask(this,
                        reopen ? R.string.opening_msg : R.string.closing_msg, error))
                .subscribe(result -> {
                    setResult(RESULT_OK);
                    onRefresh();
                }, e -> handleActionFailure("Updating milestone failed", e));
    }

    private void deleteMilestone() {
        String error = getString(R.string.milestone_delete_failed, mMilestone.title());
        service(false).delete(mRef.restScope(), mMilestone.id())
                .map(ApiHelpers::mapToTrueOnSuccess)
                .compose(RxUtils.<Boolean>wrapForBackgroundTask(this, R.string.deleting_msg,
                        error))
                .subscribe(result -> {
                    Toast.makeText(this, R.string.milestone_deleted, Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    finish();
                }, e -> handleActionFailure("Deleting milestone failed", e));
    }

    private void promoteMilestone() {
        String title = mMilestone.title();
        service(false).promote(mRef.restScope(), mMilestone.id())
                .map(ApiHelpers::mapToTrueOnSuccess)
                .compose(RxUtils.<Boolean>wrapForBackgroundTask(this, R.string.saving_msg,
                        getString(R.string.milestone_promote_failed)))
                .subscribe(result -> {
                    Toast.makeText(this, getString(R.string.milestone_promoted, title),
                            Toast.LENGTH_LONG).show();
                    setResult(RESULT_OK);
                    finish();
                }, e -> handleActionFailure("Promoting milestone failed", e));
    }
}
