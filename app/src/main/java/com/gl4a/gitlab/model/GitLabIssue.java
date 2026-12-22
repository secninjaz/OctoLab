package com.gl4a.gitlab.model;

import android.os.Parcel;
import android.os.Parcelable;

import com.squareup.moshi.Json;

import java.util.Collections;
import java.util.List;

public class GitLabIssue implements Parcelable {
    @Json(name = "id") public long id;
    @Json(name = "iid") public int iid;
    @Json(name = "project_id") public long projectId;
    @Json(name = "title") public String title;
    @Json(name = "description") public String description;
    @Json(name = "state") public String state;
    @Json(name = "author") public GitLabUser author;
    @Json(name = "assignees") public List<GitLabUser> assignees;
    @Json(name = "assignee") public GitLabUser assignee;
    @Json(name = "labels") public List<GitLabLabel> labelNames;
    @Json(name = "milestone") public GitLabMilestone milestone;
    @Json(name = "created_at") public String createdAt;
    @Json(name = "updated_at") public String updatedAt;
    @Json(name = "closed_at") public String closedAt;
    @Json(name = "closed_by") public GitLabUser closedBy;
    @Json(name = "web_url") public String webUrl;
    @Json(name = "user_notes_count") public int commentsCount;
    @Json(name = "upvotes") public int upvotes;
    @Json(name = "downvotes") public int downvotes;
    @Json(name = "due_date") public String dueDate;
    @Json(name = "weight") public Integer weight;
    @Json(name = "time_stats") public TimeStats timeStats;
    @Json(name = "confidential") public boolean confidential;
    @Json(name = "references") public GitLabReferences references;
    // GitLab's own type of a to-do's target, e.g. "ISSUE", "TASK", "INCIDENT"; not parcelled
    @Json(name = "type") public String type;
    // Set only on epics (#312): the group they belong to, and their work item's ID, which
    // GitLab files their comments under
    @Json(name = "group_id") public long groupId;
    @Json(name = "work_item_id") public long workItemId;
    @Json(name = "start_date") public String startDate;
    /**
     * A merge request's head pipeline's status in a project's merge request list (#351), from
     * the list's GraphQL query; null elsewhere. Only in memory: not in GitLab's JSON (transient,
     * which Moshi skips) nor in the parcel.
     */
    public transient com.gl4a.utils.CiStatus.Status pipelineStatus;
    /**
     * In a merge request list that spans projects (#372, MergeRequestListPipelines): its row
     * was asked about, and the answer hasn't come yet, so the row keeps the status icon's place.
     * Both only in memory, as {@link #pipelineStatus}; false in every other list.
     */
    public transient boolean pipelineAsked;
    public transient boolean pipelinePending;
    /**
     * In a merge request list that spans projects (#372): the status icon's place stays kept,
     * also when the answer has no pipeline, was refused or failed, or the server isn't asked,
     * and the title never wraps again. Only in memory; false in every
     * other list, where a row without a status has no icon's place, as before.
     */
    public transient boolean pipelinePlaceKept;

    // GitHub SDK compatible methods
    public long id() { return id; }
    public int number() { return iid; }
    public String title() { return title; }
    public String body() { return description; }
    public String state() { return state; }
    public GitLabUser user() { return author; }
    public GitLabUser assignee() { return assignee; }
    public List<GitLabUser> assignees() { return assignees; }
    public GitLabMilestone milestone() { return milestone; }
    public String htmlUrl() { return webUrl; }
    /** GitHub SDK compatibility alias for htmlUrl(). */
    public String url() { return webUrl; }
    public String createdAt() { return createdAt; }
    public String updatedAt() { return updatedAt; }
    public String closedAt() { return closedAt; }
    public GitLabUser closedBy() { return closedBy; }
    public int comments() { return commentsCount; }
    public boolean isPullRequest() { return false; }
    // GitLab has no "locked" concept equivalent to GitHub; return false unconditionally.
    // "confidential" is a separate field meaning private-to-members, not comment-locked.
    public boolean locked() { return false; }
    public Object pullRequest() { return null; }
    /** Returns the issue description rendered as HTML for display in the app. */
    public String bodyHtml() { return com.gl4a.utils.HtmlUtils.markdownToHtml(description); }
    public GitLabReactions reactions() { return null; }

    /** An epic, from a group's epic list or page, rather than a project's issue (#312). */
    public boolean isEpic() {
        return groupId > 0 || (webUrl != null && webUrl.contains("/-/epics/"));
    }

    /** A merge request read as an issue for the shared rows (its web URL says so). */
    public boolean isMergeRequest() {
        return !isEpic() && webUrl != null && webUrl.contains("/-/merge_requests/");
    }

    /** "&" for epics, "!" for merge requests, "#" for issues, as GitLab writes them. */
    public String referencePrefix() {
        return com.gl4a.utils.TargetTypes.referencePrefix(isEpic()
                ? com.gl4a.utils.TargetTypes.EPIC
                : isMergeRequest()
                        ? com.gl4a.utils.TargetTypes.MERGE_REQUEST
                        : com.gl4a.utils.TargetTypes.ISSUE);
    }

