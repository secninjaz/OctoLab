package com.gl4a.gitlab.service;

import io.reactivex.Single;
import okhttp3.ResponseBody;
import retrofit2.Response;
import retrofit2.http.GET;
import retrofit2.http.Path;
import retrofit2.http.Streaming;

/**
 * CI jobs (#171). The pipeline and job pages' details come from GraphQL (Pipelines); only a
 * job's log is REST, as GitLab has it nowhere else in full. Read-only.
 */
public interface GitLabJobService {

    /** A job's log, as plain text with GitLab's ANSI colours and section markers; streamed. */
    @Streaming
    @GET("projects/{id}/jobs/{job_id}/trace")
    Single<Response<ResponseBody>> getTrace(
            @Path("id") long projectId,
            @Path("job_id") long jobId
    );
}
