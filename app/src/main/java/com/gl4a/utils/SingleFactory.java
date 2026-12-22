package com.gl4a.utils;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabMergeRequest;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.service.GitLabMergeRequestService;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.reactivex.Single;

public class SingleFactory {

    /**
     * In-process cache: "owner/repo" → numeric project ID.
     * Populated on first resolution so subsequent per-page calls skip the network lookup.
     */
    private static final ConcurrentHashMap<String, Long> sProjectIdCache = new ConcurrentHashMap<>();

    /** URL-encodes "namespace/repo" for use with the GitLab projects/:id path. */
    private static String encodedPath(String repoOwner, String repoName) {
        try {
            // URLEncoder uses form-encoding (space→+) but GitLab path segments need %20.
            return URLEncoder.encode(repoOwner + "/" + repoName, StandardCharsets.UTF_8.name())
                    .replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            // UTF-8 is always supported
            return repoOwner + "%2F" + repoName;
        }
    }

    // ---------------------------------------------------------------------------
    // Collaborator check
    // ---------------------------------------------------------------------------

    /**
     * Returns a Single that emits {@code true} if the currently logged-in user
     * is a member (developer or above) of the given project.
     */
    public static Single<Boolean> isAppUserRepoCollaborator(String repoOwner, String repoName,
            boolean bypassCache) {
        // Developer (30) or above can push → treated as collaborator
        return getAppUserAccessLevel(repoOwner, repoName, bypassCache).map(level -> level >= 30);
    }

    /**
     * The logged-in user's role in the project (10 Guest … 50 Owner, through the project or its
     * group), 0 when not a member, logged out or unknown.
     */
    public static Single<Integer> getAppUserAccessLevel(String repoOwner, String repoName,
            boolean bypassCache) {
        Gl4Application app = Gl4Application.get();
        if (!app.isAuthorized()) {
            return Single.just(0);
        }

        // Resolve owner/repo → project, then check permissions
        return ProjectLookup.byPath(encodedPath(repoOwner, repoName), bypassCache)
                .map(response -> {
                    if (!response.isSuccessful() || response.body() == null) return 0;
                    GitLabProject project = response.body();
                    if (project.permissions == null) return 0;
                    return project.permissions.accessLevel();
                })
                .onErrorReturn(e -> 0);
    }

    // ---------------------------------------------------------------------------
    // Project ID helpers
    // ---------------------------------------------------------------------------

    /**
     * Resolves a numeric GitLab project ID from owner namespace and project path.
     * The result is cached in-process so repeated calls (e.g. per-page loads in
     * StargazerListFragment, ForkListFragment, etc.) skip the redundant network lookup.
     * Kept per account and server (the one the work is made as, ServiceFactory.scopeKey), as
     * the project lookup itself is: the same path on another account or server is another
     * project (#392).
     */
    public static Single<Long> getProjectId(String repoOwner, String repoName) {
        String cacheKey = projectIdKey(com.gl4a.ServiceFactory.scopeKey(), repoOwner, repoName);
        Long cached = sProjectIdCache.get(cacheKey);
        if (cached != null) {
            return Single.just(cached);
        }
        return ProjectLookup.byPath(encodedPath(repoOwner, repoName), false)
                .map(ApiHelpers::throwOnFailure)
                .map(project -> {
                    sProjectIdCache.put(cacheKey, project.id);
                    return project.id;
                });
    }

    /** The key a project's ID is kept under: its account and server, then its path. */
    static String projectIdKey(String scopeKey, String repoOwner, String repoName) {
        return scopeKey + "|" + repoOwner + "/" + repoName;
    }

    /** Whether a project's ID is kept for this account and server ({@code scopeKey}). */
    static boolean hasProjectId(String scopeKey, String repoOwner, String repoName) {
        return sProjectIdCache.containsKey(projectIdKey(scopeKey, repoOwner, repoName));
    }

    // ---------------------------------------------------------------------------
    // Merge Request helpers
    // ---------------------------------------------------------------------------

    /**
     * Fetches a single merge request by owner/repo path and internal issue number (iid).
     * The single MR endpoint ignores with_labels_details, so label colours come from the MR
     * list endpoint by iid, which honours it: GitLab's own details for exactly this MR's labels.
     * Matching against the project's first 100 labels left the rest grey on big projects such
     * as gitlab-org/gitlab (#354).
     */
    public static Single<GitLabMergeRequest> getMergeRequest(String repoOwner, String repoName,
            int iid, boolean bypassCache) {
        GitLabMergeRequestService mrService =
                ServiceFactory.get(GitLabMergeRequestService.class, bypassCache);

        return ProjectLookup.byPath(encodedPath(repoOwner, repoName), bypassCache)
                .map(ApiHelpers::throwOnFailure)
                // With GitLab's rendering of the description, for the page (#366)
                .flatMap(project -> mrService.getMergeRequest(project.id, iid, true)
                        .map(ApiHelpers::throwOnFailure)
                        .flatMap(mr -> {
                            if (mr.labelNames == null || mr.labelNames.isEmpty()) {
                                return Single.just(mr);
                            }
                            return mrService.getMergeRequestsByIidsAsIssues(project.id,
                                            Collections.singletonList(iid), true, 1)
                                    .map(r -> {
                                        if (r.isSuccessful() && r.body() != null) {
                                            for (com.gl4a.gitlab.model.GitLabIssue detailed
                                                    : r.body()) {
                                                if (detailed.iid == iid
                                                        && detailed.labelNames != null) {
                                                    enrichLabelColors(mr.labelNames,
                                                            detailed.labelNames);
                                                }
                                            }
                                        }
                                        return mr;
                                    })
                                    .onErrorReturn(e -> mr);
                        }));
    }

    private static void enrichLabelColors(List<GitLabLabel> mrLabels,
            List<GitLabLabel> detailedLabels) {
        Map<String, GitLabLabel> byName = new HashMap<>();
        for (GitLabLabel pl : detailedLabels) {
            if (pl.name != null) byName.put(pl.name, pl);
        }
        for (GitLabLabel ml : mrLabels) {
            GitLabLabel full = byName.get(ml.name);
            if (full != null) {
                ml.color = full.color;
                ml.textColor = full.textColor;
            }
        }
    }

    // ---------------------------------------------------------------------------
    // Todos (notifications equivalent)
    // ---------------------------------------------------------------------------
}
