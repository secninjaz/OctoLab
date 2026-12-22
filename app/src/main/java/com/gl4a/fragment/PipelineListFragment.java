package com.gl4a.fragment;

import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.adapter.PipelineAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.MergeRequestPipelinesStore;
import com.gl4a.utils.Pipelines;

import java.util.Map;
import java.util.Objects;

import io.reactivex.Single;
import retrofit2.Response;

/**
 * THE paged pipelines list: one tab of a project's pipelines (#372), as GitLab web's pipelines
 * list: All, Finished, Branches or Tags, with the ⋯ panel's filters; or a merge request's
 * Pipelines tab (#390, {@link #newMergeRequestInstance}), its pipelines as GitLab web's merge
 * request's. In GitLab's order (a project's newest first; a merge request's own pipelines
 * first, then its branch's, each newest first), in the shared pipeline row (PipelineAdapter,
 * with the stages, and the commit's short ID in a project's list or the source in a merge
 * request's). One GraphQL
 * query per page of {@link Pipelines#PROJECT_PIPELINES_PAGE}, the next when the end is
 * scrolled to; a tab asks only once it's shown, so opening the screen asks for its first tab
 * alone. A row opens the pipeline's page wherever GitLab says it is (a fork's in the fork)
 * through the app's link handling. A merge request's tab is shown only where the user may see
 * the project's pipelines (PullRequestActivity); it shares its pages with the merge request's
 * Commits tab through the merge request's store (MergeRequestPipelinesStore).
 */
public class PipelineListFragment extends PagedDataBaseFragment<Pipelines.ListItem> {
    private static final String STATE_STARTED = "started";
    private static final String STATE_CURSORS = "cursors";

    public static PipelineListFragment newInstance(String projectPath, Pipelines.Filter filter) {
        PipelineListFragment f = new PipelineListFragment();
        Bundle args = new Bundle();
        args.putString("path", projectPath);
        args.putString("scope", filter.scope);
        args.putString("status", filter.status);
        args.putString("ref", filter.ref);
        args.putString("source", filter.source);
        args.putString("username", filter.username);
        f.setArguments(args);
        return f;
    }

    /** A merge request's Pipelines tab (#390): its project's full path and its number. */
    public static PipelineListFragment newMergeRequestInstance(String projectPath, int iid) {
        PipelineListFragment f = new PipelineListFragment();
        Bundle args = new Bundle();
        args.putString("path", projectPath);
        args.putInt("iid", iid);
        f.setArguments(args);
        return f;
    }

