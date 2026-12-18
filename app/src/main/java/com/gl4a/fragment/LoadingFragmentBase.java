package com.gl4a.fragment;

import android.content.Context;
import android.os.Bundle;

import androidx.fragment.app.Fragment;
import androidx.loader.app.LoaderManager;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import com.gl4a.BaseActivity;
import com.gl4a.R;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.SwipeRefreshLayout;
import com.philosophicalhacker.lib.RxLoader;

import fr.castorflex.android.smoothprogressbar.SmoothProgressBar;
import io.reactivex.SingleTransformer;

public abstract class LoadingFragmentBase extends Fragment implements
        BaseActivity.RefreshableChild, SwipeRefreshLayout.ChildScrollDelegate {
    private ViewGroup mContentContainer;
    private View mContentView;
    private SmoothProgressBar mProgress;
    private final int[] mProgressColors = new int[2];
    private boolean mContentShown = true;
    private RxLoader mRxLoader;

    public LoadingFragmentBase() {
    }

    @Override
    public void onAttach(Context context) {
        super.onAttach(context);
        mRxLoader = new RxLoader(context, LoaderManager.getInstance(this));
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
            Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.loading_fragment, container, false);

        mContentContainer = view.findViewById(R.id.content_container);
        mContentView = onCreateContentView(inflater, mContentContainer);
        mContentContainer.addView(mContentView);

        return view;
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        mProgress = view.findViewById(R.id.progress);
        // Use link/interactive colour — colorPrimary is now light grey (invisible as progress bar).
        mProgressColors[0] = UiUtils.resolveColor(mProgress.getContext(), android.R.attr.textColorLink);
        mProgressColors[1] = UiUtils.resolveColor(mProgress.getContext(), android.R.attr.textColorLink);
        mProgress.setSmoothProgressDrawableColors(mProgressColors);
        updateContentVisibility();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mContentContainer = null;
        mProgress = null;
    }

    @Override
    public boolean canChildScrollUp() {
        return UiUtils.canViewScrollUp(mContentView);
    }

    protected BaseActivity getBaseActivity() {
        return (BaseActivity) getActivity();
    }

    protected <T> SingleTransformer<T, T> makeLoaderSingle(int id, boolean force) {
        // Nothing loads for a screen whose account is gone (#378)
        if (com.gl4a.utils.AccountScope.isNone(
                com.gl4a.utils.ScreenAccount.loginOf(getActivity()))) {
            return upstream -> io.reactivex.Single.never();
        }
        // Started as its screen's account: its later steps and pages too (#378)
        return upstream -> com.gl4a.utils.AccountScope.as(
                        com.gl4a.utils.ScreenAccount.loginOf(getActivity()),
                        upstream.compose(RxUtils::doInBackground))
                .compose(mRxLoader.makeSingleTransformer(id, force));
    }

    protected void handleLoadFailure(Throwable error) {
        BaseActivity activity = getBaseActivity();
        if (activity != null) {
            activity.handleLoadFailure(error);
        }
    }

    protected void handleActionFailure(String text, Throwable error) {
        BaseActivity activity = getBaseActivity();
        if (activity != null) {
            activity.handleActionFailure(text, error);
        }
    }

    protected void setHighlightColors(int colorAttrId, int statusBarColorAttrId) {
        mProgressColors[0] = UiUtils.resolveColor(getActivity(), colorAttrId);
        mProgressColors[1] = UiUtils.resolveColor(getActivity(), statusBarColorAttrId);
        if (mProgress != null) {
            mProgress.invalidate();
        }
    }

    protected int getHighlightColor() {
        return mProgressColors[0];
    }

    protected boolean isContentShown() {
        return mContentShown;
    }

    protected void setContentShown(boolean shown) {
        if (mContentShown != shown) {
            mContentShown = shown;
            if (mContentContainer != null) {
                updateContentVisibility();
            }
        }
    }

    private void updateContentVisibility() {
        View out = mContentShown ? mProgress : mContentContainer;
        View in = mContentShown ? mContentContainer : mProgress;
        UiUtils.updateViewVisibility(out, isResumed(), false);
        UiUtils.updateViewVisibility(in, isResumed(), true);
    }

    protected abstract View onCreateContentView(LayoutInflater inflater, ViewGroup parent);

    public boolean onBackPressed() {
        return false;
    }
}
