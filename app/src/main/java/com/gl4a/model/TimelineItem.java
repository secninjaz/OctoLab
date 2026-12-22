package com.gl4a.model;
import com.gl4a.github.model.IssueEvent;
import com.gl4a.gitlab.model.GitLabReactions;
import com.gl4a.gitlab.model.GitLabReview;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabDiff;
import com.gl4a.gitlab.model.GitLabUser;

import android.content.Context;
import android.content.Intent;

import com.gl4a.activities.PullRequestDiffViewerActivity;
import com.gl4a.utils.IntentUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public abstract class TimelineItem {
    public static final Comparator<TimelineItem> COMPARATOR = (lhs, rhs) -> {
        if (lhs.getCreatedAt() == null) {
            return 1;
        }
        if (rhs.getCreatedAt() == null) {
            return -1;
        }
        return lhs.getCreatedAt().compareTo(rhs.getCreatedAt());
    };

    public static class TimelineComment extends TimelineItem {
        private static final Pattern PULL_REQUEST_PATTERN =
                Pattern.compile(".*/([^/]+)/([^/]+)/-/merge_requests/(\\d+)");

        @NonNull
        private GitLabComment comment;

        @Nullable
        public final GitLabDiff file;

        private Diff diff;

        public TimelineComment(@NonNull GitLabComment comment) {
            this.comment = comment;
            this.file = null;
        }

        public TimelineComment(@NonNull GitLabComment comment, @Nullable GitLabDiff file) {
            this.comment = comment;
            this.file = file;
        }

        public GitLabComment comment() {
            return comment;
        }

        public GitLabComment getReviewComment() {
            return comment instanceof GitLabComment ? (GitLabComment) comment : null;
        }

        public void setReactions(GitLabReactions reactions) {
            comment = comment.withReactions(reactions);
        }

        public boolean hasFilePatch() {
            return file != null && file.patch() != null;
        }

        @Nullable
        @Override
        public GitLabUser getUser() {
            return comment.user();
        }

        public Diff getParentDiff() {
            return diff;
        }

        @Override
        public Date getCreatedAt() {
            return comment.createdAtDate();
        }

        @Nullable
        public Intent makeDiffIntent(Context context) {
            return makeDiffIntent(context, -1, false);
        }

        @Nullable
        public Intent makeDiffIntent(Context context, int line, boolean isRightNumber) {
            GitLabComment reviewComment = getReviewComment();
            if (file == null || reviewComment == null) {
                return null;
            }

            Matcher matcher = PULL_REQUEST_PATTERN.matcher(reviewComment.pullRequestUrl());
            if (matcher.matches()) {
                String repoOwner = matcher.group(1);
                String repoName = matcher.group(2);
                int pullRequestNumber = Integer.parseInt(matcher.group(3));

                IntentUtils.InitialCommentMarker initialComment = line == -1
                        ? new IntentUtils.InitialCommentMarker(reviewComment.id()) : null;

                return PullRequestDiffViewerActivity.makeIntent(context, repoOwner, repoName,
                        pullRequestNumber, reviewComment.commitId(), reviewComment.path(),
                        file.patch(), null, -1, line, line, isRightNumber, initialComment);
            }

            return null;
        }
    }

    public static class TimelineEvent extends TimelineItem {
        @NonNull
        public final IssueEvent event;

        public TimelineEvent(@NonNull IssueEvent event) {
            this.event = event;
        }

        @Nullable
        @Override
        public GitLabUser getUser() {
            if (event.assigner() != null) {
                return event.assigner();
            }
            return event.actor();
        }

        @Override
        public Date getCreatedAt() {
            return event.createdAt();
        }
    }

    public static class TimelineReview extends TimelineItem {
        @NonNull
        private final GitLabReview review;

        @NonNull
        private final Map<String, Diff> diffHunksBySpecialId = new HashMap<>();

        public TimelineReview(@NonNull GitLabReview review) {
            this.review = review;
        }

        public GitLabReview review() {
            return review;
        }

        @Nullable
        @Override
        public GitLabUser getUser() {
            return review.user();
        }

        @Override
        public Date getCreatedAt() {
            return review.submittedAt();
        }

        public Collection<Diff> getDiffHunks() {
            return diffHunksBySpecialId.values();
        }
    }

    public static class Diff extends TimelineItem implements Comparable<Diff> {
        @NonNull
        public final List<TimelineComment> comments = new ArrayList<>();

        public Diff(TimelineComment timelineComment) {
            timelineComment.diff = this;
            comments.add(timelineComment);
        }

        @NonNull
        public TimelineComment getInitialTimelineComment() {
            TimelineComment timelineComment = comments.get(0);

            if (timelineComment == null) {
                throw new AssertionError("Missing required initial comment.");
            }

            return timelineComment;
        }

        @NonNull
        public GitLabComment getInitialComment() {
            TimelineComment comment = getInitialTimelineComment();

            if (comment.getReviewComment() == null) {
                throw new AssertionError("Missing required initial commit comment.");
            }

            return comment.getReviewComment();
        }

        @Nullable
        @Override
        public GitLabUser getUser() {
            return null;
        }

        @Override
        public Date getCreatedAt() {
            return getInitialComment().createdAtDate();
        }

        @Override
        public int compareTo(@NonNull Diff other) {
            GitLabComment comment = getInitialComment();
            GitLabComment otherComment = other.getInitialComment();

            // First sort by filename
            int byPath = comment.path().compareTo(otherComment.path());
            if (byPath != 0) {
                return byPath;
            }

            // Then by line numbers
            if (comment.originalPosition() < otherComment.originalPosition()) {
                return -1;
            }
            if (comment.originalPosition() > otherComment.originalPosition()) {
                return 1;
            }

            Date createdAt = getCreatedAt();
            Date otherCreatedAt = other.getCreatedAt();

            if (createdAt == null && otherCreatedAt == null) {
                return 0;
            }

            // Null created date means that the diff is for a pending review, place these after
            // other diffs.
            if (createdAt == null) {
                return 1;
            }
            if (otherCreatedAt == null) {
                return -1;
            }

            return createdAt.compareTo(otherCreatedAt);
        }
    }

    public static class Reply extends TimelineItem {
        @NonNull
        public final TimelineComment timelineComment;

        public Reply(@NonNull TimelineComment timelineComment) {
            this.timelineComment = timelineComment;
        }

        @Nullable
        @Override
        public GitLabUser getUser() {
            return null;
        }

        @Override
        public Date getCreatedAt() {
            return null;
        }
    }

    @Nullable
    public abstract GitLabUser getUser();

    @Nullable
    public abstract Date getCreatedAt();
}
