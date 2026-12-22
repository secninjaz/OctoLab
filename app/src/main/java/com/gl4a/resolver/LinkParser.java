package com.gl4a.resolver;

import android.content.Intent;
import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import android.text.TextUtils;

import com.gl4a.R;
import com.gl4a.activities.AttachmentViewerActivity;
import com.gl4a.activities.CommitActivity;
import com.gl4a.activities.CompareActivity;
import com.gl4a.activities.IssueActivity;
import com.gl4a.activities.IssueEditActivity;
import com.gl4a.activities.IssueListActivity;
import com.gl4a.activities.OrganizationMemberListActivity;
import com.gl4a.activities.PullRequestActivity;// MR compat
import com.gl4a.activities.ReleaseInfoActivity;
import com.gl4a.activities.ReleaseListActivity;
import com.gl4a.activities.RepositoryActivity;
import com.gl4a.activities.UserActivity;
import com.gl4a.activities.WikiListActivity;
import com.gl4a.activities.home.HomeActivity;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Parses GitLab web URLs and maps them to in-app activities.
 *
 * GitLab URL scheme differs from GitHub:
 *   Issues:          /{owner}/{repo}/-/issues/{iid}
 *   Incidents:       /{owner}/{repo}/-/issues/incident/{iid}, /-/incidents (the issues)
 *   Merge Requests:  /{owner}/{repo}/-/merge_requests/{iid}
 *   Commits:         /{owner}/{repo}/-/commit/{sha}
 *   Tree:            /{owner}/{repo}/-/tree/{ref}/{path}
 *   Blob:            /{owner}/{repo}/-/blob/{ref}/{path}
 *   Compare:         /{owner}/{repo}/-/compare/{from}...{to}
 *   Releases:        /{owner}/{repo}/-/releases[/{tagName}]
 *   Groups:          /groups/{groupPath}[-/members]
 *   Epics:           /groups/{groupPath}/-/epics[/{iid}], also as /-/work_items/{iid}
 *   Your work:       /dashboard/work_items, /dashboard/merge_requests (DashboardLinks)
 *   Pipelines, jobs: /{owner}/{repo}/-/pipelines/{id}[/builds…], /-/jobs/{id}[/raw] (CiLinks)
 */
public class LinkParser {

    /**
     * GitLab reserved top-level paths that are never user/group names.
     */
    private static final List<String> RESERVED_NAMES = Arrays.asList(
            "about", "admin", "api", "assets", "dashboard", "explore",
            "groups", "health_check", "help", "invites", "jwt", "login",
            "oauth", "profile", "projects", "runners", "search", "sessions",
            "signin", "signout", "signup", "snippets", "unsubscribes",
            "uploads", "users", "v2", "well-known"
    );

    private LinkParser() {
    }

