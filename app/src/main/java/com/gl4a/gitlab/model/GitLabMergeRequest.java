package com.gl4a.gitlab.model;

import android.os.Parcel;
import android.os.Parcelable;

import com.squareup.moshi.Json;
import java.util.ArrayList;
import java.util.List;

public class GitLabMergeRequest implements Parcelable {
    @Json(name = "id") public long id;
    @Json(name = "iid") public int iid;
    @Json(name = "project_id") public long projectId;
    @Json(name = "title") public String title;
    @Json(name = "description") public String description;
    @Json(name = "state") public String state;
    @Json(name = "author") public GitLabUser author;
    @Json(name = "assignees") public List<GitLabUser> assignees;
    @Json(name = "assignee") public GitLabUser assignee;
    @Json(name = "reviewers") public List<GitLabUser> reviewers;
    @Json(name = "labels") public List<GitLabLabel> labelNames;
    @Json(name = "milestone") public GitLabMilestone milestone;
    @Json(name = "source_branch") public String sourceBranch;
    @Json(name = "target_branch") public String targetBranch;
    @Json(name = "source_project_id") public long sourceProjectId;
    @Json(name = "target_project_id") public long targetProjectId;
    @Json(name = "created_at") public String createdAt;
    @Json(name = "updated_at") public String updatedAt;
    @Json(name = "merged_at") public String mergedAt;
    @Json(name = "closed_at") public String closedAt;
    @Json(name = "merged_by") public GitLabUser mergedBy;
    @Json(name = "closed_by") public GitLabUser closedBy;
    @Json(name = "web_url") public String webUrl;
    @Json(name = "user_notes_count") public int commentsCount;
    @Json(name = "upvotes") public int upvotes;
    @Json(name = "downvotes") public int downvotes;
    @Json(name = "sha") public String sha;
    @Json(name = "merge_commit_sha") public String mergeCommitSha;
    @Json(name = "diff_refs") public DiffRefs diffRefs;
    @Json(name = "changes_count") public String changesCount;
    @Json(name = "rebase_in_progress") public boolean rebaseInProgress;
    @Json(name = "draft") public boolean draft;
    @Json(name = "work_in_progress") public boolean workInProgress;
    @Json(name = "has_conflicts") public boolean hasConflicts;
    @Json(name = "blocking_discussions_resolved") public boolean blockingDiscussionsResolved;
    @Json(name = "force_remove_source_branch") public boolean forceRemoveSourceBranch;
    @Json(name = "references") public GitLabIssue.GitLabReferences references;
    @Json(name = "head") public GitLabMRBranch head;
    @Json(name = "base") public GitLabMRBranch base;
    /** Whether the user gets GitLab's notifications about it (#290); single MR answers only. */
    @Json(name = "subscribed") public Boolean subscribed;
    /** Time spent and estimated, for the MR page's header (#344). */
    @Json(name = "time_stats") public GitLabIssue.TimeStats timeStats;
    /**
     * GitLab's stored rendering of the description (#366). Only the MR page's request asks for
     * it (render_html, SingleFactory.getMergeRequest); null elsewhere. Not kept in the parcel:
     * it's large, and after the app is restored the page asks for it over GraphQL instead.
     */
    @Json(name = "description_html") public String descriptionHtml;
    /**
     * The merge request's head pipeline, for the page's pipeline box (#351): only in the
     * single merge request's answer, and only where the user may see pipelines; null otherwise.
     * Kept in the parcel, so the box is there again after the app is restored.
     */
    @Json(name = "head_pipeline") public HeadPipeline headPipeline;

    // GitHub SDK compatible methods (PullRequest)
    public long id() { return id; }
    public int number() { return iid; }
    public String title() { return title; }
    public String body() { return description; }
    /** Returns MR description rendered as HTML. */
    public String bodyHtml() { return com.gl4a.utils.HtmlUtils.markdownToHtml(description); }
    public String state() { return state; }
    public GitLabUser user() { return author; }
    public GitLabUser assignee() { return assignee; }
    public List<GitLabUser> assignees() { return assignees; }
    /**
     * The first of its assignees, as GitLab's assignees list has them; the single
     * {@code assignee} (REST v4 only, gone in v5) only when there's no list (#377).
     */
    public GitLabUser firstAssignee() {
        return assignees != null && !assignees.isEmpty() ? assignees.get(0) : assignee;
    }
    public GitLabMilestone milestone() { return milestone; }
    public String htmlUrl() { return webUrl; }
    public String createdAt() { return createdAt; }
    public String updatedAt() { return updatedAt; }
    public String mergedAt() { return mergedAt; }
    public boolean isMerged() { return "merged".equals(state); }
    public boolean isDraft() { return draft || workInProgress; }
    public int comments() { return commentsCount; }
    public String mergeSha() { return mergeCommitSha; }

