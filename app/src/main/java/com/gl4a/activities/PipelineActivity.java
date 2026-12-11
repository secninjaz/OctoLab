package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.fragment.app.Fragment;

import com.gl4a.BaseFragmentPagerActivity;
import com.gl4a.R;
import com.gl4a.fragment.PipelineTabFragment;
import com.gl4a.resolver.CiLinks;
import com.gl4a.utils.BookmarkActions;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.Pipelines;
import com.gl4a.utils.ProjectTitles;

import io.reactivex.Observable;
import io.reactivex.subjects.BehaviorSubject;

/**
 * A pipeline's page (#171): GitLab web's content, laid out and scrolling as the issue and
 * milestone pages: "Pipeline #12" and the project in the toolbar, which scrolls away;
 * GitLab's status badge and the commit title in the issue page's header line, which stays,
 * as do the tabs: Pipeline (GitLab's header, then the stages with their jobs, parallel jobs
 * together, upstream and downstream pipelines), Jobs, Failed jobs and Tests, all from one
 * GitLab answer loaded with the page. In ⋯ Share, Open in browser, Bookmark and Copy commit
 * SHA. Read-only: nothing is run, retried or cancelled from here. Opened by the project's
 * path and the pipeline's ID, as its web address has them, from links and bookmarks alike.
 */
public class PipelineActivity extends BaseFragmentPagerActivity {
    /**
     * @param projectPath the project's full path, as in the pipeline's address
     * @param id the pipeline's ID, as in its address (/-/pipelines/12)
     * @param tab the tab to open on (CiLinks.TAB_*)
     */
    public static Intent makeIntent(Context context, String projectPath, long id, int tab) {
        return new Intent(context, PipelineActivity.class)
                .putExtra("path", projectPath)
                .putExtra("id", id)
                .putExtra("tab", tab);
    }

    private static final int[] TITLES = {
        R.string.pipeline_tab_pipeline, R.string.pipeline_tab_jobs,
        R.string.pipeline_tab_failed_jobs, R.string.pipeline_tab_tests
    };

    private static final int ID_LOADER_PIPELINE = 0;

    private String mPath;
    private long mId;
    private int mInitialTab;
    private Pipelines.Pipeline mPipeline;
    private View mHeader;
    // Everything the tabs show, loaded with the page: the tabs take it from here, so they
    // show at once; tabs made before it arrives (e.g. restored) wait for it
    private final BehaviorSubject<Pipelines.Pipeline> mPageData = BehaviorSubject.create();

    /** The page's data, now if loaded and again after each refresh. */
    public Observable<Pipelines.Pipeline> pageData() {
        return mPageData;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The issue page's header line: the status and the commit title, which stays, as the
        // tabs below it; the toolbar above scrolls away
        mHeader = LayoutInflater.from(new ContextThemeWrapper(this, R.style.HeaderTheme))
                .inflate(R.layout.ci_header, null);
        mHeader.setVisibility(View.GONE);
        addHeaderView(mHeader, false);
        setToolbarScrollable(true);
        setContentShown(false);
        loadPipeline(false);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mPath = extras.getString("path");
        mId = extras.getLong("id");
        mInitialTab = extras.getInt("tab", CiLinks.TAB_PIPELINE);
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(R.string.pipeline_title, mId);
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's name for the project, as on its own screens (#157)
        return ProjectTitles.project(this, mPath);
    }

    @Override
    protected int[] getTabTitleResIds() {
        return mPipeline != null ? TITLES : null;
    }

    @Override
    protected CharSequence getTabTitle(int position) {
        String title = getString(TITLES[position]);
        if (mPipeline == null) return title;
        // With GitLab's counts, as its tabs
        int count;
        switch (position) {
            case CiLinks.TAB_JOBS:
                count = mPipeline.jobCount;
                break;
            case CiLinks.TAB_FAILED:
                count = mPipeline.failedJobs().size();
                break;
            case CiLinks.TAB_TESTS:
                if (mPipeline.testSummary == null) return title;
                count = mPipeline.testSummary.count;
                break;
            default:
                return title;
        }
        return getString(R.string.pipeline_tab_count, title, count);
    }

