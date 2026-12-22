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
package com.gl4a.fragment;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import androidx.annotation.NonNull;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;

import io.reactivex.schedulers.Schedulers;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.CollaboratorListActivity;
import com.gl4a.activities.ContributorListActivity;
import com.gl4a.activities.ForkListActivity;
import com.gl4a.activities.IssueListActivity;
import com.gl4a.activities.ReleaseListActivity;
import com.gl4a.activities.RepositoryActivity;
import com.gl4a.activities.StargazerListActivity;
import com.gl4a.activities.WikiListActivity;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.service.GitLabProjectService;
import com.gl4a.gitlab.service.GitLabRepositoryService;
import com.gl4a.gitlab.service.GitLabMergeRequestService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AppFonts;
import com.gl4a.utils.HttpImageGetter;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.utils.VisibilityLevels;
import com.gl4a.widget.OverviewRow;

import java.net.HttpURLConnection;
import java.util.Locale;
import java.util.Optional;

import io.reactivex.Single;
import retrofit2.Response;

public class RepositoryFragment extends LoadingFragmentBase implements
        OverviewRow.OnIconClickListener {
    public static RepositoryFragment newInstance(GitLabProject repository, String ref) {
        RepositoryFragment f = new RepositoryFragment();

        Bundle args = new Bundle();
        args.putParcelable("repo", repository);
        args.putString("ref", ref);
        f.setArguments(args);

        return f;
    }

    private static final int ID_LOADER_README = 0;
    private static final int ID_LOADER_MR_COUNT = 1;
    private static final int ID_LOADER_STARRING = 2;
    private static final int ID_LOADER_LANGUAGES = 3;
    private static final int ID_LOADER_LICENSE = 4;
    private static final int ID_LOADER_TOP_FILES = 5;
    private static final int ID_LOADER_LAST_COMMIT = 6;

    private static final String STATE_KEY_IS_README_EXPANDED = "is_readme_expanded";
    private static final String STATE_KEY_IS_README_LOADED = "is_readme_loaded";

    private GitLabProject mRepository;
    // The last commit's pipeline status (#398): one status request, after the row shows
    private final com.gl4a.utils.CommitPipelines mPipelines =
            new com.gl4a.utils.CommitPipelines();
    private View mContentView;
    private OverviewRow mWatcherRow;
    private OverviewRow mStarsRow;
    private String mRef;
    private HttpImageGetter mImageGetter;
    private WebView mReadmeView;
    private View mLoadingView;
    private TextView mReadmeTitleView;
    private Boolean mIsStarring = null;
    private boolean mIsReadmeLoaded = false;
    private boolean mIsReadmeExpanded = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mRepository = getArguments().getParcelable("repo");
        mRef = getArguments().getString("ref");
        if (mRepository == null) {
            handleLoadFailure(new NullPointerException("Repository is null"));
            return;
        }
    }

    @Override
    protected View onCreateContentView(LayoutInflater inflater, ViewGroup parent) {
        mContentView = inflater.inflate(R.layout.repository, parent, false);
        mReadmeView = mContentView.findViewById(R.id.readme);
        mLoadingView = mContentView.findViewById(R.id.pb_readme);
        mReadmeTitleView = mContentView.findViewById(R.id.readme_title);
        setupReadmeWebView();
        return mContentView;
    }

    @Override
    public void onDestroyView() {
        if (mContentView != null) mContentView.removeCallbacks(mRevealContent);
        mPipelines.cancel();
        super.onDestroyView();
        mImageGetter.destroy();
        mImageGetter = null;
    }

    @Override
    public void onRefresh() {
        // The role may have changed; the status is asked again with the last commit
        mPipelines.reset();
        if (mReadmeView != null) {
            mReadmeView.setVisibility(View.GONE);
        }
        if (mLoadingView != null && mIsReadmeExpanded) {
            mLoadingView.setVisibility(View.VISIBLE);
        }
        if (mContentView != null) {
            OverviewRow issuesRow = mContentView.findViewById(R.id.issues_row);
            issuesRow.setText(null);
            OverviewRow pullsRow = mContentView.findViewById(R.id.pulls_row);
            pullsRow.setText(null);
        }
        if (mIsStarring != null && mStarsRow != null) {
            mStarsRow.setText(null);
        }
        mIsStarring = null;
        if (mImageGetter != null) {
            mImageGetter.clearHtmlCache();
        }
        if (mIsReadmeLoaded) {
            loadReadme(true);
        }
        loadMergeRequestCount(true);
        loadStarringState(true);
        loadLanguages(true);
        loadLicense(true);
        loadBranchDetails(true);
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        mImageGetter = new HttpImageGetter(getActivity());
        fillData();

        if (savedInstanceState != null) {
            mIsReadmeExpanded = savedInstanceState.getBoolean(STATE_KEY_IS_README_EXPANDED, false);
            mIsReadmeLoaded = savedInstanceState.getBoolean(STATE_KEY_IS_README_LOADED, false);
        }

        // Only what GitLab lets the user's role see, as on GitLab web (#304): without code
        // access, no README, languages, licence, last commit or file shortcuts
        boolean code = com.gl4a.utils.ProjectAccess.canReadCode(mRepository);
        if (code && (mIsReadmeExpanded || mIsReadmeLoaded)) {
            loadReadme(false);
        }
        if (com.gl4a.utils.ProjectAccess.canSeeMergeRequests(mRepository)) {
            loadMergeRequestCount(false);
        }
        loadStarringState(false);
        if (code) {
            loadLanguages(false);
            loadLicense(false);
            loadBranchDetails(false);
            revealWithOverview();
        } else {
            setContentShown(true);
        }

        updateReadmeVisibility();
    }

    // The card shows whole: the one loading state stays until the overview (languages, last
    // commit, file shortcuts) is in, or REVEAL_TIMEOUT_MS have passed (#157). Its parts then
    // fill space kept for them rather than pushing the card down.
    private static final long REVEAL_TIMEOUT_MS = 3000;
    private final Runnable mRevealContent = this::revealContent;
    // The parts the card waits for, done (shown, or known to be absent): from the overview
    // when it has them, else from their own requests as before (#350)
    private boolean mLanguagesDone;
    private boolean mFilesDone;
    private boolean mLastCommitDone;

    /**
     * Shows the card once its parts are in, whichever way each comes: the overview's answer,
     * or the part's own request when the overview didn't carry it (an older GitLab). No
     * request of its own.
     */
    private void revealWithOverview() {
        setContentShown(false);
        mContentView.postDelayed(mRevealContent, REVEAL_TIMEOUT_MS);
    }

    /** A part is in; the card shows once all are. */
    private void partDone() {
        if (mContentView != null && mLanguagesDone && mFilesDone && mLastCommitDone) {
            // After the part has shown itself
            mContentView.post(mRevealContent);
        }
    }

    private void revealContent() {
        if (mContentView == null || getView() == null || isContentShown()) return;
        mContentView.removeCallbacks(mRevealContent);
        // Late parts: their space kept, so they appear where they belong
        if (!mLanguagesDone) reserveSpace(R.id.ll_languages);
        if (!mLastCommitDone) reserveSpace(R.id.ll_last_commit);
        if (!mFilesDone) {
            View shortcuts = mContentView.findViewById(R.id.cg_file_shortcuts);
            if (shortcuts.getVisibility() == View.GONE) {
                shortcuts.setMinimumHeight(Math.round(40
                        * getResources().getDisplayMetrics().density));
                shortcuts.setVisibility(View.INVISIBLE);
            }
        }
        setContentShown(true);
    }

    private void reserveSpace(int id) {
        View part = mContentView.findViewById(id);
        if (part.getVisibility() == View.GONE) part.setVisibility(View.INVISIBLE);
    }

    @Override
    public void onResume() {
        super.onResume();
        mImageGetter.resume();
    }

    @Override
    public void onPause() {
        super.onPause();
        mImageGetter.pause();
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_KEY_IS_README_EXPANDED, mIsReadmeExpanded);
        outState.putBoolean(STATE_KEY_IS_README_LOADED, mIsReadmeLoaded);
    }

    public void setRef(String ref) {
        mRef = ref;
        getArguments().putString("ref", ref);

        if (mIsReadmeLoaded) {
            loadReadme(true);
        }
        if (mReadmeView != null) {
            mReadmeView.setVisibility(View.GONE);
        }
        if (mLoadingView != null && mIsReadmeExpanded) {
            mLoadingView.setVisibility(View.VISIBLE);
        }
        // The last commit and file shortcuts follow the selected branch (#271)
        if (mContentView != null) {
            loadBranchDetails(true);
        }
    }

    private static String ownerFromPath(com.gl4a.gitlab.model.GitLabProject repo) {
        String pwn = repo.pathWithNamespace;
        if (pwn != null && pwn.contains("/")) {
            return pwn.substring(0, pwn.lastIndexOf('/'));
        }
        if (repo.namespace != null) {
            return repo.namespace.path != null ? repo.namespace.path : repo.namespace.name;
        }
        return "";
    }

    private void fillData() {
        // Use full path-derived owner so nested groups (e.g. "it/int") are included.
        final String owner = ownerFromPath(mRepository);
        // Use path (URL slug) not name() (display name) — display names may contain spaces
        // which break API calls when used as the project path identifier.
        final String name = mRepository.path != null ? mRepository.path : mRepository.name();

        // The project's name as GitLab writes it, as GitLab shows it; its path is in the title
        // bar and its link below, and the back arrow goes to its group or user (#293)
        TextView tvRepoName = mContentView.findViewById(R.id.tv_repo_name);
        String displayName = mRepository.name();
        // The visibility's icon right after the name's last word, as GitLab web, from the one
        // shared helper (#383)
        VisibilityLevels.bindAfterName(tvRepoName,
                displayName != null && !displayName.isEmpty() ? displayName : name,
                mRepository.visibility);
        // The one shared project logo, as in every project list (#235)
        com.gl4a.utils.AvatarHandler.assignProjectLogo(
                mContentView.findViewById(R.id.iv_repo_logo), mRepository);

        fillTextView(R.id.tv_desc, 0, mRepository.description());
        fillTextView(R.id.tv_url, 0, mRepository.htmlUrl());

        OverviewRow forkParentRow = mContentView.findViewById(R.id.fork_parent_row);
        if (mRepository.isFork() && mRepository.parent() != null) {
            GitLabProject parent = mRepository.parent();
            forkParentRow.setVisibility(View.VISIBLE);
            forkParentRow.setText(getForkedFromTextWithHighlight(parent));
            forkParentRow.setClickIntent(RepositoryActivity.makeIntent(getActivity(), parent));
        } else {
            forkParentRow.setVisibility(View.GONE);
        }

        OverviewRow languageRow = mContentView.findViewById(R.id.language_row);
        // GitLab API does not surface language on project list; hide the row
        languageRow.setVisibility(View.GONE);

        boolean showOverviewRowDivider = forkParentRow.getVisibility() == View.VISIBLE;
        mContentView.findViewById(R.id.repository_overview_row_divider)
                .setVisibility(showOverviewRowDivider ? View.VISIBLE : View.GONE);

        OverviewRow issuesRow = mContentView.findViewById(R.id.issues_row);
        issuesRow.setVisibility(com.gl4a.utils.ProjectAccess.canSeeIssues(mRepository)
                ? View.VISIBLE : View.GONE);
        issuesRow.setClickIntent(IssueListActivity.makeIntent(
                getActivity(), owner, name, mRepository.id()));
        // The count comes with the project: shown even when merge requests aren't (#304)
        issuesRow.setText(getResources().getQuantityString(R.plurals.issue,
                mRepository.openIssuesCount, mRepository.openIssuesCount));

        OverviewRow pullsRow = mContentView.findViewById(R.id.pulls_row);
        pullsRow.setVisibility(com.gl4a.utils.ProjectAccess.canSeeMergeRequests(mRepository)
                ? View.VISIBLE : View.GONE);
        pullsRow.setClickIntent(IssueListActivity.makeIntent(
                getActivity(), owner, name, mRepository.id(), true));

        // Milestones, with work items or merge requests: GitLab shows them under Plan (#157)
        OverviewRow milestonesRow = mContentView.findViewById(R.id.milestones_row);
        milestonesRow.setVisibility(com.gl4a.utils.ProjectAccess.canSeeIssues(mRepository)
                || com.gl4a.utils.ProjectAccess.canSeeMergeRequests(mRepository)
                ? View.VISIBLE : View.GONE);
        milestonesRow.setClickIntent(com.gl4a.activities.IssueMilestoneListActivity.makeIntent(
                getActivity(), owner, name, false));

        // Pipelines, only where CI/CD is on and the role may see them (#372), from what
        // GitLab sent with the project
        OverviewRow pipelinesRow = mContentView.findViewById(R.id.pipelines_row);
        pipelinesRow.setVisibility(com.gl4a.utils.ProjectAccess.canSeePipelines(mRepository)
                ? View.VISIBLE : View.GONE);
        pipelinesRow.setClickIntent(com.gl4a.activities.PipelineListActivity.makeIntent(
                getActivity(), owner + "/" + name));

        mContentView.findViewById(R.id.readme_card).setVisibility(
                com.gl4a.utils.ProjectAccess.canReadCode(mRepository) ? View.VISIBLE : View.GONE);

        OverviewRow forksRow = mContentView.findViewById(R.id.forks_row);
        forksRow.setText(getResources().getQuantityString(R.plurals.fork,
                mRepository.forksCount(), mRepository.forksCount()));
        forksRow.setClickIntent(ForkListActivity.makeIntent(getActivity(), owner, name));

        mStarsRow = mContentView.findViewById(R.id.stars_row);
        mStarsRow.setIconClickListener(this);
        mStarsRow.setClickIntent(StargazerListActivity.makeIntent(getActivity(), owner, name));

        // GitLab does not have a per-project subscription/watcher concept matching GitHub's;
        // hide the watchers row.
        mWatcherRow = mContentView.findViewById(R.id.watchers_row);
        mWatcherRow.setVisibility(View.GONE);

        if (!Gl4Application.get().isAuthorized()) {
            updateStargazerUi();
        }

        // Created on, as GitLab web shows it (#271)
        TextView createdOn = mContentView.findViewById(R.id.tv_created_on);
        java.util.Date created = StringUtils.parseIsoDate(mRepository.createdAt);
        if (created != null) {
            createdOn.setText(getString(R.string.repo_created_on,
                    java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG)
                            .format(created)));
            createdOn.setVisibility(View.VISIBLE);
        }

        mReadmeTitleView.setOnClickListener(view -> toggleReadmeExpanded());
        mContentView.findViewById(R.id.tv_contributors_label).setOnClickListener(this::onOtherInfoLabelClick);
        // Contributors come from the repository (#304)
        mContentView.findViewById(R.id.tv_contributors_label).setVisibility(
                com.gl4a.utils.ProjectAccess.canReadCode(mRepository) ? View.VISIBLE : View.GONE);
        mContentView.findViewById(R.id.tv_releases_label).setOnClickListener(this::onOtherInfoLabelClick);

        GitLabProject.GitLabProjectPermissions permissions = mRepository.permissions;
        updateClickableLabel(R.id.tv_collaborators_label, permissions != null && permissions.canPush());
        updateClickableLabel(R.id.tv_wiki_label, com.gl4a.utils.ProjectAccess.canSeeWiki(mRepository));
        // GitLab does not expose a "discussions" flag on the project model
        updateClickableLabel(R.id.tv_discussions_label, false);
    }

    @NonNull
    private SpannableString getForkedFromTextWithHighlight(GitLabProject parent) {
        String forkedFromText = getString(R.string.forked_from, parent.fullName());
        SpannableString spannableString = new SpannableString(forkedFromText);
        ForegroundColorSpan colorSpan = new ForegroundColorSpan(
                UiUtils.resolveColor(getContext(), android.R.attr.textColorLink));
        spannableString.setSpan(colorSpan,
                forkedFromText.indexOf(parent.fullName()), forkedFromText.length(),
                Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        return spannableString;
    }

    private void updateClickableLabel(int id, boolean enable) {
        View view = mContentView.findViewById(id);
        if (enable) {
            view.setOnClickListener(this::onOtherInfoLabelClick);
            view.setVisibility(View.VISIBLE);
        } else {
            view.setVisibility(View.GONE);
        }
    }

    private void fillTextView(int id, int stringId, String text) {
        TextView view = mContentView.findViewById(id);

        if (!StringUtils.isBlank(text)) {
            if (stringId != 0) {
                view.setText(getString(stringId, text));
            } else {
                view.setText(StringUtils.withEmoji(text));
            }
            view.setVisibility(View.VISIBLE);
        } else {
            view.setVisibility(View.GONE);
        }
    }

    private void updateStargazerUi() {
        mStarsRow.setText(getResources().getQuantityString(R.plurals.star,
                mRepository.stargazersCount(), mRepository.stargazersCount()));
        mStarsRow.setToggleState(mIsStarring != null && mIsStarring);
    }

    private void onOtherInfoLabelClick(View view) {
        int id = view.getId();

        if (id == R.id.tv_discussions_label) {
            IntentUtils.openInCustomTabOrBrowser(getActivity(),
                    Uri.parse(mRepository.htmlUrl() + "/-/issues"));
            return;
        }

        String owner = ownerFromPath(mRepository);
        String name = mRepository.path != null ? mRepository.path : mRepository.name();
        Intent intent = null;

        if (id == R.id.tv_contributors_label) {
            intent = ContributorListActivity.makeIntent(getActivity(), owner, name);
        } else if (id == R.id.tv_collaborators_label) {
            intent = CollaboratorListActivity.makeIntent(getActivity(), owner, name);
        } else if (id == R.id.tv_wiki_label) {
            intent = WikiListActivity.makeIntent(getActivity(), owner, name, null);
        } else if (id == R.id.tv_releases_label) {
            intent = ReleaseListActivity.makeIntent(getActivity(), owner, name);
        }

        if (intent != null) {
            startActivity(intent);
        }
    }

    @Override
    public void onIconClick(OverviewRow row) {
        if (row == mStarsRow && mIsStarring != null) {
            mStarsRow.setText(null);
            toggleStarringState();
        }
    }

    private void toggleReadmeExpanded() {
        mIsReadmeExpanded = !mIsReadmeExpanded;

        if (mIsReadmeExpanded && !mIsReadmeLoaded) {
            loadReadme(false);
        }

        updateReadmeVisibility();
    }

    private void updateReadmeVisibility() {
        mReadmeView.setVisibility(mIsReadmeExpanded && mIsReadmeLoaded ? View.VISIBLE : View.GONE);
        mLoadingView.setVisibility(
                mIsReadmeExpanded && !mIsReadmeLoaded ? View.VISIBLE : View.GONE);

        int drawableRes = mIsReadmeExpanded ? R.drawable.drop_up_arrow : R.drawable.drop_down_arrow;
        mReadmeTitleView.setCompoundDrawablesWithIntrinsicBounds(0, 0, drawableRes, 0);
    }

    private void loadReadme(boolean force) {
        Context context = getActivity();
        long id = mRepository.id();
        String repoOwner = ownerFromPath(mRepository);
        String repoName = mRepository.path != null ? mRepository.path : mRepository.name();
        String ref = mRef != null ? mRef : mRepository.defaultBranch();

        // GitLab: read README via raw file endpoint
        GitLabRepositoryService service = ServiceFactory.get(GitLabRepositoryService.class, force);
        String readmePath = "README.md";

        service.getRawFile(id, readmePath, ref)
                .map(response -> {
                    if (response.isSuccessful() && response.body() != null) {
                        return Optional.of(response.body().string());
                    }
                    return Optional.<String>empty();
                })
                .compose(RxUtils.mapFailureToValue(HttpURLConnection.HTTP_NOT_FOUND, Optional.<String>empty()))
                .flatMap(mdOpt -> {
                    if (!mdOpt.isPresent()) return io.reactivex.Single.just(mdOpt);
                    // Pre-embed images on IO thread (same approach as FileViewerActivity).
                    return io.reactivex.Single.fromCallable(() -> {
                        String processed = embedReadmeImages(mdOpt.get(), repoOwner, repoName, ref);
                        return Optional.of(processed);
                    }).subscribeOn(Schedulers.io());
                })
                .compose(makeLoaderSingle(ID_LOADER_README, force))
                .doOnSubscribe(disposable -> {
                    mIsReadmeLoaded = false;
                    updateReadmeVisibility();
                })
                .subscribe(readmeOpt -> {
                    if (readmeOpt.isPresent()) {
                        // Use the same showdown.js WebView renderer as the Files section.
                        String base64 = android.util.Base64.encodeToString(
                                readmeOpt.get().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                                android.util.Base64.DEFAULT);
                        String html = com.gl4a.activities.WebViewerActivity
                                .generateReadmeHtml(getContext(), base64, repoOwner, repoName, ref, "");
                        // A new README (pull to refresh): its pictures get their own asking
                        // again (#378)
                        com.gl4a.utils.WebViewImages.loadPage(mReadmeView,
                                "file:///android_asset/", html, "text/html");
                    } else {
                        mReadmeView.loadData(
                                "<p><i>" + getString(R.string.repo_no_readme) + "</i></p>",
                                "text/html", "utf-8");
                    }
                    mIsReadmeLoaded = true;
                    updateReadmeVisibility();
                }, this::handleLoadFailure);
    }

    /**
     * The project's overview, one GraphQL query shared by the tabs (#350); each part missing
     * from it is asked for as before.
     */
    private Single<com.gl4a.utils.ProjectOverview.Data> overview(boolean force) {
        return com.gl4a.utils.ProjectOverview.get(mRepository,
                mRef != null ? mRef : mRepository.defaultBranch(), force);
    }

    private void loadMergeRequestCount(boolean force) {
        GitLabMergeRequestService service = ServiceFactory.get(GitLabMergeRequestService.class, force);
        long projectId = mRepository.id();

        // From the overview when it has it, else GitLab's count of the list as before (#350)
        overview(force)
                // When the tab gets it, for the debug log (#398): no value in the line
                .doOnSuccess(overview -> {
                    if (com.gl4a.utils.ProjectOverview.debugTimings()) {
                        com.gl4a.utils.ProjectOverview.logTiming("About tab: project overview"
                                + " received (merge requests count, star)");
                    }
                })
                .<Integer>flatMap(overview -> overview.openMergeRequests != null
                ? Single.just(overview.openMergeRequests)
                : service.listMergeRequests(projectId, "opened", null, null, null, null, 1, 1,
                        null, null, null, false)
                .map(response -> {
                    if (!response.isSuccessful()) {
                        throw new com.gl4a.ApiRequestException(response);
                    }
                    // Use the X-Total header to get the real total count
                    String xTotal = response.headers().get("X-Total");
                    if (xTotal != null && !xTotal.isEmpty()) {
                        try { return Integer.parseInt(xTotal.trim()); } catch (NumberFormatException ignored) {}
                    }
                    // Fallback: count items in the response body
                    return response.body() != null ? response.body().size() : 0;
                }))
                .compose(makeLoaderSingle(ID_LOADER_MR_COUNT, force))
                .subscribe(count -> {
                    int issueCount = mRepository.openIssuesCount;
                    OverviewRow issuesRow = mContentView.findViewById(R.id.issues_row);
                    issuesRow.setText(getResources().getQuantityString(
                            R.plurals.issue, issueCount, issueCount));

                    OverviewRow pullsRow = mContentView.findViewById(R.id.pulls_row);
                    pullsRow.setText(getResources().getQuantityString(
                            R.plurals.pull_request, count, count));
                }, error -> {
                    // Merge requests GitLab refuses for the role: no row, not an error (#304)
                    if (com.gl4a.utils.ProjectAccess.isRefused(error)) {
                        if (mContentView != null) {
                            mContentView.findViewById(R.id.pulls_row).setVisibility(View.GONE);
                        }
                    } else {
                        handleLoadFailure(error);
                    }
                });
    }

    // The licence name GitLab detected, for its shortcut (#271)
    private String mLicenseName;
    private java.util.List<com.gl4a.gitlab.model.GitLabTreeItem> mTopFiles;

    /** The languages bar and legend, from GitLab's languages with its colours (#271). */
    private void loadLanguages(boolean force) {
        if (mRepository.pathWithNamespace == null) {
            mLanguagesDone = true;
            partDone();
            return;
        }
        java.util.Map<String, Object> variables = new java.util.HashMap<>();
        variables.put("path", mRepository.pathWithNamespace);
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("query", "query($path: ID!) { project(fullPath: $path) {"
                + " languages { name share color } } }");
        body.put("variables", variables);
        // From the overview when it has them, else their own query as before (#350)
        overview(force).<java.util.List<java.util.Map<String, Object>>>flatMap(
                overview -> overview.languages != null
                ? Single.just(overview.languages)
                : ServiceFactory.getGraphQL(com.gl4a.gitlab.service.GitLabGraphQLService.class)
                        .rawQuery(body)
                        .map(ApiHelpers::throwOnFailure)
                        .map(RepositoryFragment::languagesOf))
                .compose(makeLoaderSingle(ID_LOADER_LANGUAGES, force))
                .subscribe(languages -> {
                    showLanguages(languages);
                    mLanguagesDone = true;
                    partDone();
                }, error -> {
                    showLanguages(java.util.Collections.emptyList());
                    mLanguagesDone = true;
                    partDone();
                });
    }

    @SuppressWarnings("unchecked")
    private static java.util.List<java.util.Map<String, Object>> languagesOf(
            java.util.Map<String, Object> response) {
        Object data = response.get("data");
        Object project = data instanceof java.util.Map
                ? ((java.util.Map<String, Object>) data).get("project") : null;
        Object languages = project instanceof java.util.Map
                ? ((java.util.Map<String, Object>) project).get("languages") : null;
        java.util.List<java.util.Map<String, Object>> result = new java.util.ArrayList<>();
        if (languages instanceof java.util.List) {
            for (Object language : (java.util.List<?>) languages) {
                if (language instanceof java.util.Map) {
                    result.add((java.util.Map<String, Object>) language);
                }
            }
        }
        return result;
    }

    private void showLanguages(java.util.List<java.util.Map<String, Object>> languages) {
        if (mContentView == null) return;
        View section = mContentView.findViewById(R.id.ll_languages);
        android.widget.LinearLayout bar = mContentView.findViewById(R.id.ll_language_bar);
        bar.removeAllViews();
        SpannableStringBuilder legend = new SpannableStringBuilder();
        for (java.util.Map<String, Object> language : languages) {
            Object name = language.get("name");
            Object share = language.get("share");
            if (!(name instanceof String) || !(share instanceof Number)) continue;
            int color;
            try {
                color = android.graphics.Color.parseColor(String.valueOf(language.get("color")));
            } catch (IllegalArgumentException e) {
                color = android.graphics.Color.GRAY;
            }
            float percent = ((Number) share).floatValue();
            View part = new View(getContext());
            part.setBackgroundColor(color);
            bar.addView(part, new android.widget.LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, percent));
            if (legend.length() > 0) legend.append("   ");
            int dot = legend.length();
            legend.append("\u25CF");
            legend.setSpan(new ForegroundColorSpan(color), dot, dot + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            legend.append(" ").append((String) name).append(" ")
                    .append(String.format(Locale.getDefault(), "%.1f%%", percent));
        }
        bar.setClipToOutline(true);
        ((TextView) mContentView.findViewById(R.id.tv_language_legend)).setText(legend);
        section.setVisibility(bar.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    /** The licence GitLab detected, named on its shortcut (#271). */
    @SuppressWarnings("unchecked")
    private void loadLicense(boolean force) {
        // Already there when the project screen asked for the project with it (#350): no
        // request of its own; a refresh asks again as before
        if (!force && mRepository.license != null) {
            mLicenseName = android.text.TextUtils.isEmpty(mRepository.license.name)
                    ? null : mRepository.license.name;
            showFileShortcuts();
            return;
        }
        ServiceFactory.get(GitLabProjectService.class, force)
                .getProjectWithLicense(mRepository.id())
                .map(ApiHelpers::throwOnFailure)
                .map(project -> {
                    Object license = project.get("license");
                    Object name = license instanceof java.util.Map
                            ? ((java.util.Map<String, Object>) license).get("name") : null;
                    return name instanceof String ? (String) name : "";
                })
                .compose(makeLoaderSingle(ID_LOADER_LICENSE, force))
                .subscribe(name -> {
                    mLicenseName = name.isEmpty() ? null : name;
                    showFileShortcuts();
                }, error -> { });
    }

    /** The selected branch's top-level files (for the shortcuts) and last commit (#271). */
    private void loadBranchDetails(boolean force) {
        final String ref = mRef != null ? mRef : mRepository.defaultBranch();
        // Both from the overview, shared with Files and Commits, when it has them (#350)
        Single<com.gl4a.utils.ProjectOverview.Data> overview = overview(force);
        overview.<java.util.List<com.gl4a.gitlab.model.GitLabTreeItem>>flatMap(
                o -> o.rootFiles != null
                ? Single.just(o.rootFilesCopy())
                : ServiceFactory.get(GitLabRepositoryService.class, force)
                        .getTree(mRepository.id(), null, ref, false, 1, 100)
                        .map(ApiHelpers::throwOnFailure))
                .compose(makeLoaderSingle(ID_LOADER_TOP_FILES, true))
                .subscribe(files -> {
                    mTopFiles = files;
                    showFileShortcuts();
                    mFilesDone = true;
                    partDone();
                }, error -> {
                    // No shortcuts: nor the space kept for them
                    if (mContentView != null) {
                        View shortcuts = mContentView.findViewById(R.id.cg_file_shortcuts);
                        shortcuts.setMinimumHeight(0);
                        shortcuts.setVisibility(View.GONE);
                    }
                    mFilesDone = true;
                    partDone();
                });
        overview.<java.util.List<com.gl4a.gitlab.model.GitLabCommit>>flatMap(
                o -> o.commits != null
                ? Single.just(o.commitsCopy())
                : ServiceFactory.get(com.gl4a.gitlab.service.GitLabCommitService.class, force)
                        .listCommits(mRepository.id(), ref, null, 1, 1, null, null)
                        .map(ApiHelpers::throwOnFailure)
                        // The account GitLab links the commit to, as in commit lists (#244)
                        .map(commits -> com.gl4a.utils.CommitAuthors.attach(
                                new java.util.ArrayList<com.gl4a.gitlab.model.GitLabCommit>(
                                        commits))))
                .map(commits -> {
                    if (commits.isEmpty()) {
                        throw new java.io.IOException("No commits on " + ref);
                    }
                    // The page the last commit comes with: its status is asked with the
                    // Commits tab's first page, the same commits, in one shared request (#398)
                    mLastCommitPage = commits;
                    mLastCommitRef = ref;
                    mLastCommitForce = force;
                    return commits.get(0);
                })
                .compose(makeLoaderSingle(ID_LOADER_LAST_COMMIT, true))
                .subscribe(commit -> {
                    showLastCommit(commit);
                    mLastCommitDone = true;
                    partDone();
                }, error -> {
                    if (mContentView != null) {
                        mContentView.findViewById(R.id.ll_last_commit).setVisibility(View.GONE);
                    }
                    mLastCommitDone = true;
                    partDone();
                });
    }

    private void showLastCommit(com.gl4a.gitlab.model.GitLabCommit commit) {
        if (mContentView == null) return;
        View row = mContentView.findViewById(R.id.ll_last_commit);
        android.widget.ImageView avatar = mContentView.findViewById(R.id.iv_last_commit_avatar);
        // The commit lists' author avatar and tap to the profile (#239, #244)
        com.gl4a.utils.AvatarHandler.assignCommitAuthorAvatar(avatar, commit);
        avatar.setOnClickListener(v ->
                com.gl4a.utils.AvatarHandler.openGitAuthorProfile(getActivity(), commit));
        ((TextView) mContentView.findViewById(R.id.tv_last_commit_title)).setText(commit.title);
        String shortId = com.gl4a.utils.CommitIds.shortId(commit);
        CharSequence when = StringUtils.formatRelativeTime(getContext(),
                commit.committedDate != null ? commit.committedDate : commit.createdAt, true);
        TextView meta = mContentView.findViewById(R.id.tv_last_commit_meta);
        meta.setText(getString(R.string.repo_last_commit_meta, shortId, when != null ? when : ""));
        // The commit icon before the short ID, as GitLab web's "-O- 37ec95d1"
        android.graphics.drawable.Drawable icon = androidx.core.content.ContextCompat.getDrawable(
                requireContext(), R.drawable.commit).mutate();
        int size = Math.round(meta.getTextSize() * 1.2f);
        icon.setBounds(0, 0, size, size);
        icon.setTint(UiUtils.resolveColor(requireContext(), android.R.attr.textColorSecondary));
        meta.setCompoundDrawablesRelative(icon, null, null, null);
        meta.setCompoundDrawablePadding(Math.round(meta.getTextSize() * 0.3f));
        final String owner = ownerFromPath(mRepository);
        final String name = mRepository.path != null ? mRepository.path : mRepository.name();
        row.setOnClickListener(v -> startActivity(com.gl4a.activities.CommitActivity.makeIntent(
                getActivity(), owner, name, commit.sha())));
        row.setVisibility(View.VISIBLE);
        showLastCommitPipeline(commit);
    }

    /**
     * The last commit's newest pipeline's status at the row's end, as GitLab web's last commit
     * box, opening the pipeline (#398). The row shows at once; the icon appears when GitLab
     * answers, from the status request the Commits tab's first page shares
     * (CommitPipelines.fillFirstPage: one request for both, whichever asks first), only where
     * the role may see pipelines; without one, the row stays as it is.
     */
    // The last commit's page, branch and whether it was a refresh, for its status (#398)
    private java.util.List<com.gl4a.gitlab.model.GitLabCommit> mLastCommitPage;
    private String mLastCommitRef;
    private boolean mLastCommitForce;

    private void showLastCommitPipeline(com.gl4a.gitlab.model.GitLabCommit commit) {
        android.widget.ImageView icon = mContentView.findViewById(R.id.iv_last_commit_pipeline);
        icon.setVisibility(View.GONE);
        if (icon.getTag(R.id.iv_last_commit_pipeline) == null) {
            // A 48dp touch area around the 14dp icon, as the commit rows' (#398)
            com.gl4a.utils.TouchTargets.atLeastMinimum(icon);
            icon.setTag(R.id.iv_last_commit_pipeline, Boolean.TRUE);
        }
        String project = mRepository.pathWithNamespace;
        String ref = mLastCommitRef != null ? mLastCommitRef
                : mRef != null ? mRef : mRepository.defaultBranch();
        // With the Commits tab's first page when the last commit came with it (the overview):
        // the same commits, so the two share one status request; else the commit alone
        java.util.List<com.gl4a.gitlab.model.GitLabCommit> page =
                mLastCommitPage != null && mLastCommitPage.contains(commit)
                ? mLastCommitPage : java.util.Collections.singletonList(commit);
        mPipelines.fillFirstPage(project, ref, page, mLastCommitForce, found -> {
            if (found.contains(commit)) bindLastCommitPipeline(icon, commit);
        });
        mLastCommitForce = false;
        // Already kept (the Commits tab asked): at once
        bindLastCommitPipeline(icon, commit);
    }

    private void bindLastCommitPipeline(android.widget.ImageView icon,
            com.gl4a.gitlab.model.GitLabCommit commit) {
        com.gl4a.utils.Pipelines.Summary pipeline = commit.pipeline;
        if (mContentView == null || !isAdded() || pipeline == null
                || pipeline.detailedStatus == null) {
            return;
        }
        com.gl4a.utils.CiStatus.bindIcon(icon, pipeline.detailedStatus);
        icon.setOnClickListener(v -> {
            String url = com.gl4a.utils.Pipelines.webUrl(pipeline.path);
            if (url != null && getActivity() != null) {
                com.gl4a.utils.IntentUtils.openLinkInternallyOrExternally(getActivity(),
                        android.net.Uri.parse(url));
            }
        });
        icon.setVisibility(View.VISIBLE);
    }

    /**
     * README, licence, CHANGELOG and CONTRIBUTING shortcuts for those on the selected branch,
     * as on GitLab web (#271). README scrolls to the README below; the others open the file.
     */
    private void showFileShortcuts() {
        if (mContentView == null || mTopFiles == null) return;
        com.google.android.material.chip.ChipGroup group =
                mContentView.findViewById(R.id.cg_file_shortcuts);
        group.removeAllViews();
        final String ref = mRef != null ? mRef : mRepository.defaultBranch();
        final String owner = ownerFromPath(mRepository);
        final String name = mRepository.path != null ? mRepository.path : mRepository.name();
        String readme = null, license = null, changelog = null, contributing = null;
        for (com.gl4a.gitlab.model.GitLabTreeItem file : mTopFiles) {
            if (!file.isFile() || file.name == null) continue;
            String lower = file.name.toLowerCase(Locale.ROOT);
            if (readme == null && lower.startsWith("readme")) readme = file.path;
            else if (license == null && (lower.startsWith("license")
                    || lower.startsWith("licence") || lower.startsWith("copying"))) {
                license = file.path;
            } else if (changelog == null && lower.startsWith("changelog")) changelog = file.path;
            else if (contributing == null && lower.startsWith("contributing")) {
                contributing = file.path;
            }
        }
        if (readme != null) {
            // Named as the file is ("README"), like the other shortcuts
            String label = readme.contains(".")
                    ? readme.substring(0, readme.lastIndexOf('.')) : readme;
            addShortcut(group, label, R.drawable.description, v -> {
                if (!mIsReadmeExpanded) toggleReadmeExpanded();
                View card = (View) mReadmeTitleView.getParent();
                if (mContentView instanceof androidx.core.widget.NestedScrollView) {
                    ((androidx.core.widget.NestedScrollView) mContentView)
                            .smoothScrollTo(0, ((View) card.getParent()).getTop());
                }
            });
        }
        if (license != null) {
            final String path = license;
            addShortcut(group, mLicenseName != null ? mLicenseName
                    : getString(R.string.repo_shortcut_license), R.drawable.license,
                    v -> startActivity(com.gl4a.activities.FileViewerActivity.makeIntent(
                            getActivity(), owner, name, ref, path)));
        }
        for (String path : new String[] { changelog, contributing }) {
            if (path == null) continue;
            String label = path.contains(".") ? path.substring(0, path.lastIndexOf('.')) : path;
            addShortcut(group, label, R.drawable.file,
                    v -> startActivity(com.gl4a.activities.FileViewerActivity.makeIntent(
                            getActivity(), owner, name, ref, path)));
        }
        group.setMinimumHeight(0);
        group.setVisibility(group.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    /**
     * A shortcut pill: a plain label with an icon, not a Material chip, whose own touch
     * handling kept a swipe started on it from switching tabs (#271).
     */
    private void addShortcut(com.google.android.material.chip.ChipGroup group, String label,
            int icon, View.OnClickListener onClick) {
        Context context = group.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        TextView pill = new TextView(context);
        pill.setText(label);
        // In GitLab Sans, as the rest of the app (#379)
        AppFonts.setTextAppearance(pill, android.R.style.TextAppearance_Small);
        pill.setTextColor(UiUtils.resolveColor(context, android.R.attr.textColorPrimary));
        pill.setBackgroundResource(R.drawable.shortcut_pill);
        pill.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int horizontal = Math.round(12 * density), vertical = Math.round(6 * density);
        pill.setPadding(horizontal, vertical, horizontal, vertical);
        android.graphics.drawable.Drawable drawable =
                androidx.core.content.ContextCompat.getDrawable(context, icon).mutate();
        int size = Math.round(18 * density);
        drawable.setBounds(0, 0, size, size);
        drawable.setTint(UiUtils.resolveColor(context, android.R.attr.textColorSecondary));
        pill.setCompoundDrawablesRelative(drawable, null, null, null);
        pill.setCompoundDrawablePadding(Math.round(6 * density));
        android.util.TypedValue ripple = new android.util.TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple,
                true);
        pill.setForeground(androidx.core.content.ContextCompat.getDrawable(context,
                ripple.resourceId));
        pill.setOnClickListener(onClick);
        group.addView(pill);
    }

    private void toggleStarringState() {
        GitLabProjectService service = ServiceFactory.get(GitLabProjectService.class, false);
        Single<Response<GitLabProject>> responseSingle = mIsStarring
                ? service.unstarProject(mRepository.id())
                : service.starProject(mRepository.id());
        responseSingle
                .map(response -> {
                    // 304 = already starred (POST /star when already starred), treat as success
                    // 404 = not starred (DELETE /star when not starred), treat as success
                    // 200/201 = operation performed
                    return response.isSuccessful() || response.code() == 304 || response.code() == 404
                            ? Boolean.TRUE : Boolean.FALSE;
                })
                .compose(RxUtils::doInBackground)
                .subscribe(result -> {
                    if (mIsStarring != null) {
                        mIsStarring = !mIsStarring;
                        mRepository.starCount += mIsStarring ? 1 : -1;
                        updateStargazerUi();
                    }
                }, error -> {
                    // Still toggle UI optimistically — most failures are idempotent
                    if (mIsStarring != null) {
                        mIsStarring = !mIsStarring;
                        updateStargazerUi();
                    }
                });
    }

    private void loadStarringState(boolean force) {
        if (!Gl4Application.get().isAuthorized()) {
            return;
        }
        // Query the project's starrers list and check if the current login appears.
        // GitLab has no dedicated "has the current user starred this project?" endpoint,
        // but the starrers list (per_page=100) is the most reliable available approach.
        String currentLogin = com.gl4a.utils.Accounts.myUsername();
        if (currentLogin == null) {
            mIsStarring = false;
            updateStargazerUi();
            return;
        }
        GitLabProjectService service = ServiceFactory.get(GitLabProjectService.class, force);
        long projectId = mRepository.id();
        // From the overview (the user's starred projects named so) when it knows, else the
        // starrers as before (#350)
        overview(force).<Boolean>flatMap(overview -> overview.starred != null
                ? Single.just(overview.starred)
                : service.getStarrers(projectId, 1, 100)
                .map(response -> {
                    if (!response.isSuccessful() || response.body() == null) {
                        return false;
                    }
                    for (com.gl4a.gitlab.model.GitLabStarrer s : response.body()) {
                        if (s != null && s.user() != null
                                && currentLogin.equals(s.user().login())) {
                            return true;
                        }
                    }
                    return false;
                })
                .onErrorReturn(e -> false))
                .compose(makeLoaderSingle(ID_LOADER_STARRING, force))
                .subscribe(result -> {
                    mIsStarring = result;
                    updateStargazerUi();
                }, this::handleLoadFailure);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupReadmeWebView() {
        if (mReadmeView == null) return;
        android.webkit.WebSettings s = mReadmeView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setBuiltInZoomControls(false);
        s.setLoadsImagesAutomatically(true);
        mReadmeView.setBackgroundColor(0); // transparent
        // A sideways drag on a wide code block or table scrolls it, not the project's tabs;
        // elsewhere a swipe still switches tabs (#353)
        com.gl4a.utils.SidewaysDrags.keepOnScrollingBlocks(mReadmeView);
        // As tall as its content in the About tab: its "#x" links bring their heading on
        // screen there (HeadingAnchors, #378)
        com.gl4a.utils.WebViewAnchors.attach(mReadmeView);
        // The screen's account, taken once (#378)
        final String readmeLogin = com.gl4a.utils.ScreenAccount.loginOf(getActivity());
        mReadmeView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                com.gl4a.utils.IntentUtils.openLinkInternallyOrExternally(
                        (androidx.fragment.app.FragmentActivity) getActivity(), request.getUrl());
                return true;
            }
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                // GitLab's text font, GitLab Sans, as on GitLab web (#379)
                WebResourceResponse font = com.gl4a.utils.MarkdownStyle.fontResponse(
                        view.getContext(), req.getUrl());
                if (font != null) {
                    return font;
                }
                // Auth proxy for GitLab instance resources (belt-and-suspenders alongside
                // pre-embedding; covers any non-relative image URLs): the shared one, only on
                // the screen's account's server (WebViewImages, #378)
                return com.gl4a.utils.WebViewImages.intercept(view, req, readmeLogin);
            }
        });
        com.gl4a.activities.WebViewerActivity.addCommonJsInterfaces(mReadmeView, getActivity());
    }

    /** Pre-embed relative images in the markdown as base64 data URIs (IO thread). */
    private static String embedReadmeImages(String markdown, String owner, String repo, String ref) {
        // The account of the load it's part of, its screen's (AccountScope, #378)
        String login = com.gl4a.utils.AccountScope.current();
        String instanceUrl = login != null ? com.gl4a.utils.ScreenAccount.serverFor(login) : null;
        if (instanceUrl == null) return markdown;

        java.util.regex.Pattern[] patterns = {
            // Markdown: ![alt](path)
            java.util.regex.Pattern.compile("!\\[([^\\]]*)]\\(([^)]+)\\)"),
            // HTML: <img src="path"> or <img src='path'>
            java.util.regex.Pattern.compile(
                    "(<img[^>]*\\ssrc=)[\"']([^\"']+)[\"']([^>]*>)",
                    java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.DOTALL)
        };

        String result = markdown;
        // Pass 1: markdown images
        java.util.regex.Matcher m = patterns[0].matcher(result);
        java.lang.StringBuffer sb = new java.lang.StringBuffer();
        while (m.find()) {
            String alt = m.group(1), url = m.group(2).trim();
            if (!url.startsWith("http") && !url.startsWith("data:") && !url.startsWith("#")) {
                String data = fetchAsDataUri(buildUrl(instanceUrl, owner, repo, url, ref), login);
                if (data != null) {
                    // Keeping its file's address, to open it on tap (#281)
                    m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(
                            com.gl4a.utils.MarkdownImages.embeddedImage(data, alt,
                                    com.gl4a.utils.MarkdownImages.fileUrl(owner, repo, ref, url))));
                    continue;
                }
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group(0)));
        }
        m.appendTail(sb);
        result = sb.toString();

        // Pass 2: raw HTML img tags
        java.util.regex.Matcher m2 = patterns[1].matcher(result);
        java.lang.StringBuffer sb2 = new java.lang.StringBuffer();
        while (m2.find()) {
            String before = m2.group(1), url = m2.group(2).trim(), after = m2.group(3);
            if (!url.startsWith("http") && !url.startsWith("data:") && !url.startsWith("#")) {
                String data = fetchAsDataUri(buildUrl(instanceUrl, owner, repo, url, ref), login);
                if (data != null) {
                    m2.appendReplacement(sb2, java.util.regex.Matcher.quoteReplacement(
                            before + "\"" + data + "\""
                                    + com.gl4a.utils.MarkdownImages.originalAttribute(
                                            com.gl4a.utils.MarkdownImages.fileUrl(
                                                    owner, repo, ref, url))
                                    + after));
                    continue;
                }
            }
            m2.appendReplacement(sb2, java.util.regex.Matcher.quoteReplacement(m2.group(0)));
        }
        m2.appendTail(sb2);
        return sb2.toString();
    }

    private static String buildUrl(String instance, String owner, String repo,
            String path, String ref) {
        if (path.startsWith("./")) path = path.substring(2);
        return instance + "/api/v4/projects/"
                + android.net.Uri.encode(owner) + "%2F" + android.net.Uri.encode(repo)
                + "/repository/files/" + path.replace("/", "%2F")
                + "/raw?ref=" + android.net.Uri.encode(ref);
    }

    private static String fetchAsDataUri(String urlStr, String login) {
        try {
            okhttp3.OkHttpClient client = ServiceFactory.getImageHttpClient(login);
            try (okhttp3.Response resp = client.newCall(new okhttp3.Request.Builder()
                    .url(urlStr) // the image client adds the account's token (#70)
                    .build()).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return null;
                byte[] bytes = resp.body().bytes();
                if (bytes.length == 0) return null;
                String ct = resp.header("Content-Type", "");
                if (ct == null || ct.startsWith("application/octet-stream")
                        || ct.startsWith("text/html")) {
                    ct = java.net.URLConnection.guessContentTypeFromName(urlStr);
                }
                if (ct == null) ct = "image/png";
                int semi = ct.indexOf(';');
                if (semi > 0) ct = ct.substring(0, semi).trim();
                return "data:" + ct + ";base64,"
                        + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
            }
        } catch (Exception e) { return null; }
    }
}
