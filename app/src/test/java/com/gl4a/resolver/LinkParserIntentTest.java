package com.gl4a.resolver;

import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.os.Bundle;

import com.gl4a.Gl4Application;
import com.gl4a.activities.AttachmentViewerActivity;
import com.gl4a.activities.CommitActivity;
import com.gl4a.activities.CompareActivity;
import com.gl4a.activities.EpicActivity;
import com.gl4a.activities.EpicListActivity;
import com.gl4a.activities.GistActivity;
import com.gl4a.activities.GroupActivity;
import com.gl4a.activities.IssueActivity;
import com.gl4a.activities.IssueEditActivity;
import com.gl4a.activities.IssueListActivity;
import com.gl4a.activities.OrganizationMemberListActivity;
import com.gl4a.activities.PullRequestActivity;
import com.gl4a.activities.ReleaseInfoActivity;
import com.gl4a.activities.ReleaseListActivity;
import com.gl4a.activities.RepositoryActivity;
import com.gl4a.activities.UserActivity;
import com.gl4a.activities.WikiListActivity;
import com.gl4a.activities.home.HomeActivity;
import com.gl4a.utils.IntentUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import androidx.fragment.app.FragmentActivity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Where LinkParser.parseUri sends a link, end to end with the intents and load tasks it makes
 * (Robolectric). Ported in #389 from gh4a's LinkParserTest, which tested github.com links
 * against GitHub-era screens and no longer compiled: each case is now its GitLab link, asserting
 * what the app does today. Signed out, so the server is gitlab.com, the app's default.
 * LinkParserTest next to it covers the CI and dashboard parts without Android.
 *
 * <p>Robolectric doesn't start the app's own Application here, so the test gives LinkParser a
 * Gl4Application on Robolectric's context, without its onCreate (WorkManager, key store...):
 * only its settings are read, for the server.
 */
@RunWith(RobolectricTestRunner.class)
public class LinkParserIntentTest {
    private static final String GL = "https://gitlab.com";
    private static final String HASH =
            "67060ff8c94bbee9421c7bcbed9c9ac8f69d93c26ffc59b26f15fb31982023a0";

    private FragmentActivity mActivity;

    @Before
    public void createActivity() throws Exception {
        Gl4Application app = new Gl4Application();
        java.lang.reflect.Method attach =
                ContextWrapper.class.getDeclaredMethod("attachBaseContext", Context.class);
        attach.setAccessible(true);
        attach.invoke(app, RuntimeEnvironment.getApplication());
        setAppInstance(app);
        mActivity = Robolectric.buildActivity(BrowseFilter.class).get();
    }

    @After
    public void forgetApp() throws Exception {
        setAppInstance(null);
    }

    private static void setAppInstance(Gl4Application app) throws Exception {
        java.lang.reflect.Field instance = Gl4Application.class.getDeclaredField("sInstance");
        instance.setAccessible(true);
        instance.set(null, app);
    }

    // ---- Other sites and GitLab's own pages: the browser ----

    @Test
    public void otherSites__openBrowser() {
        assertRedirectsToBrowser(parseLink("https://github.com/slapperwan/gh4a"));
        assertRedirectsToBrowser(parseLink("https://gist.github.com/user/gistId"));
        assertRedirectsToBrowser(
                parseLink("https://user-images.githubusercontent.com/30041551/an_image.png"));
    }

    @Test
    public void serverItself__opensBrowser() {
        assertRedirectsToBrowser(parseLink(GL));
        assertRedirectsToBrowser(parseLink(GL + "/"));
    }

    @Test
    public void reservedPaths__openBrowser() {
        assertRedirectsToBrowser(parseLink(GL + "/help"));
        assertRedirectsToBrowser(parseLink(GL + "/admin"));
        assertRedirectsToBrowser(parseLink(GL + "/users/sign_in"));
        assertRedirectsToBrowser(parseLink(GL + "/-/user_settings/profile"));
    }

    @Test
    public void snippetsList__opensBrowser() {
        // "snippets" is a reserved name, so the list isn't the home screen's snippets
        assertRedirectsToBrowser(parseLink(GL + "/snippets"));
    }

    // ---- The home screen's sections ----