    /**
     * Parses the specified {@code uri} and returns a result directing where to navigate.
     *
     * @return {@code null} to open in browser, a {@link ParseResult} with an intent or load task.
     */
    @Nullable
    public static ParseResult parseUri(FragmentActivity activity, @NonNull Uri uri,
            IntentUtils.InitialCommentMarker initialCommentFallback) {
        // Only handle URLs that belong to the configured GitLab instance.
        // External URLs (github.com, secninjaz.com, etc.) must open in the browser.
        String uriHost = uri.getHost();
        String instanceHost = android.net.Uri.parse(
                com.gl4a.Gl4Application.get().getInstanceUrl()).getHost();
        if (uriHost == null || !uriHost.equalsIgnoreCase(instanceHost)) {
            return null;
        }

        List<String> parts = new ArrayList<>(uri.getPathSegments());

        if (parts.isEmpty()) {
            return null;
        }

        // Attachments (/-/project/{id}/uploads/{secret}/{file}, or the older
        // /{namespace}/{repo}/uploads/{secret}/{file}) aren't project pages: open them
        // in-app, where the account token is sent, so no browser login is needed.
        if (isUploadLink(parts)) {
            return new ParseResult(AttachmentViewerActivity.makeIntent(activity, uri));
        }

        String first = parts.get(0);
        // A personal snippet (/-/snippets/ID, older /snippets/ID) opens in-app, e.g. from a
        // bookmark (#263)
        Long snippetId = personalSnippetId(parts);
        if (snippetId != null) {
            return new ParseResult(com.gl4a.activities.GistActivity.makeIntent(activity, snippetId));
        }
        // Other instance-wide /-/ routes (/-/user_settings, ...) have no in-app screen
        if ("-".equals(first)) {
            return null;
        }
        if (RESERVED_NAMES.contains(first)) {
            // Handle a few top-level paths
            switch (first) {
                case "dashboard":
                    return parseDashboardLink(activity, uri, parts);
                case "groups":
                    return parseGroupLink(activity, uri, parts, initialCommentFallback);
                case "explore":
                    return new ParseResult(HomeActivity.makeIntent(activity, R.id.my_repos));
                default:
                    return null;
            }
        }

        // Top-level single-segment shortcuts (logged-in user's feeds)
        switch (first) {
            case "notifications":
            case "todos":
                return new ParseResult(HomeActivity.makeIntent(activity, R.id.notifications));
            case "issues":
                return new ParseResult(HomeActivity.makeIntent(activity, R.id.my_issues));
            case "merge_requests":
                return new ParseResult(HomeActivity.makeIntent(activity, R.id.my_prs));
            case "snippets":
                return new ParseResult(HomeActivity.makeIntent(activity, R.id.my_gists));
        }

        if (parts.size() == 1) {
            return parseUserLink(activity, uri, first);
        }

        // Find the "/-/" separator at any position to support nested group repos
        // e.g. [it, int, proxmox, -, issues, 1] → dashIndex=3, projectEnd=3
        // e.g. [testg, testp, -, issues, 1]     → dashIndex=2, projectEnd=2
        // Older links have no "/-/": /Nulide/findmydevice/issues/216. GitLab still redirects them;
        // add the separator so they open like current links instead of as a project named
        // "Nulide/findmydevice/issues" (404, #203)
        if (!parts.contains("-")) {
            int legacy = legacyActionIndex(parts);
            if (legacy > 0) {
                parts.add(legacy, "-");
            }
        }
        int dashIndex = parts.indexOf("-");

        // Derive owner and repo from everything before the "-" (or from all parts if no "-").
        // For nested groups: owner = joined segments 0..end-2, repo = segment end-1.
        int projectEnd = dashIndex >= 1 ? dashIndex : parts.size();
        String repo = parts.get(projectEnd - 1);
        String user = projectEnd >= 2
                ? android.text.TextUtils.join("/", parts.subList(0, projectEnd - 1))
                : first;  // single-segment namespace (user profile)

        if (projectEnd == 1) {
            // Single path segment with no dash — treat as user profile
            return parseUserLink(activity, uri, first);
        }

        if (dashIndex >= 1 && parts.size() >= dashIndex + 2) {
            // Has "/-/" separator: parse resource action
            String action = parts.get(dashIndex + 1);
            String id = parts.size() >= dashIndex + 3 ? parts.get(dashIndex + 2) : null;

            switch (action) {
                case "issues":
                case "work_items":
                case "incidents":
                    // Incidents are issues: /-/issues/incident/7 opens issue 7, /-/incidents
                    // the issue list (#377)
                    return parseIssuesLink(activity, uri, user, repo,
                            IssueLinks.issueId(parts, dashIndex), initialCommentFallback);
                case "merge_requests":
                    return parseMergeRequestLink(activity, uri, parts, user, repo, id,
                            dashIndex, initialCommentFallback);
                case "commit":
                    return parseCommitLink(activity, uri, user, repo, id, initialCommentFallback);
                case "tree":
                case "commits":
                    return parseTreeLink(activity, uri, parts, user, repo, action, dashIndex);
                case "blob":
                    return parseBlobLink(activity, uri, parts, user, repo, dashIndex);
                case "releases":
                    return parseReleaseLink(activity, uri, parts, user, repo, id);
                case "compare":
                    return parseCompareLink(activity, user, repo, id);
                case "wiki":
                    return new ParseResult(WikiListActivity.makeIntent(activity, user, repo, null));
                case "wikis":
                    return parseWikiLink(activity, parts, user, repo, dashIndex);
                case "members":
                    return new ParseResult(OrganizationMemberListActivity.makeIntent(activity, user));
                case "milestones":
                    return parseMilestoneLink(activity, uri, false, user + "/" + repo, id);
                case "pipelines":
                case "jobs":
                case "builds":
                    return parseCiLink(activity, uri, parts, user + "/" + repo, dashIndex);
                case "snippets":
                    // A project's snippet opens in-app like a personal one (#324)
                    if (id != null && id.matches("[0-9]+")) {
                        return new ParseResult(com.gl4a.activities.GistActivity.makeIntent(
                                activity, user + "/" + repo, Long.parseLong(id)));
                    }
                    return null;
            }
            return null;
        }

        // No "/-/" separator — plain namespace/repo URL at any depth
        return new ParseResult(RepositoryActivity.makeIntent(activity, user, repo));
    }

