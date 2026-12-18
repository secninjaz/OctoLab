package com.gl4a.fragment;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.gl4a.BaseActivity;
import com.gl4a.R;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.DividerItemDecoration;
import com.gl4a.widget.SwipeRefreshLayout;
import com.pluscubed.recyclerfastscroll.RecyclerFastScroller;

public abstract class LoadingListFragmentBase extends LoadingFragmentBase implements
        BaseActivity.RefreshableChild, SwipeRefreshLayout.ChildScrollDelegate {
    private RecyclerView mRecyclerView;
    private LinearLayoutManager mLayoutManager;
    private NestedScrollView mEmptyViewContainer;
    private RecyclerFastScroller mFastScroller;

    /**
     * Which list a saved scroll position belongs to. A tab that's made again (e.g. another
     * filter or sort) is handed the saved state of the tab it replaces, and mustn't scroll to
     * that list's position; the list itself, back after turning the phone, keeps it. Its
     * arguments' hash couldn't tell them apart: a Bundle's hash is the object's own, and the
     * restored list has its arguments back as a new Bundle, so it never kept its place (#366).
     * Kept in the arguments, which stay with the list itself but not with its saved state.
     */
    private static final String ARG_LIST_ID = "loading_list_id";
    private static final String STATE_KEY_LIST_ID = "list_id";

    public interface OnRecyclerViewCreatedListener {
        void onRecyclerViewCreated(Fragment fragment, RecyclerView recyclerView);
    }

    public LoadingListFragmentBase() {

    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle args = getArguments();
        if (args != null && !args.containsKey(ARG_LIST_ID)) {
            args.putString(ARG_LIST_ID, java.util.UUID.randomUUID().toString());
        }
    }

    /** This list's own id, null for a list made without arguments (#366). */
    private String listId() {
        Bundle args = getArguments();
        return args != null ? args.getString(ARG_LIST_ID) : null;
    }

    protected LinearLayoutManager createLayoutManager(android.content.Context context) {
        // A row that takes focus from a touch (selectable text) doesn't scroll the list (#378)
        return new com.gl4a.widget.TouchFocusLayoutManager(context);
    }

    @Override
    protected View onCreateContentView(LayoutInflater inflater, ViewGroup parent) {
        View view = inflater.inflate(R.layout.list_fragment_content, parent, false);

        mEmptyViewContainer = view.findViewById(R.id.empty_view_container);
        TextView emptyView = view.findViewById(android.R.id.empty);
        int emptyTextResId = getEmptyTextResId();
        if (emptyTextResId != 0) {
            emptyView.setText(emptyTextResId);
        }

        mLayoutManager = createLayoutManager(view.getContext());
        mRecyclerView = view.findViewById(R.id.list);
        mRecyclerView.setLayoutManager(mLayoutManager);
        onRecyclerViewInflated(mRecyclerView, inflater);
        if (hasDividers()) {
            mRecyclerView.addItemDecoration(new DividerItemDecoration(view.getContext()));
        }
        if (!hasCards()) {
            mRecyclerView.setBackgroundResource(R.color.list_background);
        }

        mFastScroller = view.findViewById(R.id.fast_scroller);
        mFastScroller.attachRecyclerView(mRecyclerView);
        mFastScroller.setVisibility(View.VISIBLE);
        mFastScroller.setOnHandleTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getBaseActivity().setRightDrawerLockedClosed(true);
                    break;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    getBaseActivity().setRightDrawerLockedClosed(false);
                    break;
            }

            return false;
        });

        return view;
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (savedInstanceState != null) {
            // Another list's saved state: not scrolled to its position (#366)
            if (!android.text.TextUtils.equals(listId(),
                    savedInstanceState.getString(STATE_KEY_LIST_ID))) {
                RecyclerView.Adapter<?> adapter = mRecyclerView.getAdapter();
                adapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT);
            }
        }
        if (getActivity() instanceof OnRecyclerViewCreatedListener) {
            ((OnRecyclerViewCreatedListener) getActivity()).onRecyclerViewCreated(this, mRecyclerView);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putString(STATE_KEY_LIST_ID, listId());
        super.onSaveInstanceState(outState);
    }

    @Override
    public boolean canChildScrollUp() {
        return getView() != null && UiUtils.canViewScrollUp(mRecyclerView);
    }

    /**
     * A list GitLab refuses for the user's role (403/404) says so in its own place, e.g. a
     * tab, instead of replacing the whole screen with an error (#304).
     */
    @Override
    protected void handleLoadFailure(Throwable error) {
        if (!com.gl4a.utils.ProjectAccess.isRefused(error) || mRecyclerView == null
                || getView() == null) {
            super.handleLoadFailure(error);
            return;
        }
        TextView emptyView = getView().findViewById(android.R.id.empty);
        if (emptyView != null) {
            emptyView.setText(com.gl4a.utils.ProjectAccess.refusedMessage(requireContext(),
                    error));
        }
        setContentShown(true);
        mRecyclerView.setVisibility(View.GONE);
        mEmptyViewContainer.setVisibility(View.VISIBLE);
    }

    protected void updateEmptyState() {
        if (mRecyclerView == null) {
            return;
        }

        boolean empty = false;
        RecyclerView.Adapter<?> adapter = mRecyclerView.getAdapter();
        if (adapter instanceof RootAdapter) {
            // don't count headers and footers
            empty = ((RootAdapter) adapter).getCount() == 0;
        } else if (adapter != null) {
            empty = adapter.getItemCount() == 0;
        }
        // Nothing yet, but more to come: the list (with its header and footer) stays
        if (empty && hasMoreToLoad()) {
            empty = false;
        }

        mRecyclerView.setVisibility(empty ? View.GONE : View.VISIBLE);
        mEmptyViewContainer.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    /**
     * Whether more of the list can still be loaded, so an empty first part isn't shown as
     * "nothing here" (a milestone's participants or labels, #157). None by default.
     */
    protected boolean hasMoreToLoad() {
        return false;
    }

    protected void onRecyclerViewInflated(RecyclerView view, LayoutInflater inflater) {
    }

    protected void scrollToAndHighlightPosition(final int position) {
        getBaseActivity().collapseAppBar();
        // Jump to position immediately, then refine via a layout-aware correction.
        mRecyclerView.scrollToPosition(position);
        mRecyclerView.postDelayed(() -> {
            mLayoutManager.scrollToPositionWithOffset(position, 0);
            // Correct clipping for the last item (e.g. obscured by the comment input box).
            mRecyclerView.postDelayed(() -> {
                android.view.View child = mLayoutManager.findViewByPosition(position);
                if (child != null) {
                    int childBottom = mLayoutManager.getDecoratedBottom(child);
                    int rvBottom = mRecyclerView.getHeight() - mRecyclerView.getPaddingBottom();
                    if (childBottom > rvBottom) mRecyclerView.scrollBy(0, childBottom - rvBottom + 8);
                }
            }, 100);
        }, 100);
        final RecyclerView.Adapter<?> adapter = mRecyclerView.getAdapter();
        if (adapter instanceof RootAdapter) {
            mRecyclerView.postDelayed(() -> ((RootAdapter) adapter).highlight(position), 500);
        }
    }

    protected boolean hasDividers() {
        return true;
    }
    protected boolean hasCards() { return false; }

    @Override
    protected void setHighlightColors(int colorAttrId, int statusBarColorAttrId) {
        super.setHighlightColors(colorAttrId, statusBarColorAttrId);
        UiUtils.trySetListOverscrollColor(mRecyclerView, getHighlightColor());
        mFastScroller.setHandlePressedColor(getHighlightColor());
    }

    protected abstract int getEmptyTextResId();
}