    private String mPath;
    // A merge request's number, for its Pipelines tab; 0 for a project's list
    private int mIid;
    private Pipelines.Filter mFilter;
    // GitLab's cursor for each page after the first; written on the IO thread as a page is
    // read, read on the main thread (#372)
    private final Map<Integer, String> mCursors =
            new java.util.concurrent.ConcurrentHashMap<>();
    // Whether the tab has asked GitLab yet: only once it's shown (onResume)
    private boolean mStarted;
    private PipelineAdapter mAdapter;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mPath = requireArguments().getString("path");
        mIid = requireArguments().getInt("iid");
        mFilter = filterOf(requireArguments());
        mStarted = savedInstanceState != null && savedInstanceState.getBoolean(STATE_STARTED);
        if (savedInstanceState != null) {
            // The next pages' cursors, so scrolling on after turning goes on where it was
            Bundle cursors = savedInstanceState.getBundle(STATE_CURSORS);
            if (cursors != null) {
                for (String page : cursors.keySet()) {
                    String cursor = cursors.getString(page);
                    if (cursor != null) mCursors.put(Integer.parseInt(page), cursor);
                }
            }
        }
    }

    private static Pipelines.Filter filterOf(Bundle args) {
        return new Pipelines.Filter(args.getString("scope"), args.getString("status"),
                args.getString("ref"), args.getString("source"), args.getString("username"));
    }

    /** Whether this tab shows {@code filter}'s pipelines (its scope and filters). */
    public boolean shows(Pipelines.Filter filter) {
        Bundle args = getArguments();
        if (args == null) return false;
        Pipelines.Filter mine = filterOf(args);
        return Objects.equals(mine.scope, filter.scope)
                && Objects.equals(mine.status, filter.status)
                && Objects.equals(mine.ref, filter.ref)
                && Objects.equals(mine.source, filter.source)
                && Objects.equals(mine.username, filter.username);
    }

    @Override
    protected boolean shouldDoInitialLoad(Bundle savedInstanceState) {
        // Turned: what it had, from the loader; else when first shown
        return mStarted;
    }

    @Override
    public void onViewCreated(@NonNull android.view.View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // Seen while swiping to it before it asks: loading, never "no pipelines"
        if (!mStarted) setContentShown(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mStarted || getView() == null) return;
        // A frame later, and only if still the shown tab: opened on a link's tab, the first
        // tab is resumed for a moment before the pager moves on, and mustn't ask too
        getView().post(() -> {
            if (shouldStart(mStarted, isResumed())) {
                mStarted = true;
                startInitialLoad();
            }
        });
    }

    /** Whether a tab asks GitLab now: not yet asked, and still the shown (resumed) tab. */
    static boolean shouldStart(boolean started, boolean resumed) {
        return !started && resumed;
    }

    @Override
    protected void startInitialLoad() {
        super.startInitialLoad();
        showKeptFirstPage();
    }

    /**
     * A merge request's tab (#390): its first page's rows at once from the merge request's
     * store (MergeRequestPipelinesStore), where its Commits tab already asked for its
     * pipelines, without stages, while its page is asked for as before (one request); the
     * rows keep their stages' place, so when the page comes they're bound again where they
     * are, with their stages, and nothing moves.
     */
    private void showKeptFirstPage() {
        if (mIid <= 0 || mAdapter == null || mAdapter.getCount() > 0) return;
        // A server known to be asked without the stages: the rows keep no place for them
        java.util.List<Pipelines.ListItem> kept = MergeRequestPipelinesStore.shared()
                .firstPage(mPath, mIid,
                        !Pipelines.asksWithoutOptional(Pipelines.MR_PIPELINES_PAGE));
        if (kept.isEmpty()) return;
        mAdapter.addAll(kept);
        setContentShown(true);
        updateEmptyState();
        // Its page is on its way: the footer's spinner until it comes
        showFooterLoading();
    }

    @Override
    public void onRefresh() {
        // A tab not yet shown asks when it is
        if (!mStarted) return;
        mCursors.clear();
        // The merge request's kept pipelines are asked again, by both its tabs (#390): its
        // store, and the Commits tab's kept answer
        if (mIid > 0) {
            MergeRequestPipelinesStore.shared().clear(mPath, mIid);
            Pipelines.forgetMergeRequestPipelines(mPath, mIid);
        }
        super.onRefresh();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_STARTED, mStarted);
        Bundle cursors = new Bundle();
        for (Map.Entry<Integer, String> e : mCursors.entrySet()) {
            cursors.putString(String.valueOf(e.getKey()), e.getValue());
        }
        outState.putBundle(STATE_CURSORS, cursors);
    }

    @Override
    protected RootAdapter<Pipelines.ListItem, ? extends RecyclerView.ViewHolder>
            onCreateAdapter() {
        // A merge request's rows with the source, as approved for its tab (#390)
        mAdapter = new PipelineAdapter(getActivity(), mIid <= 0);
        return mAdapter;
    }

    @Override
    protected int getEmptyTextResId() {
        if (mFilter.isFiltering()) return R.string.no_search_results_found;
        if ("FINISHED".equals(mFilter.scope)) return R.string.pipelines_none_finished;
        return R.string.mr_pipelines_empty;
    }

    @Override
    protected Single<Response<GitLabPage<Pipelines.ListItem>>> loadPage(int page,
            boolean bypassCache) {
        if (page == 1) mCursors.clear();
        String after = page == 1 ? null : mCursors.get(page);
        if (page > 1 && after == null) {
            return Single.just(Response.success(new GitLabPage<>()));
        }
        return pageSingle(after)
                .map(answer -> {
                    boolean more = answer.hasNextPage;
                    if (more && answer.endCursor != null) {
                        mCursors.put(page + 1, answer.endCursor);
                    }
                    return Response.success(new GitLabPage<>(answer.items, page,
                            more ? page + 1 : 0, more ? page + 1 : page, answer.items.size()));
                });
    }

    /**
     * The page from {@code after}: the merge request's, with stages, put into its store for
     * its Commits tab too (#390), or the project's.
     */
    private Single<Pipelines.ProjectPipelinesPage> pageSingle(@Nullable String after) {
        if (mIid <= 0) return Pipelines.loadProjectPipelines(mPath, mFilter, after);
        MergeRequestPipelinesStore store = MergeRequestPipelinesStore.shared();
        // Taken now, as this screen's account: a page asked before a refresh isn't put in
        MergeRequestPipelinesStore.Ticket ticket = store.ticket(mPath, mIid);
        return Pipelines.loadMergeRequestPipelinesPage(mPath, mIid, after)
                .doOnSuccess(page -> store.putPage(ticket, after, page));
    }

    @Override
    public void onItemClick(Pipelines.ListItem item) {
        FragmentActivity activity = getActivity();
        String url = Pipelines.webUrl(item.path);
        if (activity == null || url == null) return;
        // Through the app's link handling, so it opens where every link to it opens
        IntentUtils.openLinkInternallyOrExternally(activity, Uri.parse(url));
    }
}
