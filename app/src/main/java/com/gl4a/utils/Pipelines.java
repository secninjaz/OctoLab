package com.gl4a.utils;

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

import static com.gl4a.utils.GraphQLMaps.child;
import static com.gl4a.utils.GraphQLMaps.string;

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
        // THE one place a project's path is read from an address (#348), also under a
        // relative URL root (#372)
        return joined(ApiHelpers.projectFromWebUrl(path));
    }

    /** {@link #projectOf(String)} for an account on {@code server}, for tests. */
    @Nullable
    static String projectOf(@Nullable String path, @Nullable String server) {
        return joined(ApiHelpers.projectFromWebUrl(path, server));
    }

    @Nullable
    private static String joined(@Nullable String[] project) {
        return project != null ? project[0] + "/" + project[1] : null;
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

    // ---------------------------------------------------------------------------------------
    // Merge request lists that span projects (#372): Home's tabs and Search
    // ---------------------------------------------------------------------------------------

    /**
     * One project's merge requests in a status query that spans projects: its full path and
     * their numbers, each once, at most {@link #MERGE_REQUESTS_PER_PROJECT}.
     */
    static final class ProjectMergeRequests {
        final String path;
        final List<Integer> iids;

        ProjectMergeRequests(String path, List<Integer> iids) {
            this.path = path;
            this.iids = iids;
        }

        /** {@link #mergeRequestStatusesCost} of this project's part. */
        int cost() {
            return mergeRequestStatusesCost(iids.size());
        }
    }

    /** GitLab's most merge requests a project's part asks for: its page's limit. */
    static final int MERGE_REQUESTS_PER_PROJECT = 100;

    /**
     * GitLab's complexity of one project's part of {@link #mergeRequestStatusesQuery} for
     * {@code mergeRequests} of its merge requests: 8, and 0.35 for each, rounded down. Measured
     * with queryComplexity on gitlab.com without a token and on GitLab 19.6.2-ee signed in,
     * the same on both, on 21 Dec 2026: 8 for 1 or 2, 16 for 25, 29 for 60, 43 for 100; 30
     * projects of one merge request each, 240. The query has nothing else.
     */
    static int mergeRequestStatusesCost(int mergeRequests) {
        return 8 + mergeRequests * 7 / 20;
    }

    /**
     * The rows' projects in as few queries as fit within {@code limit} (GitLab's complexity
     * limit, GraphQLLimits): each project's numbers once, a project with more than
     * {@link #MERGE_REQUESTS_PER_PROJECT} in more parts; the parts packed largest first into
     * the first query with room (first fit decreasing), the order of the projects kept within
     * each query. A page within the limit is one query.
     */
    static List<List<ProjectMergeRequests>> mergeRequestStatusBatches(
            Map<String, List<Integer>> iidsByProject, int limit) {
        List<ProjectMergeRequests> parts = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> entry : iidsByProject.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            List<Integer> unique = new ArrayList<>();
            for (Integer iid : entry.getValue()) {
                if (iid != null && iid > 0 && !unique.contains(iid)) unique.add(iid);
            }
            for (int i = 0; i < unique.size(); i += MERGE_REQUESTS_PER_PROJECT) {
                parts.add(new ProjectMergeRequests(entry.getKey(), new ArrayList<>(
                        unique.subList(i, Math.min(unique.size(),
                                i + MERGE_REQUESTS_PER_PROJECT)))));
            }
        }
        List<ProjectMergeRequests> largestFirst = new ArrayList<>(parts);
        // Stable: equal costs keep the projects' order
        Collections.sort(largestFirst, (a, b) -> Integer.compare(b.cost(), a.cost()));
        List<List<ProjectMergeRequests>> batches = new ArrayList<>();
        List<Integer> room = new ArrayList<>();
        for (ProjectMergeRequests part : largestFirst) {
            int into = -1;
            for (int i = 0; i < batches.size(); i++) {
                if (room.get(i) >= part.cost()) {
                    into = i;
                    break;
                }
            }
            if (into < 0) {
                batches.add(new ArrayList<>());
                // A part alone over the limit still goes, alone (GitLab decides)
                room.add(limit);
                into = batches.size() - 1;
            }
            batches.get(into).add(part);
            room.set(into, room.get(into) - part.cost());
        }
        // Each query's projects in the rows' order
        for (List<ProjectMergeRequests> batch : batches) {
            Collections.sort(batch, (a, b) -> Integer.compare(parts.indexOf(a),
                    parts.indexOf(b)));
        }
        return batches;
    }

    /**
     * The query for one batch: a project's part per project ({@code p0}, {@code p1} …), each
     * its merge requests' head pipelines at their cheapest ({@link CiStatus#PIPELINE_FIELDS},
     * read with {@link CiStatus.Status#ofPipeline}, as a milestone's merge requests, #382).
     * GitLab answers no head pipeline where the user may not see it.
     */
    static String mergeRequestStatusesQuery(int projects) {
        StringBuilder declared = new StringBuilder();
        StringBuilder fields = new StringBuilder();
        for (int i = 0; i < projects; i++) {
            if (i > 0) declared.append(", ");
            declared.append("$p").append(i).append(": ID!, $i").append(i)
                    .append(": [String!], $f").append(i).append(": Int");
            fields.append(" p").append(i).append(": project(fullPath: $p").append(i)
                    .append(") { mergeRequests(iids: $i").append(i).append(", first: $f")
                    .append(i).append(") { nodes { iid headPipeline { ")
                    .append(CiStatus.PIPELINE_FIELDS).append(" } } } }");
        }
        return "query(" + declared + ") {" + fields + " }";
    }

    /** The variables for {@link #mergeRequestStatusesQuery}, for this batch. */
    static Map<String, Object> mergeRequestStatusesVariables(List<ProjectMergeRequests> batch) {
        Map<String, Object> variables = new HashMap<>();
        for (int i = 0; i < batch.size(); i++) {
            ProjectMergeRequests part = batch.get(i);
            List<String> numbers = new ArrayList<>();
            for (Integer iid : part.iids) numbers.add(String.valueOf(iid));
            variables.put("p" + i, part.path);
            variables.put("i" + i, numbers);
            variables.put("f" + i, numbers.size());
        }
        return variables;
    }

    /** A merge request's key in a list that spans projects: its project's path and number. */
    public static String mergeRequestKey(String projectPath, int iid) {
        return projectPath.toLowerCase(java.util.Locale.ROOT) + "!" + iid;
    }

    /**
     * GitLab's answer to a batch's query ({@link #mergeRequestStatusesQuery}), by
     * {@link #mergeRequestKey}: every merge request asked is a key, answered; its value its
     * head pipeline's status, or null where GitLab answered none (none the user may see, CI/CD
     * off) or the project didn't answer, so the row shows no icon.
     */
    static Map<String, Summary> mergeRequestStatusesFrom(Map<String, Object> response,
            List<ProjectMergeRequests> batch) {
        Map<String, Summary> out = new HashMap<>();
        Map<String, Object> data = child(response, "data");
        for (int i = 0; i < batch.size(); i++) {
            ProjectMergeRequests part = batch.get(i);
            for (Integer iid : part.iids) out.put(mergeRequestKey(part.path, iid), null);
            Map<String, Object> project = child(data, "p" + i);
            for (Map<String, Object> mr : nodes(child(project, "mergeRequests"))) {
                String iid = string(mr, "iid");
                CiStatus.Status status = CiStatus.Status.ofPipeline(mr.get("headPipeline"));
                if (iid == null || status == null) continue;
                try {
                    int number = Integer.parseInt(iid);
                    if (!part.iids.contains(number)) continue;
                    Summary s = new Summary();
                    s.detailedStatus = status;
                    out.put(mergeRequestKey(part.path, number), s);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    /**
     * Remembered for good per server (ServerCapabilities) when its schema refused the status
     * query that spans projects (a field or argument it hasn't): such lists show no icons there.
     */
    static final String MERGE_REQUEST_LIST_STATUSES_CAPABILITY = "mr_list_statuses";
    /** {@link #sWithoutOptional}'s name for an account refused the query: no icons. */
    static final String MR_LIST_STATUSES = "mr-list-statuses";
    /**
     * {@link #sWithoutOptional}'s name for an account refused as too complex at the signed-in
     * limit: its later pages are packed for GitLab's limit without a token.
     */
    static final String MR_LIST_STATUSES_SIGNED_OUT_LIMIT = "mr-list-statuses-200";

    /** Sends a GraphQL query (WorkItemWidgets.graphQL); given for tests. */
    interface GraphQL {
        Single<Map<String, Object>> send(String query, Map<String, Object> variables);
    }

    /**
     * Whether rows in a list that spans projects are asked for their pipelines' statuses on
     * this account's server: not where the server or the account refused the query.
     */
    public static boolean asksMergeRequestStatuses() {
        return asksMergeRequestStatuses(ServiceFactory.currentServer(), ServiceFactory.scopeKey());
    }

    static boolean asksMergeRequestStatuses(String server, String scope) {
        return ServerCapabilities.getBoolean(server, MERGE_REQUEST_LIST_STATUSES_CAPABILITY, true)
                && !sWithoutOptional.contains(withoutOptionalScopeKey(scope, MR_LIST_STATUSES));
    }

    /** The complexity limit a batch is packed for, for this account. */
    static int mergeRequestStatusesLimit(String scope, boolean signedIn) {
        boolean signedOutLimit = sWithoutOptional.contains(
                withoutOptionalScopeKey(scope, MR_LIST_STATUSES_SIGNED_OUT_LIMIT));
        return GraphQLLimits.limit(signedIn && !signedOutLimit);
    }

    /**
     * The head pipelines' statuses of merge requests in many projects, by their projects' full
     * paths and numbers (#372): a list that spans projects (Home's merge request tabs,
     * Search) asks this once per page, beside its own requests. One query for the page where
     * it fits GitLab's complexity limit, else the fewest that do
     * ({@link #mergeRequestStatusBatches}), asked one after another; each answer
     * ({@link #mergeRequestStatusesFrom}) is told as it comes. GitLab answers no pipeline the
     * user may not see, so nothing else is asked about the role.
     * <p>
     * Never asked again in a loop: a refusal stops the page's queries. The server's schema
     * refusing it is remembered for the server for good, any other refusal of GitLab's (but a
     * rate limit or the sign-in's) for the account while the app runs, and those lists show no
     * icons; refused as too complex at the signed-in limit (a request that went without a
     * token), the account's later pages are packed for the lower limit, and if that is refused
     * too, no icons. A failure to reach GitLab is only that page's.
     */
    public static io.reactivex.Observable<Map<String, Summary>> loadMergeRequestStatuses(
            Map<String, List<Integer>> iidsByProject) {
        String server = ServiceFactory.currentServer();
        String scope = ServiceFactory.scopeKey();
        return loadMergeRequestStatuses(iidsByProject, server, scope, GraphQLLimits.signedIn(),
                WorkItemWidgets::graphQL);
    }

    static io.reactivex.Observable<Map<String, Summary>> loadMergeRequestStatuses(
            Map<String, List<Integer>> iidsByProject, String server, String scope,
            boolean signedIn, GraphQL graphQL) {
        return io.reactivex.Observable.defer(() -> {
            if (!asksMergeRequestStatuses(server, scope)) {
                return io.reactivex.Observable.<Map<String, Summary>>empty();
            }
            int limit = mergeRequestStatusesLimit(scope, signedIn);
            return io.reactivex.Observable.fromIterable(
                            mergeRequestStatusBatches(iidsByProject, limit))
                    .concatMapSingle(batch -> graphQL.send(
                                    mergeRequestStatusesQuery(batch.size()),
                                    mergeRequestStatusesVariables(batch))
                            .map(response -> mergeRequestStatusesFrom(response, batch)))
                    .doOnError(error -> rememberMergeRequestStatusesRefused(error, server,
                            scope, limit));
        });
    }

    /** After a refusal: what is remembered, so it isn't asked the same way again. */
    static void rememberMergeRequestStatusesRefused(Throwable error, String server,
            String scope, int limit) {
        if (!(error instanceof ApiRequestException)) return;
        ApiRequestException refused = (ApiRequestException) error;
        String remember;
        if (ServerCapabilities.isSchemaError(refused.getMessage())) {
            ServerCapabilities.putBoolean(server, MERGE_REQUEST_LIST_STATUSES_CAPABILITY, false);
            remember = "the server";
        } else if (refusedAsTooComplex(error) && limit > GraphQLLimits.SIGNED_OUT) {
            sWithoutOptional.add(withoutOptionalScopeKey(scope,
                    MR_LIST_STATUSES_SIGNED_OUT_LIMIT));
            remember = "the account, at the lower limit";
        } else if (refusedAsTooComplex(error) || (refused.getStatus() >= 400
                && refused.getStatus() < 500 && refused.getStatus() != 401
                && refused.getStatus() != 429)) {
            sWithoutOptional.add(withoutOptionalScopeKey(scope, MR_LIST_STATUSES));
            remember = "the account";
        } else {
            return;
        }
        DebugLogger.get().log(Gl4Application.LOG_TAG,
                "CI list statuses: refused, remembered for " + remember);
    }

    /** Forgets what {@link #rememberMergeRequestStatusesRefused} remembered, for tests. */
    static void forgetMergeRequestStatusesRefused(String server, String scope) {
        ServerCapabilities.forget(server, MERGE_REQUEST_LIST_STATUSES_CAPABILITY);
        sWithoutOptional.remove(withoutOptionalScopeKey(scope, MR_LIST_STATUSES));
        sWithoutOptional.remove(withoutOptionalScopeKey(scope,
                MR_LIST_STATUSES_SIGNED_OUT_LIMIT));
    }

    // ---------------------------------------------------------------------------------------
    // A merge request's Pipelines tab (#390)
    // ---------------------------------------------------------------------------------------

    /** A pipeline in a list, as GitLab web's pipelines table shows it (#390). */
    public static final class ListItem {
        public long id;
        @Nullable public String iid;
        @Nullable public String path;
        @Nullable public String ref;
        @Nullable public String sha;
        @Nullable public String source;
        @Nullable public String createdAt;
        @Nullable public String finishedAt;
        public long duration = -1;
        @Nullable public String name;
        @Nullable public CiStatus.Status detailedStatus;
        @Nullable public GitLabUser user;
        @Nullable public String commitShortId;
        @Nullable public String commitTitle;
        /**
         * Its stages' statuses, where GitLab answered them: a project's list (#372) and a merge
         * request's Pipelines tab (#390); none where an older server was asked without them.
         */
        public final List<Stage> stages = new ArrayList<>();
        /**
         * Shown before its stages came (#390, MergeRequestPipelinesStore.firstPage): its row
         * keeps their place, so it doesn't move when they come. False for every row GitLab
         * answered.
         */
        public boolean stagesPending;
    }

    /**
     * A merge request's pipelines in GitLab's order (merge_request_event_first: its merge
     * request pipelines first, then its branch's, each newest first), and GitLab's count.
     */
    public static final class MergeRequestPipelines {
        public final List<ListItem> items = new ArrayList<>();
        public int count;
    }

    /** As many of a merge request's pipelines as one answer lists: GitLab's most per page. */
    public static final int MERGE_REQUEST_PIPELINES = 100;

    /**
     * A merge request's pipelines for its Commits tab's statuses (#398), in one query, without
     * stages: the Pipelines tab pages its own ({@link #MERGE_REQUEST_PIPELINES_PAGE_QUERY},
     * #390). GitLab's MergeRequest.pipelines: its merge request pipelines first, then those of
     * its source branch, each newest first (merge_request_event_first); a fork's in the fork
     * (their path is GitLab's).
     * Its {@code %s} is {@link #MERGE_REQUEST_PIPELINES_OPTIONAL} or nothing.
     * <p>
     * Measured on gitlab.com without a token on 20 Dec 2026 (limits 200 without a token, 250
     * with), first 100: GitLab's complexity 69 (67 without the optional part); on a busy merge
     * request of GitLab's own project (71 pipelines) 1.1-1.4 s and 67 KB. With the stages it
     * took 2.3-2.6 s and 181 KB, which is why it doesn't ask for them.
     */
    static final String MERGE_REQUEST_PIPELINES_QUERY =
            "query($path: ID!, $iid: String!, $first: Int) { project(fullPath: $path) {"
            + " mergeRequest(iid: $iid) { pipelines(first: $first) { count nodes {"
            + " id iid path ref sha source createdAt finishedAt duration " + STATUS
            + " user { id username name avatarUrl webUrl }"
            + " commit { shortId title }"
            + "%s } } } } }";

    /** The pipeline's name (GitLab 16.x and later): a server without it is asked without. */
    static final String MERGE_REQUEST_PIPELINES_OPTIONAL = " name";

    /**
     * The Pipelines tab's page's optional part ({@link #MERGE_REQUEST_PIPELINES_PAGE_QUERY}):
     * the pipeline's name and its stages' statuses for the rows' stage icons, as a project's
     * list has them (#390). A server that refuses either is asked again without both, so its
     * rows still show, without stages.
     */
    static final String MERGE_REQUEST_PIPELINES_TAB_OPTIONAL = MERGE_REQUEST_PIPELINES_OPTIONAL
            + " stages { nodes { name " + STATUS + " } }";

    private static final long KEEP_MS = 60_000;
    // A refresh takes an answer only this new: asked for by the same refresh, by the other tab
    private static final long FRESH_MS = 5_000;
    /** As many merge requests' answers as are kept, the newest. */
    static final int KEEP_MERGE_REQUESTS = 10;
    // Oldest first: each answer is put in at the end
    private static final Map<String, Object[]> sMergeRequestPipelines =
            new java.util.LinkedHashMap<>();

    /**
     * A merge request's pipelines for its Commits tab's statuses (CommitPipelines), without
     * stages, by its project's full path and its number. The answer is kept for a minute per
     * account, so the tab shown again isn't asked again; {@code force} (pull to refresh) asks
     * again, unless it was just asked. The Pipelines tab's pull to refresh forgets it
     * ({@link #forgetMergeRequestPipelines(String, int)}), so it's asked again then too. The
     * Pipelines tab pages its own with the stages (#390);
     * the answer also goes into the merge request's store (MergeRequestPipelinesStore), so
     * that tab shows its first rows from it at once, and the Commits tab asks only when the
     * store can't answer its rows (CommitPipelines.fillMergeRequest).
     */
    public static synchronized Single<MergeRequestPipelines> loadMergeRequestPipelines(
            String projectPath, int iid, boolean force) {
        String key = mergeRequestPipelinesKey(ServiceFactory.scopeKey(), projectPath, iid);
        long now = android.os.SystemClock.elapsedRealtime();
        Object[] entry = sMergeRequestPipelines.get(key);
        if (entry != null && now - (Long) entry[0] < (force ? FRESH_MS : KEEP_MS)) {
            @SuppressWarnings("unchecked")
            Single<MergeRequestPipelines> kept = (Single<MergeRequestPipelines>) entry[1];
            return kept;
        }
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        variables.put("iid", String.valueOf(iid));
        variables.put("first", MERGE_REQUEST_PIPELINES);
        Object[] mine = new Object[2];
        // Into the merge request's store too, so its Pipelines tab shows its first rows at once
        // (#390); kept there as long as here
        MergeRequestPipelinesStore store = MergeRequestPipelinesStore.shared();
        MergeRequestPipelinesStore.Ticket ticket = store.ticket(projectPath, iid);
        Single<MergeRequestPipelines> answer = query("mr-pipelines",
                MERGE_REQUEST_PIPELINES_QUERY, MERGE_REQUEST_PIPELINES_OPTIONAL, variables)
                .map(Pipelines::mergeRequestPipelinesFrom)
                .doOnSuccess(found -> store.putCommitsAnswer(ticket, found, now))
                // Only an answer is kept: a failure is asked again next time
                .doOnError(error -> forgetMergeRequestPipelines(key, mine))
                .cache();
        mine[0] = now;
        mine[1] = answer;
        sMergeRequestPipelines.remove(key);
        sMergeRequestPipelines.put(key, mine);
        prune(sMergeRequestPipelines, now, KEEP_MS, KEEP_MERGE_REQUESTS);
        return answer;
    }

    /**
     * Drops kept answers ({time, answer}, oldest first) older than {@code keepMs}, then the
     * oldest beyond {@code max}, so the kept answers never grow past a few merge requests.
     */
    static void prune(Map<String, Object[]> entries, long now, long keepMs, int max) {
        java.util.Iterator<Object[]> it = entries.values().iterator();
        while (it.hasNext()) {
            if (now - (Long) it.next()[0] >= keepMs) it.remove();
        }
        it = entries.values().iterator();
        int extra = entries.size() - max;
        while (extra-- > 0 && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    private static synchronized void forgetMergeRequestPipelines(String key, Object[] entry) {
        if (sMergeRequestPipelines.get(key) == entry) sMergeRequestPipelines.remove(key);
    }

    /** The Commits tab's kept answer's key: the account and server, the project, the number. */
    static String mergeRequestPipelinesKey(String scope, String projectPath, int iid) {
        return scope + "|" + projectPath.toLowerCase(java.util.Locale.ROOT) + "|" + iid;
    }

    /**
     * Pull to refresh on a merge request's Pipelines tab (#390): the Commits tab's kept answer
     * for this account's merge request is forgotten too, so either tab's refresh asks both
     * again, as its store (MergeRequestPipelinesStore.clear).
     */
    public static void forgetMergeRequestPipelines(String projectPath, int iid) {
        forgetMergeRequestPipelines(
                mergeRequestPipelinesKey(ServiceFactory.scopeKey(), projectPath, iid));
    }

    static synchronized void forgetMergeRequestPipelines(String key) {
        sMergeRequestPipelines.remove(key);
    }

    /** The Commits tab's kept answers' keys, for tests. */
    static synchronized java.util.Set<String> keptMergeRequestPipelines() {
        return new java.util.HashSet<>(sMergeRequestPipelines.keySet());
    }

    /** Keeps an answer as {@link #loadMergeRequestPipelines} does, for tests. */
    static synchronized void keepMergeRequestPipelines(String key, long at,
            Single<MergeRequestPipelines> answer) {
        sMergeRequestPipelines.put(key, new Object[] { at, answer });
    }

    /** GitLab's answer to {@link #MERGE_REQUEST_PIPELINES_QUERY}. */
    static MergeRequestPipelines mergeRequestPipelinesFrom(Map<String, Object> response) {
        MergeRequestPipelines out = new MergeRequestPipelines();
        Map<String, Object> pipelines = child(child(child(child(response, "data"), "project"),
                "mergeRequest"), "pipelines");
        for (Map<String, Object> node : nodes(pipelines)) {
            out.items.add(toListItem(node));
        }
        long count = longOf(pipelines != null ? pipelines.get("count") : null);
        out.count = count >= 0 ? (int) Math.max(count, out.items.size()) : out.items.size();
        return out;
    }

    private static ListItem toListItem(Map<String, Object> node) {
        ListItem p = new ListItem();
        p.id = idOf(node.get("id"));
        p.iid = string(node, "iid");
        p.path = string(node, "path");
        p.ref = string(node, "ref");
        p.sha = string(node, "sha");
        p.source = string(node, "source");
        p.createdAt = string(node, "createdAt");
        p.finishedAt = string(node, "finishedAt");
        p.duration = longOf(node.get("duration"));
        p.name = string(node, "name");
        p.detailedStatus = CiStatus.Status.from(node.get("detailedStatus"));
        Map<String, Object> user = child(node, "user");
        p.user = user != null ? CommitAuthors.toUser(user) : null;
        Map<String, Object> commit = child(node, "commit");
        p.commitShortId = string(commit, "shortId");
        p.commitTitle = string(commit, "title");
        // A project's list (#372) and a merge request's tab (#390) ask for them; none where an
        // older server was asked without the merge request's optional part
        for (Map<String, Object> stage : nodes(child(node, "stages"))) {
            p.stages.add(toStage(stage));
        }
        return p;
    }

    /**
     * A pipeline row's "where" parts (PipelineAdapter), as GitLab's pipeline column. A merge
     * request's tab (#390): "#12", the branch, and the source ("Push"); a merge request's own
     * refs (refs/merge-requests/…) are said by the source. A project's list (#372): "#12", the
     * branch or tag, else the source, and the commit's short ID: "#12 · main · 1a2b3c4d".
     */
    public static List<String> rowWhere(ListItem item, boolean projectList) {
        List<String> where = new ArrayList<>();
        where.add("#" + item.id);
        boolean namedRef = isNamedRef(item.ref);
        if (namedRef) where.add(item.ref);
        String source = PipelineSources.name(item.source);
        if (!projectList) {
            if (!source.isEmpty()) where.add(source);
            return where;
        }
        if (!namedRef && !source.isEmpty()) where.add(source);
        String sha = CommitIds.shortId(item.commitShortId, item.sha);
        if (sha != null && !sha.isEmpty()) where.add(sha);
        return where;
    }

    /** A branch's or tag's name, not one of GitLab's own refs (refs/merge-requests/…). */
    private static boolean isNamedRef(@Nullable String ref) {
        return ref != null && !ref.isEmpty() && !ref.startsWith("refs/");
    }

    // ---------------------------------------------------------------------------------------
    // A project's pipelines list (#372)
    // ---------------------------------------------------------------------------------------

    /** As many pipelines as a page of a project's list asks for; the next when scrolled to. */
    public static final int PROJECT_PIPELINES_PAGE = 20;

    /** GitLab web's tabs on a project's pipelines (its scope): All, Finished, Branches, Tags. */
    public static final String[] PROJECT_SCOPES = { null, "FINISHED", "BRANCHES", "TAGS" };

    /**
     * GitLab web's Status filter (pipeline_status_token.vue), in its order: GitLab's
     * PipelineStatusEnum names and GitLab web's words for them.
     */
    public static final String[] FILTER_STATUSES = {
        "CREATED", "PENDING", "RUNNING", "SUCCESS", "FAILED", "CANCELED", "SKIPPED", "MANUAL",
        "SCHEDULED"
    };
    public static final String[] FILTER_STATUS_NAMES = {
        "Created", "Pending", "Running", "Passed", "Failed", "Canceled", "Skipped", "Manual",
        "Scheduled"
    };

    /**
     * GitLab web's Source filter: GitLab's pipeline sources (CiPipelineSources) as its source
     * token lists them, named by {@link PipelineSources#name}.
     */
    public static final String[] FILTER_SOURCES = {
        "push", "web", "trigger", "schedule", "api", "external", "pipeline", "chat", "webide",
        "merge_request_event", "external_pull_request_event", "parent_pipeline",
        "ondemand_dast_scan", "ondemand_dast_validation", "security_orchestration_policy",
        "container_registry_push", "duo_workflow", "pipeline_execution_policy_schedule"
    };

    /**
     * A project's pipelines as GitLab web's list filters them: its tab (scope) and its filters,
     * each null for none. {@code ref} is a branch's or a tag's name, as GitLab's Branch name and
     * Tag name filters, which can't be used together.
     */
    public static final class Filter {
        @Nullable public String scope;
        @Nullable public String status;
        @Nullable public String ref;
        @Nullable public String source;
        @Nullable public String username;

        public Filter() {
        }

        public Filter(@Nullable String scope, @Nullable String status, @Nullable String ref,
                @Nullable String source, @Nullable String username) {
            this.scope = emptyToNull(scope);
            this.status = emptyToNull(status);
            this.ref = emptyToNull(ref);
            this.source = emptyToNull(source);
            this.username = emptyToNull(username);
        }

        /** Whether one of the ⋯ panel's filters is set (the tab doesn't count). */
        public boolean isFiltering() {
            return status != null || ref != null || source != null || username != null;
        }

        /**
         * GitLab web's own list address's parameters (…/-/pipelines?scope=finished&status=
         * failed&ref=main&source=push&username=jo), as its filtered search writes them; null
         * for none. Unknown scopes, statuses and sources are left out, never sent to GitLab.
         */
        public static Filter fromQuery(@Nullable String encodedQuery) {
            Filter f = new Filter();
            if (encodedQuery == null) return f;
            for (String pair : encodedQuery.split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String key = decode(pair.substring(0, eq));
                String value = emptyToNull(decode(pair.substring(eq + 1)).trim());
                if (value == null) continue;
                String upper = value.toUpperCase(java.util.Locale.ROOT);
                switch (key) {
                    case "scope":
                        f.scope = java.util.Arrays.asList(PROJECT_SCOPES).contains(upper)
                                ? upper : null;
                        break;
                    case "status":
                        f.status = java.util.Arrays.asList(FILTER_STATUSES).contains(upper)
                                ? upper : null;
                        break;
                    case "ref":
                        f.ref = value;
                        break;
                    case "source":
                        // GitLab ignores a source it doesn't know: none shown as set either
                        String source = value.toLowerCase(java.util.Locale.ROOT);
                        f.source = java.util.Arrays.asList(FILTER_SOURCES).contains(source)
                                ? source : null;
                        break;
                    case "username":
                        f.username = value.startsWith("@") ? value.substring(1) : value;
                        break;
                    default:
                        break;
                }
            }
            return f;
        }

        private static String decode(String s) {
            try {
                return java.net.URLDecoder.decode(s, "UTF-8");
            } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
                return s;
            }
        }

        @Nullable
        private static String emptyToNull(@Nullable String s) {
            return s == null || s.isEmpty() ? null : s;
        }
    }

    /**
     * A page of a project's pipelines (#372), newest first, or of a merge request's (#390), in
     * GitLab's order for it (its merge request pipelines first, then its branch's, each newest
     * first), and where the next one starts.
     */
    public static final class ProjectPipelinesPage {
        public final List<ListItem> items = new ArrayList<>();
        public boolean hasNextPage;
        @Nullable public String endCursor;
    }

    /**
     * A page of a project's pipelines, as GitLab web's list shows them, in one query (GitLab's
     * complexity: 68 for 20 with their stages and the optional part, on GitLab 19.6 signed in
     * and gitlab.com without a token; its limits 250 and 200). Only the filters set are in it,
     * so a server without one of GitLab's newer arguments still lists unfiltered. Its {@code
     * %s} is {@link #MERGE_REQUEST_PIPELINES_OPTIONAL} (the pipeline's name) or nothing.
     */
    static String projectPipelinesQuery(Filter filter) {
        StringBuilder args = new StringBuilder("first: $first, after: $after");
        StringBuilder vars = new StringBuilder("$path: ID!, $first: Int, $after: String");
        if (filter.scope != null) {
            vars.append(", $scope: PipelineScopeEnum");
            args.append(", scope: $scope");
        }
        if (filter.status != null) {
            vars.append(", $status: PipelineStatusEnum");
            args.append(", status: $status");
        }
        if (filter.ref != null) {
            vars.append(", $ref: String");
            args.append(", ref: $ref");
        }
        if (filter.source != null) {
            vars.append(", $source: String");
            args.append(", source: $source");
        }
        if (filter.username != null) {
            vars.append(", $username: String");
            args.append(", username: $username");
        }
        return "query(" + vars + ") { project(fullPath: $path) {"
                + " pipelines(" + args + ") { pageInfo { hasNextPage endCursor } nodes {"
                + " id iid path ref sha source createdAt finishedAt duration " + STATUS
                + " user { id username name avatarUrl webUrl }"
                + " commit { shortId title }"
                + " stages { nodes { name " + STATUS + " } }"
                + "%s } } } }";
    }

    /** The variables for {@link #projectPipelinesQuery}: the path, the page and the filters. */
    static Map<String, Object> projectPipelinesVariables(String projectPath, Filter filter,
            @Nullable String after) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        variables.put("first", PROJECT_PIPELINES_PAGE);
        if (after != null) variables.put("after", after);
        if (filter.scope != null) variables.put("scope", filter.scope);
        if (filter.status != null) variables.put("status", filter.status);
        if (filter.ref != null) variables.put("ref", filter.ref);
        if (filter.source != null) variables.put("source", filter.source);
        if (filter.username != null) variables.put("username", filter.username);
        return variables;
    }

    /**
     * GitLab's answer to {@link #projectPipelinesQuery}. No project in it (not there for the
     * user): NotFoundException, so the list says it can't be shown, never "no pipelines".
     */
    static ProjectPipelinesPage projectPipelinesFrom(Map<String, Object> response,
            String projectPath) {
        Map<String, Object> project = child(child(response, "data"), "project");
        if (project == null) {
            throw new PathResolver.NotFoundException(projectPath + "/-/pipelines");
        }
        return pageFrom(child(project, "pipelines"));
    }

    /** A page of GitLab's pipelines connection (pageInfo and nodes), as either list reads it. */
    private static ProjectPipelinesPage pageFrom(@Nullable Map<String, Object> pipelines) {
        ProjectPipelinesPage page = new ProjectPipelinesPage();
        for (Map<String, Object> node : nodes(pipelines)) {
            page.items.add(toListItem(node));
        }
        Map<String, Object> info = child(pipelines, "pageInfo");
        page.endCursor = string(info, "endCursor");
        page.hasNextPage = info != null && Boolean.TRUE.equals(info.get("hasNextPage"))
                && page.endCursor != null;
        return page;
    }

    /**
     * A page of a project's pipelines, newest first, by the project's full path: the tab's and
     * filters' ({@code filter}), from {@code after} (GitLab's cursor; null for the first).
     */
    public static Single<ProjectPipelinesPage> loadProjectPipelines(String projectPath,
            Filter filter, @Nullable String after) {
        return query("project-pipelines", projectPipelinesQuery(filter),
                MERGE_REQUEST_PIPELINES_OPTIONAL,
                projectPipelinesVariables(projectPath, filter, after))
                .map(response -> projectPipelinesFrom(response, projectPath));
    }

    // ---------------------------------------------------------------------------------------
    // A merge request's Pipelines tab (#390), paged as a project's list
    // ---------------------------------------------------------------------------------------

    /**
     * A page of a merge request's pipelines for its Pipelines tab, in one query, paged as a
     * project's list ({@link #PROJECT_PIPELINES_PAGE} a page, GitLab's cursor for the next),
     * each with its stages for the rows' stage icons. GitLab's MergeRequest.pipelines: its
     * merge request pipelines first, then those of its source branch, each newest first
     * (merge_request_event_first); a fork's in the fork (their path is GitLab's). Its {@code %s} is
     * {@link #MERGE_REQUEST_PIPELINES_TAB_OPTIONAL} (the name and the stages) or nothing.
     * <p>
     * Measured on gitlab.com without a token on 20 Dec 2026, on a busy merge request of
     * GitLab's own project (71 pipelines): GitLab's complexity 69 for a page of 20 with the
     * stages (limits 200 without a token, 250 with); 1.6 s and 53 KB a page (240 stages), 3.2 s
     * the first time it was asked, the next page 1.2 s and 53 KB.
     */
    static final String MERGE_REQUEST_PIPELINES_PAGE_QUERY =
            "query($path: ID!, $iid: String!, $first: Int, $after: String) {"
            + " project(fullPath: $path) { mergeRequest(iid: $iid) {"
            + " pipelines(first: $first, after: $after) { pageInfo { hasNextPage endCursor }"
            + " nodes {"
            + " id iid path ref sha source createdAt finishedAt duration " + STATUS
            + " user { id username name avatarUrl webUrl }"
            + " commit { shortId title }"
            + "%s } } } } }";

    /** The variables for {@link #MERGE_REQUEST_PIPELINES_PAGE_QUERY}. */
    static Map<String, Object> mergeRequestPipelinesPageVariables(String projectPath, int iid,
            @Nullable String after) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        variables.put("iid", String.valueOf(iid));
        variables.put("first", PROJECT_PIPELINES_PAGE);
        if (after != null) variables.put("after", after);
        return variables;
    }

    /**
     * GitLab's answer to {@link #MERGE_REQUEST_PIPELINES_PAGE_QUERY}: no project or merge
     * request in it is no pipelines, as the tab had it.
     */
    static ProjectPipelinesPage mergeRequestPipelinesPageFrom(Map<String, Object> response) {
        return pageFrom(child(child(child(child(response, "data"), "project"),
                "mergeRequest"), "pipelines"));
    }

    /**
     * A page of a merge request's pipelines with their stages, in GitLab's order, by its
     * project's full path and its number, from {@code after} (GitLab's cursor; null for the
     * first).
     */
    public static Single<ProjectPipelinesPage> loadMergeRequestPipelinesPage(
            String projectPath, int iid, @Nullable String after) {
        return query(MR_PIPELINES_PAGE, MERGE_REQUEST_PIPELINES_PAGE_QUERY,
                MERGE_REQUEST_PIPELINES_TAB_OPTIONAL,
                mergeRequestPipelinesPageVariables(projectPath, iid, after))
                .map(Pipelines::mergeRequestPipelinesPageFrom);
    }

    /**
     * Each commit's first pipeline among a merge request's in GitLab's order (its merge request
     * pipelines first, then its branch's, each newest first), by the commit's SHA, for its
     * Commits tab's rows (#398).
     */
    public static Map<String, Summary> statusesBySha(MergeRequestPipelines pipelines) {
        return statusesBySha(pipelines.items);
    }

    /**
     * Each commit's first pipeline in a list of a merge request's pipelines in GitLab's order
     * from its start (MergeRequestPipelinesStore, #390), as {@link
     * #statusesBySha(MergeRequestPipelines)}.
     */
    static Map<String, Summary> statusesBySha(List<ListItem> items) {
        Map<String, Summary> out = new HashMap<>();
        for (ListItem item : items) {
            if (item.sha == null || out.containsKey(item.sha)) continue;
            Summary s = new Summary();
            s.id = item.id;
            s.iid = item.iid;
            s.path = item.path;
            s.ref = item.ref;
            s.detailedStatus = item.detailedStatus;
            out.put(item.sha, s);
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------
    // Commits' pipeline statuses (#398)
    // ---------------------------------------------------------------------------------------

    /**
     * As many commits as one query asks about: a page of the Commits list. Each is GitLab's
     * newest pipeline for the commit, {@code pipelines(sha:, first: 1)}, aliased per commit
     * (GitLab's complexity for 25, measured on GitLab 19.6 and gitlab.com: 204 with
     * {@code warnings}, under the signed-in limit of 250; 179 without, under the limit of 200
     * without a token). GitLab's {@code pipeline(sha:)} would be cheaper but answers the
     * commit's oldest pipeline.
     * <p>
     * Any ref, on purpose (maintainer's decision, #398): GitLab web's commit list shows each
     * commit's newest pipeline on the list's branch (Commit#latest_pipeline(ref)), so a commit
     * that also has a tag or merge request pipeline may show another status here. Adding
     * {@code ref: $ref} to each alias costs GitLab's complexity 229 (254 with warnings) for a
     * page, over the limit of 200 without a token and at the signed-in limit of 250, so it
     * would need a second request per page. The newest pipeline on any ref is also what the
     * commit's page shows (REST's last_pipeline), so the row and the page agree.
     */
    public static final int COMMIT_STATUS_BATCH = 25;

    /**
     * The query for {@code count} commits' newest pipelines: $path and $s0 … $s(count-1), the
     * commits' SHAs. {@code withWarnings}: also whether one that passed has warnings
     * (CiStatus.PIPELINE_FIELDS), as the merge request lists show it; only signed in, as it
     * doesn't fit GitLab's limit without a token. Neither field is deprecated.
     */
    static String commitStatusesQuery(int count, boolean withWarnings) {
        StringBuilder q = new StringBuilder("query($path: ID!");
        for (int i = 0; i < count; i++) {
            q.append(", $s").append(i).append(": String!");
        }
        q.append(") { project(fullPath: $path) {");
        String fields = withWarnings ? CiStatus.PIPELINE_FIELDS : "status";
        for (int i = 0; i < count; i++) {
            q.append(" c").append(i).append(": pipelines(sha: $s").append(i)
                    .append(", first: 1) { nodes { path ").append(fields).append(" } }");
        }
        return q.append(" } }").toString();
    }

    // The accounts (ServiceFactory.scopeKey) whose status query GitLab refused as too complex
    // with warnings: their requests went without a token, under the limit of 200
    private static final java.util.Set<String> sStatusesWithoutWarnings =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    /**
     * Whether the commit status query asks for warnings too ({@link #commitStatusesQuery}):
     * signed in, as before, unless GitLab refused it as too complex for this account since
     * the app started (#398), which only happens when the request goes without a token: 204
     * for 25 commits (211 with CommitPages' tags, 216 with their signatures) is over the
     * limit of 200 without one; without warnings 179 (186, 191) fits it.
     */
    public static boolean commitStatusesWithWarnings() {
        return commitStatusesWithWarnings(Gl4Application.get().isAuthorized(),
                com.gl4a.ServiceFactory.scopeKey());
    }

    /** {@link #commitStatusesWithWarnings()} for the account {@code scope}, signed in or not. */
    static boolean commitStatusesWithWarnings(boolean signedIn, String scope) {
        return signedIn && !sStatusesWithoutWarnings.contains(scope);
    }

    /** GitLab refused the status query with warnings as too complex: asked without them. */
    static void rememberCommitStatusesWithoutWarnings() {
        rememberCommitStatusesWithoutWarnings(com.gl4a.ServiceFactory.scopeKey());
    }

    static void rememberCommitStatusesWithoutWarnings(String scope) {
        DebugLogger.get().log(Gl4Application.LOG_TAG,
                "Commit statuses: too complex with warnings, asked without them");
        sStatusesWithoutWarnings.add(scope);
    }

    /** Whether GitLab refused a query as too complex (GraphQLLimits.isTooComplex). */
    static boolean refusedAsTooComplex(Throwable error) {
        return error instanceof com.gl4a.ApiRequestException
                && GraphQLLimits.isTooComplex(error.getMessage());
    }

    /** The variables for {@link #commitStatusesQuery}, for these SHAs. */
    static Map<String, Object> commitStatusesVariables(String projectPath, List<String> shas) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath);
        for (int i = 0; i < shas.size(); i++) {
            variables.put("s" + i, shas.get(i));
        }
        return variables;
    }

    /**
     * GitLab's answer to {@link #commitStatusesQuery}, by the commits' SHAs: only commits with
     * a pipeline the user may see are in it.
     */
    static Map<String, Summary> commitStatusesFrom(Map<String, Object> response,
            List<String> shas) {
        Map<String, Summary> out = new HashMap<>();
        Map<String, Object> project = child(child(response, "data"), "project");
        for (int i = 0; i < shas.size(); i++) {
            List<Map<String, Object>> found = nodes(child(project, "c" + i));
            if (found.isEmpty()) continue;
            Map<String, Object> node = found.get(0);
            CiStatus.Status status = CiStatus.Status.ofPipeline(node);
            String path = string(node, "path");
            if (status == null || path == null) continue;
            Summary s = new Summary();
            s.path = path;
            s.id = idOfPath(path);
            s.detailedStatus = status;
            out.put(shas.get(i), s);
        }
        return out;
    }

    /** The pipeline's ID at the end of GitLab's path for it ("/g/p/-/pipelines/12" → 12). */
    static long idOfPath(@Nullable String path) {
        if (path == null) return 0;
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        try {
            return Long.parseLong(p.substring(p.lastIndexOf('/') + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The SHAs, each once, in batches of {@link #COMMIT_STATUS_BATCH}. */
    static List<List<String>> commitBatches(List<String> shas) {
        List<String> unique = new ArrayList<>();
        for (String sha : shas) {
            if (sha != null && !sha.isEmpty() && !unique.contains(sha)) unique.add(sha);
        }
        List<List<String>> batches = new ArrayList<>();
        for (int i = 0; i < unique.size(); i += COMMIT_STATUS_BATCH) {
            batches.add(new ArrayList<>(unique.subList(i,
                    Math.min(unique.size(), i + COMMIT_STATUS_BATCH))));
        }
        return batches;
    }

    /**
     * Commits' newest pipelines in a project, by their SHAs: one query per
     * {@link #COMMIT_STATUS_BATCH} commits, so one for a page of the Commits list.
     */
    public static Single<Map<String, Summary>> loadCommitStatuses(String projectPath,
            List<String> shas) {
        List<List<String>> batches = commitBatches(shas);
        if (batches.isEmpty()) return Single.just(new HashMap<>());
        boolean signedIn = Gl4Application.get().isAuthorized();
        String scope = com.gl4a.ServiceFactory.scopeKey();
        return io.reactivex.Observable.fromIterable(batches)
                .concatMapSingle(batch -> loadCommitStatusBatch(projectPath, batch, signedIn,
                        scope))
                .reduce(new HashMap<String, Summary>(), (all, some) -> {
                    all.putAll(some);
                    return all;
                })
                .map(all -> (Map<String, Summary>) all);
    }

    /**
     * One batch's statuses. Whether it asks for warnings is decided as it's sent, so once a
     * batch was refused as too complex, the batches after it go without them at once, not
     * each refused and asked again (#398).
     */
    private static Single<Map<String, Summary>> loadCommitStatusBatch(String projectPath,
            List<String> batch, boolean signedIn, String scope) {
        return Single.defer(() -> {
            boolean withWarnings = commitStatusesWithWarnings(signedIn, scope);
            return WorkItemWidgets.graphQL(commitStatusesQuery(batch.size(), withWarnings),
                            commitStatusesVariables(projectPath, batch))
                    // Refused as too complex, so the request went without a token:
                    // remembered, asked again without warnings, which fits (#398)
                    .onErrorResumeNext(error -> {
                        if (!withWarnings || !refusedAsTooComplex(error)) {
                            return Single.error(error);
                        }
                        rememberCommitStatusesWithoutWarnings(scope);
                        return WorkItemWidgets.graphQL(
                                commitStatusesQuery(batch.size(), false),
                                commitStatusesVariables(projectPath, batch));
                    })
                    .map(response -> commitStatusesFrom(response, batch));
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
     * or Free server), once more without it, remembered for the server. When GitLab refuses it
     * as too complex (a server with lower limits, or a request that went without a token), once
     * more without it too, remembered for the account (its limit is the token's), as the
     * commits' statuses do (#398).
     */
    private static Single<Map<String, Object>> query(String what, String query, String optional,
            Map<String, Object> variables) {
        String key = withoutOptionalServerKey(ServiceFactory.currentServer(), what);
        String scopeKey = withoutOptionalScopeKey(ServiceFactory.scopeKey(), what);
        if (asksWithoutOptional(key, scopeKey)) {
            return statusGraphQL(String.format(query, ""), variables);
        }
        return statusGraphQL(String.format(query, optional), variables)
                .onErrorResumeNext(error -> {
                    String remember = withoutOptionalKey(error, key, scopeKey);
                    if (remember == null) return Single.error(error);
                    DebugLogger.get().log(Gl4Application.LOG_TAG, "CI " + what
                            + ": asked again without the optional fields"
                            + (remember.equals(key) ? "" : " (too complex)"));
                    sWithoutOptional.add(remember);
                    return statusGraphQL(String.format(query, ""), variables);
                });
    }

    /** Where a server is remembered to lack something of {@code what}'s optional part. */
    static String withoutOptionalServerKey(String server, String what) {
        return server + "|" + what;
    }

    /** Where an account is remembered to have {@code what}'s optional part refused. */
    static String withoutOptionalScopeKey(String scope, String what) {
        return "scope:" + scope + "|" + what;
    }

    /** What a merge request's Pipelines tab's page is asked as ({@link #query}). */
    public static final String MR_PIPELINES_PAGE = "mr-pipelines-page";

    /**
     * Whether {@code what} ({@link #MR_PIPELINES_PAGE}) is asked without its optional part on
     * this account's server: the server lacks one of its fields, or it was refused as too
     * complex for the account. A merge request's Pipelines tab's page is then asked without
     * its stages, so its rows shown before it comes don't keep their place (#390).
     */
    public static boolean asksWithoutOptional(String what) {
        return asksWithoutOptional(
                withoutOptionalServerKey(ServiceFactory.currentServer(), what),
                withoutOptionalScopeKey(ServiceFactory.scopeKey(), what));
    }

    static boolean asksWithoutOptional(String serverKey, String scopeKey) {
        return sWithoutOptional.contains(serverKey) || sWithoutOptional.contains(scopeKey);
    }

    /** Remembers to ask without the optional part, as a refusal does; for tests. */
    static void rememberWithoutOptional(String key) {
        sWithoutOptional.add(key);
    }

    /** Forgets {@link #rememberWithoutOptional}, for tests. */
    static void forgetWithoutOptional(String key) {
        sWithoutOptional.remove(key);
    }

    /**
     * After GitLab refused a query with its optional part: what to remember to ask without it
     * from now on, the server's key for a field it doesn't have, the account's for a refusal as
     * too complex; null for any other error, which isn't asked again.
     */
    @Nullable
    static String withoutOptionalKey(Throwable error, String serverKey, String scopeKey) {
        if (isMissingField(error)) return serverKey;
        if (refusedAsTooComplex(error)) return scopeKey;
        return null;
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

    /** A number GitLab gave, rounded; -1 without. */
    private static long longOf(@Nullable Object value) {
        return value instanceof Number ? Math.round(((Number) value).doubleValue()) : -1;
    }
}
