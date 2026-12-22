package com.gl4a.fragment;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.activities.PipelineActivity;
import com.gl4a.activities.UserActivity;
import com.gl4a.adapter.PipelineAdapter;
import com.gl4a.resolver.CiLinks;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AppFonts;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.Pipelines;
import com.gl4a.utils.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.reactivex.disposables.CompositeDisposable;

/**
 * One tab of a pipeline's page (#171), as on GitLab web:
 * <ul>
 * <li>Pipeline: GitLab's pipeline header at the top, as the issue page's description, then the
 * upstream pipeline, each stage (GitLab's status and name) with its jobs, parallel jobs
 * together in a row that opens and closes as GitLab's job group, and the downstream
 * pipelines at the end. A vertical list rather than GitLab's columns.</li>
 * <li>Jobs: every job, the failed ones first;</li>
 * <li>Failed jobs: the failed ones;</li>
 * <li>Tests: GitLab's test summary counts.</li>
 * </ul>
 * Everything comes with the page ({@link PipelineActivity#pageData}). Rows are built for what
 * is shown, never hidden, so nothing takes space it shouldn't (#157). A job opens its page,
 * a linked pipeline its own, through the app's link handling with GitLab's paths.
 */
public class PipelineTabFragment extends LoadingListFragmentBase {
    private static final String STATE_EXPANDED = "expanded_groups";

    public static PipelineTabFragment newInstance(int tab) {
        PipelineTabFragment f = new PipelineTabFragment();
        Bundle args = new Bundle();
        args.putInt("tab", tab);
        f.setArguments(args);
        return f;
    }

    private int mTab;
    private Pipelines.Pipeline mData;
    private final Set<String> mExpanded = new HashSet<>();
    private final Adapter mAdapter = new Adapter();
    private final CompositeDisposable mSubscriptions = new CompositeDisposable();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        mTab = requireArguments().getInt("tab");
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            ArrayList<String> expanded = savedInstanceState.getStringArrayList(STATE_EXPANDED);
            if (expanded != null) mExpanded.addAll(expanded);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putStringArrayList(STATE_EXPANDED, new ArrayList<>(mExpanded));
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onRecyclerViewInflated(RecyclerView view, LayoutInflater inflater) {
        super.onRecyclerViewInflated(view, inflater);
        view.setAdapter(mAdapter);
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setContentShown(false);
        FragmentActivity activity = getActivity();
        if (activity instanceof PipelineActivity) {
            mSubscriptions.add(((PipelineActivity) activity).pageData()
                    .subscribe(this::bind, error -> { }));
        }
    }

    @Override
    public void onRefresh() {
        // The page loads everything again and hands it over (pageData)
        if (getView() == null) return;
        setContentShown(false);
    }

    @Override
    public void onDestroyView() {
        mSubscriptions.clear();
        super.onDestroyView();
    }

    @Override
    protected int getEmptyTextResId() {
        switch (mTab) {
            case CiLinks.TAB_FAILED: return R.string.pipeline_no_failed_jobs;
            case CiLinks.TAB_TESTS: return R.string.pipeline_no_tests;
            default: return R.string.pipeline_no_jobs;
        }
    }

    private void bind(Pipelines.Pipeline data) {
        if (getView() == null) return;
        mData = data;
        rebuild();
        setContentShown(true);
        updateEmptyState();
    }

    // ---------------------------------------------------------------------------------------
    // The rows
    // ---------------------------------------------------------------------------------------

    private static final int TYPE_SUMMARY = 0;
    private static final int TYPE_SECTION = 1;
    private static final int TYPE_JOB = 2;
    private static final int TYPE_GROUP = 3;
    private static final int TYPE_LINKED = 4;
    private static final int TYPE_NOTE = 5;

    private static final class Row {
        final int type;
        @Nullable final Object item;
        @Nullable final CharSequence text;
        @Nullable final CiStatus.Status status;

        Row(int type, @Nullable Object item, @Nullable CharSequence text,
                @Nullable CiStatus.Status status) {
            this.type = type;
            this.item = item;
            this.text = text;
            this.status = status;
        }
    }

    private final List<Row> mRows = new ArrayList<>();