    @Test
    public void exploreLink__opensHome_onProjects() {
        assertHomeSection(parseLink(GL + "/explore"), "repos");
    }

    @Test
    public void todosAndNotifications__openHome_onToDos() {
        assertHomeSection(parseLink(GL + "/todos"), "notifications");
        assertHomeSection(parseLink(GL + "/notifications"), "notifications");
    }

    @Test
    public void issuesAndMergeRequests__openHome_onYourLists() {
        assertHomeSection(parseLink(GL + "/issues"), "issues");
        assertHomeSection(parseLink(GL + "/merge_requests"), "prs");
    }

    @Test
    public void dashboardLinks__openHome() {
        assertHomeSection(parseLink(GL + "/dashboard"), "newsfeed");
        assertHomeSection(parseLink(GL + "/dashboard/activity"), "newsfeed");
        assertHomeSection(parseLink(GL + "/dashboard/issues"), "issues");
        assertHomeSection(parseLink(GL + "/dashboard/merge_requests"), "prs");
    }

    // ---- Snippets ----

    @Test
    public void personalSnippet__opensSnippet() {
        for (String link : new String[] { GL + "/-/snippets/42", GL + "/snippets/42" }) {
            LinkParser.ParseResult result = parseLink(link);
            assertRedirectsTo(result, GistActivity.class);
            assertEquals(42L, result.intent.getLongExtra("id", -1));
            assertNull(result.intent.getStringExtra("project"));
        }
    }

    @Test
    public void projectSnippet__opensSnippet_withItsProject() {
        LinkParser.ParseResult result = parseLink(GL + "/group/project/-/snippets/7");
        assertRedirectsTo(result, GistActivity.class);
        assertEquals(7L, result.intent.getLongExtra("id", -1));
        assertEquals("group/project", result.intent.getStringExtra("project"));
    }

    // ---- Users and groups ----

    @Test
    public void userLink__opensUser() {
        LinkParser.ParseResult result = parseLink(GL + "/someuser");
        assertRedirectsTo(result, UserActivity.class);
        assertEquals("someuser", result.intent.getStringExtra("login"));
    }

    @Test
    public void userLink_withProjectsTab__loadsUserProjects() {
        UserReposLoadTask loadTask = assertThatLoadTaskIs(
                parseLink(GL + "/someuser?tab=projects").loadTask, UserReposLoadTask.class);
        assertFalse(loadTask.mShowStars);
        assertEquals("someuser", loadTask.mUserLogin);
    }

    @Test
    public void userLink_withStarredTab__loadsUserStarredProjects() {
        UserReposLoadTask loadTask = assertThatLoadTaskIs(
                parseLink(GL + "/someuser?tab=starred").loadTask, UserReposLoadTask.class);
        assertTrue(loadTask.mShowStars);
        assertEquals("someuser", loadTask.mUserLogin);
    }

    @Test
    public void userLink_withOtherTab__opensUser() {
        LinkParser.ParseResult result = parseLink(GL + "/someuser?tab=followers");
        assertRedirectsTo(result, UserActivity.class);
        assertEquals("someuser", result.intent.getStringExtra("login"));
    }

    @Test
    public void groupLink__opensGroup_nestedToo() {
        LinkParser.ParseResult result = parseLink(GL + "/groups/gitlab-org");
        assertRedirectsTo(result, GroupActivity.class);
        assertEquals("gitlab-org", result.intent.getStringExtra("path"));
        result = parseLink(GL + "/groups/parent/child");
        assertRedirectsTo(result, GroupActivity.class);
        assertEquals("parent/child", result.intent.getStringExtra("path"));
    }

    @Test
    public void groupLink_withoutName__opensBrowser() {
        assertRedirectsToBrowser(parseLink(GL + "/groups"));
    }

    @Test
    public void groupMembersLink__opensMembers() {
        LinkParser.ParseResult result = parseLink(GL + "/groups/parent/child/-/group_members");
        // Only /-/members is GitLab's members page; others open the group
        assertRedirectsTo(result, GroupActivity.class);
        result = parseLink(GL + "/groups/parent/child/-/members");
        assertRedirectsTo(result, OrganizationMemberListActivity.class);
        assertEquals("parent/child", result.intent.getStringExtra("login"));
    }