    @NonNull
    private static ParseResult parseWikiLink(FragmentActivity activity, List<String> parts,
            String user, String repo, int dashIndex) {
        // parts: [..., "-", "wikis", ...slug segments...] — slugs can be nested ("a/b").
        int slugStart = dashIndex + 2;
        String slug = parts.size() > slugStart
                ? TextUtils.join("/", parts.subList(slugStart, parts.size()))
                : null;
        if ("pages".equals(slug)) {
            slug = null;
        }
        return new ParseResult(WikiListActivity.makeIntent(activity, user, repo, slug));
    }

    /**
     * Where a pre-"/-/" link's action starts ([ns.., repo, "issues", "216"] → 2), or -1. Needs a
     * namespace and project before it, and for issues, MRs and commits an id after it, so a
     * group or project that happens to be called "tree" isn't mistaken for one.
     */
    private static int legacyActionIndex(List<String> parts) {
        for (int i = 2; i < parts.size(); i++) {
            String action = parts.get(i);
            String next = i + 1 < parts.size() ? parts.get(i + 1) : null;
            // A pipeline's or job's, with its number after it (#171)
            if (CiLinks.isLegacyAction(action, next)) return i;
            switch (action) {
                case "issues":
                case "merge_requests":
                case "work_items":
                    if (next == null || next.matches("\\d+")) return i;
                    break;
                case "commit":
                    if (next != null && next.matches("[0-9a-fA-F]{7,40}")) return i;
                    break;
                case "commits":
                case "tree":
                case "blob":
                case "compare":
                case "wikis":
                case "releases":
                    if (next != null) return i;
                    break;
            }
        }
        return -1;
    }

    private static boolean isUploadLink(List<String> parts) {
        // [..., "uploads", secret, file]; the secret is a 32-character hex string
        int n = parts.size();
        return n >= 4 && "uploads".equals(parts.get(n - 3))
                && parts.get(n - 2).matches("[0-9a-f]{32}");
    }

    @Nullable
    private static Long personalSnippetId(List<String> parts) {
        int at = "-".equals(parts.get(0)) ? 1 : 0;
        if (parts.size() < at + 2 || !"snippets".equals(parts.get(at))) {
            return null;
        }
        String id = parts.get(at + 1);
        return id.matches("[0-9]+") ? Long.valueOf(id) : null;
    }

