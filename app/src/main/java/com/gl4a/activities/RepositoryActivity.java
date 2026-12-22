package com.gl4a.activities;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.core.util.Pair;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.BaseFragmentPagerActivity;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.db.BookmarksProvider;
import com.gl4a.fragment.CommitListFragment;
import com.gl4a.fragment.ContentListContainerFragment;
import com.gl4a.fragment.RepositoryEventListFragment;
import com.gl4a.fragment.RepositoryFragment;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.DownloadUtils;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.RxUtils;
import com.gl4a.gitlab.model.GitLabBranch;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.model.GitLabTag;
import com.gl4a.gitlab.service.GitLabProjectService;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;

public class RepositoryActivity extends BaseFragmentPagerActivity implements
        CommitListFragment.ContextSelectionCallback,
        ContentListContainerFragment.CommitSelectionCallback {
    public static Intent makeIntent(Context context, GitLabProject repo) {
        return makeIntent(context, repo, null);
    }

    public static Intent makeIntent(Context context, GitLabProject repo, String ref) {
        // Prefer pathWithNamespace (e.g. "compliance/all-teams") to derive owner and repo path.
        // repo.name() returns the display name ("All Teams") which may contain spaces/capitals
        // and cannot be used as a URL path segment.
        String repoPath;
        String owner;
        if (repo.pathWithNamespace != null && repo.pathWithNamespace.contains("/")) {
            int slash = repo.pathWithNamespace.lastIndexOf('/');
            owner    = repo.pathWithNamespace.substring(0, slash);
            repoPath = repo.pathWithNamespace.substring(slash + 1);
        } else if (repo.path != null && !repo.path.isEmpty()) {
            repoPath = repo.path;
            com.gl4a.gitlab.model.GitLabUser ownerUser = repo.owner();
            if (ownerUser != null && ownerUser.login() != null) {
                owner = ownerUser.login();
            } else if (repo.namespace != null && repo.namespace.path != null) {
                owner = repo.namespace.path;
            } else {
                owner = "";
            }
        } else {
            repoPath = repo.name();
            owner = "";
        }
        return makeIntent(context, owner, repoPath, ref);
    }

    public static Intent makeIntent(Context context, String repoOwner, String repoName) {
        return makeIntent(context, repoOwner, repoName, null);
    }

    public static Intent makeIntent(Context context, String repoOwner, String repoName, String ref) {
        return makeIntent(context, repoOwner, repoName, ref, null, PAGE_REPO_OVERVIEW);
    }

    public static Intent makeIntent(Context context, String repoOwner, String repoName, String ref,
            String initialPath, int initialPage) {
        if (TextUtils.isEmpty(ref)) {
            ref = null;
        }
        return new Intent(context, RepositoryActivity.class)
                .putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("ref", ref)
                .putExtra("initial_path", initialPath)
                .putExtra("initial_page", initialPage);
    }

    private static final String STATE_KEY_SELECTED_REF = "selected_ref";

    private static final int ID_LOADER_REPO = 0;

    public static final int PAGE_REPO_OVERVIEW = 0;
    public static final int PAGE_FILES = 1;
    public static final int PAGE_COMMITS = 2;
    public static final int PAGE_ACTIVITY = 3;

    private static final int[] TITLES = new int[] {
        R.string.about, R.string.repo_files, R.string.commits, R.string.repo_activity
    };

    /**
     * The pages shown, as PAGE_ ids: without code access for the user's role (e.g. a Guest
     * on a private project) Files and Commits aren't shown, as on GitLab web (#304).
     */
    private int[] pages() {
        return com.gl4a.utils.ProjectAccess.canReadCode(mRepository)
                ? new int[] { PAGE_REPO_OVERVIEW, PAGE_FILES, PAGE_COMMITS, PAGE_ACTIVITY }
                : new int[] { PAGE_REPO_OVERVIEW, PAGE_ACTIVITY };
    }

    /** The page id at a tab position. */
    private int pageAt(int position) {
        int[] pages = pages();
        return position >= 0 && position < pages.length ? pages[position] : -1;
    }

    /** The tab position of a page id, or -1 if it isn't shown. */
    private int positionOf(int page) {
        int[] pages = pages();
        for (int i = 0; i < pages.length; i++) if (pages[i] == page) return i;
        return -1;
    }

    private String mRepoOwner;
    private String mRepoName;
    private ActionBar mActionBar;
    private int mInitialPage;
    private String mInitialPath;

    private GitLabProject mRepository;
    private List<GitLabBranch> mBranches;
    private List<GitLabBranch> mTags;
    private String mSelectedRef;

    private RepositoryFragment mRepositoryFragment;
    private ContentListContainerFragment mContentListFragment;
    private CommitListFragment mCommitListFragment;
    private RepositoryEventListFragment mActivityFragment;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The debug log's timings of the overview count from here (#398)
        com.gl4a.utils.ProjectOverview.projectOpened();

        if (savedInstanceState != null) {
            mSelectedRef = savedInstanceState.getString(STATE_KEY_SELECTED_REF);
        } else {
            // Opening the project shows it as it is now, as before (#350)
            com.gl4a.utils.ProjectOverview.forget(mRepoOwner + "/" + mRepoName);
        }

        mActionBar = getSupportActionBar();
        mActionBar.setTitle(mRepoOwner + "/" + mRepoName); // placeholder until repo loads
        mActionBar.setDisplayHomeAsUpEnabled(true);

        setContentShown(false);

        loadRepository();
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mRepoOwner = extras.getString("owner");
        mRepoName = extras.getString("repo");
        mSelectedRef = extras.getString("ref");
        mInitialPage = extras.getInt("initial_page", -1);
        mInitialPath = extras.getString("initial_path");
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_KEY_SELECTED_REF, mSelectedRef);
    }

    @Override
    public void onCommitSelectedAsBase(GitLabCommit commit) {
        setSelectedRef(commit.sha());
    }

    @Override
    public boolean baseSelectionAllowed() {
        return true;
    }

    private void updateTitle() {
        // The repository may have been moved or renamed, so we want to make sure that
        // the title matches the current name of the repository
        mActionBar.setTitle(mRepository.displayName());

        // No branch for a role without code access, as on GitLab web (#304)
        mActionBar.setSubtitle(com.gl4a.utils.ProjectAccess.canReadCode(mRepository)
                ? getCurrentRef() : null);
        invalidateFragments();
    }

    private String getCurrentRef() {
        if (!TextUtils.isEmpty(mSelectedRef)) {
            return mSelectedRef;
        }
        return mRepository != null ? mRepository.defaultBranch() : "";
    }

    /** The title the screen shows, as bookmarks of projects were always named. */
    private String bookmarkName() {
        CharSequence title = mActionBar.getTitle();
        return title != null ? title.toString() : mRepoName;
    }

    private String getBookmarkUrl() {
        if (mRepository == null) {
            // None while it closes for a gone account (#378)
            String server = com.gl4a.utils.ScreenAccount.serverOf(this);
            return server != null ? server + "/" + mRepoOwner + "/" + mRepoName : null;
        }
        String url = mRepository.htmlUrl();
        String ref = getCurrentRef();
        return ref.equals(mRepository.defaultBranch()) ? url : url + "/-/tree/" + ref;
    }

    @Override
    protected int[] getTabTitleResIds() {
        if (mRepository == null) return null;
        int[] pages = pages();
        int[] titles = new int[pages.length];
        for (int i = 0; i < pages.length; i++) titles[i] = TITLES[pages[i]];
        return titles;
    }

    @Override
    protected Fragment makeFragment(int position) {
        switch (pageAt(position)) {
            case PAGE_REPO_OVERVIEW:
                return RepositoryFragment.newInstance(mRepository, mSelectedRef);
            case PAGE_FILES:
                Fragment f = ContentListContainerFragment.newInstance(mRepository,
                        mSelectedRef, mInitialPath);
                mInitialPath = null;
                return f;
            case PAGE_COMMITS:
                return CommitListFragment.newInstance(mRepository, mSelectedRef);
            case PAGE_ACTIVITY:
                return RepositoryEventListFragment.newInstance(mRepository);
        }
        return null;
    }

    @Override
    protected void onFragmentInstantiated(Fragment f, int position) {
        switch (pageAt(position)) {
            case PAGE_REPO_OVERVIEW: mRepositoryFragment = (RepositoryFragment) f; break;
            case PAGE_FILES: mContentListFragment = (ContentListContainerFragment) f; break;
            case PAGE_COMMITS: mCommitListFragment = (CommitListFragment) f; break;
            case PAGE_ACTIVITY: mActivityFragment = (RepositoryEventListFragment) f; break;
        }
    }

    @Override
    protected void onFragmentDestroyed(Fragment f) {
        if (f == mRepositoryFragment) {
            mRepositoryFragment = null;
        } else if (f == mContentListFragment) {
            mContentListFragment = null;
        } else if (f == mCommitListFragment) {
            mCommitListFragment = null;
        } else if (f == mActivityFragment) {
            mActivityFragment = null;
        }
    }

    @Override
    protected boolean fragmentNeedsRefresh(Fragment fragment) {
        if (fragment instanceof CommitListFragment && mCommitListFragment == null) {
            return true;
        } else if (fragment instanceof ContentListContainerFragment
                && mContentListFragment == null) {
            return true;
        } else if (fragment instanceof RepositoryFragment && mRepositoryFragment == null) {
            return true;
        } else if (fragment instanceof RepositoryEventListFragment && mActivityFragment == null) {
            return true;
        }
        return false;
    }

    @Override
    public void onRefresh() {
        // The tabs ask GitLab again, in one query they share (#350)
        com.gl4a.utils.ProjectOverview.forget(mRepository != null
                ? mRepository.pathWithNamespace : mRepoOwner + "/" + mRepoName);
        mRepositoryFragment = null;
        mContentListFragment = null;
        mActivityFragment = null;
        mRepository = null;
        mBranches = null;
        mTags = null;
        clearRefDependentFragments();
        setContentShown(false);
        invalidateTabs();
        loadRepository();
        super.onRefresh();
    }

    @Override
    public void onBackPressed() {
        if (mContentListFragment != null) {
            if (getPager().getCurrentItem() == positionOf(PAGE_FILES)
                    && mContentListFragment.handleBackPress()) {
                return;
            }
        }
        super.onBackPressed();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.repo_menu, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        if (mRepository == null) {
            menu.removeItem(R.id.ref);
            menu.removeItem(R.id.bookmark);
            menu.removeItem(R.id.zip_download);
        } else {
            if (!com.gl4a.utils.ProjectAccess.canReadCode(mRepository)) {
                // No code for the user's role: no branches, code search or download (#304)
                menu.removeItem(R.id.ref);
                menu.removeItem(R.id.search);
                menu.removeItem(R.id.zip_download);
            }
            String bookmarkUrl = getBookmarkUrl();
            com.gl4a.utils.BookmarkActions.prepareMenu(this, menu, bookmarkUrl == null ? null
                    : new com.gl4a.utils.BookmarkActions.Target(
                    BookmarksProvider.Columns.TYPE_REPO, bookmarkUrl,
                    bookmarkName(), getCurrentRef(), mRepository.id, mRepository.avatarUrl));
        }

        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    protected Intent navigateUp() {
        return UserActivity.makeIntent(this, mRepoOwner);
    }

    @Override
    public boolean displayDetachAction() {
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        Uri url = IntentUtils.createBaseUriForRepo(mRepoOwner, mRepoName).build();
        switch (item.getItemId()) {
            case R.id.ref:
                loadOrShowRefSelection();
                return true;
            case R.id.share:
                IntentUtils.share(this, mRepoOwner + "/" + mRepoName, url);
                return true;
            case R.id.browser:
                IntentUtils.launchBrowser(this, url);
                return true;
            case R.id.search:
                // This project's code on the branch shown, GitLab's in-project search: GitHub's
                // "repo:" in an app-wide search needed advanced search and searched everywhere
                // (#295)
                if (mRepository != null) {
                    startActivity(SearchActivity.makeProjectCodeIntent(this, mRepository.id,
                            mRepository.displayName(), getCurrentRef()));
                }
                return true;
            case R.id.bookmark: {
                String bookmarkUrl = getBookmarkUrl();
                return bookmarkUrl != null && com.gl4a.utils.BookmarkActions.onMenuItemSelected(
                        this, item, new com.gl4a.utils.BookmarkActions.Target(
                                BookmarksProvider.Columns.TYPE_REPO, bookmarkUrl,
                                bookmarkName(), getCurrentRef(),
                                mRepository != null ? mRepository.id : 0,
                                mRepository != null ? mRepository.avatarUrl : null));
            }
            case R.id.zip_download: {
                // The API archive with the account token; the web link needs a browser login
                // and failed for private projects (#245)
                // On this screen's server, also in split screen (#378)
                String server = com.gl4a.utils.ScreenAccount.serverOf(this);
                if (server == null) return true;
                final String zipUrl = server + "/api/v4/projects/"
                        + mRepository.id() + "/repository/archive.zip?sha="
                        + Uri.encode(getCurrentRef());
                DownloadUtils.enqueueAuthenticatedDownload(this, zipUrl,
                        mRepoName + "-" + getCurrentRef() + ".zip", "application/zip", null);
                return true;
            }
        }
        return super.onOptionsItemSelected(item);
    }

    private void showRefSelectionDialog() {
        BranchSelectionDialogFragment.newInstance(
                mBranches != null ? mBranches : new ArrayList<>(),
                mTags != null ? mTags : new ArrayList<>(),
                mSelectedRef,
                mRepository.defaultBranch())
                .show(getSupportFragmentManager(), "branchselection");
    }

    private void setSelectedRef(String selectedRef) {
        mSelectedRef = selectedRef;
        clearRefDependentFragments();
        updateTitle();
    }

    private void clearRefDependentFragments() {
        if (mRepositoryFragment != null) {
            mRepositoryFragment.setRef(mSelectedRef);
        }
        if (mContentListFragment != null) {
            mContentListFragment.setRef(mSelectedRef);
        }
        mCommitListFragment = null;
    }

    private void loadRepository() {
        // We always skip the cache in this case, since the project endpoint may change open issues count etc.
        boolean skipCache = true;
        // Asks GitLab, and keeps the answer for the screens that follow (#333)
        // With the licence for About's shortcut, in the same request (#350)
        com.gl4a.utils.ProjectLookup.byPath(
                URLEncoder.encode(mRepoOwner + "/" + mRepoName, StandardCharsets.UTF_8), skipCache,
                true)
                .map(ApiHelpers::throwOnFailure)
                .compose(makeLoaderSingle(ID_LOADER_REPO, skipCache))
                .subscribe(result -> {
                    mRepository = result;
                    // Re-derive owner/name from pathWithNamespace so deeply nested groups
                    // (e.g. "it/int/proxmox") are always represented correctly, regardless
                    // of what was passed in the intent extras.
                    if (result.pathWithNamespace != null && result.pathWithNamespace.contains("/")) {
                        int slash = result.pathWithNamespace.lastIndexOf('/');
                        mRepoOwner = result.pathWithNamespace.substring(0, slash);
                        mRepoName  = result.pathWithNamespace.substring(slash + 1);
                    }
                    updateTitle();
                    invalidateTabs();
                    // Apply initial page selection first time the repo is loaded
                    // A page the role doesn't show (e.g. Files from a link) opens on About
                    if (mInitialPage >= PAGE_REPO_OVERVIEW && mInitialPage <= PAGE_ACTIVITY) {
                        selectInitialPage(Math.max(positionOf(mInitialPage), 0));
                        mInitialPage = -1;
                    }
                    setContentShown(true);
                    supportInvalidateOptionsMenu();
                }, this::openGroupOrFail);
    }

    /**
     * A link to a subgroup (/group/subgroup) looks like one to a project: when GitLab has no
     * such project, the shared resolver finds what the path is and opens that (#306, #307).
     */
    private void openGroupOrFail(Throwable error) {
        boolean notFound = false;
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof com.gl4a.ApiRequestException) {
                notFound = ((com.gl4a.ApiRequestException) t).getStatus() == 404;
                break;
            }
        }
        if (!notFound) {
            handleLoadFailure(error);
            return;
        }
        String path = mRepoOwner + "/" + mRepoName;
        registerTemporarySubscription(com.gl4a.utils.PathResolver.resolve(path,
                        com.gl4a.utils.PathResolver.Kind.PROJECT)
                .compose(RxUtils::doInBackground)
                .subscribe(kind -> {
                    Intent intent = com.gl4a.utils.PathResolver.intentFor(this, kind, path);
                    if (intent != null) {
                        startActivity(intent);
                        finish();
                    } else {
                        handleLoadFailure(error);
                    }
                }, resolveError -> handleLoadFailure(error)));
    }

    private void loadOrShowRefSelection() {
        if (mBranches != null) {
            showRefSelectionDialog();
        } else {
            GitLabProjectService projectService =
                    ServiceFactory.getForFullPagedLists(GitLabProjectService.class, false);
            long projectId = mRepository.id();

            // Every page: a project can have more than 100 branches or tags (#269)
            // As GitLab web lists them: the default branch, then the newest first (#298)
            String defaultBranch = mRepository.defaultBranch();
            Single<List<GitLabBranch>> branchSingle = ApiHelpers.<GitLabBranch>allPages(
                            page -> projectService.getBranchesNewestFirst(projectId, page, 100))
                    .map(branches -> {
                        List<GitLabBranch> ordered = new ArrayList<>(branches);
                        for (int i = 0; i < ordered.size(); i++) {
                            if (ordered.get(i).name != null
                                    && ordered.get(i).name.equals(defaultBranch)) {
                                ordered.add(0, ordered.remove(i));
                                break;
                            }
                        }
                        return ordered;
                    })
                    .subscribeOn(Schedulers.io());
            // GitLab tags use GitLabTag, convert to GitLabBranch-compatible wrapper list
            Single<List<GitLabBranch>> tagSingle = ApiHelpers.<GitLabTag>allPages(
                            page -> projectService.getTags(projectId, page, 100))
                    .map(tags -> {
                        List<GitLabBranch> branchLike = new ArrayList<>();
                        for (GitLabTag t : tags) {
                            GitLabBranch b = new GitLabBranch();
                            b.name = t.name;
                            b.commit = t.commit;
                            branchLike.add(b);
                        }
                        return branchLike;
                    })
                    .subscribeOn(Schedulers.io());

            registerTemporarySubscription(Single.zip(branchSingle, tagSingle, Pair::create)
                    .compose(RxUtils::doInBackground)
                    .compose(RxUtils.wrapWithProgressDialog(this, R.string.loading_msg))
                    .subscribe(result -> {
                        mBranches = result.first;
                        mTags = result.second;
                        showRefSelectionDialog();
                    }, error -> {
                        // Branches GitLab refuses for the role: said so, the screen stays (#304)
                        if (com.gl4a.utils.ProjectAccess.isRefused(error)) {
                            android.widget.Toast.makeText(this, com.gl4a.utils.ProjectAccess
                                    .refusedMessage(this, error), android.widget.Toast.LENGTH_LONG)
                                    .show();
                        } else {
                            handleLoadFailure(error);
                        }
                    }));
        }
    }

    public static class BranchSelectionDialogFragment extends DialogFragment {
        public static BranchSelectionDialogFragment newInstance(List<GitLabBranch> branches,
                List<GitLabBranch> tags, String selectedRef, String defaultBranch) {
            Bundle args = new Bundle();
            // Serialise as name strings since GitLabBranch is not Parcelable
            ArrayList<String> branchNames = new ArrayList<>();
            for (GitLabBranch b : branches) branchNames.add(b.name());
            ArrayList<String> tagNames = new ArrayList<>();
            for (GitLabBranch t : tags) tagNames.add(t.name());
            args.putStringArrayList("branches", branchNames);
            args.putStringArrayList("tags", tagNames);
            // The protected ones, badged as on GitLab web (#298)
            ArrayList<String> protectedNames = new ArrayList<>();
            for (GitLabBranch b : branches) if (b.isProtected) protectedNames.add(b.name());
            args.putStringArrayList("protected", protectedNames);
            args.putString("selectedRef", selectedRef);
            args.putString("defaultBranch", defaultBranch);

            BranchSelectionDialogFragment f = new BranchSelectionDialogFragment();
            f.setArguments(args);
            return f;
        }

        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            Bundle args = getArguments();
            List<String> branches = args.getStringArrayList("branches");
            List<String> tags = args.getStringArrayList("tags");
            String selectedRef = args.getString("selectedRef");
            String defaultBranch = args.getString("defaultBranch");

            final BranchAndTagAdapter adapter = new BranchAndTagAdapter(getContext(),
                    branches, tags, defaultBranch, args.getStringArrayList("protected"));
            int current = -1, master = -1, count = adapter.getCount();

            for (int i = 0; i < count; i++) {
                String itemName = adapter.getItem(i);
                if (itemName.equals(selectedRef)) {
                    current = i;
                }
                if (itemName.equals(defaultBranch)) {
                    master = i;
                }
            }
            if (selectedRef == null && current == -1) {
                current = master;
            }

            final RepositoryActivity activity = (RepositoryActivity) getActivity();
            return new AlertDialog.Builder(activity)
                    .setCancelable(true)
                    .setTitle(R.string.repo_select_ref_dialog_title)
                    .setSingleChoiceItems(adapter, current, (dialog, which) -> {
                        activity.setSelectedRef(adapter.getItem(which));
                        dialog.dismiss();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .create();
        }
    }

    private static class BranchAndTagAdapter extends BaseAdapter {
        private final ArrayList<String> mItems;
        private final LayoutInflater mInflater;
        private final int mFirstTagIndex;

        @androidx.annotation.Nullable private final String mDefaultBranch;
        private final java.util.Set<String> mProtected = new java.util.HashSet<>();

        public BranchAndTagAdapter(Context context, List<String> branches, List<String> tags,
                @androidx.annotation.Nullable String defaultBranch,
                @androidx.annotation.Nullable List<String> protectedBranches) {
            mDefaultBranch = defaultBranch;
            if (protectedBranches != null) mProtected.addAll(protectedBranches);
            mItems = new ArrayList<>();
            mItems.addAll(branches);
            mItems.addAll(tags);
            mFirstTagIndex = branches.size();
            mInflater = LayoutInflater.from(context);
        }

        @Override
        public int getCount() {
            return mItems.size();
        }

        @Override
        public String getItem(int position) {
            return mItems.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                convertView = mInflater.inflate(R.layout.row_branch, parent, false);
            }
            ImageView icon = convertView.findViewById(R.id.icon);
            TextView title = convertView.findViewById(R.id.title);

            icon.setImageResource(position >= mFirstTagIndex ? R.drawable.tag : R.drawable.branch);
            String name = mItems.get(position);
            title.setText(name);
            boolean branch = position < mFirstTagIndex;
            convertView.findViewById(R.id.tv_default).setVisibility(
                    branch && name.equals(mDefaultBranch) ? View.VISIBLE : View.GONE);
            convertView.findViewById(R.id.tv_protected).setVisibility(
                    branch && mProtected.contains(name) ? View.VISIBLE : View.GONE);

            return convertView;
        }
    }
}
