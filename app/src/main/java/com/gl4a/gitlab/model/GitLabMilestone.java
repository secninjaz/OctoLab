package com.gl4a.gitlab.model;

import android.os.Parcel;
import android.os.Parcelable;
import com.squareup.moshi.Json;

/**
 * A project or group milestone, as GitLab's REST API gives it. The REST answer has no issue or
 * merge request counts (#157): those are filled in from GitLab's GraphQL milestone statistics
 * by {@link com.gl4a.utils.Milestones#loadCounts}, and stay null until then.
 */
public class GitLabMilestone implements Parcelable {
    @Json(name = "id") public long id;
    @Json(name = "iid") public int iid;
    @Json(name = "project_id") public long projectId;
    @Json(name = "group_id") public long groupId;
    @Json(name = "title") public String title;
    @Json(name = "description") public String description;
    @Json(name = "state") public String state;
    @Json(name = "due_date") public String dueDate;
    @Json(name = "start_date") public String startDate;
    @Json(name = "created_at") public String createdAt;
    @Json(name = "updated_at") public String updatedAt;
    @Json(name = "expired") public boolean expired;
    @Json(name = "web_url") public String webUrl;
    /** Its work items' counts, in a release's milestones (#386); null elsewhere. */
    @Json(name = "issue_stats") public IssueStats issueStats;

    public static class IssueStats {
        @Json(name = "total") public int total;
        @Json(name = "closed") public int closed;
    }

    // From GitLab's GraphQL (Milestones.loadCounts); null until known (#157)
    public transient Integer totalIssuesCount;
    public transient Integer closedIssuesCount;
    public transient Integer mergeRequestsCount;
    /** The project's or group's full name, e.g. "testG / OctoLab"; null until known. */
    public transient String containerName;

    public long id() { return id; }
    public int number() { return iid; }
    public String title() { return title; }
    public String description() { return description; }
    public String state() { return state; }

    public boolean isClosed() {
        return "closed".equals(state);
    }

    public static Builder builder() { return new Builder(); }

    public static class Builder {
        private final GitLabMilestone milestone = new GitLabMilestone();

        public Builder state(String s) { milestone.state = s; return this; }
        public Builder title(String t) { milestone.title = t; return this; }
        public Builder description(String d) { milestone.description = d; return this; }
        public GitLabMilestone build() { return milestone; }
    }

    public GitLabMilestone() {}

    protected GitLabMilestone(Parcel in) {
        id = in.readLong();
        iid = in.readInt();
        title = in.readString();
        description = in.readString();
        state = in.readString();
        dueDate = in.readString();
        startDate = in.readString();
        projectId = in.readLong();
        groupId = in.readLong();
        expired = in.readByte() != 0;
        webUrl = in.readString();
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeLong(id);
        dest.writeInt(iid);
        dest.writeString(title);
        dest.writeString(description);
        dest.writeString(state);
        dest.writeString(dueDate);
        dest.writeString(startDate);
        dest.writeLong(projectId);
        dest.writeLong(groupId);
        dest.writeByte((byte) (expired ? 1 : 0));
        dest.writeString(webUrl);
    }

    @Override
    public int describeContents() { return 0; }

    public static final Creator<GitLabMilestone> CREATOR = new Creator<GitLabMilestone>() {
        @Override
        public GitLabMilestone createFromParcel(Parcel in) { return new GitLabMilestone(in); }

        @Override
        public GitLabMilestone[] newArray(int size) { return new GitLabMilestone[size]; }
    };
}
