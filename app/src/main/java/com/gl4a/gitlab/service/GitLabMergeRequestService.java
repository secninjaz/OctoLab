package com.gl4a.gitlab.service;

import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabDiscussion;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabDiff;
import com.gl4a.gitlab.model.GitLabMergeRequest;

import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import retrofit2.Response;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface GitLabMergeRequestService {

    // state must be "opened", "closed", "locked", or "merged" — NOT "open"
    @GET("projects/{id}/merge_requests")
    Single<Response<List<GitLabMergeRequest>>> listMergeRequests(
            @Path("id") long projectId,
            @Query("state") String state,       // "opened" | "closed" | "merged" | "all"
            @Query("labels") String labels,
            @Query("milestone") String milestone,
            @Query("assignee_username") String assignee,
            @Query("assignee_id") String assigneeId,   // "None": no assignee
            @Query("page") int page,
            @Query("per_page") int perPage,
            @Query("order_by") String orderBy,
            @Query("sort") String sort,
            @Query("search") String search,
            @Query("with_labels_details") boolean withLabelsDetails
    );

    // state must be "opened", "closed", "locked", or "merged" — NOT "open"
    /**
     * Merge requests the user can see, filtered by any of the list API's parameters, read as
     * issues for the shared issue rows (#264).
     */
    @GET("merge_requests")
    Single<Response<List<com.gl4a.gitlab.model.GitLabIssue>>> listMergeRequestsAsIssues(
            @retrofit2.http.QueryMap Map<String, String> params,
            @Query("page") int page,
            @Query("per_page") int perPage
    );

    /** A project's merge requests by number, read as issues for the shared rows (#267). */
    @GET("projects/{id}/merge_requests")
    Single<Response<List<com.gl4a.gitlab.model.GitLabIssue>>> getMergeRequestsByIidsAsIssues(
            @Path("id") long projectId,
            @Query("iids[]") java.util.List<Integer> iids,
            @Query("with_labels_details") boolean withLabelsDetails,
            @Query("per_page") int perPage
    );

    @GET("merge_requests")
    Single<Response<List<GitLabMergeRequest>>> listMyMergeRequests(
            @Query("state") String state,       // "opened" | "closed" | "merged" | "all"
            @Query("scope") String scope,
            @Query("page") int page,
            @Query("per_page") int perPage,
            @Query("with_labels_details") boolean withLabelsDetails
    );

    @GET("projects/{id}/merge_requests/{iid}")
    Single<Response<GitLabMergeRequest>> getMergeRequest(
            @Path("id") long projectId,
            @Path("iid") int iid
    );

    /**
     * The MR for its page: with render_html, also GitLab's stored rendering of the description
     * (description_html), shown at once with no further request (#366). Not for the diff
     * screens, which don't show the description.
     */
    @GET("projects/{id}/merge_requests/{iid}")
    Single<Response<GitLabMergeRequest>> getMergeRequest(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Query("render_html") boolean renderHtml
    );

    @POST("projects/{id}/merge_requests")
    Single<Response<GitLabMergeRequest>> createMergeRequest(
            @Path("id") long projectId,
            @Body Map<String, Object> body
    );

    @PUT("projects/{id}/merge_requests/{iid}")
    Single<Response<GitLabMergeRequest>> editMergeRequest(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Body Map<String, Object> body
    );

    // Merge — PUT /projects/:id/merge_requests/:mr_iid/merge
    // Body may include: merge_commit_message, squash_commit_message,
    //                   should_remove_source_branch, squash, sha (required if prevent early merge)
    @PUT("projects/{id}/merge_requests/{iid}/merge")
    Single<Response<GitLabMergeRequest>> mergeMergeRequest(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Body Map<String, Object> body
    );

    @GET("projects/{id}/merge_requests/{iid}/commits")
    Single<Response<List<GitLabCommit>>> getCommits(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Query("page") int page,
            @Query("per_page") int perPage
    );

    // Diffs (paginated list of individual diffs)
    @GET("projects/{id}/merge_requests/{iid}/diffs")
    Single<Response<List<GitLabDiff>>> getDiffs(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Query("page") int page,
            @Query("per_page") int perPage
    );

    // Changes — returns the MR object with a "changes" array of diff objects
    // Use this to get all changed files with their diffs in a single call
    @GET("projects/{id}/merge_requests/{iid}/changes")
    Single<Response<GitLabMergeRequest>> getChanges(
            @Path("id") long projectId,
            @Path("iid") int iid
    );

    // Notes (comments)
    @GET("projects/{id}/merge_requests/{iid}/notes")
    Single<Response<List<GitLabComment>>> getComments(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Query("sort") String sort,
            @Query("page") int page,
            @Query("per_page") int perPage
    );


    @POST("projects/{id}/merge_requests/{iid}/notes")
    Single<Response<GitLabComment>> createComment(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Body Map<String, Object> body
    );

    @PUT("projects/{id}/merge_requests/{iid}/notes/{noteId}")
    Single<Response<GitLabComment>> editComment(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Path("noteId") long noteId,
            @Body Map<String, Object> body
    );

    @DELETE("projects/{id}/merge_requests/{iid}/notes/{noteId}")
    Single<Response<Void>> deleteComment(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Path("noteId") long noteId
    );

    /** All MR versions (pushes), newest first, to number them like GitLab web (#198). */
    @GET("projects/{id}/merge_requests/{iid}/versions")
    Single<Response<List<com.gl4a.gitlab.model.GitLabMergeRequestVersion>>> getVersions(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Query("page") int page,
            @Query("per_page") int perPage
    );

    // MR discussions: notes grouped into threads (#123)
    @GET("projects/{id}/merge_requests/{iid}/discussions")
    Single<Response<List<GitLabDiscussion>>> getDiscussions(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Query("page") int page,
            @Query("per_page") int perPage
    );

    @POST("projects/{id}/merge_requests/{iid}/discussions/{discussionId}/notes")
    Single<Response<GitLabComment>> addDiscussionNote(
            @Path("id") long projectId,
            @Path("iid") int iid,
            @Path("discussionId") String discussionId,
            @Body Map<String, Object> body
    );

    /** Stops notifications about the merge request (#289); 304 when not subscribed. */
    @POST("projects/{id}/merge_requests/{iid}/unsubscribe")
    Single<Response<Void>> unsubscribe(@Path("id") long projectId, @Path("iid") long iid);

    /** Notifications about the merge request again, e.g. undoing an unsubscribe (#289). */
    @POST("projects/{id}/merge_requests/{iid}/subscribe")
    Single<Response<Void>> subscribe(@Path("id") long projectId, @Path("iid") long iid);
}