    public GitLabMRBranch head() {
        if (head != null) return head;
        GitLabMRBranch h = new GitLabMRBranch();
        h.ref = sourceBranch;
        h.sha = sha;
        return h;
    }

    public GitLabMRBranch base() {
        if (base != null) return base;
        GitLabMRBranch b = new GitLabMRBranch();
        b.ref = targetBranch;
        return b;
    }

    public GitLabMergeRequest() {}

    protected GitLabMergeRequest(Parcel in) {
        id = in.readLong();
        iid = in.readInt();
        projectId = in.readLong();
        title = in.readString();
        description = in.readString();
        state = in.readString();
        author = in.readParcelable(GitLabUser.class.getClassLoader());
        assignee = in.readParcelable(GitLabUser.class.getClassLoader());
        mergedBy = in.readParcelable(GitLabUser.class.getClassLoader());
        closedBy = in.readParcelable(GitLabUser.class.getClassLoader());
        labelNames = in.createTypedArrayList(GitLabLabel.CREATOR);
        sourceBranch = in.readString();
        targetBranch = in.readString();
        sha = in.readString();
        mergeCommitSha = in.readString();
        createdAt = in.readString();
        updatedAt = in.readString();
        mergedAt = in.readString();
        closedAt = in.readString();
        changesCount = in.readString();
        draft = in.readByte() != 0;
        workInProgress = in.readByte() != 0;
        commentsCount = in.readInt();
        upvotes = in.readInt();
        downvotes = in.readInt();
        webUrl = in.readString();
        // Fix: previously omitted fields that affect header display and merge menu visibility
        assignees = in.createTypedArrayList(GitLabUser.CREATOR);
        reviewers = in.createTypedArrayList(GitLabUser.CREATOR);
        sourceProjectId = in.readLong();
        targetProjectId = in.readLong();
        rebaseInProgress = in.readByte() != 0;
        hasConflicts = in.readByte() != 0;
        blockingDiscussionsResolved = in.readByte() != 0;
        forceRemoveSourceBranch = in.readByte() != 0;
        // milestone
        int hasMilestone = in.readInt();
        if (hasMilestone == 1) {
            milestone = new GitLabMilestone();
            milestone.id = in.readLong();
            milestone.iid = in.readInt();
            milestone.title = in.readString();
            milestone.state = in.readString();
            // Where it lives, so the Milestone row opens it (#370)
            milestone.projectId = in.readLong();
            milestone.groupId = in.readLong();
            milestone.webUrl = in.readString();
        }
        // diffRefs
        int hasDiffRefs = in.readInt();
        if (hasDiffRefs == 1) {
            diffRefs = new DiffRefs();
            diffRefs.baseSha = in.readString();
            diffRefs.headSha = in.readString();
            diffRefs.startSha = in.readString();
        }
        subscribed = (Boolean) in.readValue(Boolean.class.getClassLoader());
        timeStats = GitLabIssue.TimeStats.readFrom(in);
        headPipeline = HeadPipeline.readFrom(in);
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeLong(id);
        dest.writeInt(iid);
        dest.writeLong(projectId);
        dest.writeString(title);
        dest.writeString(description);
        dest.writeString(state);
        dest.writeParcelable(author, flags);
        dest.writeParcelable(assignee, flags);
        dest.writeParcelable(mergedBy, flags);
        dest.writeParcelable(closedBy, flags);
        dest.writeTypedList(labelNames);
        dest.writeString(sourceBranch);
        dest.writeString(targetBranch);
        dest.writeString(sha);
        dest.writeString(mergeCommitSha);
        dest.writeString(createdAt);
        dest.writeString(updatedAt);
        dest.writeString(mergedAt);
        dest.writeString(closedAt);
        dest.writeString(changesCount);
        dest.writeByte((byte) (draft ? 1 : 0));
        dest.writeByte((byte) (workInProgress ? 1 : 0));
        dest.writeInt(commentsCount);
        dest.writeInt(upvotes);
        dest.writeInt(downvotes);
        dest.writeString(webUrl);
        // Fix: include all previously omitted fields
        dest.writeTypedList(assignees);
        dest.writeTypedList(reviewers);
        dest.writeLong(sourceProjectId);
        dest.writeLong(targetProjectId);
        dest.writeByte((byte) (rebaseInProgress ? 1 : 0));
        dest.writeByte((byte) (hasConflicts ? 1 : 0));
        dest.writeByte((byte) (blockingDiscussionsResolved ? 1 : 0));
        dest.writeByte((byte) (forceRemoveSourceBranch ? 1 : 0));
        // milestone
        if (milestone != null) {
            dest.writeInt(1);
            dest.writeLong(milestone.id);
            dest.writeInt(milestone.iid);
            dest.writeString(milestone.title());
            dest.writeString(milestone.state());
            dest.writeLong(milestone.projectId);
            dest.writeLong(milestone.groupId);
            dest.writeString(milestone.webUrl);
        } else {
            dest.writeInt(0);
        }
        // diffRefs
        if (diffRefs != null) {
            dest.writeInt(1);
            dest.writeString(diffRefs.baseSha);
            dest.writeString(diffRefs.headSha);
            dest.writeString(diffRefs.startSha);
        } else {
            dest.writeInt(0);
        }
        dest.writeValue(subscribed);
        GitLabIssue.TimeStats.writeTo(dest, timeStats);
        HeadPipeline.writeTo(dest, headPipeline);
    }