    @Nullable
    private static ParseResult parseGroupLink(FragmentActivity activity, Uri uri,
            List<String> parts, IntentUtils.InitialCommentMarker initialCommentFallback) {
        // /groups/{groupPath} or /groups/{groupPath}/-/members; the path may be nested
        // (/groups/parent/child), up to the "-" separator (#103).
        int dashIndex = parts.indexOf("-");
        int pathEnd = dashIndex >= 0 ? dashIndex : parts.size();
        if (pathEnd < 2) return null;
        String groupPath = TextUtils.join("/", parts.subList(1, pathEnd));

        if (dashIndex >= 2 && parts.size() > dashIndex + 1) {
            String action = parts.get(dashIndex + 1);
            if ("members".equals(action)) {
                return new ParseResult(OrganizationMemberListActivity.makeIntent(activity, groupPath));
            }
            if ("milestones".equals(action)) {
                String id = parts.size() > dashIndex + 2 ? parts.get(dashIndex + 2) : null;
                return parseMilestoneLink(activity, uri, true, groupPath, id);
            }
            // A group's work items are its epics (#312)
            if ("epics".equals(action) || "work_items".equals(action)) {
                String id = parts.size() > dashIndex + 2 ? parts.get(dashIndex + 2) : null;
                if (id == null) {
                    return new ParseResult(withListParams(
                            com.gl4a.activities.EpicListActivity.makeIntent(activity, groupPath),
                            uri));
                }
                if (!id.matches("\\d+")) return null;
                IntentUtils.InitialCommentMarker initialComment = generateInitialCommentMarker(
                        uri.getFragment(), "note_", initialCommentFallback);
                android.content.Intent epic = com.gl4a.activities.EpicActivity.makeIntent(
                        activity, groupPath, Integer.parseInt(id), initialComment);
                // A /-/work_items/ number may be another type: its title waits for it (#377)
                if (epic != null && "work_items".equals(action)) {
                    epic.putExtra(com.gl4a.activities.EpicActivity.EXTRA_ANY_TYPE, true);
                }
                return new ParseResult(epic);
            }
        }
        return new ParseResult(com.gl4a.activities.GroupActivity.makeIntent(activity, groupPath));
    }

    /**
     * A project's or group's milestones (/-/milestones) or one of them (/-/milestones/3, its
     * number there), in the app (#157, #327); "new" and others open in the browser.
     */
    @Nullable
    private static ParseResult parseMilestoneLink(FragmentActivity activity, @NonNull Uri uri,
            boolean group, String path, @Nullable String id) {
        if (StringUtils.isBlank(id)) {
            if (group) {
                return new ParseResult(withListParams(com.gl4a.activities.IssueMilestoneListActivity
                        .makeGroupIntent(activity, path), uri));
            }
            int slash = path.lastIndexOf('/');
            return new ParseResult(withListParams(
                    com.gl4a.activities.IssueMilestoneListActivity.makeIntent(activity,
                            path.substring(0, slash), path.substring(slash + 1), false), uri));
        }
        if (!id.matches("\\d+")) return null;
        return new ParseResult(com.gl4a.activities.MilestoneActivity.makeIntent(activity,
                group, path, Integer.parseInt(id)));
    }

    /**
     * A pipeline (and its tab) or a job, in the app (#171); the project's pipelines list, with
     * the link's tab and filters (#372); artifacts and the rest open in the browser for now.
     */
    @Nullable
    private static ParseResult parseCiLink(FragmentActivity activity, @NonNull Uri uri,
            List<String> parts, String projectPath, int dashIndex) {
        if (CiLinks.isList(parts, dashIndex)) {
            return new ParseResult(withListParams(com.gl4a.activities.PipelineListActivity
                    .makeIntent(activity, projectPath), uri));
        }
        CiLinks.Target target = CiLinks.parse(parts, dashIndex);
        if (target == null) return null;
        if (target.kind == CiLinks.KIND_PIPELINE) {
            return new ParseResult(com.gl4a.activities.PipelineActivity.makeIntent(activity,
                    projectPath, target.id, target.tab));
        }
        // A link to a line of the log (#L120) opens there, as on GitLab
        return new ParseResult(com.gl4a.activities.JobActivity.makeIntent(activity,
                projectPath, target.id, CiLinks.logLine(uri.getFragment())));
    }

    /**
     * GitLab's dashboard issues and merge requests (/dashboard/work_items, /dashboard/issues,
     * /dashboard/merge_requests[/search|/merged]) are the signed-in user's: My issues and My
     * merge requests, with the link's state and own-username tab; the rest of the dashboard
     * opens the news feed, as before (DashboardLinks).
     */
    @NonNull
    private static ParseResult parseDashboardLink(FragmentActivity activity, @NonNull Uri uri,
            List<String> parts) {
        int screen = DashboardLinks.screen(parts);
        if (screen == DashboardLinks.NEWS_FEED) {
            return new ParseResult(HomeActivity.makeIntent(activity, R.id.news_feed));
        }
        Intent intent = HomeActivity.makeIntent(activity,
                screen == DashboardLinks.MY_ISSUES ? R.id.my_issues : R.id.my_prs);
        String query = DashboardLinks.listQuery(parts, uri.getEncodedQuery());
        if (query != null) {
            intent.putExtra(ListLinkParams.EXTRA_QUERY, query);
        }
        return new ParseResult(intent);
    }