    private void rebuild() {
        mRows.clear();
        Pipelines.Pipeline p = mData;
        if (p != null) {
            switch (mTab) {
                case CiLinks.TAB_PIPELINE:
                    buildPipeline(p);
                    break;
                case CiLinks.TAB_JOBS:
                    buildJobs(p);
                    break;
                case CiLinks.TAB_FAILED:
                    for (Pipelines.Job job : p.failedJobs()) {
                        mRows.add(new Row(TYPE_JOB, job, null, job.detailedStatus));
                    }
                    break;
                case CiLinks.TAB_TESTS:
                    buildTests(p);
                    break;
            }
        }
        mAdapter.notifyDataSetChanged();
    }

    private void buildPipeline(Pipelines.Pipeline p) {
        mRows.add(new Row(TYPE_SUMMARY, p, null, null));
        if (p.upstream != null) {
            mRows.add(new Row(TYPE_SECTION, null, getString(R.string.pipeline_upstream), null));
            mRows.add(new Row(TYPE_LINKED, p.upstream, null, p.upstream.detailedStatus));
        }
        for (Pipelines.Stage stage : p.stages) {
            mRows.add(new Row(TYPE_SECTION, null, stage.name, stage.detailedStatus));
            for (Pipelines.Group group : stage.groups) {
                if (group.jobs.size() == 1) {
                    Pipelines.Job job = group.jobs.get(0);
                    mRows.add(new Row(TYPE_JOB, job, null, job.detailedStatus));
                    continue;
                }
                // Parallel jobs: one row, opened to show each, as GitLab's job group
                mRows.add(new Row(TYPE_GROUP, group, stage.name, group.detailedStatus));
                if (mExpanded.contains(groupKey(stage.name, group))) {
                    for (Pipelines.Job job : group.jobs) {
                        mRows.add(new Row(TYPE_JOB, job, null, job.detailedStatus));
                    }
                }
            }
        }
        if (!p.downstream.isEmpty()) {
            mRows.add(new Row(TYPE_SECTION, null, getString(R.string.pipeline_downstream),
                    null));
            for (Pipelines.Linked linked : p.downstream) {
                mRows.add(new Row(TYPE_LINKED, linked, null, linked.detailedStatus));
            }
        }
    }

    private void buildJobs(Pipelines.Pipeline p) {
        List<Pipelines.Job> jobs = p.jobs();
        // The failed ones first, then in the stages' order
        List<Pipelines.Job> ordered = new ArrayList<>(jobs.size());
        for (Pipelines.Job job : jobs) {
            if (job.isFailed()) ordered.add(job);
        }
        for (Pipelines.Job job : jobs) {
            if (!job.isFailed()) ordered.add(job);
        }
        for (Pipelines.Job job : ordered) {
            mRows.add(new Row(TYPE_JOB, job, null, job.detailedStatus));
        }
        // GitLab counts more than one answer holds (a stage with more than 100 jobs)
        if (!jobs.isEmpty() && p.jobCount > jobs.size()) {
            mRows.add(new Row(TYPE_NOTE, null, getString(R.string.pipeline_jobs_shown,
                    jobs.size(), p.jobCount), null));
        }
    }

    private void buildTests(Pipelines.Pipeline p) {
        Pipelines.TestSummary t = p.testSummary;
        if (t == null || t.count == 0) return;
        mRows.add(new Row(TYPE_NOTE, null, getString(R.string.pipeline_tests_counts, t.count,
                t.failed, t.error), null));
        // GitLab's success rate: of the tests that ran (skipped ones left out)
        int ran = t.count - t.skipped;
        int rate = ran > 0 ? Math.round(t.success * 100f / ran) : 0;
        mRows.add(new Row(TYPE_NOTE, null, getString(R.string.pipeline_tests_rate, rate,
                CiStatus.clock(Math.round(t.time), true)), null));
    }

    private static String groupKey(String stage, Pipelines.Group group) {
        return stage + "\n" + group.name;
    }

    private void toggle(String key) {
        if (!mExpanded.remove(key)) mExpanded.add(key);
        rebuild();
    }

    private void openPath(@Nullable String path) {
        FragmentActivity activity = getActivity();
        String url = Pipelines.webUrl(path);
        if (activity == null || url == null) return;
        // Through the app's link handling, so it opens where every link to it opens
        IntentUtils.openLinkInternallyOrExternally(activity, Uri.parse(url));
    }

