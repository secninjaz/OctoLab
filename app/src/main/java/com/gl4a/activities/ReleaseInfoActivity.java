/*
 * Copyright 2014 Danny Baumann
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
package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.BaseActivity;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.adapter.ReleaseAssetAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.gitlab.model.GitLabRelease;
import com.gl4a.gitlab.service.GitLabReleaseService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.DownloadUtils;
import com.gl4a.utils.HttpImageGetter;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.SingleFactory;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.SwipeRefreshLayout;
import com.google.android.material.snackbar.Snackbar;

import java.util.List;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

public class ReleaseInfoActivity extends BaseActivity implements
        View.OnClickListener, SwipeRefreshLayout.ChildScrollDelegate,
        RootAdapter.OnItemClickListener<GitLabRelease.Asset>,
        RootAdapter.OnItemLongClickListener<GitLabRelease.Asset> {

    public static Intent makeIntent(Context context, String repoOwner, String repoName,
            String tagName) {
        return new Intent(context, ReleaseInfoActivity.class)
                .putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("tag", tagName);
    }

    private static final int ID_LOADER_RELEASE = 0;
    // The commit's and the tag's signature statuses (#398), kept with the page, so turning
    // the phone asks for neither again ("" for none, a 404 too)
    private static final int ID_LOADER_COMMIT_SIGNATURE = 1;
    private static final int ID_LOADER_TAG_SIGNATURE = 2;

    private GitLabRelease mRelease;
    private String mRepoOwner;
    private String mRepoName;
    private String mTagName;
    private long mProjectId;
    private static final String STATE_PROJECT_ID = "release_project_id";

    @Override
    protected void onSaveInstanceState(@androidx.annotation.NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong(STATE_PROJECT_ID, mProjectId);
    }
    // A refresh asks for the signatures again, with the release
    private boolean mForceSignatures;

    private View mRootView;
    private HttpImageGetter mImageGetter;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The project's ID, for the tag's signature, which a turned page has without asking
        if (savedInstanceState != null) {
            mProjectId = savedInstanceState.getLong(STATE_PROJECT_ID);
        }

        setContentView(R.layout.release);

        mRootView = findViewById(R.id.root);
        mImageGetter = new HttpImageGetter(this);
        // The release's project, never another screen's (#378)
        mImageGetter.setProjectPath(com.gl4a.utils.ApiHelpers.markdownProjectPath(null,
                mRepoOwner, mRepoName));
        setChildScrollDelegate(this);

        setContentShown(false);
        loadRelease(false);
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(R.string.release_title);
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's display name for the project, as on its own screen (#157)
        return com.gl4a.utils.ProjectTitles.project(this, mRepoOwner, mRepoName);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mRepoOwner = extras.getString("owner");
        mRepoName = extras.getString("repo");
        mTagName = extras.getString("tag");
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.release, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.browser && mRelease != null) {
            // GitLab release web URL: <instance>/<owner>/<repo>/-/releases/<tagName>
            Uri uri = IntentUtils.createBaseUriForRepo(mRepoOwner, mRepoName)
                    .appendPath("-")
                    .appendPath("releases")
                    .appendPath(mRelease.tagName())
                    .build();
            IntentUtils.launchBrowser(this, uri);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean canChildScrollUp() {
        return UiUtils.canViewScrollUp(mRootView);
    }

    @Override
    public void onRefresh() {
        mRelease = null;
        setContentShown(false);
        mImageGetter.clearHtmlCache();
        loadRelease(true);
        super.onRefresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        mImageGetter.resume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mImageGetter.pause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mImageGetter.destroy();
    }

    @Override
    protected Intent navigateUp() {
        return ReleaseListActivity.makeIntent(this, mRepoOwner, mRepoName);
    }

    private void handleReleaseReady() {
        String name = mRelease.name();
        if (TextUtils.isEmpty(name)) {
            name = mRelease.tagName();
        }
        getSupportActionBar().setTitle(name);
        invalidateOptionsMenu();
        fillData();
    }

    private void fillData() {
        ImageView gravatar = findViewById(R.id.iv_gravatar);
        if (mRelease.author() != null) {
            AvatarHandler.assignAvatar(gravatar, mRelease.author());
            gravatar.setOnClickListener(this);
        } else {
            // CI/pipeline-created releases may have no author; show a default avatar.
            gravatar.setImageDrawable(
                    new AvatarHandler.DefaultAvatarDrawable(null, null));
            gravatar.setOnClickListener(null);
        }

        // Who, and when, relative as GitLab web shows it; an upcoming release in GitLab's
        // "Will be released" (#386)
        TextView details = findViewById(R.id.tv_releaseinfo);
        String detailsText = getString(mRelease.upcomingRelease
                        ? R.string.release_details_upcoming : R.string.release_details,
                ApiHelpers.getUserDisplayName(this, mRelease.author()),
                StringUtils.formatRelativeTime(this, mRelease.publishedAt(), true));
        StringUtils.applyBoldTagsAndSetText(details, detailsText);

        // GitLab's words: Upcoming Release, Historical release; none for any other (#386)
        TextView releaseType = findViewById(R.id.tv_releasetype);
        int type = com.gl4a.utils.ReleaseDetails.typeOf(mRelease);
        if (type != 0) {
            releaseType.setText(type);
            releaseType.setVisibility(View.VISIBLE);
        } else {
            releaseType.setVisibility(View.GONE);
        }

        // Its commit, opened in the app as GitLab web links it (#386); not tappable without
        // an address
        TextView commit = findViewById(R.id.tv_releasecommit);
        // GitLab's short ID, else the SHA's first 8, as the release list's row (#398)
        final String shown = com.gl4a.utils.CommitIds.shortId(mRelease.commit);
        if (shown != null) {
            commit.setText(shown);
            com.gl4a.utils.AppFonts.setMonospace(commit);
            commit.setVisibility(View.VISIBLE);
            // Read as "Commit 5babdc6d"; a long tap copies its SHA, as the evidence's (#386)
            commit.setContentDescription(getString(R.string.commit) + " " + shown);
            final String sha = mRelease.commit.id != null
                    ? mRelease.commit.id : mRelease.commit.shortId;
            if (commitUrl() != null) {
                commit.setOnClickListener(this);
                // A long press: copy the short or the full ID, as every tappable commit ID
                // (#398); without GitLab's full SHA, only the short one
                com.gl4a.utils.CommitIds.copyOnLongPress(commit, mRelease.commit.id,
                        mRelease.commit.shortId);
            } else {
                // Not tappable: its long press copies the SHA, as before
                commit.setOnLongClickListener(v -> {
                    // The message only where Android doesn't confirm the copy (#398)
                    IntentUtils.copyToClipboard(getRootLayout(), "Commit SHA", sha,
                            R.string.release_commit_sha_copied);
                    return true;
                });
                commit.setOnClickListener(null);
                commit.setBackground(null);
                commit.setTextColor(UiUtils.resolveColor(this,
                        android.R.attr.textColorSecondary));
            }
        } else {
            commit.setVisibility(View.GONE);
        }

        TextView tag = findViewById(R.id.tv_releasetag);
        // GitLab's tag icon and the tag's name, as GitLab web; read as "Tag v1.0" (#386)
        tag.setText(mRelease.tagName());
        tag.setContentDescription(getString(R.string.release_tag, mRelease.tagName()));
        tag.setOnClickListener(this);
        loadSignatures();

        TextView body = findViewById(R.id.tv_release_notes);
        String releaseMarkdown = mRelease.body();
        if (!TextUtils.isEmpty(releaseMarkdown)) {
            // GitLab's stored rendering, as GitLab web shows it: no markdown API requests, of
            // which gitlab.com refused the first (#386); rendered as before without it
            mImageGetter.bindMarkdown(body, releaseMarkdown, mRelease.tagName().hashCode(),
                    TextUtils.isEmpty(mRelease.descriptionHtml) ? null : mRelease.descriptionHtml);
        } else {
            body.setText(R.string.release_no_releasenotes);
        }

        fillMilestones();

        fillAssets();
        fillEvidence();
    }

    /**
     * The evidence GitLab collected, as GitLab web's Evidence collection (#386): its JSON
     * file, opened as a link; its SHA, short, copied with a long tap; when it was collected.
     */
    private void fillEvidence() {
        View card = findViewById(R.id.release_evidence);
        android.widget.LinearLayout list = findViewById(R.id.release_evidence_list);
        list.removeAllViews();
        List<GitLabRelease.Evidence> evidences = mRelease.evidences;
        if (evidences == null || evidences.isEmpty()) {
            card.setVisibility(View.GONE);
            return;
        }
        for (GitLabRelease.Evidence evidence : evidences) {
            View row = getLayoutInflater().inflate(R.layout.row_release_evidence, list, false);
            // The name in the text font, only the SHA fixed-width, as GitLab web
            ((TextView) row.findViewById(R.id.tv_evidence)).setText(
                    com.gl4a.utils.ReleaseDetails.evidenceTitle(evidence.filepath));
            TextView sha = row.findViewById(R.id.tv_evidence_sha);
            sha.setText(com.gl4a.utils.ReleaseDetails.shortSha(evidence.sha));
            com.gl4a.utils.AppFonts.setMonospace(sha);
            sha.setVisibility(evidence.sha != null ? View.VISIBLE : View.GONE);
            TextView collected = row.findViewById(R.id.tv_evidence_collected);
            if (evidence.collectedAt != null) {
                collected.setText(getString(R.string.release_evidence_collected,
                        StringUtils.formatRelativeTime(this, evidence.collectedAt, true)));
            } else {
                collected.setVisibility(View.GONE);
            }
            // Only the file's name is a link, as on GitLab web; it opens the JSON itself
            row.findViewById(R.id.tv_evidence).setOnClickListener(v -> openEvidence(evidence));
            sha.setOnLongClickListener(v -> {
                if (evidence.sha == null) return false;
                // The message only where Android doesn't confirm the copy (#398)
                IntentUtils.copyToClipboard(getRootLayout(), "Evidence SHA", evidence.sha,
                        R.string.release_evidence_sha_copied);
                return true;
            });
            list.addView(row);
        }
        card.setVisibility(View.VISIBLE);
    }

    /**
     * The release's assets as GitLab web lists them (#386): its source code archives always,
     * then its links in GitLab's sections (Images, Packages, Runbooks, Other), each with
     * GitLab's icon for its kind and its mark for a link off the server. A tap downloads it
     * as before (DownloadUtils), a long tap copies its address.
     */
    private void fillAssets() {
        android.widget.LinearLayout list = findViewById(R.id.download_list);
        list.removeAllViews();
        List<GitLabRelease.Asset> links = mRelease.assets();
        List<GitLabRelease.Source> sources = mRelease.sourceAssets();
        boolean hasAssets = (links != null && !links.isEmpty())
                || (sources != null && !sources.isEmpty());
        View card = findViewById(R.id.downloads);
        if (!hasAssets) {
            card.setVisibility(View.GONE);
            return;
        }
        card.setVisibility(View.VISIBLE);
        TextView title = findViewById(R.id.downloads_title);
        // GitLab's count, counted when it isn't sent: the shared count, as the list's rows (#393)
        int count = com.gl4a.utils.ReleaseDetails.assetCount(mRelease);
        title.setText(getString(R.string.release_assets, count));

        ReleaseAssetAdapter adapter = new ReleaseAssetAdapter(this);
        if (sources != null) {
            for (GitLabRelease.Source s : sources) {
                GitLabRelease.Asset a = new GitLabRelease.Asset();
                a.name = getString(R.string.release_source_code, s.name());
                a.url = s.browserDownloadUrl();
                a.source = true;
                addAssetRow(list, adapter, a);
            }
        }
        for (String section : com.gl4a.utils.ReleaseDetails.LINK_SECTIONS) {
            List<GitLabRelease.Asset> inSection =
                    com.gl4a.utils.ReleaseDetails.linksIn(links, section);
            if (inSection.isEmpty()) continue;
            // GitLab's section heading, as the app's section headers
            View header = getLayoutInflater().inflate(R.layout.row_search_section, list, false);
            ((TextView) header.findViewById(R.id.tv_title)).setText(
                    com.gl4a.utils.ReleaseDetails.titleOf(section));
            header.findViewById(R.id.tv_show_all).setVisibility(View.GONE);
            header.setBackground(null);
            list.addView(header);
            for (GitLabRelease.Asset link : inSection) addAssetRow(list, adapter, link);
        }
    }

    private void addAssetRow(android.widget.LinearLayout list, ReleaseAssetAdapter adapter,
            GitLabRelease.Asset asset) {
        adapter.add(asset);
        int position = adapter.getCount() - 1;
        RecyclerView.ViewHolder holder =
                adapter.onCreateViewHolder(list, adapter.getItemViewType(position));
        adapter.onBindViewHolder(holder, position);
        holder.itemView.setOnClickListener(v -> onItemClick(asset));
        holder.itemView.setOnLongClickListener(v -> onItemLongClick(asset));
        list.addView(holder.itemView);
    }

    /**
     * The release's milestones, as GitLab web's release page: each as the app's milestone rows
     * (dates, status, progress, work item count), from the counts GitLab sends with the
     * release, so no request; a tap opens the milestone's page (#386).
     */
    private void fillMilestones() {
        View card = findViewById(R.id.release_milestones);
        android.widget.LinearLayout list = findViewById(R.id.release_milestone_list);
        list.removeAllViews();
        List<com.gl4a.gitlab.model.GitLabMilestone> milestones = mRelease.milestones;
        if (milestones == null || milestones.isEmpty()) {
            card.setVisibility(View.GONE);
            return;
        }
        TextView title = findViewById(R.id.release_milestones_title);
        title.setText(getResources().getQuantityText(R.plurals.release_milestones,
                milestones.size()));
        com.gl4a.adapter.MilestoneAdapter adapter =
                new com.gl4a.adapter.MilestoneAdapter(this, false);
        for (com.gl4a.gitlab.model.GitLabMilestone milestone : milestones) {
            if (milestone.issueStats != null) {
                milestone.totalIssuesCount = milestone.issueStats.total;
                milestone.closedIssuesCount = milestone.issueStats.closed;
            }
            adapter.add(milestone);
        }
        for (int i = 0; i < adapter.getCount(); i++) {
            RecyclerView.ViewHolder holder =
                    adapter.onCreateViewHolder(list, adapter.getItemViewType(i));
            adapter.onBindViewHolder(holder, i);
            final com.gl4a.gitlab.model.GitLabMilestone milestone = adapter.getItem(i);
            // The shared way to open a milestone (#370)
            holder.itemView.setOnClickListener(
                    v -> com.gl4a.utils.Milestones.open(this, milestone, null));
            list.addView(holder.itemView);
        }
        card.setVisibility(View.VISIBLE);
    }

    @Override
    public void onItemClick(GitLabRelease.Asset item) {
        DownloadUtils.enqueueDownloadWithPermissionCheck(this, item);
    }

    @Override
    public boolean onItemLongClick(GitLabRelease.Asset item) {
        String label = "Release asset " + item.name();
        IntentUtils.copyToClipboard(this, label, item.browserDownloadUrl());
        Snackbar.make(getRootLayout(), R.string.link_copied, Snackbar.LENGTH_SHORT).show();
        return true;
    }

    @Override
    public void onClick(View v) {
        Intent intent = null;

        switch (v.getId()) {
            case R.id.tv_releasecommit:
                openOnServer(commitUrl());
                return;
            case R.id.tv_releasetag:
                intent = RepositoryActivity.makeIntent(this,
                        mRepoOwner, mRepoName, mRelease.tagName());
                break;
            case R.id.iv_gravatar:
                if (mRelease.author() != null) {
                    intent = UserActivity.makeIntent(this, mRelease.author());
                }
                break;
        }

        if (intent != null) {
            startActivity(intent);
        }
    }

    /**
     * The release's commit's address: GitLab's own web_url, right on servers installed under
     * a path too; else its commit_path on the server's scheme, host and port (#386); null
     * with neither.
     */
    @Nullable
    private String commitUrl() {
        if (mRelease.commit == null) return null;
        if (!TextUtils.isEmpty(mRelease.commit.webUrl)) return mRelease.commit.webUrl;
        return onServer(mRelease.commitPath);
    }

    /**
     * A path GitLab sends ("/group/project/-/commit/…"), which already holds any path the
     * server is installed under: on the server's scheme, host and port only; an address as
     * it is; null without either.
     */
    @Nullable
    private String onServer(@Nullable String path) {
        if (TextUtils.isEmpty(path)) return null;
        if (!path.startsWith("/")) return path;
        // The screen's own account's server (#378)
        String serverUrl = screenServer();
        if (serverUrl == null) return null;
        Uri server = Uri.parse(serverUrl);
        if (server.getScheme() == null || server.getEncodedAuthority() == null) return null;
        return new Uri.Builder().scheme(server.getScheme())
                .encodedAuthority(server.getEncodedAuthority())
                .encodedPath(path).build().toString();
    }

    /**
     * An evidence's JSON file, shown in the app's file viewer, as text, with the account's
     * sign-in on its own server only (#378). Not through LinkParser, which reads its address
     * (…/releases/v1.0/evidences/7.json) as the release's page and came back here (#386).
     */
    private void openEvidence(GitLabRelease.Evidence evidence) {
        String address = onServer(evidence.filepath);
        if (address == null) return;
        Uri uri = Uri.parse(address);
        String name = com.gl4a.utils.ReleaseDetails.evidenceTitle(evidence.filepath);
        startActivity(com.gl4a.activities.AttachmentViewerActivity.makeIntent(this, uri,
                name != null ? name : uri.getLastPathSegment()));
    }

    /** An address opened as a link: in the app where it has a screen (LinkParser) (#386). */
    private void openOnServer(@Nullable String url) {
        String address = onServer(url);
        if (address == null) return;
        IntentUtils.openLinkInternallyOrExternally(this, Uri.parse(address));
    }

    /**
     * The commit's and the tag's signature badges, Verified or Unverified as the commit page's
     * (CommitSignatures), next to each, a nice extra beyond GitLab web's release page (#398).
     * Asked after the page shows, at most one request each, kept with the page (loaders):
     * <ul>
     * <li>the commit: the commit page's own query (CommitAuthors.attachSignatureOnly), a server
     * without Commit.signature remembered per server and then asked nothing;</li>
     * <li>the tag: TagSignatures (GraphQL's Tag.signature where a server has it, else REST's
     * tag signature, read generically).</li>
     * </ul>
     * None when not signed or unknown; nothing else on the page changes.
     */
    private void loadSignatures() {
        TextView commitBadge = findViewById(R.id.tv_releasecommit_signature);
        TextView tagBadge = findViewById(R.id.tv_releasetag_signature);
        commitBadge.setVisibility(View.GONE);
        tagBadge.setVisibility(View.GONE);
        boolean force = mForceSignatures;
        mForceSignatures = false;
        final com.gl4a.gitlab.model.GitLabCommit commit = mRelease.commit;
        if (commit != null && commit.id != null && commit.webUrl != null) {
            io.reactivex.Single.fromCallable(() -> {
                        // Only its signature: no author-only query on an older server
                        com.gl4a.utils.CommitAuthors.attachSignatureOnly(commit);
                        // With its key, for the badge's details (#398)
                        return commit.signature != null ? commit.signature
                                : new com.gl4a.utils.CommitSignatures.Details();
                    })
                    .compose(makeLoaderSingle(ID_LOADER_COMMIT_SIGNATURE, force))
                    .subscribe(details -> com.gl4a.utils.CommitSignatures.bind(commitBadge,
                            details, R.string.release_commit_signature_description),
                            error -> { });
        }
        final String tag = mRelease.tagName();
        final String project = mRepoOwner + "/" + mRepoName;
        if (tag == null || mRepoOwner == null || mRepoName == null) return;
        // The tag's signature: whoever can see the release can ask (a page they can't see
        // never opens), so no check of its own
        final long projectId = mProjectId;
        com.gl4a.utils.TagSignatures.loadDetails(project, projectId, tag)
                .compose(makeLoaderSingle(ID_LOADER_TAG_SIGNATURE, force))
                .subscribe(details -> com.gl4a.utils.CommitSignatures.bind(tagBadge,
                        details, R.string.release_tag_signature_description), error -> { });
    }

    private void loadRelease(boolean force) {
        mForceSignatures = force;
        SingleFactory.getProjectId(mRepoOwner, mRepoName)
                .doOnSuccess(id -> mProjectId = id)
                .flatMap(projectId -> {
                    GitLabReleaseService service =
                            ServiceFactory.get(GitLabReleaseService.class, force);
                    return service.getRelease(projectId, mTagName, true)
                            .map(ApiHelpers::throwOnFailure);
                })
                .compose(makeLoaderSingle(ID_LOADER_RELEASE, force))
                .subscribe(result -> {
                    mRelease = result;
                    handleReleaseReady();
                    setContentShown(true);
                }, this::handleLoadFailure);
    }
}
