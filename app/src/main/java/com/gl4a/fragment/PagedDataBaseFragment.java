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
import com.gl4a.gitlab.model.GitLabPage;

import android.os.Bundle;

import androidx.loader.app.LoaderManager;
import androidx.recyclerview.widget.RecyclerView;
import android.util.Pair;
import android.view.LayoutInflater;
import android.view.View;

import com.gl4a.R;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.RxUtils;
import com.philosophicalhacker.lib.RxLoader;

import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import io.reactivex.Single;
import io.reactivex.disposables.Disposable;
import io.reactivex.subjects.BehaviorSubject;
import io.reactivex.subjects.Subject;
import retrofit2.Response;

public abstract class PagedDataBaseFragment<T> extends LoadingListFragmentBase implements
        RootAdapter.OnItemClickListener<T>, RootAdapter.OnScrolledToFooterListener {
    private RootAdapter<T, ? extends RecyclerView.ViewHolder> mAdapter;
    private RxLoader mRxLoader;
    private Subject<Integer> mPageSubject;
    private Integer mNextPage;
    private View mLoadingView;
    private View mLoadingSpinner;
    private View mScrollForMore;
    private Disposable mSubscription;

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        mRxLoader = new RxLoader(getActivity(), LoaderManager.getInstance(this));
        resetSubject();
        if (shouldDoInitialLoad(savedInstanceState)) {
            setContentShown(false);
            load(false);
        }
    }

    @Override
    public void onRefresh() {
        if (mAdapter != null) {
            mAdapter.clear();
        }
        if (mSubscription != null) {
            mSubscription.dispose();
            mSubscription = null;
        }
        if (mRxLoader != null) {
            resetSubject();
            setContentShown(false);
            load(true);
        }
    }

    @Override
    protected void onRecyclerViewInflated(RecyclerView view, LayoutInflater inflater) {
        super.onRecyclerViewInflated(view, inflater);
        mAdapter = onCreateAdapter();

        // The shared spinner, shown while the next page loads (#321); "Scroll for more" in its
        // place once the list has stopped loading pages by itself (#377, setFooterWaiting)
        android.widget.LinearLayout footer = new android.widget.LinearLayout(view.getContext());
        footer.setOrientation(android.widget.LinearLayout.VERTICAL);
        footer.setLayoutParams(new RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
        mLoadingSpinner = com.gl4a.utils.InlineLoading.create(footer);
        footer.addView(mLoadingSpinner);
        mScrollForMore = inflater.inflate(R.layout.row_scroll_for_more, footer, false);
        footer.addView(mScrollForMore);
        mLoadingView = footer;
        mLoadingView.setVisibility(View.GONE);
        mAdapter.setFooterView(mLoadingView, this);
        mAdapter.setOnItemClickListener(this);
        view.setAdapter(mAdapter);
        updateEmptyState();
    }

    @Override
    protected boolean hasDividers() {
        return mAdapter.hasDividers() && !mAdapter.isCardStyle();
    }

    @Override
    protected boolean hasCards() {
        return mAdapter.isCardStyle();
    }

    protected void resetSubject() {
        mNextPage = null;
        mPageSubject = BehaviorSubject.createDefault(1);
        mPageSubject.onNext(1);
    }

    protected boolean shouldDoInitialLoad(Bundle savedInstanceState) {
        return true;
    }

    /**
     * The first load, for a list that put it off ({@link #shouldDoInitialLoad} false), as
     * {@link #onViewCreated} would have made it: not forced, nothing cleared (#372). Unused
     * by lists that load at once.
     */
    protected void startInitialLoad() {
        if (mRxLoader == null) return;
        setContentShown(false);
        load(false);
    }

    private void load(boolean force) {
        mSubscription = mPageSubject
                .flatMap(page -> loadPage(page, force)
                        .map(response -> {
                            if (response.code() == HttpURLConnection.HTTP_NO_CONTENT) {
                                return Response.success(new ApiHelpers.DummyPage<T>());
                            }
                            return response;
                        })
                        .map(ApiHelpers::throwOnFailure)
                        .compose(RxUtils::doInBackground)
                        .toObservable())
                .scan(Pair.create(new ArrayList<T>(), 0), (pair, page) -> {
                    pair.first.addAll(page.items());
                    return Pair.create(pair.first, page.next());
                })
                // filter out initial value
                .filter(pair -> pair.second == null || pair.second != 0)
                .compose(mRxLoader.makeObservableTransformer(0, force))
                .subscribe(result -> {
                    fillData(result.first, result.second);
                    setContentShown(true);
                    updateEmptyState();
                }, this::handleLoadFailure);
    }

    private void fillData(List<T> data, Integer nextPage) {
        mNextPage = nextPage;
        mLoadingView.setVisibility(nextPage != null ? View.VISIBLE : View.GONE);

        if (mAdapter.getCount() > 0 && !data.isEmpty() && data.iterator().next() == mAdapter.getItem(0)) {
            // there are common items, preserve them in order to keep the scroll position
            ArrayList<T> newData = new ArrayList<>();
            int index = 0, count = mAdapter.getCount();
            for (T item : data) {
                if (index < count && item == mAdapter.getItem(index++)) {
                    // we already know about the item
                    continue;
                }
                newData.add(item);
            }
            onAddData(mAdapter, newData);
        } else {
            mAdapter.clear();
            onAddData(mAdapter, data);
        }
    }

    protected void onAddData(RootAdapter<T, ? extends RecyclerView.ViewHolder> adapter, Collection<T> data) {
        adapter.addAll(data);
    }

    @Override
    public void onScrolledToFooter() {
        if (mNextPage != null && mLoadingView.getVisibility() == View.VISIBLE) {
            // Even if our subscription above is active, the page subject might not be subscribed
            // to yet - this is the case if the data comes from the RX loader's cache. In that case,
            // updating the page subject is pointless at this point. Force a load to subscribe to
            // the page subject, which will cause the data to be delivered again, after which
            // onScrolledToFooter will be called again.
            if (mPageSubject.hasObservers()) {
                mPageSubject.onNext(mNextPage);
            } else {
                load(true);
            }
            mNextPage = null;
        }
    }

    /**
     * The footer while there's a next page: the spinner, or, {@code waiting}, "Scroll for
     * more", when the list has stopped loading pages by itself (#377).
     */
    protected void setFooterWaiting(boolean waiting) {
        if (mLoadingSpinner == null) return;
        mLoadingSpinner.setVisibility(waiting ? View.GONE : View.VISIBLE);
        mScrollForMore.setVisibility(waiting ? View.VISIBLE : View.GONE);
    }

    /**
     * The footer's spinner while the first page is still on its way, for a list that shows
     * rows it already had before it (#390, a merge request's Pipelines tab); the page's
     * answer sets the footer as always when it comes. Only called by such a list: every
     * other list's footer is as it was.
     */
    protected void showFooterLoading() {
        if (mLoadingView == null) return;
        setFooterWaiting(false);
        mLoadingView.setVisibility(View.VISIBLE);
    }

    /** Whether GitLab has a next page the list loads when its end comes into view. */
    protected boolean hasNextPage() {
        return mNextPage != null && mNextPage != 0;
    }

    protected abstract RootAdapter<T, ? extends RecyclerView.ViewHolder> onCreateAdapter();
    protected abstract Single<Response<GitLabPage<T>>> loadPage(int page, boolean bypassCache);
    public abstract void onItemClick(T item);
}
