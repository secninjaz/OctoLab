package com.gl4a.utils;

import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.gl4a.ApiRequestException;
import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabJobService;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.Single;
import okhttp3.ResponseBody;
import retrofit2.Response;

/**
 * THE pipeline and job logic (#171), shared by the pipeline and job pages, links and bookmarks
 * (and next by the merge request box and lists, #351): what GitLab answers, in ONE GraphQL
 * query per page, the part older or Free servers may lack asked again without it, and where a
 * pipeline or job lives, always from GitLab's own paths (path, webPath), so pipelines in forks
 * and other projects open where they are. Read-only: nothing here runs, retries or cancels.
 */
public final class Pipelines {
    private Pipelines() {
    }

    // ---------------------------------------------------------------------------------------
    // Where a pipeline or job lives
    // ---------------------------------------------------------------------------------------

    /** GitLab's web address for a path it gives ("/group/project/-/pipelines/12"). */
    @Nullable
    public static String webUrl(@Nullable String path) {
        if (TextUtils.isEmpty(path)) return null;
        if (path.startsWith("http")) return path;
        return Gl4Application.get().getInstanceUrl() + path;
    }

    /** "/group/project/-/pipelines/12": the project's full path; null if it isn't one. */
    @Nullable
    public static String projectOf(@Nullable String path) {
        if (path == null) return null;
        String p = path.startsWith("http") ? Uri.parse(path).getPath() : path;
        if (p == null) return null;
        int dash = p.indexOf("/-/");
        if (dash <= 1) return null;
        return p.substring(1, dash);
    }

