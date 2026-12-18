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
package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.annotation.Nullable;

import com.gl4a.R;
import com.gl4a.model.Feed;
import com.gl4a.utils.IntentUtils;

public class WikiActivity extends WebViewerActivity {
    public static Intent makeIntent(Context context, String repoOwner, String repoName, Feed feed) {
        Intent intent = new Intent(context, WikiActivity.class)
                .putExtra("owner", repoOwner)
                .putExtra("repo", repoName);
        // Avoid TransactionTooLargeExceptions on activity launch when page content is too big
        IntentUtils.putCompressedExtra(intent, "page_feed", feed);
        return intent;
    }

    private String mUserLogin;
    private String mRepoName;
    private Feed mWikiPageFeed;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (mWikiPageFeed.getContent() != null) {
            onDataReady();
        } else {
            loadPage();
        }
    }

    /**
     * The wiki list is loaded without page bodies, so fetch the page, rendered to HTML by
     * GitLab, by its slug; without this
     * every page showed "null" (#170). Nested slugs ("Internal/Reviewing-new-apps") are
     * URL-encoded into one path segment.
     */
    private void loadPage() {
        com.gl4a.utils.SingleFactory.getProjectId(mUserLogin, mRepoName)
                .flatMap(projectId -> com.gl4a.ServiceFactory
                        .get(com.gl4a.gitlab.service.GitLabWikiService.class, false)
                        .getWikiPage(projectId, android.net.Uri.encode(mWikiPageFeed.getId()), true)
                        .map(com.gl4a.utils.ApiHelpers::throwOnFailure))
                .compose(makeLoaderSingle(0, false))
                .subscribe(page -> {
                    // Its pictures at their own addresses, not GitLab's blank placeholder, as
                    // in comments, and relative pictures and links made absolute against the
                    // page's own address on the screen's account's server: root-relative
                    // ("/group/project/-/wikis/uploads/…") and page-relative ones; with the
                    // app's file:// base they led nowhere (#378)
                    String server = com.gl4a.utils.ScreenAccount.serverOf(WikiActivity.this);
                    String html = com.gl4a.utils.HtmlAddresses.absolute(
                            com.gl4a.utils.HtmlAddresses.withImageSources(
                                    page.content() != null ? page.content() : "", true),
                            server != null ? server + "/" + mUserLogin + "/" + mRepoName
                                    + "/-/wikis/" + mWikiPageFeed.getId() : null);
                    // Its videos as the app's tile, opening in its player: the web view's own
                    // player downloaded each one whole, twice, on every opening (#378)
                    // Both lazy: the page scrolls itself
                    html = com.gl4a.utils.HtmlAddresses.withVideoTiles(html, true);
                    mWikiPageFeed.setContent(html);
                    onDataReady();
                }, this::handleLoadFailure);
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return mWikiPageFeed.getTitle();
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        // GitLab's display name for the project, as on its own screen (#157)
        return com.gl4a.utils.ProjectTitles.project(this, mUserLogin, mRepoName);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mUserLogin = extras.getString("owner");
        mRepoName = extras.getString("repo");
        mWikiPageFeed = IntentUtils.readCompressedValueFromBundle(extras, "page_feed");
    }

    @Override
    protected String generateHtml(String cssTheme, boolean addTitleHeader) {
        String title = addTitleHeader ? getDocumentTitle() : null;
        // Its pictures at their own size, as in a posted comment, only scaled down (#378)
        // Its pictures and video tiles loaded only as they come near the view: the page scrolls
        // itself (HtmlAddresses.withNearViewLoading, #378)
        return wrapWithMarkdownStyling(
                com.gl4a.utils.HtmlAddresses.withNearViewLoading(mWikiPageFeed.getContent(),
                        com.gl4a.utils.ScreenAccount.serverOf(this)),
                cssTheme, title)
                // Its "#x" links (the table of contents) go to their heading within the page,
                // GitLab's user-content-x, by the shared rule (HeadingAnchors, #378)
                .replace("</body>", "<script>" + com.gl4a.utils.MarkdownStyle.IMAGE_SIZE_SCRIPT
                        + com.gl4a.utils.HeadingAnchors.LINK_SCRIPT
                        + "</script></body>");
    }

    @Override
    protected String getDocumentTitle() {
        return getString(R.string.wiki_print_document_title, mWikiPageFeed.getTitle(), mUserLogin, mRepoName);
    }

    @Override
    protected boolean canSwipeToRefresh() {
        // content is passed in intent extras
        return false;
    }

    @Override
    protected Intent navigateUp() {
        return WikiListActivity.makeIntent(this, mUserLogin, mRepoName, null);
    }
}