    @Test
    public void projectMembersLink__opensItsNamespacesMembers() {
        LinkParser.ParseResult result = parseLink(GL + "/group/project/-/members");
        assertRedirectsTo(result, OrganizationMemberListActivity.class);
        assertEquals("group", result.intent.getStringExtra("login"));
    }

    @Test
    public void epicLinks__openEpicOrEpicList() {
        LinkParser.ParseResult result = parseLink(GL + "/groups/g/-/epics/3#note_55");
        assertRedirectsTo(result, EpicActivity.class);
        assertEquals("g", result.intent.getStringExtra("group"));
        assertEquals(3, result.intent.getIntExtra("number", -1));
        assertMarker(result.intent.getExtras(), 55L);
        assertFalse(result.intent.getBooleanExtra(EpicActivity.EXTRA_ANY_TYPE, false));
        result = parseLink(GL + "/groups/g/-/work_items/3");
        assertRedirectsTo(result, EpicActivity.class);
        assertTrue(result.intent.getBooleanExtra(EpicActivity.EXTRA_ANY_TYPE, false));
        assertRedirectsTo(parseLink(GL + "/groups/g/-/epics"), EpicListActivity.class);
        assertRedirectsToBrowser(parseLink(GL + "/groups/g/-/epics/new"));
    }

    // ---- Projects ----