    @Override
    public int describeContents() { return 0; }

    public static final Creator<GitLabMergeRequest> CREATOR = new Creator<GitLabMergeRequest>() {
        @Override
        public GitLabMergeRequest createFromParcel(Parcel in) { return new GitLabMergeRequest(in); }

        @Override
        public GitLabMergeRequest[] newArray(int size) { return new GitLabMergeRequest[size]; }
    };

    public static class DiffRefs {
        @Json(name = "base_sha") public String baseSha;
        @Json(name = "head_sha") public String headSha;
        @Json(name = "start_sha") public String startSha;
    }

    /**
     * GitLab's head_pipeline (#351): what the pipeline box's header shows. Its path and
     * web_url are GitLab's, so a pipeline in a fork opens where it is.
     */
    public static class HeadPipeline {
        @Json(name = "id") public long id;
        @Json(name = "iid") public long iid;
        @Json(name = "sha") public String sha;
        @Json(name = "ref") public String ref;
        @Json(name = "status") public String status;
        @Json(name = "source") public String source;
        @Json(name = "created_at") public String createdAt;
        @Json(name = "finished_at") public String finishedAt;
        @Json(name = "web_url") public String webUrl;
        @Json(name = "coverage") public String coverage;
        @Json(name = "detailed_status") public DetailedStatus detailedStatus;

        /** GitLab's path for the pipeline ("/group/project/-/pipelines/12"). */
        public String path() {
            if (detailedStatus != null && detailedStatus.detailsPath != null) {
                return detailedStatus.detailsPath;
            }
            return webUrl;
        }

        /** Writes a flag, then the fields if there is a pipeline. */
        public static void writeTo(Parcel dest, @androidx.annotation.Nullable HeadPipeline p) {
            if (p == null) {
                dest.writeInt(0);
                return;
            }
            dest.writeInt(1);
            dest.writeLong(p.id);
            dest.writeLong(p.iid);
            dest.writeString(p.sha);
            dest.writeString(p.ref);
            dest.writeString(p.status);
            dest.writeString(p.source);
            dest.writeString(p.createdAt);
            dest.writeString(p.finishedAt);
            dest.writeString(p.webUrl);
            dest.writeString(p.coverage);
            DetailedStatus s = p.detailedStatus;
            dest.writeInt(s != null ? 1 : 0);
            if (s != null) {
                dest.writeString(s.icon);
                dest.writeString(s.text);
                dest.writeString(s.label);
                dest.writeString(s.group);
                dest.writeString(s.detailsPath);
            }
        }

        @androidx.annotation.Nullable
        public static HeadPipeline readFrom(Parcel in) {
            if (in.readInt() != 1) return null;
            HeadPipeline p = new HeadPipeline();
            p.id = in.readLong();
            p.iid = in.readLong();
            p.sha = in.readString();
            p.ref = in.readString();
            p.status = in.readString();
            p.source = in.readString();
            p.createdAt = in.readString();
            p.finishedAt = in.readString();
            p.webUrl = in.readString();
            p.coverage = in.readString();
            if (in.readInt() == 1) {
                DetailedStatus s = new DetailedStatus();
                s.icon = in.readString();
                s.text = in.readString();
                s.label = in.readString();
                s.group = in.readString();
                s.detailsPath = in.readString();
                p.detailedStatus = s;
            }
            return p;
        }
    }

    /** GitLab's detailed_status, as REST gives it. */
    public static class DetailedStatus {
        @Json(name = "icon") public String icon;
        @Json(name = "text") public String text;
        @Json(name = "label") public String label;
        @Json(name = "group") public String group;
        @Json(name = "details_path") public String detailsPath;
    }

    public static class GitLabMRBranch {
        @Json(name = "ref") public String ref;
        @Json(name = "sha") public String sha;
        @Json(name = "repo") public GitLabProject repo;
        @Json(name = "user") public GitLabUser user;

        public String ref() { return ref; }
        public String sha() { return sha; }
        public GitLabProject repo() { return repo; }
        public GitLabUser user() { return user; }
        public String label() { return ref; }
    }
}
