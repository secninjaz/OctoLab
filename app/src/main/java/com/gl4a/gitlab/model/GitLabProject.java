package com.gl4a.gitlab.model;

import android.os.Parcel;
import android.os.Parcelable;
import com.squareup.moshi.Json;

public class GitLabProject implements Parcelable {
    @Json(name = "id") public long id;
    @Json(name = "name") public String name;
    @Json(name = "name_with_namespace") public String nameWithNamespace;
    @Json(name = "path") public String path;
    @Json(name = "path_with_namespace") public String pathWithNamespace;
    @Json(name = "description") public String description;
    @Json(name = "visibility") public String visibility;
    @Json(name = "star_count") public int starCount;
    @Json(name = "forks_count") public int forksCount;
    @Json(name = "open_issues_count") public int openIssuesCount;
    @Json(name = "default_branch") public String defaultBranch;
    @Json(name = "http_url_to_repo") public String httpUrlToRepo;
    @Json(name = "web_url") public String webUrl;
    @Json(name = "created_at") public String createdAt;
    @Json(name = "last_activity_at") public String updatedAt;
    /** Explicit alias kept for code that references lastActivityAt directly. */
    public String lastActivityAt() { return updatedAt; }
    @Json(name = "container_registry_enabled") public boolean containerRegistryEnabled;
    @Json(name = "namespace") public GitLabNamespace namespace;
    @Json(name = "owner") public GitLabUser owner;
    @Json(name = "forked_from_project") public GitLabProject forkedFromProject;
    @Json(name = "archived") public boolean archived;
    @Json(name = "empty_repo") public boolean emptyRepo;
    @Json(name = "permissions") public GitLabProjectPermissions permissions;
    @Json(name = "readme_url") public String readmeUrl;
    @Json(name = "topics") public java.util.List<String> topics;
    @Json(name = "avatar_url") public String avatarUrl;
    @Json(name = "mirror") public boolean mirror;
    @Json(name = "ssh_url_to_repo") public String sshUrl;
    // Each feature's setting ("enabled", "private" = members only, "disabled"), as GitLab
    // sends it with the project; with the user's role, what the app shows (#304)
    @Json(name = "repository_access_level") public String repositoryAccessLevel;
    @Json(name = "merge_requests_access_level") public String mergeRequestsAccessLevel;
    @Json(name = "issues_access_level") public String issuesAccessLevel;
    @Json(name = "wiki_access_level") public String wikiAccessLevel;
    // CI/CD (pipelines and jobs) and GitLab's "Project-based pipeline visibility" (#171);
    // null when GitLab doesn't send them (e.g. without a token)
    @Json(name = "builds_access_level") public String buildsAccessLevel;
    @Json(name = "public_jobs") public Boolean publicJobs;

    // GitHub SDK compatible methods
    public long id() { return id; }
    public String name() { return name; }
    public String fullName() { return pathWithNamespace; }
    public String description() { return description; }
    public boolean isPrivate() { return "private".equals(visibility); }
    public boolean isFork() { return forkedFromProject != null; }
    public int stargazersCount() { return starCount; }
    public int forksCount() { return forksCount; }
    public int openIssuesCount() { return openIssuesCount; }
    public String defaultBranch() { return defaultBranch != null ? defaultBranch : "main"; }
    public String htmlUrl() { return webUrl; }
    public String cloneUrl() { return httpUrlToRepo; }
    public GitLabUser owner() {
        if (owner != null) return owner;
        if (namespace != null) return namespace.toUser();
        return null;
    }
    /**
     * Returns the human-readable display name using proper casing.
     * Uses nameWithNamespace ("testG / OctoLab") stripped of spaces,
     * falling back to pathWithNamespace ("testg/octolab").
     */
    public String displayName() {
        if (nameWithNamespace != null && !nameWithNamespace.isEmpty()) {
            // GitLab returns "testG / OctoLab" — normalise to "testG/OctoLab"
            return nameWithNamespace.replace(" / ", "/").replace(" /", "/").replace("/ ", "/");
        }
        if (pathWithNamespace != null && !pathWithNamespace.isEmpty()) return pathWithNamespace;
        if (name != null && !name.isEmpty()) return name;
        return path;
    }
    public GitLabProject parent() { return forkedFromProject; }
    public boolean hasIssues() { return true; }
    public boolean hasWiki() { return true; }
    public String language() { return null; }

    public static class GitLabNamespace {
        @Json(name = "id") public long id;
        @Json(name = "name") public String name;
        @Json(name = "path") public String path;
        @Json(name = "kind") public String kind;
        @Json(name = "full_path") public String fullPath;
        @Json(name = "parent_id") public Long parentId;
        @Json(name = "avatar_url") public String avatarUrl;
        @Json(name = "web_url") public String webUrl;