    /** The number at the end of GitLab's global ID ("gid://gitlab/Ci::Pipeline/12" → 12). */
    public static long idOf(@Nullable Object gid) {
        if (!(gid instanceof String)) return 0;
        String s = (String) gid;
        try {
            return Long.parseLong(s.substring(s.lastIndexOf('/') + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------------------------------
    // What a pipeline page shows
    // ---------------------------------------------------------------------------------------

    /** A job, as the pipeline page lists it. */
    public static final class Job {
        public long id;
        public String name;
        public String status;
        public boolean allowFailure;
        public long duration = -1;
        @Nullable public String finishedAt;
        @Nullable public String webPath;
        @Nullable public CiStatus.Status detailedStatus;
        /** The stage it's in. */
        public String stage;

        public boolean isFailed() {
            return "FAILED".equals(status);
        }
    }

    /** A job's name with its parallel jobs ("rspec 1/3" … "rspec 3/3"): GitLab's group. */
    public static final class Group {
        public String name;
        public int size;
        @Nullable public CiStatus.Status detailedStatus;
        public final List<Job> jobs = new ArrayList<>();
    }

    /** A stage with its groups, in GitLab's order. */
    public static final class Stage {
        public String name;
        @Nullable public CiStatus.Status detailedStatus;
        public final List<Group> groups = new ArrayList<>();
    }

    /** A downstream (child or multi-project) or upstream pipeline. */
    public static final class Linked {
        public long id;
        @Nullable public String iid;
        @Nullable public String path;
        @Nullable public String name;
        @Nullable public String projectName;
        @Nullable public String projectPath;
        @Nullable public String sourceJob;
        @Nullable public CiStatus.Status detailedStatus;
    }

    /** GitLab's test report summary: its totals. */
    public static final class TestSummary {
        public int count;
        public int success;
        public int failed;
        public int skipped;
        public int error;
        public double time;
    }

    /** Everything a pipeline's page shows, from one answer of GitLab's. */
    public static final class Pipeline {
        public long id;
        @Nullable public String iid;
        @Nullable public String name;
        @Nullable public String sha;
        @Nullable public String ref;
        public String status;
        public long duration = -1;
        public long queuedDuration = -1;
        @Nullable public String createdAt;
        @Nullable public String startedAt;
        @Nullable public String finishedAt;
        @Nullable public String path;
        @Nullable public String coverage;
        @Nullable public String source;
        @Nullable public CiStatus.Status detailedStatus;
        @Nullable public GitLabUser user;
        @Nullable public String commitSha;
        @Nullable public String commitShortId;
        @Nullable public String commitTitle;
        @Nullable public String commitWebPath;
        @Nullable public String mergeRequestIid;
        @Nullable public String mergeRequestTitle;
        @Nullable public String mergeRequestWebPath;
        /** GitLab's count of its jobs (jobs { count }). */
        public int jobCount;
        public final List<Stage> stages = new ArrayList<>();

        // GitLab's optional part, null or false where the server doesn't have it
        @Nullable public String type;
        public boolean latest;
        public boolean stuck;
        public boolean child;
        public boolean trigger;
        public boolean yamlErrors;
        @Nullable public String failureReason;
        @Nullable public String mergeRequestEventType;
        @Nullable public String configSource;
        @Nullable public TestSummary testSummary;
        public final List<Linked> downstream = new ArrayList<>();
        @Nullable public Linked upstream;

        /** Every job, in the stages' order. */
        public List<Job> jobs() {
            List<Job> jobs = new ArrayList<>();
            for (Stage stage : stages) {
                for (Group group : stage.groups) {
                    jobs.addAll(group.jobs);
                }
            }
            return jobs;
        }

        /** The failed jobs, as GitLab's Failed jobs tab. */
        public List<Job> failedJobs() {
            List<Job> failed = new ArrayList<>();
            for (Job job : jobs()) {
                if (job.isFailed()) failed.add(job);
            }
            return failed;
        }

        /** The project it's in, from GitLab's path for it. */
        @Nullable
        public String projectPath() {
            return projectOf(path);
        }

        /** Whether GitLab's finished statuses, as its header shows the duration only then. */
        public boolean isFinished() {
            return "FAILED".equals(status) || "SUCCESS".equals(status)
                    || "CANCELED".equals(status);
        }
    }

    /**
     * A pipeline in a line, for the merge request box and lists (#351): GitLab's status, where
     * it is, its stages' statuses and its failed jobs. Made from what a page loaded, or from
     * any GraphQL answer with these fields ({@link #from}).
     */
    public static final class Summary {
        public long id;
        @Nullable public String iid;
        @Nullable public String path;
        @Nullable public String ref;
        @Nullable public String commitShortId;
        @Nullable public CiStatus.Status detailedStatus;
        public final List<Stage> stages = new ArrayList<>();
        public final List<Job> failedJobs = new ArrayList<>();
        /** GitLab's count of its failed jobs; {@link #failedJobs} may be only the first. */
        public int failedCount;
        /** GitLab's MERGED_RESULT, DETACHED or MERGE_TRAIN; null for other pipelines. */
        @Nullable public String mergeRequestEventType;

        public static Summary of(Pipeline pipeline) {
            Summary s = new Summary();
            s.id = pipeline.id;
            s.iid = pipeline.iid;
            s.path = pipeline.path;
            s.ref = pipeline.ref;
            s.commitShortId = pipeline.commitShortId;
            s.detailedStatus = pipeline.detailedStatus;
            s.stages.addAll(pipeline.stages);
            s.failedJobs.addAll(pipeline.failedJobs());
            s.failedCount = s.failedJobs.size();
            s.mergeRequestEventType = pipeline.mergeRequestEventType;
            return s;
        }

        /**
         * From a GraphQL pipeline answer: id path ref detailedStatus, commit { shortId },
         * stages { nodes { name detailedStatus } } and failed jobs as {@code failed: jobs(…)
         * { nodes { … } }}, each where given.
         */
        public static Summary from(Map<String, Object> node) {
            Summary s = new Summary();
            s.id = idOf(node.get("id"));
            s.iid = string(node, "iid");
            s.path = string(node, "path");
            s.ref = string(node, "ref");
            s.commitShortId = string(child(node, "commit"), "shortId");
            s.detailedStatus = CiStatus.Status.from(node.get("detailedStatus"));
            for (Map<String, Object> stage : nodes(child(node, "stages"))) {
                s.stages.add(toStage(stage));
            }
            for (Map<String, Object> job : nodes(child(node, "failed"))) {
                s.failedJobs.add(toJob(job, string(child(job, "stage"), "name")));
            }
            Map<String, Object> failed = child(node, "failed");
            long count = longOf(failed != null ? failed.get("count") : null);
            s.failedCount = count >= 0 ? (int) count : s.failedJobs.size();
            s.mergeRequestEventType = string(node, "mergeRequestEventType");
            return s;
        }
    }

    // Asked as every server takes it (CiStatus.FIELDS, statusGraphQL, #377)
    private static final String STATUS = CiStatus.FIELDS;
    private static final String JOB_FIELDS =
            "id name status allowFailure duration finishedAt webPath " + STATUS;

    /**
     * The pipeline page's query (GitLab's complexity: 163 with the optional part and the
     * statuses' names (#377), measured on GitLab 19.6 and gitlab.com, whose limits are 200
     * without a token and 250 with). Its {@code %s} is {@link #PIPELINE_OPTIONAL} or nothing.
     */
    private static final String PIPELINE_QUERY =
            "query($path: ID!, $id: CiPipelineID!) { project(fullPath: $path) {"
            + " pipeline(id: $id) {"
            + " id iid sha ref status duration queuedDuration createdAt startedAt finishedAt path"
            + " coverage source " + STATUS
            + " user { id username name avatarUrl webUrl }"
            + " commit { sha shortId title webPath }"
            + " mergeRequest { iid title webPath }"
            + " jobs { count }"
            + " stages { nodes { name " + STATUS
            + " groups { nodes { name size " + STATUS
            + " jobs { nodes { " + JOB_FIELDS + " } } } } } }"
            + "%s } } }";

    /** Newer or EE fields: a server without one of them is asked again without all. */
    private static final String PIPELINE_OPTIONAL =
            " name type latest stuck child trigger yamlErrors failureReason mergeRequestEventType"
            + " configSource"
            + " testReportSummary { total { count success failed skipped error time } }"
            + " downstream { nodes { id iid path name project { name fullPath } " + STATUS
            + " sourceJob { name } } }"
            + " upstream { id iid path name project { name fullPath } " + STATUS + " }";

    /**
     * The job page's query (complexity 48 with the optional part, #377). The project's
     * ID is for the log (REST).
     */
    private static final String JOB_QUERY =
            "query($path: ID!, $id: JobID!) { project(fullPath: $path) { id"
            + " job(id: $id) {"
            + " id name status allowFailure duration queuedDuration createdAt startedAt finishedAt"
            + " erasedAt refName refPath shortSha tags coverage webPath commitPath manualJob"
            + " stage { name } " + STATUS
            + " runner { id description shortSha }"
            + " pipeline { id iid path commit { sha title } }"
            + "%s } } }";

    private static final String JOB_OPTIONAL = " source failureMessage";

    /** Servers known to lack something of an optional part, so it isn't asked for again. */
    private static final Set<String> sWithoutOptional =
            Collections.synchronizedSet(new HashSet<>());

    // ---------------------------------------------------------------------------------------
    // Merge requests' pipelines (#351)
    // ---------------------------------------------------------------------------------------

    /** As many failed jobs as the merge request's pipeline box lists; GitLab counts them all. */
    public static final int MERGE_REQUEST_FAILED_JOBS = 20;

    /**
     * The merge request page's pipeline box: its head pipeline's stages and failed jobs, in one
     * query (GitLab's complexity: 49 with the optional part (#377), on GitLab 19.6 and
     * gitlab.com, with or without a token; its limits 250 and 200).
     * The head pipeline may be in a fork: its path is GitLab's. Its {@code %s} is
     * {@link #MERGE_REQUEST_PIPELINE_OPTIONAL} or nothing.
     */
    private static final String MERGE_REQUEST_PIPELINE_QUERY =
            "query($path: ID!, $iid: String!) { project(fullPath: $path) {"
            + " mergeRequest(iid: $iid) { headPipeline {"
            + " id iid path"
            + " stages { nodes { name " + STATUS + " } }"
            + " failed: jobs(statuses: [FAILED], retried: false, first: "
            + MERGE_REQUEST_FAILED_JOBS + ") { count nodes {"
            + " id name allowFailure webPath stage { name } " + STATUS + " } }"
            + "%s } } } }";

    /** The pipeline's kind for the box's title ("Merge request pipeline"). */
    private static final String MERGE_REQUEST_PIPELINE_OPTIONAL = " mergeRequestEventType";

    /**
     * The merge request's head pipeline's stages and failed jobs, by the merge request's
     * project's full path and its number. No head pipeline (or none the user may see): an
     * empty Summary (id 0).
     */
    public static Single<Summary> loadMergeRequestPipeline(String projectPath, int iid) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        variables.put("iid", String.valueOf(iid));
        return query("mr-pipeline", MERGE_REQUEST_PIPELINE_QUERY,
                MERGE_REQUEST_PIPELINE_OPTIONAL, variables)
                .map(response -> {
                    Map<String, Object> node = child(child(child(child(response, "data"),
                            "project"), "mergeRequest"), "headPipeline");
                    return node != null ? Summary.from(node) : new Summary();
                });
    }

    /**
     * A page of a project's merge requests' pipeline statuses, for the list's rows: one query
     * per page, $first the page's size (GitLab's complexity: 33 for a page of 25, 82 for 100,
     * on GitLab 19.6 and gitlab.com, #377).
     */
    private static final String MERGE_REQUEST_LIST_QUERY =
            "query($path: ID!, $iids: [String!], $first: Int) { project(fullPath: $path) {"
            + " mergeRequests(iids: $iids, first: $first) { nodes {"
            + " iid headPipeline { path " + STATUS + " } } } } }";

    /**
     * The head pipelines' statuses of a project's merge requests, by their numbers: only those
     * with a pipeline the user may see are in the answer.
     */
    public static Single<Map<Integer, Summary>> loadMergeRequestStatuses(String projectPath,
            List<Integer> iids) {
        if (iids.isEmpty()) return Single.just(new HashMap<>());
        List<String> numbers = new ArrayList<>();
        for (Integer iid : iids) {
            String number = String.valueOf(iid);
            if (!numbers.contains(number)) numbers.add(number);
        }
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        variables.put("iids", numbers);
        // GitLab's limit on a page is 100
        variables.put("first", Math.min(100, numbers.size()));
        return statusGraphQL(MERGE_REQUEST_LIST_QUERY, variables)
                .map(response -> {
                    Map<Integer, Summary> statuses = new HashMap<>();
                    Map<String, Object> project = child(child(response, "data"), "project");
                    for (Map<String, Object> mr : nodes(child(project, "mergeRequests"))) {
                        Map<String, Object> pipeline = child(mr, "headPipeline");
                        String iid = string(mr, "iid");
                        if (pipeline == null || iid == null) continue;
                        try {
                            statuses.put(Integer.parseInt(iid), Summary.from(pipeline));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    return statuses;
                });
    }

    /**
     * A pipeline's page, by the project's full path and the pipeline's ID (as in its address:
     * /-/pipelines/12). Not there for the user (GitLab answers nothing): NotFoundException,
     * so the page says it can't be shown (ProjectAccess.isRefused), never "no pipeline".
     */
    public static Single<Pipeline> loadPipeline(String projectPath, long id) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        variables.put("id", "gid://gitlab/Ci::Pipeline/" + id);
        return query("pipeline", PIPELINE_QUERY, PIPELINE_OPTIONAL, variables)
                .map(response -> {
                    Map<String, Object> node = child(child(child(response, "data"), "project"),
                            "pipeline");
                    if (node == null) {
                        throw new PathResolver.NotFoundException(
                                projectPath + "/-/pipelines/" + id);
                    }
                    return toPipeline(node);
                });
    }

    /**
     * The query with its optional part; when GitLab says a field of it doesn't exist (an older
     * or Free server), once more without it, remembered for the server.
     */
    private static Single<Map<String, Object>> query(String what, String query, String optional,
            Map<String, Object> variables) {
        String key = ServiceFactory.currentServer() + "|" + what;
        if (sWithoutOptional.contains(key)) {
            return statusGraphQL(String.format(query, ""), variables);
        }
        return statusGraphQL(String.format(query, optional), variables)
                .onErrorResumeNext(error -> {
                    if (!isMissingField(error)) return Single.error(error);
                    DebugLogger.get().log(Gl4Application.LOG_TAG,
                            "CI " + what + ": asked again without the optional fields");
                    sWithoutOptional.add(key);
                    return statusGraphQL(String.format(query, ""), variables);
                });
    }

    /**
     * A query with {@link #STATUS}: when GitLab refuses one of its fields (before 16.4 it has
     * no name; one day it will drop the deprecated icon, text and group), once more without,
     * remembered for the server for good (ServerCapabilities, CiStatus.CAPABILITY); a
     * remembered way that GitLab refuses too (e.g. after an upgrade) is learnt again the same
     * way, once.
     */
    private static Single<Map<String, Object>> statusGraphQL(String query,
            Map<String, Object> variables) {
        String server = ServiceFactory.currentServer();
        String remembered = CiStatus.fieldsOfKey(
                ServerCapabilities.get(server, CiStatus.CAPABILITY));
        String fields = remembered != null ? remembered : STATUS;
        return WorkItemWidgets.graphQL(query.replace(STATUS, fields), variables)
                .onErrorResumeNext(error -> {
                    String other = error instanceof ApiRequestException
                            ? CiStatus.fieldsAfter(error.getMessage()) : null;
                    if (other == null || other.equals(fields)) return Single.error(error);
                    DebugLogger.get().log(Gl4Application.LOG_TAG,
                            "CI status: asked again with " + other);
                    ServerCapabilities.put(server, CiStatus.CAPABILITY, CiStatus.keyOf(other));
                    return WorkItemWidgets.graphQL(query.replace(STATUS, other), variables);
                });
    }

    private static boolean isMissingField(Throwable error) {
        String message = error instanceof ApiRequestException ? error.getMessage() : null;
        return message != null && (message.contains("doesn't exist")
                || message.contains("undefinedField") || message.contains("Unknown argument"));
    }

    private static Pipeline toPipeline(Map<String, Object> node) {
        Pipeline p = new Pipeline();
        p.id = idOf(node.get("id"));
        p.iid = string(node, "iid");
        p.name = string(node, "name");
        p.sha = string(node, "sha");
        p.ref = string(node, "ref");
        p.status = string(node, "status");
        p.duration = longOf(node.get("duration"));
        p.queuedDuration = longOf(node.get("queuedDuration"));
        p.createdAt = string(node, "createdAt");
        p.startedAt = string(node, "startedAt");
        p.finishedAt = string(node, "finishedAt");
        p.path = string(node, "path");
        p.coverage = node.get("coverage") != null ? String.valueOf(node.get("coverage")) : null;
        p.source = string(node, "source");
        p.detailedStatus = CiStatus.Status.from(node.get("detailedStatus"));
        Map<String, Object> user = child(node, "user");
        p.user = user != null ? CommitAuthors.toUser(user) : null;
        Map<String, Object> commit = child(node, "commit");
        p.commitSha = string(commit, "sha");
        p.commitShortId = string(commit, "shortId");
        p.commitTitle = string(commit, "title");
        p.commitWebPath = string(commit, "webPath");
        Map<String, Object> mr = child(node, "mergeRequest");
        p.mergeRequestIid = string(mr, "iid");
        p.mergeRequestTitle = string(mr, "title");
        p.mergeRequestWebPath = string(mr, "webPath");
        Map<String, Object> jobs = child(node, "jobs");
        long count = longOf(jobs != null ? jobs.get("count") : null);
        for (Map<String, Object> stage : nodes(child(node, "stages"))) {
            p.stages.add(toStage(stage));
        }
        p.jobCount = count >= 0 ? (int) count : p.jobs().size();

        p.type = string(node, "type");
        p.latest = Boolean.TRUE.equals(node.get("latest"));
        p.stuck = Boolean.TRUE.equals(node.get("stuck"));
        p.child = Boolean.TRUE.equals(node.get("child"));
        p.trigger = Boolean.TRUE.equals(node.get("trigger"));
        p.yamlErrors = Boolean.TRUE.equals(node.get("yamlErrors"));
        p.failureReason = string(node, "failureReason");
        p.mergeRequestEventType = string(node, "mergeRequestEventType");
        p.configSource = string(node, "configSource");
        Map<String, Object> total = child(child(node, "testReportSummary"), "total");
        if (total != null) {
            TestSummary t = new TestSummary();
            t.count = (int) Math.max(0, longOf(total.get("count")));
            t.success = (int) Math.max(0, longOf(total.get("success")));
            t.failed = (int) Math.max(0, longOf(total.get("failed")));
            t.skipped = (int) Math.max(0, longOf(total.get("skipped")));
            t.error = (int) Math.max(0, longOf(total.get("error")));
            Object time = total.get("time");
            t.time = time instanceof Number ? ((Number) time).doubleValue() : 0;
            p.testSummary = t;
        }
        for (Map<String, Object> linked : nodes(child(node, "downstream"))) {
            p.downstream.add(toLinked(linked));
        }
        Map<String, Object> upstream = child(node, "upstream");
        p.upstream = upstream != null ? toLinked(upstream) : null;
        return p;
    }

    private static Stage toStage(Map<String, Object> node) {
        Stage stage = new Stage();
        stage.name = string(node, "name");
        stage.detailedStatus = CiStatus.Status.from(node.get("detailedStatus"));
        for (Map<String, Object> g : nodes(child(node, "groups"))) {
            Group group = new Group();
            group.name = string(g, "name");
            group.size = (int) Math.max(1, longOf(g.get("size")));
            group.detailedStatus = CiStatus.Status.from(g.get("detailedStatus"));
            for (Map<String, Object> j : nodes(child(g, "jobs"))) {
                group.jobs.add(toJob(j, stage.name));
            }
            stage.groups.add(group);
        }
        return stage;
    }

    private static Job toJob(Map<String, Object> node, @Nullable String stage) {
        Job job = new Job();
        job.id = idOf(node.get("id"));
        job.name = string(node, "name");
        job.status = string(node, "status");
        job.allowFailure = Boolean.TRUE.equals(node.get("allowFailure"));
        job.duration = longOf(node.get("duration"));
        job.finishedAt = string(node, "finishedAt");
        job.webPath = string(node, "webPath");
        job.detailedStatus = CiStatus.Status.from(node.get("detailedStatus"),
                job.allowFailure);
        job.stage = stage;
        return job;
    }

    private static Linked toLinked(Map<String, Object> node) {
        Linked l = new Linked();
        l.id = idOf(node.get("id"));
        l.iid = string(node, "iid");
        l.path = string(node, "path");
        l.name = string(node, "name");
        Map<String, Object> project = child(node, "project");
        l.projectName = string(project, "name");
        l.projectPath = string(project, "fullPath");
        l.sourceJob = string(child(node, "sourceJob"), "name");
        l.detailedStatus = CiStatus.Status.from(node.get("detailedStatus"));
        return l;
    }

    // ---------------------------------------------------------------------------------------
    // What a job page shows
    // ---------------------------------------------------------------------------------------

    /** A job's page: its details from GitLab's GraphQL. */
    public static final class JobDetails {
        public long id;
        /** The project's ID, for the log (REST). */
        public long projectId;
        public String name;
        public String status;
        public boolean allowFailure;
        public long duration = -1;
        public long queuedDuration = -1;
        @Nullable public String createdAt;
        @Nullable public String startedAt;
        @Nullable public String finishedAt;
        @Nullable public String erasedAt;
        @Nullable public String refName;
        @Nullable public String refPath;
        @Nullable public String shortSha;
        public final List<String> tags = new ArrayList<>();
        @Nullable public String coverage;
        @Nullable public String webPath;
        @Nullable public String commitPath;
        public boolean manualJob;
        @Nullable public String stage;
        @Nullable public CiStatus.Status detailedStatus;
        public long runnerId;
        @Nullable public String runnerDescription;
        @Nullable public String runnerShortSha;
        public long pipelineId;
        @Nullable public String pipelineIid;
        @Nullable public String pipelinePath;
        @Nullable public String commitSha;
        @Nullable public String commitTitle;
        // Optional
        @Nullable public String source;
        @Nullable public String failureMessage;

        public boolean isFinished() {
            return finishedAt != null;
        }
    }

    /** A job's details, by the project's full path and the job's ID (/-/jobs/12). */
    public static Single<JobDetails> loadJob(String projectPath, long id) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        variables.put("id", "gid://gitlab/Ci::Build/" + id);
        return query("job", JOB_QUERY, JOB_OPTIONAL, variables)
                .map(response -> {
                    Map<String, Object> project = child(child(response, "data"), "project");
                    Map<String, Object> node = child(project, "job");
                    if (node == null) {
                        throw new PathResolver.NotFoundException(projectPath + "/-/jobs/" + id);
                    }
                    return toJobDetails(node, idOf(project.get("id")));
                });
    }

    private static JobDetails toJobDetails(Map<String, Object> node, long projectId) {
        JobDetails j = new JobDetails();
        j.id = idOf(node.get("id"));
        j.projectId = projectId;
        j.name = string(node, "name");
        j.status = string(node, "status");
        j.allowFailure = Boolean.TRUE.equals(node.get("allowFailure"));
        j.duration = longOf(node.get("duration"));
        j.queuedDuration = longOf(node.get("queuedDuration"));
        j.createdAt = string(node, "createdAt");
        j.startedAt = string(node, "startedAt");
        j.finishedAt = string(node, "finishedAt");
        j.erasedAt = string(node, "erasedAt");
        j.refName = string(node, "refName");
        j.refPath = string(node, "refPath");
        j.shortSha = string(node, "shortSha");
        Object tags = node.get("tags");
        if (tags instanceof List) {
            for (Object tag : (List<?>) tags) {
                if (tag instanceof String) j.tags.add((String) tag);
            }
        }
        j.coverage = node.get("coverage") != null ? String.valueOf(node.get("coverage")) : null;
        j.webPath = string(node, "webPath");
        j.commitPath = string(node, "commitPath");
        j.manualJob = Boolean.TRUE.equals(node.get("manualJob"));
        j.stage = string(child(node, "stage"), "name");
        j.detailedStatus = CiStatus.Status.from(node.get("detailedStatus"), j.allowFailure);
        Map<String, Object> runner = child(node, "runner");
        j.runnerId = idOf(runner != null ? runner.get("id") : null);
        j.runnerDescription = string(runner, "description");
        j.runnerShortSha = string(runner, "shortSha");
        Map<String, Object> pipeline = child(node, "pipeline");
        j.pipelineId = idOf(pipeline != null ? pipeline.get("id") : null);
        j.pipelineIid = string(pipeline, "iid");
        j.pipelinePath = string(pipeline, "path");
        Map<String, Object> commit = child(pipeline, "commit");
        j.commitSha = string(commit, "sha");
        j.commitTitle = string(commit, "title");
        j.source = string(node, "source");
        j.failureMessage = string(node, "failureMessage");
        return j;
    }

    // ---------------------------------------------------------------------------------------
    // A job's log
    // ---------------------------------------------------------------------------------------

    /** As much of a log as GitLab web shows at first: its last 500 KiB. */
    public static final int LOG_TAIL_BYTES = 500 * 1024;
    /** The most "Show complete raw" reads, so a huge log can't take all the memory. */
    public static final int LOG_COMPLETE_MAX_BYTES = 16 * 1024 * 1024;

    /** A job's log, or its end. */
    public static final class Log {
        public final String text;
        /** The log's whole size, in bytes. */
        public final long totalBytes;
        /** Whether only its end is in {@link #text}. */
        public final boolean truncated;
        public final long shownBytes;

        Log(String text, long totalBytes, long shownBytes, boolean truncated) {
            this.text = text;
            this.totalBytes = totalBytes;
            this.shownBytes = shownBytes;
            this.truncated = truncated;
        }
    }

    /**
     * A job's log (REST: GET /projects/:id/jobs/:job_id/trace), keeping only its last
     * {@code maxBytes} as it's read, from a line's start, as GitLab web's "Showing last … of
     * log.". Blocking: call from a background thread.
     */
    public static Log loadLog(long projectId, long jobId, int maxBytes, boolean force)
            throws IOException {
        Response<ResponseBody> response = ServiceFactory.get(GitLabJobService.class, force)
                .getTrace(projectId, jobId).blockingGet();
        ResponseBody body = ApiHelpers.throwOnFailure(response);
        if (body == null) return new Log("", 0, 0, false);
        // No more room than the log needs, when GitLab says its size
        long length = body.contentLength();
        if (length > 0 && length < maxBytes) maxBytes = (int) length;
        byte[] ring = new byte[maxBytes];
        long total = 0;
        try (InputStream in = body.byteStream()) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                for (int i = 0; i < read; ) {
                    int at = (int) (total % maxBytes);
                    int n = Math.min(read - i, maxBytes - at);
                    System.arraycopy(buffer, i, ring, at, n);
                    i += n;
                    total += n;
                }
            }
        } finally {
            body.close();
        }
        if (total <= maxBytes) {
            return new Log(new String(ring, 0, (int) total, StandardCharsets.UTF_8), total,
                    total, false);
        }
        // The end, in order: from the oldest byte kept
        int start = (int) (total % maxBytes);
        byte[] tail = new byte[maxBytes];
        System.arraycopy(ring, start, tail, 0, maxBytes - start);
        System.arraycopy(ring, 0, tail, maxBytes - start, start);
        // From the first whole line, as GitLab's
        int from = 0;
        while (from < tail.length && tail[from] != '\n') from++;
        from = Math.min(tail.length, from + 1);
        return new Log(new String(tail, from, tail.length - from, StandardCharsets.UTF_8),
                total, tail.length - from, true);
    }

    // ---------------------------------------------------------------------------------------
    // Reading GitLab's answers
    // ---------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Nullable
    static Map<String, Object> child(@Nullable Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> nodes(@Nullable Map<String, Object> connection) {
        List<Map<String, Object>> out = new ArrayList<>();
        Object nodes = connection != null ? connection.get("nodes") : null;
        if (nodes instanceof List) {
            for (Object node : (List<?>) nodes) {
                if (node instanceof Map) out.add((Map<String, Object>) node);
            }
        }
        return out;
    }

    @Nullable
    private static String string(@Nullable Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof String ? (String) value : null;
    }

    /** A number GitLab gave, rounded; -1 without. */
    private static long longOf(@Nullable Object value) {
        return value instanceof Number ? Math.round(((Number) value).doubleValue()) : -1;
    }
}