    /** An epic's group path from its web URL (/groups/a/b/-/epics/3 → a/b), else null. */
    @androidx.annotation.Nullable
    public String groupPath() {
        if (webUrl == null) return null;
        java.util.List<String> segments = android.net.Uri.parse(webUrl).getPathSegments();
        int dash = segments.indexOf("-");
        if (dash < 2 || !"groups".equals(segments.get(0))) return null;
        return android.text.TextUtils.join("/", segments.subList(1, dash));
    }

    /** Returns labels with colour data (populated when fetched with with_labels_details=true). */
    public List<GitLabLabel> labels() {
        return labelNames != null ? labelNames : Collections.emptyList();
    }

    public GitLabIssue() {}

    protected GitLabIssue(Parcel in) {
        id = in.readLong();
        iid = in.readInt();
        projectId = in.readLong();
        title = in.readString();
        description = in.readString();
        state = in.readString();
        author = in.readParcelable(GitLabUser.class.getClassLoader());
        assignee = in.readParcelable(GitLabUser.class.getClassLoader());
        closedBy = in.readParcelable(GitLabUser.class.getClassLoader());
        assignees = in.createTypedArrayList(GitLabUser.CREATOR);
        labelNames = in.createTypedArrayList(GitLabLabel.CREATOR);
        createdAt = in.readString();
        updatedAt = in.readString();
        closedAt = in.readString();
        webUrl = in.readString();
        commentsCount = in.readInt();
        upvotes = in.readInt();
        downvotes = in.readInt();
        dueDate = in.readString();
        confidential = in.readByte() != 0;
        // Fix: milestone, weight, timeStats, references were missing from Parcel round-trip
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
        int hasWeight = in.readInt();
        if (hasWeight == 1) {
            weight = in.readInt();
        }
        // Time tracking, shown on the issue and MR page (#344); references are skipped, but
        // keep a flag to keep the stream in sync.
        timeStats = TimeStats.readFrom(in);
        in.readInt(); // references placeholder
        groupId = in.readLong();
        workItemId = in.readLong();
        startDate = in.readString();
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
        dest.writeParcelable(closedBy, flags);
        dest.writeTypedList(assignees);
        dest.writeTypedList(labelNames);
        dest.writeString(createdAt);
        dest.writeString(updatedAt);
        dest.writeString(closedAt);
        dest.writeString(webUrl);
        dest.writeInt(commentsCount);
        dest.writeInt(upvotes);
        dest.writeInt(downvotes);
        dest.writeString(dueDate);
        dest.writeByte((byte) (confidential ? 1 : 0));
        // Fix: include milestone so that fillData() can display milestone info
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
        // weight
        if (weight != null) {
            dest.writeInt(1);
            dest.writeInt(weight);
        } else {
            dest.writeInt(0);
        }
        TimeStats.writeTo(dest, timeStats);
        // references: placeholder flag (not yet Parcelable)
        dest.writeInt(0);
        dest.writeLong(groupId);
        dest.writeLong(workItemId);
        dest.writeString(startDate);
    }

    @Override
    public int describeContents() { return 0; }

    public static final Creator<GitLabIssue> CREATOR = new Creator<GitLabIssue>() {
        @Override
        public GitLabIssue createFromParcel(Parcel in) { return new GitLabIssue(in); }

        @Override
        public GitLabIssue[] newArray(int size) { return new GitLabIssue[size]; }
    };

    public static class GitLabReferences {
        @Json(name = "short") public String shortRef;
        @Json(name = "relative") public String relative;
        @Json(name = "full") public String full;
    }

    /** GitLab time-tracking summary returned inside an issue object. */
    public static class TimeStats {
        @Json(name = "time_estimate") public int timeEstimate;
        @Json(name = "total_time_spent") public int totalTimeSpent;
        @Json(name = "human_time_estimate") public String humanTimeEstimate;
        @Json(name = "human_total_time_spent") public String humanTotalTimeSpent;

        /** Writes a flag, then the fields if there are any (#344). */
        public static void writeTo(Parcel dest, @androidx.annotation.Nullable TimeStats stats) {
            if (stats == null) {
                dest.writeInt(0);
                return;
            }
            dest.writeInt(1);
            dest.writeInt(stats.timeEstimate);
            dest.writeInt(stats.totalTimeSpent);
            dest.writeString(stats.humanTimeEstimate);
            dest.writeString(stats.humanTotalTimeSpent);
        }

        @androidx.annotation.Nullable
        public static TimeStats readFrom(Parcel in) {
            if (in.readInt() != 1) return null;
            TimeStats stats = new TimeStats();
            stats.timeEstimate = in.readInt();
            stats.totalTimeSpent = in.readInt();
            stats.humanTimeEstimate = in.readString();
            stats.humanTotalTimeSpent = in.readString();
            return stats;
        }
    }
}