    private static class Holder extends RecyclerView.ViewHolder {
        Holder(View view) {
            super(view);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override
        public int getItemCount() {
            return mRows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return mRows.get(position).type;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            int layout;
            switch (viewType) {
                case TYPE_SUMMARY: layout = R.layout.pipeline_summary; break;
                case TYPE_SECTION: layout = R.layout.row_ci_section; break;
                case TYPE_NOTE: layout = R.layout.row_ci_note; break;
                default: layout = R.layout.row_ci_job; break;
            }
            View view = inflater.inflate(layout, parent, false);
            // A job's row as the pipeline lists' rows: other lists' title and info line (#379)
            if (layout == R.layout.row_ci_job) PipelineAdapter.setListRowText(view);
            return new Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Row row = mRows.get(position);
            View view = holder.itemView;
            switch (row.type) {
                case TYPE_SUMMARY:
                    bindSummary(view, (Pipelines.Pipeline) row.item);
                    break;
                case TYPE_SECTION: {
                    ImageView icon = view.findViewById(R.id.iv_status);
                    icon.setVisibility(row.status != null ? View.VISIBLE : View.GONE);
                    if (row.status != null) CiStatus.bindIcon(icon, row.status);
                    ((TextView) view.findViewById(R.id.tv_title)).setText(row.text);
                    break;
                }
                case TYPE_NOTE:
                    ((TextView) view.findViewById(R.id.tv_note)).setText(row.text);
                    break;
                case TYPE_GROUP:
                    bindGroup(view, (Pipelines.Group) row.item, String.valueOf(row.text));
                    break;
                case TYPE_LINKED:
                    bindLinked(view, (Pipelines.Linked) row.item);
                    break;
                default:
                    bindJob(view, (Pipelines.Job) row.item);
                    break;
            }
        }
    }

    private void bindJob(View view, Pipelines.Job job) {
        CiStatus.bindIcon(view.findViewById(R.id.iv_status), job.detailedStatus);
        ((TextView) view.findViewById(R.id.tv_name)).setText(job.name);
        ((TextView) view.findViewById(R.id.tv_extra)).setText(
                getString(R.string.pipeline_job_extra, job.id,
                        job.stage != null ? job.stage : ""));
        TextView duration = view.findViewById(R.id.tv_duration);
        duration.setVisibility(job.duration >= 0 ? View.VISIBLE : View.GONE);
        if (job.duration >= 0) duration.setText(CiStatus.clock(job.duration, true));
        view.findViewById(R.id.iv_expand).setVisibility(View.GONE);
        view.setOnClickListener(v -> openPath(job.webPath));
    }

    private void bindGroup(View view, Pipelines.Group group, String stage) {
        CiStatus.bindIcon(view.findViewById(R.id.iv_status), group.detailedStatus);
        ((TextView) view.findViewById(R.id.tv_name)).setText(group.name);
        ((TextView) view.findViewById(R.id.tv_extra)).setText(getResources()
                .getQuantityString(R.plurals.pipeline_job_count, group.size, group.size));
        view.findViewById(R.id.tv_duration).setVisibility(View.GONE);
        String key = groupKey(stage, group);
        ImageView expand = view.findViewById(R.id.iv_expand);
        expand.setVisibility(View.VISIBLE);
        expand.setImageResource(mExpanded.contains(key) ? R.drawable.collapse
                : R.drawable.expand);
        view.setOnClickListener(v -> toggle(key));
    }

    private void bindLinked(View view, Pipelines.Linked linked) {
        CiStatus.bindIcon(view.findViewById(R.id.iv_status), linked.detailedStatus);
        String name = !TextUtils.isEmpty(linked.name) ? linked.name
                : !TextUtils.isEmpty(linked.sourceJob) ? linked.sourceJob
                : linked.projectName;
        ((TextView) view.findViewById(R.id.tv_name)).setText(name);
        // GitLab's kind: parent above, child in the same project, multi-project elsewhere
        String project = mData != null ? mData.projectPath() : null;
        int kind = linked == (mData != null ? mData.upstream : null)
                ? R.string.pipeline_linked_parent
                : project != null && project.equals(linked.projectPath)
                ? R.string.pipeline_linked_child : R.string.pipeline_linked_multi_project;
        String extra = getString(R.string.pipeline_linked_extra, linked.id, getString(kind));
        if (linked.projectName != null && (project == null
                || !project.equals(linked.projectPath))) {
            extra = extra + " · " + linked.projectName;
        }
        ((TextView) view.findViewById(R.id.tv_extra)).setText(extra);
        view.findViewById(R.id.tv_duration).setVisibility(View.GONE);
        view.findViewById(R.id.iv_expand).setVisibility(View.GONE);
        view.setOnClickListener(v -> openPath(linked.path));
    }