    @Test
    public void projectLink__opensProject() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a");
        assertRedirectsTo(result, RepositoryActivity.class);
        Bundle extras = result.intent.getExtras();
        assertNotNull(extras);
        assertEquals("slapperwan", extras.getString("owner"));
        assertEquals("gh4a", extras.getString("repo"));
        assertNull(extras.getString("ref"));
    }

    @Test
    public void projectInNestedGroup__opensProject() {
        LinkParser.ParseResult result = parseLink(GL + "/it/int/proxmox");
        assertRedirectsTo(result, RepositoryActivity.class);
        assertEquals("it/int", result.intent.getStringExtra("owner"));
        assertEquals("proxmox", result.intent.getStringExtra("repo"));
    }

    @Test
    public void unknownProjectPage__opensBrowser() {
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/unknown"));
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/settings/ci_cd"));
    }

    @Test
    public void uploadLink__opensViewer() {
        assertRedirectsTo(parseLink(GL + "/g/p/uploads/0123456789abcdef0123456789abcdef/a.png"),
                AttachmentViewerActivity.class);
        assertRedirectsTo(parseLink(GL
                + "/-/project/5/uploads/0123456789abcdef0123456789abcdef/a.png"),
                AttachmentViewerActivity.class);
    }

    // ---- Releases ----

    @Test
    public void releasesLink__opensReleaseList() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/releases");
        assertRedirectsTo(result, ReleaseListActivity.class);
        assertEquals("slapperwan", result.intent.getStringExtra("owner"));
        assertEquals("gh4a", result.intent.getStringExtra("repo"));
    }

    @Test
    public void releaseLink_withTagName__opensRelease() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/releases/v4.2.0");
        assertRedirectsTo(result, ReleaseInfoActivity.class);
        assertEquals("slapperwan", result.intent.getStringExtra("owner"));
        assertEquals("gh4a", result.intent.getStringExtra("repo"));
        assertEquals("v4.2.0", result.intent.getStringExtra("tag"));
    }

    @Test
    public void releaseEvidence__opensViewer() {
        assertRedirectsTo(parseLink(GL + "/g/p/-/releases/v1/evidences/12.json"),
                AttachmentViewerActivity.class);
    }

    // ---- Issues ----

    @Test
    public void issuesLink__opensIssueList() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/issues");
        assertRedirectsTo(result, IssueListActivity.class);
        assertEquals("slapperwan", result.intent.getStringExtra("owner"));
        assertEquals("gh4a", result.intent.getStringExtra("repo"));
        assertFalse(result.intent.getBooleanExtra("is_pull_request", true));
    }

    @Test
    public void newIssueLink__opensIssueEditor() {
        assertRedirectsTo(parseLink(GL + "/slapperwan/gh4a/-/issues/new"),
                IssueEditActivity.class);
    }

    @Test
    public void issueLink__opensIssue() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/issues/42");
        assertRedirectsTo(result, IssueActivity.class);
        Bundle extras = result.intent.getExtras();
        assertEquals("slapperwan", extras.getString("owner"));
        assertEquals("gh4a", extras.getString("repo"));
        assertEquals(42, extras.getInt("number"));
        assertNull(extras.getParcelable("initial_comment"));
    }

    @Test
    public void workItemAndIncidentLinks__openIssue() {
        LinkParser.ParseResult result = parseLink(GL + "/g/p/-/work_items/9");
        assertRedirectsTo(result, IssueActivity.class);
        assertEquals(9, result.intent.getIntExtra("number", -1));
        result = parseLink(GL + "/g/p/-/issues/incident/7");
        assertRedirectsTo(result, IssueActivity.class);
        assertEquals(7, result.intent.getIntExtra("number", -1));
    }

    @Test
    public void issueLink_withIncorrectNumber__opensBrowser() {
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/issues/34no"));
    }

    @Test
    public void issueLink_withCommentMarker__opensIssue_atTheComment() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/issues/42#note_1234");
        assertRedirectsTo(result, IssueActivity.class);
        assertEquals(42, result.intent.getIntExtra("number", -1));
        assertMarker(result.intent.getExtras(), 1234L);
    }

    @Test
    public void issueLink_withIncorrectCommentMarker__opensIssue() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/issues/42#note_A3");
        assertRedirectsTo(result, IssueActivity.class);
        assertNull(result.intent.getExtras().getParcelable("initial_comment"));
    }

    @Test
    public void oldIssueLinkWithoutDash__opensIssue() {
        LinkParser.ParseResult result = parseLink(GL + "/Nulide/findmydevice/issues/216");
        assertRedirectsTo(result, IssueActivity.class);
        assertEquals("Nulide", result.intent.getStringExtra("owner"));
        assertEquals("findmydevice", result.intent.getStringExtra("repo"));
        assertEquals(216, result.intent.getIntExtra("number", -1));
    }

    // ---- Merge requests ----

    @Test
    public void mergeRequestsLink__opensMergeRequestList() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/merge_requests");
        assertRedirectsTo(result, IssueListActivity.class);
        assertTrue(result.intent.getBooleanExtra("is_pull_request", false));
    }

    @Test
    public void mergeRequestLink_withInvalidNumber__opensBrowser() {
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/merge_requests/new"));
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/merge_requests/0"));
    }

    @Test
    public void mergeRequestLink__opensMergeRequest() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/merge_requests/665");
        assertRedirectsTo(result, PullRequestActivity.class);
        Bundle extras = result.intent.getExtras();
        assertEquals("slapperwan", extras.getString("owner"));
        assertEquals("gh4a", extras.getString("repo"));
        assertEquals(665, extras.getInt("number"));
        assertEquals(-1, extras.getInt("initial_page"));
        assertNull(extras.getParcelable("initial_comment"));
    }

    @Test
    public void mergeRequestLink_withPage__opensThatTab() {
        String mr = GL + "/slapperwan/gh4a/-/merge_requests/665";
        assertEquals(PullRequestActivity.PAGE_COMMITS,
                parseLink(mr + "/commits").intent.getIntExtra("initial_page", -2));
        assertEquals(PullRequestActivity.PAGE_FILES,
                parseLink(mr + "/diffs").intent.getIntExtra("initial_page", -2));
        // The Pipelines tab (#390)
        assertEquals(PullRequestActivity.PAGE_PIPELINES,
                parseLink(mr + "/pipelines").intent.getIntExtra("initial_page", -2));
    }

    @Test
    public void mergeRequestLink_withCommentMarker__loadsTheComment() {
        PullRequestDiffCommentLoadTask loadTask = assertThatLoadTaskIs(
                parseLink(GL + "/slapperwan/gh4a/-/merge_requests/665#note_59822171").loadTask,
                PullRequestDiffCommentLoadTask.class);
        assertEquals("slapperwan", loadTask.mRepoOwner);
        assertEquals("gh4a", loadTask.mRepoName);
        assertEquals(665, loadTask.mPullRequestNumber);
        assertEquals(59822171L, loadTask.mMarker.commentId);
        assertEquals(-1, loadTask.mPage);
    }

    @Test
    public void mergeRequestLink_withDiffMarker__loadsDiff() {
        DiffHighlightId diffId = mergeRequestDiff("#diff-" + HASH);
        assertEquals(HASH, diffId.fileHash);
        assertEquals(-1, diffId.startLine);
        assertEquals(-1, diffId.endLine);
        assertFalse(diffId.right);
    }

    @Test
    public void mergeRequestLink_withDiffMarker_andLeftNumber__loadsDiff() {
        DiffHighlightId diffId = mergeRequestDiff("#diff-" + HASH + "L24");
        assertEquals(24, diffId.startLine);
        assertEquals(24, diffId.endLine);
        assertFalse(diffId.right);
    }

    @Test
    public void mergeRequestLink_withDiffMarker_andRightNumber__loadsDiff() {
        DiffHighlightId diffId = mergeRequestDiff("#diff-" + HASH + "R30");
        assertEquals(30, diffId.startLine);
        assertEquals(30, diffId.endLine);
        assertTrue(diffId.right);
    }

    @Test
    public void mergeRequestLink_withDiffMarker_andLineRange__loadsDiff() {
        DiffHighlightId diffId = mergeRequestDiff("#diff-" + HASH + "L20-L40");
        assertEquals(20, diffId.startLine);
        assertEquals(40, diffId.endLine);
        assertFalse(diffId.right);
    }

    @Test
    public void mergeRequestLink_withDiffMarker_andInvalidNumber__opensMergeRequest() {
        LinkParser.ParseResult result = parseLink(
                GL + "/slapperwan/gh4a/-/merge_requests/665/diffs#diff-" + HASH + "L2O");
        assertRedirectsTo(result, PullRequestActivity.class);
        assertEquals(PullRequestActivity.PAGE_FILES, result.intent.getIntExtra("initial_page", -2));
    }

    @Test
    public void mergeRequestVersionLink__loadsVersionComparison() {
        assertThatLoadTaskIs(parseLink(GL
                + "/slapperwan/gh4a/-/merge_requests/665/diffs?diff_id=12&start_sha=abc").loadTask,
                MergeRequestVersionCompareLoadTask.class);
    }

    @Test
    public void mergeRequestCommitLink__opensThatCommit() {
        // As GitLab links the commits in "added 2 commits" (#398): the commit's page, as a
        // /-/commit/<sha> link opens, not the merge request's Files tab with all its files
        String sha = "4019fa8dccb9c04f62560e036a03d6f992fa98fd";
        for (String link : new String[] {
                GL + "/group/sub/project/-/merge_requests/12/diffs?commit_id=" + sha,
                GL + "/group/sub/project/-/merge_requests/12/commits?commit_id=" + sha,
                GL + "/group/sub/project/-/merge_requests/12?commit_id=" + sha,
                // Before the "/-/" separator
                GL + "/group/sub/project/merge_requests/12/diffs?commit_id=" + sha }) {
            LinkParser.ParseResult result = parseLink(link);
            assertRedirectsTo(result, CommitActivity.class);
            Bundle extras = result.intent.getExtras();
            assertEquals(link, "group/sub", extras.getString("owner"));
            assertEquals(link, "project", extras.getString("repo"));
            assertEquals(link, sha, extras.getString("sha"));
        }
        // A short ID, as the link has it
        assertEquals("9b9aec3f", parseLink(GL + "/group/project/-/merge_requests/12/diffs"
                + "?commit_id=9b9aec3f").intent.getStringExtra("sha"));
    }

    @Test
    public void mergeRequestDiffsLink_withoutCommit__stillOpensFilesTab() {
        String mr = GL + "/slapperwan/gh4a/-/merge_requests/665";
        for (String link : new String[] { mr + "/diffs", mr + "/diffs?view=inline",
                mr + "/diffs?commit_id=", mr + "/diffs?commit_id=not-a-sha" }) {
            LinkParser.ParseResult result = parseLink(link);
            assertRedirectsTo(result, PullRequestActivity.class);
            assertEquals(link, PullRequestActivity.PAGE_FILES,
                    result.intent.getIntExtra("initial_page", -2));
            assertEquals(link, 665, result.intent.getIntExtra("number", -1));
        }
        // A link to one of its notes still opens that note, not the commit
        PullRequestDiffCommentLoadTask loadTask = assertThatLoadTaskIs(parseLink(mr
                + "/diffs?commit_id=4019fa8dccb9c04f62560e036a03d6f992fa98fd#note_59822171")
                .loadTask, PullRequestDiffCommentLoadTask.class);
        assertEquals(665, loadTask.mPullRequestNumber);
        assertEquals(59822171L, loadTask.mMarker.commentId);
        // Its pipelines keep their tab, whatever their query
        assertEquals(PullRequestActivity.PAGE_PIPELINES, parseLink(mr
                + "/pipelines?commit_id=abc1234").intent.getIntExtra("initial_page", -2));
    }

    private DiffHighlightId mergeRequestDiff(String fragment) {
        PullRequestDiffLoadTask loadTask = assertThatLoadTaskIs(
                parseLink(GL + "/slapperwan/gh4a/-/merge_requests/665/diffs" + fragment).loadTask,
                PullRequestDiffLoadTask.class);
        assertEquals("slapperwan", loadTask.mRepoOwner);
        assertEquals("gh4a", loadTask.mRepoName);
        assertNotNull(loadTask.mDiffId);
        return loadTask.mDiffId;
    }

    // ---- Commits, files and comparisons ----

    @Test
    public void commitLink__opensCommit() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/commit/abc1234");
        assertRedirectsTo(result, CommitActivity.class);
        Bundle extras = result.intent.getExtras();
        assertEquals("slapperwan", extras.getString("owner"));
        assertEquals("gh4a", extras.getString("repo"));
        assertEquals("abc1234", extras.getString("sha"));
        assertNull(extras.getParcelable("initial_comment"));
    }

    @Test
    public void commitLink_withoutCommitSha__opensBrowser() {
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/commit"));
    }

    @Test
    public void commitLink_withCommentMarker__opensCommit_atTheComment() {
        LinkParser.ParseResult result =
                parseLink(GL + "/slapperwan/gh4a/-/commit/abc1234#note_24675412");
        assertRedirectsTo(result, CommitActivity.class);
        assertMarker(result.intent.getExtras(), 24675412L);
    }

    @Test
    public void commitLink_withDiffMarker__loadsCommitDiff() {
        CommitDiffLoadTask loadTask = assertThatLoadTaskIs(parseLink(
                GL + "/slapperwan/gh4a/-/commit/abc1234#diff-" + HASH + "L5").loadTask,
                CommitDiffLoadTask.class);
        assertEquals("slapperwan", loadTask.mRepoOwner);
        assertEquals("gh4a", loadTask.mRepoName);
        assertEquals("abc1234", loadTask.mSha);
        assertEquals(HASH, loadTask.mDiffId.fileHash);
        assertEquals(5, loadTask.mDiffId.startLine);
    }

    @Test
    public void commitsLink__handlesRefAndPath_andOpensCommits() {
        RefPathDisambiguationTask loadTask = refPathTask(
                GL + "/slapperwan/gh4a/-/commits/master/app/src");
        assertEquals("master/app/src", loadTask.mRefAndPath);
        assertEquals(RepositoryActivity.PAGE_COMMITS, loadTask.mInitialPage);
        assertNull(loadTask.mFragment);
        assertFalse(loadTask.mGoToFileViewer);
    }

    @Test
    public void treeLink__handlesRefAndPath_andOpensFiles() {
        RefPathDisambiguationTask loadTask = refPathTask(GL + "/slapperwan/gh4a/-/tree/master");
        assertEquals("master", loadTask.mRefAndPath);
        assertEquals(RepositoryActivity.PAGE_FILES, loadTask.mInitialPage);
        assertNull(loadTask.mFragment);
        assertFalse(loadTask.mGoToFileViewer);
    }

    @Test
    public void treeLink_withoutRef__takesTheProjectNameAsIt() {
        // As the app has always done: the project's name where the ref would be
        assertEquals("gh4a", refPathTask(GL + "/slapperwan/gh4a/-/tree").mRefAndPath);
    }

    @Test
    public void blobLink__handlesRefAndPath_andOpensFile() {
        RefPathDisambiguationTask loadTask =
                refPathTask(GL + "/slapperwan/gh4a/-/blob/master/README.md");
        assertEquals("master/README.md", loadTask.mRefAndPath);
        assertNull(loadTask.mFragment);
        assertTrue(loadTask.mGoToFileViewer);
    }

    @Test
    public void blobLink_withLineMarker__keepsTheLine() {
        RefPathDisambiguationTask loadTask =
                refPathTask(GL + "/slapperwan/gh4a/-/blob/master/README.md#L10");
        assertEquals("L10", loadTask.mFragment);
        assertTrue(loadTask.mGoToFileViewer);
    }

    @Test
    public void blobLink_withoutBranchAndPath__opensBrowser() {
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/blob"));
    }

    @Test
    public void compareLink__opensComparison() {
        LinkParser.ParseResult result =
                parseLink(GL + "/slapperwan/gh4a/-/compare/v4.1.0...v4.2.0");
        assertRedirectsTo(result, CompareActivity.class);
        assertEquals("v4.1.0", result.intent.getStringExtra("base"));
        assertEquals("v4.2.0", result.intent.getStringExtra("head"));
    }

    @Test
    public void compareLink_withoutOrWithIncompleteRefs__opensBrowser() {
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/compare"));
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/compare/v4.2.0..."));
        assertRedirectsToBrowser(parseLink(GL + "/slapperwan/gh4a/-/compare/v4.2.0"));
    }

    // ---- Wiki ----

    @Test
    public void wikiLink__opensWiki() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/wikis/home");
        assertRedirectsTo(result, WikiListActivity.class);
        assertEquals("home", result.intent.getStringExtra("initial_page"));
        result = parseLink(GL + "/slapperwan/gh4a/-/wikis/a/b");
        assertEquals("a/b", result.intent.getStringExtra("initial_page"));
    }

    @Test
    public void wikiPagesListLink__opensWiki() {
        LinkParser.ParseResult result = parseLink(GL + "/slapperwan/gh4a/-/wikis/pages");
        assertRedirectsTo(result, WikiListActivity.class);
        assertNull(result.intent.getStringExtra("initial_page"));
    }

    // ---- Helpers ----

    private LinkParser.ParseResult parseLink(String uriString) {
        return LinkParser.parseUri(mActivity, Uri.parse(uriString), null);
    }

    private RefPathDisambiguationTask refPathTask(String link) {
        RefPathDisambiguationTask loadTask = assertThatLoadTaskIs(parseLink(link).loadTask,
                RefPathDisambiguationTask.class);
        assertEquals("slapperwan", loadTask.mRepoOwner);
        assertEquals("gh4a", loadTask.mRepoName);
        return loadTask;
    }

    private static void assertRedirectsTo(LinkParser.ParseResult result, Class<?> cls) {
        assertNotNull("Parse result must not be null to redirect to activity", result);
        assertNull("Load task must be null to redirect to activity", result.loadTask);
        assertNotNull("Target intent is missing", result.intent);
        assertEquals(cls.getName(), result.intent.getComponent().getClassName());
    }

    private static void assertHomeSection(LinkParser.ParseResult result, String section) {
        assertRedirectsTo(result, HomeActivity.class);
        assertEquals(section, result.intent.getStringExtra("initial_page"));
    }

    private static void assertRedirectsToBrowser(LinkParser.ParseResult result) {
        assertNull("Parse result does not redirect to browser (must be null)", result);
    }

    private static void assertMarker(Bundle extras, long commentId) {
        IntentUtils.InitialCommentMarker marker = extras.getParcelable("initial_comment");
        assertNotNull("Comment marker is missing", marker);
        assertEquals(commentId, marker.commentId);
    }

    @SuppressWarnings("unchecked")
    private static <T extends UrlLoadTask> T assertThatLoadTaskIs(UrlLoadTask loadTask,
            Class<T> cls) {
        assertNotNull("Load task is missing", loadTask);
        assertTrue("Load task is " + loadTask.getClass().getName(), cls.isInstance(loadTask));
        return (T) loadTask;
    }
}
