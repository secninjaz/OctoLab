package com.gl4a.gitlab.service;

import com.gl4a.gitlab.model.GitLabRelease;

import java.util.List;

import io.reactivex.Single;
import retrofit2.Response;
import retrofit2.http.GET;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface GitLabReleaseService {
    @GET("projects/{id}/releases")
    Single<Response<List<GitLabRelease>>> listReleases(
            @Path("id") long projectId,
            @Query("page") int page,
            @Query("per_page") int perPage
    );

    /**
     * One release; {@code includeHtmlDescription}: with GitLab's stored rendering of its notes
     * ({@code description_html}), so the markdown API isn't asked for it (#386).
     */
    @GET("projects/{id}/releases/{tagName}")
    Single<Response<GitLabRelease>> getRelease(
            @Path("id") long projectId,
            @Path("tagName") String tagName,
            @Query("include_html_description") boolean includeHtmlDescription
    );

    /**
     * A tag's signature (#398): 404 when it isn't signed. Read generically (TagSignatures):
     * documented for X.509 today.
     */
    @GET("projects/{id}/repository/tags/{tag}/signature")
    Single<Response<java.util.Map<String, Object>>> getTagSignature(
            @Path("id") long projectId,
            @Path("tag") String tag
    );
}