    /** GitLab's pipeline header, in its order and words (pipeline_header.vue). */
    private void bindSummary(View view, Pipelines.Pipeline p) {
        Context context = view.getContext();
        CharSequence created = StringUtils.formatRelativeTime(context, p.createdAt, true);
        CharSequence finished = p.finishedAt != null
                ? StringUtils.formatRelativeTime(context, p.finishedAt, true) : null;
        ImageView avatar = view.findViewById(R.id.iv_avatar);
        View createdRow = view.findViewById(R.id.created_row);
        TextView createdText = view.findViewById(R.id.tv_created);
        String when = created != null ? created.toString() : "";
        if (p.user != null) {
            avatar.setVisibility(View.VISIBLE);
            AvatarHandler.assignAvatar(avatar, p.user);
            CharSequence who = ApiHelpers.getUserNameWithLogin(context, p.user);
            android.text.SpannableStringBuilder line = new android.text.SpannableStringBuilder();
            String template = finished != null
                    ? getString(R.string.pipeline_created_finished, when, "\u0000",
                            finished.toString())
                    : getString(R.string.pipeline_created, when, "\u0000");
            int at = template.indexOf('\u0000');
            line.append(template.substring(0, at)).append(who)
                    .append(template.substring(at + 1));
            createdText.setText(line);
            createdRow.setOnClickListener(v -> {
                android.content.Intent intent = UserActivity.makeIntent(context, p.user);
                if (intent != null) startActivity(intent);
            });
        } else {
            avatar.setVisibility(View.GONE);
            createdText.setText(finished != null
                    ? getString(R.string.pipeline_created_finished_no_user, when,
                            finished.toString())
                    : getString(R.string.pipeline_created_no_user, when));
            createdRow.setOnClickListener(null);
            createdRow.setClickable(false);
        }

        TextView commit = view.findViewById(R.id.tv_commit);
        String shortId = com.gl4a.utils.CommitIds.shortId(p.commitShortId, p.sha);
        if (shortId != null) {
            commit.setVisibility(View.VISIBLE);
            android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(
                    getString(R.string.pipeline_for_commit, ""));
            int start = text.length();
            text.append(shortId);
            text.setSpan(AppFonts.monospaceSpan(), start,
                    text.length(), 0);
            text.setSpan(new android.text.style.ForegroundColorSpan(
                    com.gl4a.utils.UiUtils.resolveColor(context, android.R.attr.textColorLink)),
                    start, text.length(), 0);
            if (!TextUtils.isEmpty(p.commitTitle)) text.append(' ').append(p.commitTitle);
            commit.setText(text);
            commit.setOnClickListener(v -> openPath(p.commitWebPath));
            // A long press: copy its short or full ID (#398)
            com.gl4a.utils.CommitIds.copyOnLongPress(commit,
                    p.commitSha != null ? p.commitSha : p.sha);
        } else {
            commit.setVisibility(View.GONE);
        }

        TextView ref = view.findViewById(R.id.tv_ref);
        if (!TextUtils.isEmpty(p.ref)) {
            ref.setVisibility(View.VISIBLE);
            ref.setText(p.ref);
            ref.setCompoundDrawablesWithIntrinsicBounds("tag".equals(p.type)
                    ? R.drawable.ci_tag_small : R.drawable.ci_branch_small, 0, 0, 0);
            String project = p.projectPath();
            // GitLab links the ref to its commits; a merge request's ref is the MR's
            ref.setOnClickListener(project == null || p.mergeRequestIid != null ? null
                    : v -> openPath("/" + project + "/-/commits/" + Uri.encode(p.ref, "/")));
        } else {
            ref.setVisibility(View.GONE);
        }

        TextView mr = view.findViewById(R.id.tv_merge_request);
        if (p.mergeRequestIid != null) {
            mr.setVisibility(View.VISIBLE);
            mr.setText("!" + p.mergeRequestIid + (p.mergeRequestTitle != null
                    ? " " + p.mergeRequestTitle : ""));
            mr.setOnClickListener(v -> openPath(p.mergeRequestWebPath));
        } else {
            mr.setVisibility(View.GONE);
        }

        bindBadges(view, p);

        ((TextView) view.findViewById(R.id.tv_jobs)).setText(getResources()
                .getQuantityString(R.plurals.pipeline_job_count, p.jobCount, p.jobCount));
        TextView duration = view.findViewById(R.id.tv_duration);
        long queued = Math.max(0, p.queuedDuration);
        if ("RUNNING".equals(p.status)) {
            duration.setVisibility(View.VISIBLE);
            duration.setText(getString(R.string.pipeline_in_progress, queued));
        } else if (p.isFinished() && p.duration > 0) {
            duration.setVisibility(View.VISIBLE);
            duration.setText(getString(R.string.pipeline_duration,
                    CiStatus.inWords(context, p.duration), queued));
        } else {
            duration.setVisibility(View.GONE);
        }

        TextView failure = view.findViewById(R.id.tv_failure);
        failure.setVisibility(!TextUtils.isEmpty(p.failureReason) ? View.VISIBLE : View.GONE);
        failure.setText(p.failureReason);
    }

