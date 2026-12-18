package com.gl4a.fragment;

import android.os.Bundle;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.GistActivity;
import com.gl4a.adapter.GistAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.model.GitLabSnippet;
import com.gl4a.gitlab.service.GitLabSnippetService;
import com.gl4a.utils.ApiHelpers;

import java.util.List;

import io.reactivex.Single;
import retrofit2.Response;

public class GistListFragment extends PagedDataBaseFragment<GitLabSnippet> implements
        RootAdapter.OnItemClickListener<GitLabSnippet> {

    public static GistListFragment newInstance(String userLogin, long userId) {
        Bundle args = new Bundle();
        args.putString("user", userLogin);
        args.putLong("user_id", userId);

        GistListFragment f = new GistListFragment();
        f.setArguments(args);
        return f;
    }

    private String mUserLogin;
    private long mUserId;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mUserLogin = getArguments().getString("user");
        mUserId = getArguments().getLong("user_id", -1L);
    }

    @Override
    protected Single<Response<GitLabPage<GitLabSnippet>>> loadPage(int page, boolean bypassCache) {
        // Another user's snippets: GitLab has no API for them (users/:id/snippets always
        // answers 404), so none is asked, and the list is empty as before (#378)
        if (mUserId > 0) {
            return Single.just(Response.success(new GitLabPage<>(
                    java.util.Collections.<GitLabSnippet>emptyList(), page, 0, 1, 0)));
        }
        final GitLabSnippetService service = ServiceFactory.get(GitLabSnippetService.class, bypassCache);
        return service.listMySnippets(page, 25).map(response -> {
            if (response.isSuccessful()) {
                return Response.success(ApiHelpers.toPage(response));
            }
            return Response.<GitLabPage<GitLabSnippet>>error(response.errorBody(), response.raw());
        });
    }

    @Override
    protected RootAdapter<GitLabSnippet, ? extends RecyclerView.ViewHolder> onCreateAdapter() {
        GistAdapter adapter = new GistAdapter(getActivity(), mUserLogin);
        adapter.setOnItemClickListener(this);
        return adapter;
    }

    @Override
    protected int getEmptyTextResId() {
        return R.string.no_gists_found;
    }

    @Override
    public void onItemClick(GitLabSnippet snippet) {
        startActivity(GistActivity.makeIntent(getActivity(), snippet.id()));
    }
}
