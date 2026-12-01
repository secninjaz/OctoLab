package com.gl4a.gitlab.service;

import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabMilestone;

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
import retrofit2.http.QueryMap;

/**
 * Project and group milestones alike (#157, #327). {@code scope} is "projects/{encoded path}"
 * or "groups/{encoded path}", as {@link com.gl4a.utils.Milestones#restScope} gives it: GitLab
 * takes the same parameters for both.
 */
public interface GitLabMilestoneService {
    /**
     * A page of milestones. {@code state} active, closed or null for all; {@code search} in the
     * title (GitLab's search_title, as its Milestones page); {@code sort} GitLab's
     * (due_date_asc …); {@code iids} to find milestones by number, e.g. from a link.
     */
    @GET("{scope}/milestones")
    Single<Response<List<GitLabMilestone>>> list(
            @Path(value = "scope", encoded = true) String scope,
            @Query("state") String state,
            @Query("search_title") String search,
            @Query("sort") String sort,
            @Query("include_descendants") Boolean includeDescendants,
            @Query("iids[]") Integer iid,
            @Query("page") int page,
            @Query("per_page") int perPage);

    /** Body keys: title, description, start_date, due_date ("yyyy-MM-dd"). */
    @POST("{scope}/milestones")
    Single<Response<GitLabMilestone>> create(
            @Path(value = "scope", encoded = true) String scope,
            @Body Map<String, Object> body);

    /**
     * Body keys as {@link #create}, a date "" to clear it, and state_event "close" or
     * "activate" (never the state itself, #360).
     */
    @PUT("{scope}/milestones/{id}")
    Single<Response<GitLabMilestone>> edit(
            @Path(value = "scope", encoded = true) String scope,
            @Path("id") long milestoneId,
            @Body Map<String, Object> body);

    @DELETE("{scope}/milestones/{id}")
    Single<Response<Void>> delete(
            @Path(value = "scope", encoded = true) String scope,
            @Path("id") long milestoneId);

    /** A project milestone becomes its group's (GitLab merges same-titled ones). */
    @POST("{scope}/milestones/{id}/promote")
    Single<Response<Void>> promote(
            @Path(value = "scope", encoded = true) String scope,
            @Path("id") long milestoneId);
}