    @Override
    protected Fragment makeFragment(int position) {
        return PipelineTabFragment.newInstance(position);
    }

    @Override
    protected Intent navigateUp() {
        int slash = mPath != null ? mPath.lastIndexOf('/') : -1;
        return slash > 0 ? RepositoryActivity.makeIntent(this, mPath.substring(0, slash),
                mPath.substring(slash + 1)) : null;
    }

    @Override
    public void onRefresh() {
        loadPipeline(true);
        super.onRefresh();
    }

    private void loadPipeline(boolean force) {
        Pipelines.loadPipeline(mPath, mId)
                .compose(makeLoaderSingle(ID_LOADER_PIPELINE, force))
                .subscribe(pipeline -> {
                    boolean first = mPipeline == null;
                    mPipeline = pipeline;
                    bindHeader();
                    if (first) {
                        invalidateTabs();
                        selectInitialPage(mInitialTab);
                    } else {
                        // The tabs' counts again; the tabs themselves take the new data
                        invalidateFragments();
                    }
                    supportInvalidateOptionsMenu();
                    setContentShown(true);
                    // After the tabs are made, so new ones and kept ones take it alike
                    mPageData.onNext(pipeline);
                }, this::handleLoadFailure);
    }

    /** The header line: GitLab's status badge and the commit's title (else the pipeline's). */
    private void bindHeader() {
        CiStatus.bindPill(mHeader.findViewById(R.id.tv_state), mPipeline.detailedStatus);
        String title = !TextUtils.isEmpty(mPipeline.commitTitle) ? mPipeline.commitTitle
                : !TextUtils.isEmpty(mPipeline.name) ? mPipeline.name
                : getString(R.string.pipeline_title, mId);
        ((TextView) mHeader.findViewById(R.id.tv_title)).setText(title);
        mHeader.setVisibility(View.VISIBLE);
    }

    /** GitLab's address for the pipeline, from its own path (a fork's is the fork's). */
    @Nullable
    private String webUrl() {
        if (mPipeline == null) return null;
        String url = Pipelines.webUrl(mPipeline.path);
        return url != null ? url : Pipelines.webUrl("/" + mPath + "/-/pipelines/" + mId);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (mPipeline != null) {
            getMenuInflater().inflate(R.menu.pipeline_menu, menu);
            if (TextUtils.isEmpty(mPipeline.commitSha) && TextUtils.isEmpty(mPipeline.sha)) {
                menu.removeItem(R.id.copy_sha);
            }
            BookmarkActions.prepareMenu(this, menu, bookmarkTarget());
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (mPipeline == null) return super.onOptionsItemSelected(item);
        if (BookmarkActions.onMenuItemSelected(this, item, bookmarkTarget())) {
            return true;
        }
        int id = item.getItemId();
        String url = webUrl();
        if (id == R.id.share && url != null) {
            IntentUtils.share(this, getString(R.string.share_pipeline_subject, mId, mPath),
                    Uri.parse(url));
            return true;
        } else if (id == R.id.browser && url != null) {
            IntentUtils.launchBrowser(this, Uri.parse(url));
            return true;
        } else if (id == R.id.copy_sha) {
            String sha = !TextUtils.isEmpty(mPipeline.commitSha) ? mPipeline.commitSha
                    : mPipeline.sha;
            IntentUtils.copyToClipboard(this, getString(R.string.pipeline_copy_sha), sha);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /** Bookmarked by GitLab's address for it, "Pipeline #12", its project and ref below. */
    @Nullable
    private BookmarkActions.Target bookmarkTarget() {
        String url = webUrl();
        if (url == null) return null;
        return BookmarkActions.Target.pipeline(url, getString(R.string.pipeline_title, mId),
                mPath, mPipeline.ref);
    }
}