        public GitLabUser toUser() {
            GitLabUser u = new GitLabUser();
            if ("group".equals(kind)) {
                // A group namespace's id is a group id, not a user id: passing it on made
                // UserActivity load /users/<group id> (404, or an unrelated user with the same
                // id). Use the full path instead, which UserActivity resolves to the group
                // screen (#172).
                u.username = fullPath != null ? fullPath : path;
                u.name = name;
                u.avatarUrl = avatarUrl;
                u.webUrl = webUrl;
                return u;
            }
            u.id = id;
            u.username = path;
            u.name = name;
            u.avatarUrl = avatarUrl;
            u.webUrl = webUrl;
            return u;
        }
    }

    /** The licence GitLab detected, when the project was asked for with it (#350, #271). */
    @Json(name = "license") public License license;

    public static class License {
        @Json(name = "name") public String name;
    }

    public static class GitLabProjectPermissions {
        @Json(name = "project_access") public GitLabAccess projectAccess;
        @Json(name = "group_access") public GitLabAccess groupAccess;

        public boolean canPush() {
            return accessLevel() >= 30; // Developer+
        }

        /** The user's role here, the higher of their project and group roles; 0 if none. */
        public int accessLevel() {
            return Math.max(projectAccess != null ? projectAccess.accessLevel : 0,
                    groupAccess != null ? groupAccess.accessLevel : 0);
        }
    }

    public static class GitLabAccess {
        @Json(name = "access_level") public int accessLevel;
    }

    public GitLabProject() {}

    protected GitLabProject(Parcel in) {
        id = in.readLong();
        name = in.readString();
        nameWithNamespace = in.readString();
        path = in.readString();
        pathWithNamespace = in.readString();
        description = in.readString();
        visibility = in.readString();
        starCount = in.readInt();
        forksCount = in.readInt();
        openIssuesCount = in.readInt();
        defaultBranch = in.readString();
        httpUrlToRepo = in.readString();
        webUrl = in.readString();
        createdAt = in.readString();
        updatedAt = in.readString();
        owner = in.readParcelable(GitLabUser.class.getClassLoader());
        archived = in.readByte() != 0;
        emptyRepo = in.readByte() != 0;
        readmeUrl = in.readString();
        avatarUrl = in.readString();
        sshUrl = in.readString();
        // The role and features travel with the project to its tabs (#304): without them the
        // About tab never knew the user's role
        int projectLevel = in.readInt();
        int groupLevel = in.readInt();
        if (projectLevel >= 0 || groupLevel >= 0) {
            permissions = new GitLabProjectPermissions();
            if (projectLevel >= 0) {
                permissions.projectAccess = new GitLabAccess();
                permissions.projectAccess.accessLevel = projectLevel;
            }
            if (groupLevel >= 0) {
                permissions.groupAccess = new GitLabAccess();
                permissions.groupAccess.accessLevel = groupLevel;
            }
        }
        repositoryAccessLevel = in.readString();
        mergeRequestsAccessLevel = in.readString();
        issuesAccessLevel = in.readString();
        wikiAccessLevel = in.readString();
        buildsAccessLevel = in.readString();
        int publicJobsValue = in.readInt();
        publicJobs = publicJobsValue < 0 ? null : publicJobsValue == 1;
        String licenseName = in.readString();
        if (licenseName != null) {
            license = new License();
            license.name = licenseName;
        }
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeLong(id);
        dest.writeString(name);
        dest.writeString(nameWithNamespace);
        dest.writeString(path);
        dest.writeString(pathWithNamespace);
        dest.writeString(description);
        dest.writeString(visibility);
        dest.writeInt(starCount);
        dest.writeInt(forksCount);
        dest.writeInt(openIssuesCount);
        dest.writeString(defaultBranch);
        dest.writeString(httpUrlToRepo);
        dest.writeString(webUrl);
        dest.writeString(createdAt);
        dest.writeString(updatedAt);
        dest.writeParcelable(owner, flags);
        dest.writeByte((byte) (archived ? 1 : 0));
        dest.writeByte((byte) (emptyRepo ? 1 : 0));
        dest.writeString(readmeUrl);
        dest.writeString(avatarUrl);
        dest.writeString(sshUrl);
        dest.writeInt(permissions != null && permissions.projectAccess != null
                ? permissions.projectAccess.accessLevel : -1);
        dest.writeInt(permissions != null && permissions.groupAccess != null
                ? permissions.groupAccess.accessLevel : -1);
        dest.writeString(repositoryAccessLevel);
        dest.writeString(mergeRequestsAccessLevel);
        dest.writeString(issuesAccessLevel);
        dest.writeString(wikiAccessLevel);
        dest.writeString(buildsAccessLevel);
        dest.writeInt(publicJobs == null ? -1 : publicJobs ? 1 : 0);
        dest.writeString(license != null ? license.name : null);
    }

    @Override
    public int describeContents() { return 0; }

    public static final Creator<GitLabProject> CREATOR = new Creator<GitLabProject>() {
        @Override
        public GitLabProject createFromParcel(Parcel in) { return new GitLabProject(in); }

        @Override
        public GitLabProject[] newArray(int size) { return new GitLabProject[size]; }
    };
}
