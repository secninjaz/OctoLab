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

import androidx.recyclerview.widget.RecyclerView;
import android.view.LayoutInflater;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.adapter.EventAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.gitlab.model.GitLabEvent;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.service.GitLabProjectService;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.Single;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;
import retrofit2.Response;

/**
 * Base fragment for displaying GitLab events (activity feed).
 *
 * NOTE: The original GitHub event handling logic (payload type dispatch, context menus, etc.)
 * has been stubbed because GitHub SDK payload types are no longer available and GitLab's
 * event structure is fundamentally different. Subclasses provide the data source; full
 * event-type handling is pending GitLab-native implementation.
 */
public abstract class EventListFragment extends PagedDataBaseFragment<GitLabEvent> {

    private EventAdapter mAdapter;
    private final Map<Long, String> mProjectPaths = new HashMap<>();
    private final Set<Long> mFetchingIds = new HashSet<>();

    @Override
    protected RootAdapter<GitLabEvent, ? extends RecyclerView.ViewHolder> onCreateAdapter() {
        mAdapter = new EventAdapter(getActivity());
        return mAdapter;
    }

    @Override
    protected void onRecyclerViewInflated(RecyclerView view, LayoutInflater inflater) {
        super.onRecyclerViewInflated(view, inflater);
        // The feed's timeline line (#287)
        view.addItemDecoration(com.gl4a.widget.TimelineLineDecoration.forFeed(
                view.getContext(), null));
        // Your scroll goes on after the pages the list loaded by itself (#377): one swipe that
        // reaches the end loads the next, also when the end was already partly in view
        view.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    mAutoLoads.scrolled();
                } else if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    continueAtEnd(recyclerView);
                }
            }

            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (dy > 0) continueAtEnd(recyclerView);
            }
        });
    }

    // What the list loaded by itself (Issues kept on the device, #377)
    private final com.gl4a.utils.EmptyPageAutoLoads mAutoLoads =
            new com.gl4a.utils.EmptyPageAutoLoads();
    // The end came into view after the most pages loaded by itself: it waits for your scroll
    private boolean mWaitingForScroll;
    private static final String STATE_AUTO_LOADS = "event_list_auto_loads";
    private static final String STATE_WAITING = "event_list_waiting";

    /**
     * Whether this list is one of the Activity screen's, whose type filter may be kept on the
     * device (Issues, #377), and so limits what it loads by itself. Other event lists as before.
     */
    protected boolean usesActivityFilter() {
        return false;
    }

    /** Whether what the list loads by itself is limited now: Activity with Issues (#377). */
    private boolean limitsLoads() {
        return usesActivityFilter() && com.gl4a.utils.ActivityFeedOptions.filtersOnDevice();
    }

    @Override
    public void onCreate(android.os.Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Kept when the phone turns, so it doesn't load more by itself than before (#377)
        if (savedInstanceState != null) {
            mAutoLoads.restore(savedInstanceState.getIntArray(STATE_AUTO_LOADS));
            mWaitingForScroll = savedInstanceState.getBoolean(STATE_WAITING);
        }
    }

    @Override
    public void onSaveInstanceState(android.os.Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putIntArray(STATE_AUTO_LOADS, mAutoLoads.state());
        outState.putBoolean(STATE_WAITING, mWaitingForScroll);
    }

    @Override
    public void onRefresh() {
        mAutoLoads.reset();
        setWaiting(false);
        super.onRefresh();
    }

    /**
     * The list's end came into view. With Issues kept on the device (#377), at most
     * EmptyPageAutoLoads.MAX pages by itself since your last scroll, whatever they showed;
     * then "Scroll for more" until you scroll. Other filters and lists as before.
     */
    @Override
    public void onScrolledToFooter() {
        if (limitsLoads() && hasNextPage() && !mAutoLoads.mayLoad()) {
            setWaiting(true);
            return;
        }
        setWaiting(false);
        super.onScrolledToFooter();
    }

    /** Your swipe reached the end while the list waits: the next page, without a second one. */
    private void continueAtEnd(RecyclerView recyclerView) {
        if (mWaitingForScroll && mAutoLoads.hasScrolled()
                && !recyclerView.canScrollVertically(1)) {
            onScrolledToFooter();
        }
    }

    private void setWaiting(boolean waiting) {
        mWaitingForScroll = waiting;
        setFooterWaiting(waiting);
    }

    /**
     * A page with nothing to show (Issues kept on the device, #377) but more after it isn't
     * "No events": the list and its footer stay, the spinner or "Scroll for more".
     */
    @Override
    protected boolean hasMoreToLoad() {
        return limitsLoads() && hasNextPage();
    }

    @Override
    protected int getEmptyTextResId() {
        return R.string.no_events_found;
    }

    @Override
    public void onItemClick(GitLabEvent event) {
        // The item's own target, as GitLab web links it (#140)
        String url = com.gl4a.utils.EventLinks.mainUrl(event, mProjectPaths.get(event.projectId));
        if (url != null && getActivity() != null) {
            com.gl4a.utils.IntentUtils.openLinkInternallyOrExternally(getActivity(),
                    android.net.Uri.parse(url));
        }
    }

    @Override
    protected void onAddData(RootAdapter<GitLabEvent, ? extends RecyclerView.ViewHolder> adapter,
            Collection<GitLabEvent> data) {
        super.onAddData(adapter, data);
        fetchMissingProjectPaths(data);
    }

    private void fetchMissingProjectPaths(Collection<GitLabEvent> events) {
        Set<Long> needed = new HashSet<>();
        boolean known = false;
        for (GitLabEvent e : events) {
            if (e.projectId <= 0 || mProjectPaths.containsKey(e.projectId)) continue;
            // Known this session from a list or an earlier lookup: no request (#315)
            String path = com.gl4a.utils.ProjectPaths.get(e.projectId);
            if (path != null) {
                mProjectPaths.put(e.projectId, path);
                known = true;
            } else if (!mFetchingIds.contains(e.projectId)) {
                needed.add(e.projectId);
            }
        }
        if (known && mAdapter != null) mAdapter.setProjectPaths(mProjectPaths);
        if (needed.isEmpty()) return;
        mFetchingIds.addAll(needed);

        List<Single<Response<GitLabProject>>> calls = new ArrayList<>();
        GitLabProjectService svc = ServiceFactory.get(GitLabProjectService.class, false);
        for (long id : needed) {
            calls.add(svc.getProject(id));
        }
        Single.merge(calls)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                    response -> {
                        if (response.isSuccessful() && response.body() != null) {
                            GitLabProject p = response.body();
                            com.gl4a.utils.ProjectPaths.put(p);
                            String path = p.pathWithNamespace != null
                                    ? p.pathWithNamespace : p.name;
                            if (path != null) mProjectPaths.put(p.id, path);
                        }
                        if (mAdapter != null) mAdapter.setProjectPaths(mProjectPaths);
                    },
                    error -> { /* best-effort — silently skip */ }
                );
    }

    @Override
    protected Single<Response<GitLabPage<GitLabEvent>>> loadPage(int page, boolean bypassCache) {
        return loadRawPage(page, bypassCache)
                .map(response -> {
                    // The events API names some users "****" too (#193, #195)
                    GitLabPage<GitLabEvent> body = response.body();
                    if (response.isSuccessful() && body != null && body.items() != null) {
                        java.util.List<com.gl4a.gitlab.model.GitLabUser> authors =
                                new java.util.ArrayList<>();
                        for (GitLabEvent event : body.items()) {
                            if (event.actor() != null) authors.add(event.actor());
                        }
                        com.gl4a.utils.MaskedNames.unmaskUsers(authors);
                    }
                    return response;
                });
    }

    protected abstract Single<Response<GitLabPage<GitLabEvent>>> loadRawPage(int page, boolean bypassCache);
}
