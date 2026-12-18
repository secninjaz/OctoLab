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
import androidx.core.content.ContextCompat;

import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.GistListActivity;
import com.gl4a.activities.OrganizationMemberListActivity;
import com.gl4a.activities.RepositoryActivity;
import com.gl4a.activities.RepositoryListActivity;
import com.gl4a.activities.UserActivity;
import com.gl4a.gitlab.model.GitLabGroup;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabGroupService;
import com.gl4a.gitlab.service.GitLabProjectService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.StringUtils;
import com.gl4a.widget.OverviewRow;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import retrofit2.Response;

public class UserFragment extends LoadingFragmentBase implements
        OverviewRow.OnIconClickListener, View.OnClickListener {
    public static UserFragment newInstance(GitLabUser user) {
        UserFragment f = new UserFragment();

        Bundle args = new Bundle();
        args.putParcelable("user", user);
        f.setArguments(args);

        return f;
    }

    private static final int ID_LOADER_REPO_LIST = 0;
    private static final int ID_LOADER_ORG_LIST = 1;
    private static final int ID_LOADER_ORG_MEMBER_COUNT = 2;
    private static final int ID_LOADER_CONTRIBUTED = 3;
    private static final int ID_LOADER_MEMBERSHIPS = 4;

    private GitLabUser mUser;
    private View mContentView;
    // GitLab has no follower/following concept; suppress the row
    private boolean mIsSelf;
    // All of the user's projects, not just the preview's (#201); -1 if unknown
    private int mRepoTotal = -1;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mUser = getArguments().getParcelable("user");
        mIsSelf = com.gl4a.utils.Accounts.isMe(mUser);
        setHasOptionsMenu(true);
    }

    @Override
    protected View onCreateContentView(LayoutInflater inflater, ViewGroup parent) {
        mContentView = inflater.inflate(R.layout.user, parent, false);
        return mContentView;
    }

    @Override
    public void onRefresh() {
        loadTopRepositories(true);
        loadContributedProjects(true);
        loadMemberships(true);
        loadGroupsIfUser(true);
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        fillData();
        loadTopRepositories(false);
        loadContributedProjects(false);
        loadMemberships(false);
        loadGroupsIfUser(false);

        setContentShown(true);
    }

    private void fillData() {
        ImageView gravatar = mContentView.findViewById(R.id.iv_gravatar);
        AvatarHandler.assignAvatar(gravatar, mUser);
        // Tapping the picture opens it large; with no picture (initials) nothing opens (#358)
        if (mUser.avatarUrl() != null) {
            gravatar.setContentDescription(getString(R.string.profile_picture));
            gravatar.setOnClickListener(v -> PicturePreviewDialogFragment.show(this, gravatar,
                    mUser.avatarUrl(), getString(R.string.profile_picture)));
        }

        OverviewRow joinDateRow = mContentView.findViewById(R.id.join_date_row);
        if (mUser.createdAt != null) {
            // A date, not the raw timestamp (2026-09-30T05:23:10.085Z)
            java.util.Date joined = StringUtils.parseIsoDate(mUser.createdAt);
            joinDateRow.setText(getString(R.string.user_created_at, joined != null
                    ? java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
                            .format(joined)
                    : mUser.createdAt));
            joinDateRow.setVisibility(View.VISIBLE);
        } else {
            joinDateRow.setVisibility(View.GONE);
        }

        // GitLab has no followers/following concept; hide those rows
        OverviewRow followersRow = mContentView.findViewById(R.id.followers_row);
        OverviewRow followingRow = mContentView.findViewById(R.id.following_row);
        followersRow.setVisibility(View.GONE);
        followingRow.setVisibility(View.GONE);

        OverviewRow membersRow = mContentView.findViewById(R.id.members_row);
        // Show members row for all users; GitLab groups are handled in the group section
        membersRow.setVisibility(View.GONE);

        // GitLab has no API to list another user's snippets; only show for self.
        OverviewRow gistsRow = mContentView.findViewById(R.id.gists_row);
        if (mIsSelf) {
            gistsRow.setVisibility(View.VISIBLE);
            gistsRow.setText(getString(R.string.my_gists));
            gistsRow.setClickIntent(GistListActivity.makeIntent(getActivity(), mUser.login(), -1L));
        } else {
            gistsRow.setVisibility(View.GONE);
        }

        // publicRepos() maps to public_projects_count which GitLab only returns for self.
        // Leave count as 0 initially — fillTopRepos() will update it once projects load.
        OverviewRow reposRow = mContentView.findViewById(R.id.repos_row);
        reposRow.setText(getResources().getQuantityString(
                R.plurals.user_personal_project_count, 0, 0));
        reposRow.setClickIntent(RepositoryListActivity.makeIntent(getActivity(), mUser.login(), false));

        // GitLab does not expose a "type" field with bot/org distinction on the user model
        OverviewRow typeRow = mContentView.findViewById(R.id.type_row);
        typeRow.setVisibility(View.GONE);

        // Display name, with the @username under it, like GitLab web (#195)
        TextView tvName = mContentView.findViewById(R.id.tv_name);
        String displayName = ApiHelpers.getUserDisplayName(getActivity(), mUser);
        tvName.setText(displayName);
        TextView tvUsername = mContentView.findViewById(R.id.tv_username);
        // Shown even when it equals the display name, as GitLab does (#231)
        if (mUser.login() != null) {
            tvUsername.setText(ApiHelpers.formatUsername(mUser.login()));
            tvUsername.setVisibility(View.VISIBLE);
        } else {
            tvUsername.setVisibility(View.GONE);
        }

        fillTextView(R.id.tv_email, mUser.email());
        fillTextView(R.id.tv_website, mUser.blog());
        fillTextView(R.id.tv_company, mUser.company());
        fillTextView(R.id.tv_location, mUser.location());
        fillTextView(R.id.tv_bio, mUser.bio() != null ? StringUtils.withEmoji(mUser.bio()) : null);
    }

    private static int orZero(Integer count) {
        return count != null ? count : 0;
    }

    private void fillTextView(int id, String text) {
        TextView view = mContentView.findViewById(id);
        if (!StringUtils.isBlank(text)) {
            view.setText(text);
            view.setVisibility(View.VISIBLE);
        } else {
            view.setVisibility(View.GONE);
        }
    }

    @Override
    public void onClick(View view) {
        int id = view.getId();
        Intent intent = null;

        if (id == R.id.btn_repos) {
            intent = RepositoryListActivity.makeIntent(getActivity(), mUser.login(), false);
        } else if (id == R.id.btn_contributed) {
            intent = com.gl4a.activities.UserProjectListActivity.makeIntent(getActivity(),
                    mUser.id, mUser.login(),
                    com.gl4a.activities.UserProjectListActivity.TYPE_CONTRIBUTED);
        } else if (id == R.id.btn_member_of) {
            intent = com.gl4a.activities.UserProjectListActivity.makeIntent(getActivity(),
                    mUser.id, mUser.login(),
                    com.gl4a.activities.UserProjectListActivity.TYPE_MEMBER_OF);
        } else if (view.getTag() instanceof GitLabProject) {
            intent = RepositoryActivity.makeIntent(getActivity(), (GitLabProject) view.getTag());
        } else if (view.getTag() instanceof GitLabGroup) {
            // Fix: groups are not users; navigate to the group's repository list instead of
            // UserActivity (which would call /users?username=<path> and crash on a 0-result list).
            GitLabGroup group = (GitLabGroup) view.getTag();
            intent = com.gl4a.activities.GroupActivity.makeIntent(getActivity(),
                    group.fullPath != null ? group.fullPath : group.path);
        } else if (view.getTag() instanceof GitLabUser) {
            intent = UserActivity.makeIntent(getActivity(), (GitLabUser) view.getTag());
        }
        if (intent != null) {
            startActivity(intent);
        }
    }

    @Override
    public void onIconClick(OverviewRow row) {
        // No follow toggle in GitLab
    }

    private void fillTopRepos(Collection<GitLabProject> topRepos, Map<Long, String> roles) {
        View progress = mContentView.findViewById(R.id.pb_top_repos);
        LinearLayout ll = mContentView.findViewById(R.id.ll_top_repos);
        ll.removeAllViews();

        LayoutInflater inflater = getLayoutInflater();

        if (topRepos != null) {
            for (GitLabProject repo : topRepos) {
                ll.addView(makeProjectRow(inflater, ll, repo, roles));
            }
        }

        View btnMore = getView().findViewById(R.id.btn_repos);
        if (topRepos != null && !topRepos.isEmpty()) {
            btnMore.setOnClickListener(this);
            btnMore.setVisibility(hasMore(mRepoTotal, topRepos.size())
                    ? View.VISIBLE : View.GONE);
        } else {
            TextView hintView = (TextView) inflater.inflate(R.layout.hint_view, ll, false);
            hintView.setText(R.string.user_no_personal_projects);
            ll.addView(hintView);
        }

        ll.setVisibility(View.VISIBLE);
        progress.setVisibility(View.GONE);

        // The total from GitLab, not the 5 loaded for this preview, which capped it at 5 (#201);
        // publicRepos() returns 0 for other users
        if (topRepos != null) {
            OverviewRow reposRow = mContentView.findViewById(R.id.repos_row);
            int count = mRepoTotal >= 0 ? mRepoTotal : topRepos.size();
            reposRow.setText(getResources().getQuantityString(
                    R.plurals.user_personal_project_count, count, count));
        }
    }

    private void fillGroups(List<GitLabGroup> groups) {
        ViewGroup llOrgs = mContentView.findViewById(R.id.ll_orgs);
        LinearLayout llOrg = mContentView.findViewById(R.id.ll_org);
        int count = groups != null ? groups.size() : 0;
        LayoutInflater inflater = getLayoutInflater();

        llOrg.removeAllViews();
        llOrgs.setVisibility(count > 0 ? View.VISIBLE : View.GONE);

        for (int i = 0; i < count; i++) {
            GitLabGroup group = groups.get(i);
            View rowView = inflater.inflate(R.layout.selectable_label_with_avatar, llOrg, false);

            // Fix: tag the row with the GitLabGroup object, not a synthetic GitLabUser.
            // onClick() will route GitLabGroup tags to RepositoryListActivity (group projects),
            // avoiding the crash from calling /users?username=<groupPath> on a group namespace.
            rowView.setOnClickListener(this);
            rowView.setTag(group);

            // For avatar display we still need a GitLabUser-compatible object
            GitLabUser groupUser = new GitLabUser();
            groupUser.id = group.id;
            groupUser.username = group.path;
            groupUser.name = group.name;
            groupUser.avatarUrl = group.avatarUrl;

            ImageView avatar = rowView.findViewById(R.id.iv_gravatar);
            // The one shared group logo, not a user avatar (#176).
            // On the shared logo frame: the row's view is a LogoImageView (#286)
            AvatarHandler.assignGroupLogo(avatar, group);

            TextView nameView = rowView.findViewById(R.id.tv_title);
            nameView.setText(group.name);

            llOrg.addView(rowView);
        }
    }

    /**
     * The number of projects in all pages, from GitLab's X-Total header; -1 if it's missing
     * (GitLab leaves it out for very large lists).
     */
    private static int totalCount(Response<?> response) {
        String total = response.headers().get("X-Total");
        if (total != null) {
            try {
                return Integer.parseInt(total.trim());
            } catch (NumberFormatException e) {
                // fall through
            }
        }
        return -1;
    }

    private void loadTopRepositories(boolean force) {
        GitLabProjectService service = ServiceFactory.get(GitLabProjectService.class, force, 5);
        Single<Response<List<GitLabProject>>> observable;

        // Personal projects (the user's own namespace), also on your own profile, as on
        // GitLab; projects you're a member of are under "Member of" (#232).
        // GitLab GET /users/:id/projects needs the numeric user ID, not the username.
        com.gl4a.gitlab.service.GitLabUserService userService = ServiceFactory.get(
                com.gl4a.gitlab.service.GitLabUserService.class, force);
        observable = userService.getUserProjects(mUser.id, 1, 5);

        observable
                // The total travels with the list, so a cached result after rotation keeps it
                .map(response -> Preview.of(mUser.login(), ApiHelpers.throwOnFailure(response),
                        totalCount(response)))
                .compose(makeLoaderSingle(ID_LOADER_REPO_LIST, force))
                .doOnSubscribe(disposable -> {
                    mContentView.findViewById(R.id.pb_top_repos).setVisibility(View.VISIBLE);
                    mContentView.findViewById(R.id.ll_top_repos).setVisibility(View.GONE);
                })
                .subscribe(result -> {
                    mRepoTotal = result.total;
                    fillTopRepos(result.projects, result.roles);
                }, e -> {
                    // Non-fatal: hide the repos section if the API is restricted on this instance
                    mContentView.findViewById(R.id.pb_top_repos).setVisibility(View.GONE);
                    mContentView.findViewById(R.id.ll_top_repos).setVisibility(View.GONE);
                });
    }

    /** The Projects section's row, with the viewed user's role in the project (#233). */
    private View makeProjectRow(LayoutInflater inflater, ViewGroup parent, GitLabProject repo,
            Map<Long, String> roles) {
        View row = com.gl4a.adapter.RepositoryAdapter.inflateRow(inflater, parent);
        com.gl4a.adapter.RepositoryAdapter.bindRow(requireContext(), row, repo,
                com.gl4a.utils.MembershipRoles.labelForName(requireContext(), roles.get(repo.id)));
        row.setOnClickListener(this);
        row.setTag(repo);
        return row;
    }

    /** A preview's projects, GitLab's total and the viewed user's role in each (#233). */
    private static class Preview {
        final List<GitLabProject> projects;
        final int total;
        final Map<Long, String> roles;

        Preview(List<GitLabProject> projects, int total, Map<Long, String> roles) {
            this.projects = projects;
            this.total = total;
            this.roles = roles;
        }

        /** Blocking: loads the user's roles in these projects with one query. */
        static Preview of(String login, List<GitLabProject> projects, int total) {
            List<Long> ids = new java.util.ArrayList<>();
            for (GitLabProject p : projects) ids.add(p.id);
            return new Preview(projects, total,
                    com.gl4a.utils.UserProjectRoles.load(login, ids).roles);
        }
    }

    /**
     * Fills one of the #232 sections: GitLab's total in the header, up to 5 rows, and
     * "View more" when there are any.
     */
    private void fillSection(int cardId, int labelId, int listId, int progressId, int moreId,
            @androidx.annotation.StringRes int titleRes, int total, List<View> rows,
            @androidx.annotation.StringRes int emptyRes) {
        TextView label = mContentView.findViewById(labelId);
        LinearLayout ll = mContentView.findViewById(listId);
        View progress = mContentView.findViewById(progressId);
        View more = mContentView.findViewById(moreId);
        mContentView.findViewById(cardId).setVisibility(View.VISIBLE);

        int count = total >= 0 ? total : rows.size();
        label.setText(getString(R.string.user_section_with_count, getString(titleRes), count));
        ll.removeAllViews();
        for (View row : rows) ll.addView(row);
        if (rows.isEmpty()) {
            TextView hintView = (TextView) getLayoutInflater().inflate(R.layout.hint_view, ll, false);
            hintView.setText(emptyRes);
            ll.addView(hintView);
        }
        more.setOnClickListener(this);
        more.setVisibility(hasMore(total, rows.size()) ? View.VISIBLE : View.GONE);
        ll.setVisibility(View.VISIBLE);
        progress.setVisibility(View.GONE);
    }

    /** A section's preview size: up to this many rows, "View more" for the rest. */
    private static final int PREVIEW_SIZE = 5;

    /**
     * Whether a section has more than its preview shows (#291): GitLab's total says so, or,
     * when it doesn't send one, a full preview may have more.
     */
    private static boolean hasMore(int total, int shown) {
        return total >= 0 ? total > shown : shown >= PREVIEW_SIZE;
    }

    private void loadContributedProjects(boolean force) {
        ServiceFactory.get(com.gl4a.gitlab.service.GitLabUserService.class, force, 5)
                .getContributedProjects(mUser.id, 1, 5)
                .map(response -> Preview.of(mUser.login(), ApiHelpers.throwOnFailure(response),
                        totalCount(response)))
                .compose(makeLoaderSingle(ID_LOADER_CONTRIBUTED, force))
                .subscribe(result -> fillProjectSection(R.id.contributed_card,
                        R.id.tv_contributed_label, R.id.ll_contributed, R.id.pb_contributed,
                        R.id.btn_contributed, R.string.user_contributed_projects, result,
                        R.string.user_no_contributed_projects),
                        e -> mContentView.findViewById(R.id.contributed_card)
                                .setVisibility(View.GONE));
    }

    private void fillProjectSection(int cardId, int labelId, int listId, int progressId,
            int moreId, @androidx.annotation.StringRes int titleRes, Preview preview,
            @androidx.annotation.StringRes int emptyRes) {
        LinearLayout ll = mContentView.findViewById(listId);
        List<View> rows = new java.util.ArrayList<>();
        for (GitLabProject project : preview.projects) {
            rows.add(makeProjectRow(getLayoutInflater(), ll, project, preview.roles));
        }
        fillSection(cardId, labelId, listId, progressId, moreId, titleRes, preview.total, rows,
                emptyRes);
    }

    /**
     * "Member of": the user's groups as the Groups screen's tree, expandable, then their other
     * direct projects, all with their roles (#236, #240). Memberships carry only project IDs;
     * their projects come from one query (#233).
     * <p>
     * GitLab answers this for admins only, and with Admin Mode on, only to a sign-in allowed
     * to use it (#378): asked only for an account GitLab says is an admin, and once refused,
     * not again until the account signs in again (AccessRefusals). Otherwise left out.
     */
    private void loadMemberships(boolean force) {
        String login = com.gl4a.utils.ScreenAccount.loginOf(getActivity());
        if (!com.gl4a.utils.AccessRefusals.mayAsk(login,
                com.gl4a.utils.AccessRefusals.USER_MEMBERSHIPS, true)) {
            mContentView.findViewById(R.id.member_of_card).setVisibility(View.GONE);
            return;
        }
        io.reactivex.Single.fromCallable(() ->
                        com.gl4a.utils.UserMemberships.load(mUser.id, mUser.login(), force))
                .compose(makeLoaderSingle(ID_LOADER_MEMBERSHIPS, force))
                .subscribe(this::fillMemberOf, e -> {
                    com.gl4a.utils.AccessRefusals.rememberIfRefused(login,
                            com.gl4a.utils.AccessRefusals.USER_MEMBERSHIPS, e);
                    mContentView.findViewById(R.id.member_of_card).setVisibility(View.GONE);
                });
    }

    private static final int MEMBER_OF_PREVIEW_PROJECTS = 5;

    private void fillMemberOf(com.gl4a.utils.UserMemberships memberOf) {
        mContentView.findViewById(R.id.member_of_card).setVisibility(View.VISIBLE);
        mContentView.findViewById(R.id.pb_member_of).setVisibility(View.GONE);
        ((TextView) mContentView.findViewById(R.id.tv_member_of_label)).setText(getString(
                R.string.user_member_of_counts, getString(R.string.user_member_of),
                getResources().getQuantityString(R.plurals.user_group_count,
                        memberOf.groups.size(), memberOf.groups.size()),
                getResources().getQuantityString(R.plurals.user_project_count,
                        memberOf.projectCount, memberOf.projectCount)));

        List<Object> roots = new java.util.ArrayList<>(memberOf.groups);
        roots.addAll(memberOf.otherProjects.subList(0,
                Math.min(MEMBER_OF_PREVIEW_PROJECTS, memberOf.otherProjects.size())));
        new com.gl4a.widget.GroupTree(requireActivity(),
                mContentView.findViewById(R.id.ll_member_of_tree), new com.gl4a.widget.GroupTree.State())
                .setRoots(roots, memberOf.roles);

        LinearLayout ll = mContentView.findViewById(R.id.ll_member_of);
        ll.removeAllViews();
        if (roots.isEmpty()) {
            TextView hintView = (TextView) getLayoutInflater().inflate(R.layout.hint_view, ll, false);
            hintView.setText(R.string.user_no_memberships);
            ll.addView(hintView);
        }
        ll.setVisibility(roots.isEmpty() ? View.VISIBLE : View.GONE);
        View more = mContentView.findViewById(R.id.btn_member_of);
        more.setOnClickListener(this);
        // Its groups are all in the tree: more only when there are more other projects (#291)
        more.setVisibility(memberOf.otherProjects.size() > MEMBER_OF_PREVIEW_PROJECTS
                ? View.VISIBLE : View.GONE);
    }

    private void loadGroupsIfUser(boolean force) {
        // Another user's groups: GitLab has no API for them (users/:id/groups always answered
        // 404), so none is asked; an admin sees them in "Member of" (#378)
        if (!mIsSelf) {
            ViewGroup llOrgs = mContentView.findViewById(R.id.ll_orgs);
            if (llOrgs != null) llOrgs.setVisibility(android.view.View.GONE);
            return;
        }
        GitLabGroupService service = ServiceFactory.get(GitLabGroupService.class, force);
        // The signed-in user's own groups: GET /groups?owned=true
        Single<Response<List<GitLabGroup>>> request = service.listGroups(true, 1, 10);
        request.map(ApiHelpers::throwOnFailure)
                .compose(makeLoaderSingle(ID_LOADER_ORG_LIST, force))
                .subscribe(this::fillGroups, e -> {
                    // Non-fatal: hide the groups section if the API is restricted on this instance
                    ViewGroup llOrgs = mContentView.findViewById(R.id.ll_orgs);
                    if (llOrgs != null) llOrgs.setVisibility(android.view.View.GONE);
                });
    }
}