    /** GitLab's header badges (header_badges.vue), in its order. */
    private void bindBadges(View view, Pipelines.Pipeline p) {
        LinearLayout badges = view.findViewById(R.id.badges);
        badges.removeAllViews();
        addBadge(badges, com.gl4a.utils.PipelineSources.isSchedule(p.source),
                R.string.pipeline_badge_scheduled,
                CiStatus.Variant.INFO);
        addBadge(badges, p.trigger, R.string.pipeline_badge_trigger, CiStatus.Variant.INFO);
        addBadge(badges, p.child, R.string.pipeline_badge_child, CiStatus.Variant.INFO);
        addBadge(badges, p.latest, R.string.pipeline_badge_latest, CiStatus.Variant.SUCCESS);
        addBadge(badges, "MERGE_TRAIN".equals(p.mergeRequestEventType),
                R.string.pipeline_badge_merge_train, CiStatus.Variant.INFO);
        addBadge(badges, p.yamlErrors, R.string.pipeline_badge_yaml_invalid,
                CiStatus.Variant.DANGER);
        addBadge(badges, !TextUtils.isEmpty(p.failureReason), R.string.pipeline_badge_error,
                CiStatus.Variant.DANGER);
        addBadge(badges, "AUTO_DEVOPS_SOURCE".equals(p.configSource),
                R.string.pipeline_badge_auto_devops, CiStatus.Variant.INFO);
        addBadge(badges, "DETACHED".equals(p.mergeRequestEventType),
                R.string.pipeline_badge_merge_request, CiStatus.Variant.INFO);
        addBadge(badges, "MERGED_RESULT".equals(p.mergeRequestEventType),
                R.string.pipeline_badge_merged_results, CiStatus.Variant.INFO);
        addBadge(badges, "branch".equals(p.type), R.string.pipeline_badge_branch,
                CiStatus.Variant.INFO);
        addBadge(badges, "tag".equals(p.type), R.string.pipeline_badge_tag,
                CiStatus.Variant.INFO);
        addBadge(badges, p.stuck, R.string.pipeline_badge_stuck, CiStatus.Variant.WARNING);
        view.findViewById(R.id.badges_scroll).setVisibility(badges.getChildCount() > 0
                ? View.VISIBLE : View.GONE);
    }

    private void addBadge(LinearLayout badges, boolean shown, int text,
            CiStatus.Variant variant) {
        if (!shown) return;
        TextView badge = new TextView(badges.getContext());
        // In GitLab Sans, as the rest of the app (#379)
        AppFonts.setTextAppearance(badge, R.style.TextAppearance_VerySmall);
        CiStatus.bindBadge(badge, getString(text), variant);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Math.round(4 * getResources().getDisplayMetrics().density);
        badges.addView(badge, lp);
    }
}