    /**
     * A list link's query (its state, sort, filters and search) for the list to show it with,
     * read there by the shared ListLinkParams.
     */
    @NonNull
    private static Intent withListParams(@NonNull Intent intent, @NonNull Uri uri) {
        String query = uri.getEncodedQuery();
        if (!TextUtils.isEmpty(query)) {
            intent.putExtra(ListLinkParams.EXTRA_QUERY, query);
        }
        return intent;
    }

    private static ParseResult parseUserLink(FragmentActivity activity, @NonNull Uri uri,
            String user) {
        String tab = uri.getQueryParameter("tab");
        if (tab != null) {
            switch (tab) {
                case "projects":
                    return new ParseResult(new UserReposLoadTask(activity, uri, user, false));
                case "starred":
                    return new ParseResult(new UserReposLoadTask(activity, uri, user, true));
                default:
                    return new ParseResult(UserActivity.makeIntent(activity, user));
            }
        }
        return new ParseResult(UserActivity.makeIntent(activity, user));
    }

    @Nullable
    private static ParseResult parseIssuesLink(FragmentActivity activity, @NonNull Uri uri,
            String user, String repo, String id,
            IntentUtils.InitialCommentMarker initialCommentFallback) {
        if (StringUtils.isBlank(id)) {
            return new ParseResult(withListParams(
                    IssueListActivity.makeIntent(activity, user, repo), uri));
        }
        if ("new".equals(id)) {
            return new ParseResult(IssueEditActivity.makeCreateIntent(activity, user, repo));
        }
        try {
            int issueNumber = Integer.parseInt(id);
            IntentUtils.InitialCommentMarker initialComment = generateInitialCommentMarker(
                    uri.getFragment(), "note_", initialCommentFallback);
            return new ParseResult(IssueActivity.makeIntent(activity, user, repo, issueNumber,
                    initialComment));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static ParseResult parseMergeRequestLink(FragmentActivity activity, @NonNull Uri uri,
            List<String> parts, String user, String repo, String id,
            int dashIndex, IntentUtils.InitialCommentMarker initialCommentFallback) {
        if (StringUtils.isBlank(id)) {
            return new ParseResult(withListParams(
                    IssueListActivity.makeIntent(activity, user, repo, true), uri));
        }

        int mrNumber;
        try {
            mrNumber = Integer.parseInt(id);
        } catch (NumberFormatException e) {
            return null;
        }
        if (mrNumber <= 0) {
            return null;
        }

        // Check for diffs sub-page: /-/merge_requests/{iid}/diffs
        // subPage index = dashIndex + 1 (action) + 1 (iid) + 1 = dashIndex + 3
        int subPageIndex = dashIndex + 3;
        String subPage = parts.size() > subPageIndex ? parts.get(subPageIndex) : null;
        int page = parseMergeRequestPage(subPage);

        // One of its commits, as GitLab links them in "added 2 commits" (.../diffs?commit_id=
        // <sha>): that commit's page, as a /-/commit/<sha> link opens (#398); the merge
        // request's Files tab only without a commit. A link to one of its notes still opens
        // that note
        String commitSha = mergeRequestCommitSha(uri, subPage);
        if (commitSha != null && generateInitialCommentMarkerWithoutFallback(
                uri.getFragment(), "note_") == null) {
            return parseCommitLink(activity, uri, user, repo, commitSha, initialCommentFallback);
        }

        // "Compare with previous version": diffs of one MR version against the previous (#184).
        String versionParam = uri.getQueryParameter("diff_id");
        if ("diffs".equals(subPage) && versionParam != null) {
            try {
                return new ParseResult(new MergeRequestVersionCompareLoadTask(activity, uri,
                        user, repo, mrNumber, Long.parseLong(versionParam),
                        uri.getQueryParameter("start_sha")));
            } catch (NumberFormatException e) {
                // fall through to the MR's Files tab
            }
        }

        DiffHighlightId diffId = extractDiffId(uri.getFragment(), "diff-");
        if (diffId != null) {
            return new ParseResult(new PullRequestDiffLoadTask(activity, uri, user, repo, diffId,
                    mrNumber, page));
        }

        IntentUtils.InitialCommentMarker initialDiffComment =
                generateInitialCommentMarkerWithoutFallback(uri.getFragment(), "note_");
        if (initialDiffComment != null) {
            return new ParseResult(new PullRequestDiffCommentLoadTask(activity, uri, user, repo,
                    mrNumber, initialDiffComment, page));
        }

        IntentUtils.InitialCommentMarker initialComment = generateInitialCommentMarker(
                uri.getFragment(), "note_", initialCommentFallback);
        return new ParseResult(PullRequestActivity.makeIntent(activity, user, repo,
                mrNumber, page, initialComment));
    }

    /**
     * The commit a merge request link shows its changes at ({@code commit_id}, on the merge
     * request, its Changes or its Commits), full or short as the link has it; null for
     * other links (#398).
     */
    @Nullable
    static String mergeRequestCommitSha(@NonNull Uri uri, @Nullable String subPage) {
        if (subPage != null && !"diffs".equals(subPage) && !"commits".equals(subPage)) {
            return null;
        }
        String sha = uri.getQueryParameter("commit_id");
        return sha != null && sha.matches("[0-9a-fA-F]{7,64}") ? sha : null;
    }

    private static int parseMergeRequestPage(String subPage) {
        if (subPage == null) return -1;
        switch (subPage) {
            case "commits":
                return PullRequestActivity.PAGE_COMMITS;
            case "diffs":
                return PullRequestActivity.PAGE_FILES;
            case "pipelines":
                // Its Pipelines tab (#390); where it isn't shown (no CI/CD, or a role that
                // may not see pipelines), the page opens as for no tab
                return PullRequestActivity.PAGE_PIPELINES;
        }
        return -1;
    }

    @Nullable
    private static ParseResult parseCommitLink(FragmentActivity activity, @NonNull Uri uri,
            String user, String repo, String sha,
            IntentUtils.InitialCommentMarker initialCommentFallback) {
        if (StringUtils.isBlank(sha)) {
            return null;
        }
        DiffHighlightId diffId = extractDiffId(uri.getFragment(), "diff-");
        if (diffId != null) {
            return new ParseResult(new CommitDiffLoadTask(activity, uri, user, repo, diffId, sha));
        }

        IntentUtils.InitialCommentMarker initialComment =
                generateInitialCommentMarker(uri.getFragment(), "note_", initialCommentFallback);
        return new ParseResult(CommitActivity.makeIntent(activity, user, repo, sha, initialComment));
    }

    @NonNull
    private static ParseResult parseTreeLink(FragmentActivity activity, Uri uri,
            List<String> parts, String user, String repo, String action, int dashIndex) {
        // parts: [..., "-", "tree"/"commits", ref, ...path...]
        int page = "tree".equals(action)
                ? RepositoryActivity.PAGE_FILES
                : RepositoryActivity.PAGE_COMMITS;
        int refStart = dashIndex + 2; // dashIndex+1 = action, dashIndex+2 = ref start
        String refAndPath = parts.size() > refStart
                ? TextUtils.join("/", parts.subList(refStart, parts.size()))
                : repo;
        return new ParseResult(new RefPathDisambiguationTask(activity, uri, user, repo, refAndPath,
                page));
    }

    @Nullable
    private static ParseResult parseBlobLink(FragmentActivity activity, @NonNull Uri uri,
            List<String> parts, String user, String repo, int dashIndex) {
        // parts: [..., "-", "blob", ref, ...path...]
        int refStart = dashIndex + 2;
        if (parts.size() <= refStart) {
            return null;
        }
        String refAndPath = TextUtils.join("/", parts.subList(refStart, parts.size()));
        return new ParseResult(new RefPathDisambiguationTask(activity, uri, user, repo, refAndPath,
                uri.getFragment()));
    }

    @Nullable
    private static ParseResult parseReleaseLink(FragmentActivity activity, Uri uri,
            List<String> parts, String user, String repo, String tagName) {
        // /-/releases           → list
        // /-/releases/{tagName} → detail
        // /-/releases/{tagName}/evidences/{id}.json → the evidence's JSON in the file viewer,
        // not the release's page (#386)
        int evidences = parts.indexOf("evidences");
        if (!TextUtils.isEmpty(tagName) && evidences > 0 && evidences == parts.size() - 2
                && tagName.equals(parts.get(evidences - 1))) {
            String name = com.gl4a.utils.ReleaseDetails.evidenceTitle(uri.getPath());
            return new ParseResult(AttachmentViewerActivity.makeIntent(activity, uri,
                    name != null ? name : uri.getLastPathSegment()));
        }
        if (!TextUtils.isEmpty(tagName)) {
            return new ParseResult(ReleaseInfoActivity.makeIntent(activity, user, repo, tagName));
        }
        return new ParseResult(ReleaseListActivity.makeIntent(activity, user, repo));
    }

    @Nullable
    private static ParseResult parseCompareLink(FragmentActivity activity,
            String user, String repo, String id) {
        if (id == null) {
            return null;
        }
        String[] rangeParts = id.split("\\.\\.\\.");
        if (rangeParts.length != 2) {
            return null;
        }
        if (StringUtils.isBlank(rangeParts[0]) || StringUtils.isBlank(rangeParts[1])) {
            return null;
        }
        return new ParseResult(CompareActivity.makeIntent(activity, user, repo,
                rangeParts[0], rangeParts[1]));
    }

    /** Parses a note ID from a URL fragment (e.g. "note_12345" → marker with id 12345). */
    public static IntentUtils.InitialCommentMarker markerFromFragment(String fragment) {
        return generateInitialCommentMarkerWithoutFallback(fragment, "note_");
    }

    private static IntentUtils.InitialCommentMarker generateInitialCommentMarkerWithoutFallback(
            String fragment, String prefix) {
        if (fragment == null || !fragment.startsWith(prefix)) {
            return null;
        }
        try {
            long commentId = Long.parseLong(fragment.substring(prefix.length()));
            return new IntentUtils.InitialCommentMarker(commentId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static IntentUtils.InitialCommentMarker generateInitialCommentMarker(
            String fragment, String prefix, IntentUtils.InitialCommentMarker fallback) {
        IntentUtils.InitialCommentMarker marker =
                generateInitialCommentMarkerWithoutFallback(fragment, prefix);
        return marker != null ? marker : fallback;
    }

    private static DiffHighlightId extractDiffId(String fragment, String prefix) {
        if (fragment == null || !fragment.startsWith(prefix)) {
            return null;
        }

        boolean right = false;
        int typePos = fragment.indexOf('L', prefix.length());
        if (typePos < 0) {
            right = true;
            typePos = fragment.indexOf('R', prefix.length());
        }

        String fileHash = typePos > 0
                ? fragment.substring(prefix.length(), typePos)
                : fragment.substring(prefix.length());
        if (typePos < 0) {
            return new DiffHighlightId(fileHash, -1, -1, false);
        }

        try {
            char type = fragment.charAt(typePos);
            String linePart = fragment.substring(typePos + 1);
            int startLine, endLine, dashPos = linePart.indexOf("-" + type);
            if (dashPos > 0) {
                startLine = Integer.parseInt(linePart.substring(0, dashPos));
                endLine = Integer.parseInt(linePart.substring(dashPos + 2));
            } else {
                startLine = Integer.parseInt(linePart);
                endLine = startLine;
            }
            return new DiffHighlightId(fileHash, startLine, endLine, right);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static class ParseResult {
        @Nullable
        public final Intent intent;

        @Nullable
        public final UrlLoadTask loadTask;

        public ParseResult(@NonNull UrlLoadTask loadTask) {
            this.intent = null;
            this.loadTask = loadTask;
        }

        public ParseResult(@NonNull Intent intent) {
            this.intent = intent;
            this.loadTask = null;
        }
    }
}
