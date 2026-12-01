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

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.MilestoneActivity;
import com.gl4a.adapter.MilestoneAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.service.GitLabMilestoneService;
import com.gl4a.utils.ActivityResultHelpers;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.Milestones;

import java.util.Objects;

import io.reactivex.Single;
import retrofit2.Response;

/**
 * One tab of a project's or group's milestones (#157, #327), as GitLab's Milestones page: Open,
 * Closed or All, GitLab's title search and sort. Each page is the REST list plus ONE GraphQL
 * query for the rows' counts (REST has none).
 */
public class IssueMilestoneListFragment extends PagedDataBaseFragment<GitLabMilestone> {
    /** The tabs' states, as GitLab's list takes them; null is All. */
    public static final String STATE_OPEN = "active";
    public static final String STATE_CLOSED = "closed";

    private static final int PAGE_SIZE = 20;

    private boolean mGroup;
    private String mPath;
    private String mState;
    private String mSearch;
    private String mSort;

    // A milestone changed or deleted on its page: the list again, and the caller told
    private final ActivityResultLauncher<Intent> mMilestoneLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultHelpers.ActivityResultSuccessCallback(() -> {
                FragmentActivity activity = getActivity();
                if (activity != null) activity.setResult(android.app.Activity.RESULT_OK);
                if (isAdded()) onRefresh();
            })
    );

    /**
     * @param state {@link #STATE_OPEN}, {@link #STATE_CLOSED} or null for all
     * @param search GitLab's title search, or null
     * @param sort GitLab's sort (due_date_asc …)
     */
    public static IssueMilestoneListFragment newInstance(Milestones.Ref ref, String state,
            String search, String sort) {
        IssueMilestoneListFragment f = new IssueMilestoneListFragment();
        Bundle args = new Bundle();
        args.putBoolean("group", ref.group);
        args.putString("path", ref.path);
        args.putString("state", state);
        args.putString("search", search);
        args.putString("sort", sort);
        f.setArguments(args);
        return f;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle args = requireArguments();
        mGroup = args.getBoolean("group");
        mPath = args.getString("path");
        mState = args.getString("state");
        mSearch = args.getString("search");
        mSort = args.getString("sort");
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (STATE_CLOSED.equals(mState)) {
            setHighlightColors(R.attr.colorIssueClosed, R.attr.colorIssueClosedDark);
        } else {
            setHighlightColors(R.attr.colorIssueOpen, R.attr.colorIssueOpenDark);
        }
    }

    /** The tab's state: {@link #STATE_OPEN}, {@link #STATE_CLOSED} or null for all. */
    public String state() {
        Bundle args = getArguments();
        return args != null ? args.getString("state") : null;
    }

    /** Whether this tab shows {@code search} sorted by {@code sort}. */
    public boolean shows(String search, String sort) {
        Bundle args = getArguments();
        return args != null && TextUtils.equals(args.getString("search"), search)
                && Objects.equals(args.getString("sort"), sort);
    }

    private Milestones.Ref ref() {
        return new Milestones.Ref(mGroup, mPath);
    }

    @Override
    protected RootAdapter<GitLabMilestone, ? extends RecyclerView.ViewHolder> onCreateAdapter() {
        // The project or group of each row only in a group's list, where they differ
        return new MilestoneAdapter(getActivity(), mGroup);
    }

    @Override
    protected int getEmptyTextResId() {
        if (!TextUtils.isEmpty(mSearch)) return R.string.picker_nothing_found;
        if (STATE_OPEN.equals(mState)) return R.string.no_open_milestones_found;
        if (STATE_CLOSED.equals(mState)) return R.string.no_closed_milestones_found;
        return R.string.no_milestones_found;
    }

    @Override
    public void onItemClick(GitLabMilestone milestone) {
        Milestones.Ref ref = Milestones.refOf(milestone, ref());
        mMilestoneLauncher.launch(MilestoneActivity.makeIntent(requireActivity(),
                ref.group, ref.path, milestone.iid));
    }

    @Override
    protected Single<Response<GitLabPage<GitLabMilestone>>> loadPage(int page,
            boolean bypassCache) {
        GitLabMilestoneService service =
                ServiceFactory.get(GitLabMilestoneService.class, bypassCache);
        final Milestones.Ref ref = ref();
        return service.list(ref.restScope(), mState, TextUtils.isEmpty(mSearch) ? null : mSearch,
                        mSort, ref.group ? Boolean.TRUE : null, null, page, PAGE_SIZE)
                .map(response -> {
                    if (!response.isSuccessful()) {
                        return Response.<GitLabPage<GitLabMilestone>>error(
                                response.errorBody(), response.raw());
                    }
                    GitLabPage<GitLabMilestone> result = ApiHelpers.toPage(response);
                    // The page's counts in one query, before the rows show (#157)
                    Milestones.loadCounts(result.items(), ref);
                    return Response.success(result);
                });
    }
}
