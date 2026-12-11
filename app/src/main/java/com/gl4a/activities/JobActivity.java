package com.gl4a.activities;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.appcompat.view.ContextThemeWrapper;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.resolver.CiLinks;
import com.gl4a.utils.BookmarkActions;
import com.gl4a.utils.CiStatus;
import com.gl4a.utils.DebugLogger;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.JobLog;
import com.gl4a.utils.Pipelines;
import com.gl4a.utils.ProjectTitles;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.UiUtils;

import java.util.Locale;

import io.reactivex.Single;

/**
 * A CI job's page (#171): "Job #34" and the project in the toolbar; GitLab's status badge and
 * the job's name in the issue page's header line; then, in the app's web viewer, GitLab's job
 * details (stage, durations, runner, tags, pipeline, commit) and its log as GitLab web shows
 * it: GitLab's colours and collapsible sections (the shared {@link JobLog} converter), its last
 * 500 KiB with "Showing last … of log." and Show complete raw for the rest. The log is
 * GitLab's terminal box, the same in both themes, dark on white when printed, with GitLab's
 * dark log bar on top (sticky while the box is on screen), as job_log_top_bar.vue: its note
 * on the left from GitLab's md width ("Showing last …", "Log timestamps in UTC." with the
 * times), then GitLab's search box with Scroll to previous / next result (on a phone a Search
 * button that opens it), Show complete raw (back shows the log again), Scroll to top / bottom
 * (disabled at the top / bottom), Wrap lines (the file viewer's setting; GitLab's bar has
 * none) and Show full screen (only the log, without the header line, details or system bars;
 * back or the bar's Exit full screen leaves it), all with GitLab's icons. The log opens at its
 * end as GitLab's, or at the line a link points to (#L120); the line at the top stays there
 * on rotation and when lines wrap. In ⋯ Share, Open in browser, Bookmark, Show timestamps (a
 * log with the runner's timestamps; kept for all jobs) and Print. Read-only: a manual job is
 * never run from here (no Run or Play), nor is anything retried, cancelled or erased.
 */
public class JobActivity extends WebViewerActivity {
    /**
     * @param projectPath the project's full path, as in the job's address
     * @param id the job's ID, as in its address (/-/jobs/34)
     */
    public static Intent makeIntent(Context context, String projectPath, long id) {
        return makeIntent(context, projectPath, id, 0);
    }

    /**
     * @param line the log's line a link points to (/-/jobs/34#L120), where the log opens, as
     *             on GitLab; 0 for none (the log opens at its end)
     */
    public static Intent makeIntent(Context context, String projectPath, long id, int line) {
        return new Intent(context, JobActivity.class)
                .putExtra("path", projectPath)
                .putExtra("id", id)
                .putExtra("line", line);
    }

    private static final int ID_LOADER_JOB = 0;
    // "Show complete raw": a link in the page, handled here
    private static final String COMPLETE_RAW_URL = "octolab-job:complete-raw";
    private static final String STATE_FULL_SCREEN = "full_screen";
    // Show timestamps, kept for all jobs as Wrap lines is
    private static final String PREF_TIMESTAMPS = "job_log_timestamps";
    // The page's name for the log bar's buttons (LogBar)
    private static final String LOG_BAR = "JobLogBar";

    private String mPath;
    private long mId;
    // The log's line a link points to, 0 for none
    private int mLine;
    private View mHeader;
    @Nullable private Pipelines.JobDetails mJob;
    @Nullable private Pipelines.Log mLog;
    private boolean mLogFailed;
    private boolean mLogHasTimestamps;
    // Whether the whole log is asked for, shown as plain text (Show complete raw)
    private boolean mComplete;
    // The log's end, kept while the complete raw log shows: back shows it again, as back
    // from GitLab's raw page does, with no request
    @Nullable private Pipelines.Log mTailLog;
    private OnBackPressedCallback mLeaveRawOnBack;
    // GitLab's Show full screen: only the log; kept across rotation
    private boolean mFullScreen;
    private OnBackPressedCallback mExitFullScreenOnBack;

    /** The job with its log; the log may fail without the page failing. */
    private static final class Data {
        final Pipelines.JobDetails job;
        @Nullable final Pipelines.Log log;
        final boolean logFailed;

        Data(Pipelines.JobDetails job, @Nullable Pipelines.Log log, boolean logFailed) {
            this.job = job;
            this.log = log;
            this.logFailed = logFailed;
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The issue page's header line: the status and the job's name
        mHeader = LayoutInflater.from(new ContextThemeWrapper(this, R.style.HeaderTheme))
                .inflate(R.layout.ci_header, null);
        mHeader.setVisibility(View.GONE);
        addHeaderView(mHeader, false);
        mLeaveRawOnBack = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                leaveCompleteRaw();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, mLeaveRawOnBack);
        // Added after it, so asked first: back leaves full screen, then the raw log
        mExitFullScreenOnBack = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                setFullScreen(false);
            }
        };
        getOnBackPressedDispatcher().addCallback(this, mExitFullScreenOnBack);
        // The log bar's buttons, in the page; before it first loads
        addPageInterface(new LogBar(), LOG_BAR);
        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_FULL_SCREEN)) {
            setFullScreen(true);
        }
        loadJob(false);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_FULL_SCREEN, mFullScreen);
    }

    /**
     * GitLab's Show full screen: only the log, the header line, details and system bars
     * hidden (a swipe shows the bars briefly); the toolbar stays, and the log bar on top with
     * its Exit full screen.
     */
    private void setFullScreen(boolean fullScreen) {
        mFullScreen = fullScreen;
        mHeader.setVisibility(!fullScreen && mJob != null ? View.VISIBLE : View.GONE);
        UiUtils.setSystemBarsHidden(this, fullScreen, false);
        // The line at the top stays there (the page's logClass)
        runPageScript("logClass('full'," + fullScreen + ")");
        mExitFullScreenOnBack.setEnabled(fullScreen);
    }

    /** The log bar's buttons in the page; called off the main thread, so posted to it. */
    private final class LogBar {
        @JavascriptInterface
        public void wrap() {
            runOnUiThread(JobActivity.this::toggleLineWrapping);
        }

        @JavascriptInterface
        public void fullScreen() {
            runOnUiThread(() -> setFullScreen(!mFullScreen));
        }

        /** GitLab's Show complete raw button. */
        @JavascriptInterface
        public void completeRaw() {
            runOnUiThread(JobActivity.this::showCompleteRaw);
        }

        /** A search's count, as GitLab's toast tells it. */
        @JavascriptInterface
        public void searched(int count, String term) {
            runOnUiThread(() -> Toast.makeText(JobActivity.this, count > 0
                    ? getResources().getQuantityString(R.plurals.job_log_results, count, count,
                            term)
                    : getString(R.string.job_log_no_results), Toast.LENGTH_SHORT).show());
        }
    }

    /** The whole log as plain text (Show complete raw), opening at its top as GitLab's. */
    private void showCompleteRaw() {
        if (mComplete) return;
        mTailLog = mLog;
        mComplete = true;
        mLeaveRawOnBack.setEnabled(true);
        setContentShown(false);
        loadJob(true);
    }

    /** Back from the complete raw log: the log's end as before, with no request. */
    private void leaveCompleteRaw() {
        mComplete = false;
        mLeaveRawOnBack.setEnabled(false);
        if (mTailLog == null || mJob == null) {
            setContentShown(false);
            loadJob(true);
            return;
        }
        mLog = mTailLog;
        mTailLog = null;
        mLogFailed = false;
        mLogHasTimestamps = JobLog.hasTimestamps(mLog.text);
        setContentShown(false);
        onDataReady();
    }

    @Override
    protected void setContentShown(boolean shown) {
        super.setContentShown(shown);
        // Where the log opens, once the page has its size
        if (shown) runPageScript("window.jobLog&&jobLog.place()");
    }

    private boolean showTimestamps() {
        return getPrefs().getBoolean(PREF_TIMESTAMPS, false);
    }

    @Override
    protected void onInitExtras(Bundle extras) {
        super.onInitExtras(extras);
        mPath = extras.getString("path");
        mId = extras.getLong("id");
        mLine = extras.getInt("line");
    }

    @Nullable
    @Override
    protected String getActionBarTitle() {
        return getString(R.string.job_title, mId);
    }

    @Nullable
    @Override
    protected String getActionBarSubtitle() {
        return ProjectTitles.project(this, mPath);
    }

    @Override
    protected boolean canSwipeToRefresh() {
        return true;
    }

    @Override
    public void onRefresh() {
        setContentShown(false);
        loadJob(true);
        super.onRefresh();
    }

    @Override
    protected Intent navigateUp() {
        if (mJob != null && mJob.pipelineId > 0) {
            String project = Pipelines.projectOf(mJob.pipelinePath);
            return PipelineActivity.makeIntent(this, project != null ? project : mPath,
                    mJob.pipelineId, CiLinks.TAB_PIPELINE);
        }
        return null;
    }

    private void loadJob(boolean force) {
        final boolean complete = mComplete;
        Pipelines.loadJob(mPath, mId)
                .flatMap(job -> Single.fromCallable(() -> {
                    if (job.projectId <= 0 || job.erasedAt != null) {
                        return new Data(job, null, false);
                    }
                    try {
                        return new Data(job, Pipelines.loadLog(job.projectId, job.id,
                                complete ? Pipelines.LOG_COMPLETE_MAX_BYTES
                                        : Pipelines.LOG_TAIL_BYTES, force), false);
                    } catch (Exception e) {
                        // A refused or failed log leaves the details; the page says so
                        DebugLogger.get().error(Gl4Application.LOG_TAG, "Job log failed", e);
                        return new Data(job, null, true);
                    }
                }))
                .compose(makeLoaderSingle(ID_LOADER_JOB, force))
                .subscribe(data -> {
                    mJob = data.job;
                    mLog = data.log;
                    mLogFailed = data.logFailed;
                    mLogHasTimestamps = data.log != null
                            && JobLog.hasTimestamps(data.log.text);
                    bindHeader();
                    onDataReady();
                }, this::handleLoadFailure);
    }

    private void bindHeader() {
        CiStatus.bindPill(mHeader.findViewById(R.id.tv_state), mJob.detailedStatus);
        ((TextView) mHeader.findViewById(R.id.tv_title)).setText(mJob.name);
        mHeader.setVisibility(mFullScreen ? View.GONE : View.VISIBLE);
    }

    @Override
    protected String getDocumentTitle() {
        return mJob != null ? mJob.name : getString(R.string.job_title, mId);
    }

    @Override
    protected void handleUrlLoad(Uri uri) {
        if (COMPLETE_RAW_URL.equals(uri.toString())) {
            showCompleteRaw();
            return;
        }
        super.handleUrlLoad(uri);
    }

    // ---------------------------------------------------------------------------------------
    // The page
    // ---------------------------------------------------------------------------------------

    @Override
    protected String generateHtml(String cssTheme, boolean addTitleHeader) {
        boolean dark = DARK_CSS_THEME.equals(cssTheme);
        // On paper dark on white, whatever the theme (the dark theme's text came out faint)
        boolean print = PRINT_CSS_THEME.equals(cssTheme);
        Pipelines.JobDetails job = mJob;
        StringBuilder html = new StringBuilder();
        html.append("<html><head><style>")
                .append("body{font-family:sans-serif;font-size:14px;margin:12px 16px;color:")
                .append(print ? "#000"
                        : hex(UiUtils.resolveColor(this, android.R.attr.textColorPrimary)))
                .append("}a{color:")
                .append(print ? "#1068bf"
                        : hex(UiUtils.resolveColor(this, android.R.attr.textColorLink)))
                .append(";text-decoration:none}")
                .append(".details{border-collapse:collapse;margin-bottom:12px}")
                .append(".details td{padding:2px 12px 2px 0;vertical-align:top}")
                .append(".details td:first-child{font-weight:bold;white-space:nowrap}")
                .append(".mono{font-family:monospace}")
                .append(".tag{display:inline-block;padding:0 8px;margin:0 4px 2px 0;")
                .append("border-radius:10px;font-size:12px;background:")
                .append(dark ? "#4c4b51" : "#ececef").append("}")
                .append(".note{margin:8px 0;color:")
                .append(print ? "#535158"
                        : hex(UiUtils.resolveColor(this, android.R.attr.textColorSecondary)))
                .append("}.failure{margin:8px 0;color:")
                .append(dark ? "#fc7988" : "#ac203a").append('}')
                // Log timestamps in UTC., with Show timestamps (printed: no bar, so a note)
                .append(".utc{display:none}.ts .utc{display:block}")
                // Full screen: only the log with its bar, edge to edge on its own background
                .append(".full{margin:0;background:").append(JobLog.LOG_BACKGROUND)
                .append("}.full .details,.full .started,.full .failure,.full h2{display:none}")
                .append(".full .note{margin:0;padding:8px 16px;color:#a4a3a8}")
                .append(".full .logbox{margin:0;border:0;border-radius:0}")
                .append(".full .logbar,.full .logscroll{border-radius:0}")
                .append(".full .log{min-height:100vh}")
                .append(JobLog.css())
                .append(print ? JobLog.printCss() : "")
                // A class of the page on or off (Wrap lines, Show timestamps, full screen),
                // the log's line at the top kept there once the log's script runs
                .append("</style><script>window.logClass=function(n,o){var f=function(){")
                .append("document.body.classList.toggle(n,!!o);};")
                .append("if(window.jobLog)jobLog.keep(f);else f();};")
                .append("window.applyLineWrapping=function(e){logClass('wrap',e);};")
                .append("</script></head>");
        // Wrap lines, Show timestamps and full screen as chosen, from the start; printed lines
        // always wrap, so none is cut off at the page's edge
        StringBuilder classes = new StringBuilder();
        if (print || shouldWrapLines()) classes.append("wrap ");
        if (showTimestamps()) classes.append("ts ");
        if (!print && mFullScreen) classes.append("full");
        html.append("<body class='").append(classes.toString().trim()).append("'>");
        if (addTitleHeader) {
            html.append("<h2>").append(TextUtils.htmlEncode(getDocumentTitle())).append("</h2>");
        }
        if (job == null) return html.append("</body></html>").toString();
        appendDetails(html, job);
        if (!TextUtils.isEmpty(job.failureMessage)) {
            html.append("<div class='failure'>").append(TextUtils.htmlEncode(job.failureMessage))
                    .append("</div>");
        }
        appendLog(html, job, print);
        if (!print) {
            // Where the log opens: at the line a link points to, else at its end as GitLab
            // web's; the complete raw log at its top, as GitLab's raw page
            html.append("<script>window.jobLogCfg={line:").append(mComplete ? 0 : mLine)
                    .append(",top:").append(mComplete).append("};")
                    .append(JobLog.script()).append("</script>");
        }
        html.append("</body></html>");
        return html.toString();
    }

    /** GitLab's job sidebar, in its order and words. */
    private void appendDetails(StringBuilder html, Pipelines.JobDetails job) {
        html.append("<table class='details'>");
        row(html, R.string.job_stage, escape(job.stage));
        if (job.duration >= 0) {
            row(html, job.isFinished() ? R.string.job_duration : R.string.job_elapsed_time,
                    escape(CiStatus.inWords(this, job.duration)));
        }
        if (job.finishedAt != null) {
            row(html, R.string.job_finished, escape(relative(job.finishedAt)));
        }
        if (job.erasedAt != null) row(html, R.string.job_erased, escape(relative(job.erasedAt)));
        if (job.queuedDuration >= 0) {
            row(html, R.string.job_queued, escape(CiStatus.inWords(this, job.queuedDuration)));
        }
        if (job.runnerId > 0) {
            String runner = "#" + job.runnerId
                    + (job.runnerShortSha != null ? " (" + job.runnerShortSha + ")" : "")
                    + (!TextUtils.isEmpty(job.runnerDescription)
                            ? " " + job.runnerDescription : "");
            row(html, R.string.job_runner, escape(runner));
        }
        if (job.source != null) row(html, R.string.job_source, escape(sourceName(job.source)));
        if (job.coverage != null) row(html, R.string.job_coverage, escape(job.coverage + "%"));
        if (!job.tags.isEmpty()) {
            StringBuilder tags = new StringBuilder();
            for (String tag : job.tags) {
                tags.append("<span class='tag'>").append(TextUtils.htmlEncode(tag))
                        .append("</span>");
            }
            row(html, R.string.job_tags, tags.toString());
        }
        if (job.pipelineId > 0) {
            String text = job.refName != null
                    ? getString(R.string.job_pipeline_for, job.pipelineId, job.refName)
                    : "#" + job.pipelineId;
            row(html, R.string.job_pipeline, link(job.pipelinePath, text));
        }
        if (job.shortSha != null) {
            String text = "<span class='mono'>" + TextUtils.htmlEncode(job.shortSha) + "</span>"
                    + (job.commitTitle != null ? " " + TextUtils.htmlEncode(job.commitTitle)
                            : "");
            String url = Pipelines.webUrl(job.commitPath);
            row(html, R.string.job_commit, url != null
                    ? "<a href='" + TextUtils.htmlEncode(url) + "'>" + text + "</a>" : text);
        }
        html.append("</table>");
        String started = job.startedAt != null
                ? getString(R.string.job_started, relative(job.startedAt))
                : job.createdAt != null ? getString(R.string.job_created, relative(job.createdAt))
                : null;
        if (started != null) {
            html.append("<div class='note started'>").append(TextUtils.htmlEncode(started))
                    .append("</div>");
        }
    }

    /**
     * The log, or why there's none; a long one's end, as GitLab web's; in its box with
     * GitLab's log bar on top, or on paper without the bar.
     */
    private void appendLog(StringBuilder html, Pipelines.JobDetails job, boolean print) {
        if (job.erasedAt != null) {
            note(html, getString(R.string.job_log_erased));
            return;
        }
        if (mLogFailed) {
            note(html, getString(R.string.job_log_failed));
            return;
        }
        Pipelines.Log log = mLog;
        if (log == null || log.text.isEmpty()) {
            // A manual job waits for someone on GitLab: never a Run or Play here
            note(html, getString(job.manualJob && job.startedAt == null
                    ? R.string.job_manual : R.string.job_log_empty));
            return;
        }
        // GitLab's log bar's note: "Showing last …" and, while the times show, "Log timestamps
        // in UTC."; on paper the notes above the log, as before, with no bar
        StringBuilder notes = new StringBuilder();
        if (log.truncated) {
            notes.append("<span class='truncated'>")
                    .append(TextUtils.htmlEncode(getString(R.string.job_log_truncated,
                            size(log.shownBytes))));
            // Once: the complete raw log has a limit of its own (16 MiB)
            if (!mComplete) {
                notes.append(" <a href='").append(COMPLETE_RAW_URL).append("'>")
                        .append(TextUtils.htmlEncode(getString(R.string.job_log_show_complete)))
                        .append("</a>");
            }
            notes.append("</span> ");
        }
        boolean timestamps = JobLog.hasTimestamps(log.text);
        if (print) {
            if (log.truncated) html.append("<div class='note'>").append(notes).append("</div>");
            if (timestamps) {
                html.append("<div class='note utc'>")
                        .append(TextUtils.htmlEncode(getString(R.string.job_log_timestamps_utc)))
                        .append("</div>");
            }
        }
        html.append("<div class='logbox'>");
        if (!print) {
            if (timestamps) {
                notes.append("<span class='utc'>")
                        .append(TextUtils.htmlEncode(getString(R.string.job_log_timestamps_utc)))
                        .append("</span>");
            }
            // GitLab's bar (job_log_top_bar.vue), in its order: the search box with Scroll to
            // previous / next result, Show complete raw, Scroll to top / bottom, then the
            // app's Wrap lines (GitLab's bar has none) and Show full screen. Each toggle's
            // icon shows its state, as GitLab's (the page's classes choose). The raw log is
            // GitLab's raw page: no search, no Show complete raw
            String wrap = getString(R.string.wrap_lines);
            String script = "window." + LOG_BAR + "&&" + LOG_BAR;
            html.append("<div class='logbar'><div class='logbar-note'>").append(notes)
                    .append("</div><div class='logbar-tools'>");
            if (!mComplete) {
                html.append(JobLog.searchBox(getString(R.string.job_log_search),
                        getString(R.string.search), getString(R.string.job_log_search_clear),
                        getString(R.string.job_scroll_previous_result),
                        getString(R.string.job_scroll_next_result)));
            }
            html.append("<div class='logbar-btns'>");
            if (!mComplete) {
                html.append(JobLog.barButton("js-raw", getString(R.string.job_log_show_complete),
                        JobLog.ICON_DOC_CODE, script + ".completeRaw()"));
            }
            html.append(JobLog.barButton("js-top", getString(R.string.job_scroll_top),
                            JobLog.ICON_SCROLL_UP, "window.jobLog&&jobLog.top()"))
                    .append(JobLog.barButton("js-bottom", getString(R.string.job_scroll_bottom),
                            JobLog.ICON_SCROLL_DOWN, "window.jobLog&&jobLog.bottom()"))
                    .append(JobLog.barButton("if-wrap", wrap, JobLog.ICON_SOFT_WRAP,
                            script + ".wrap()"))
                    .append(JobLog.barButton("if-nowrap", wrap, JobLog.ICON_SOFT_UNWRAP,
                            script + ".wrap()"))
                    .append(JobLog.barButton("if-notfull", getString(R.string.job_full_screen),
                            JobLog.ICON_MAXIMIZE, script + ".fullScreen()"))
                    .append(JobLog.barButton("if-full",
                            getString(R.string.job_exit_full_screen), JobLog.ICON_MINIMIZE,
                            script + ".fullScreen()"))
                    .append("</div></div></div>");
        }
        html.append("<div class='logscroll'>");
        if (mComplete) {
            html.append("<div class='log'>").append(JobLog.toRawHtml(log.text))
                    .append("</div>");
        } else {
            html.append(JobLog.toHtml(log.text, 1));
        }
        html.append("</div></div>");
    }

    private void row(StringBuilder html, int title, @Nullable String valueHtml) {
        if (valueHtml == null) return;
        html.append("<tr><td>").append(TextUtils.htmlEncode(getString(title)))
                .append("</td><td>").append(valueHtml).append("</td></tr>");
    }

    private static void note(StringBuilder html, String text) {
        html.append("<div class='note'>").append(TextUtils.htmlEncode(text)).append("</div>");
    }

    @Nullable
    private static String escape(@Nullable String text) {
        return text != null ? TextUtils.htmlEncode(text) : null;
    }

    private static String link(@Nullable String path, String text) {
        String url = Pipelines.webUrl(path);
        String escaped = TextUtils.htmlEncode(text);
        return url != null ? "<a href='" + TextUtils.htmlEncode(url) + "'>" + escaped + "</a>"
                : escaped;
    }

    private String relative(String isoDate) {
        CharSequence when = StringUtils.formatRelativeTime(this, isoDate, true);
        return when != null ? when.toString() : isoDate;
    }

    /** A size as GitLab writes it ("500 KiB"). */
    private static String size(long bytes) {
        if (bytes >= 1024L * 1024) {
            return String.format(Locale.getDefault(), "%.1f MiB", bytes / (1024f * 1024f));
        }
        return String.format(Locale.getDefault(), "%d KiB", Math.round(bytes / 1024f));
    }

    /** GitLab's names for a job's source (JobSource), else as GitLab sends it. */
    private static String sourceName(String source) {
        switch (source) {
            case "api": return "API";
            case "chat": return "Chat";
            case "external": return "External";
            case "external_pull_request_event": return "External Pull Request";
            case "merge_request_event": return "Merge Request";
            case "parent_pipeline": return "Parent Pipeline";
            case "pipeline": return "Pipeline";
            case "push": return "Push";
            case "schedule": return "Schedule";
            case "trigger": return "Trigger";
            case "web": return "Web";
            case "webide": return "Web IDE";
            case "unknown": return "Unknown";
            default: return source;
        }
    }

    private static String hex(int color) {
        return String.format(Locale.US, "#%06x", color & 0xFFFFFF);
    }

    // ---------------------------------------------------------------------------------------
    // ⋯
    // ---------------------------------------------------------------------------------------

    @Nullable
    private String webUrl() {
        if (mJob == null) return null;
        String url = Pipelines.webUrl(mJob.webPath);
        return url != null ? url : Pipelines.webUrl("/" + mPath + "/-/jobs/" + mId);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (mJob != null) {
            getMenuInflater().inflate(R.menu.job_menu, menu);
            BookmarkActions.prepareMenu(this, menu, bookmarkTarget());
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        // Wrap lines, full screen, Scroll to top / bottom and the search are in the log's
        // bar, in the page
        MenuItem timestamps = menu.findItem(R.id.timestamps);
        if (timestamps != null) {
            timestamps.setVisible(mLogHasTimestamps);
            timestamps.setChecked(showTimestamps());
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (mJob == null) return super.onOptionsItemSelected(item);
        if (BookmarkActions.onMenuItemSelected(this, item, bookmarkTarget())) {
            return true;
        }
        int id = item.getItemId();
        if (id == R.id.timestamps) {
            boolean show = !showTimestamps();
            getPrefs().edit().putBoolean(PREF_TIMESTAMPS, show).apply();
            item.setChecked(show);
            runPageScript("logClass('ts'," + show + ")");
            return true;
        }
        String url = webUrl();
        if (id == R.id.share && url != null) {
            IntentUtils.share(this, getString(R.string.share_job_subject, mJob.name, mPath),
                    Uri.parse(url));
            return true;
        } else if (id == R.id.browser && url != null) {
            IntentUtils.launchBrowser(this, Uri.parse(url));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /** Bookmarked by GitLab's address for it, its name, the project and ref below. */
    @Nullable
    private BookmarkActions.Target bookmarkTarget() {
        String url = webUrl();
        if (url == null || mJob == null) return null;
        return BookmarkActions.Target.job(url, mJob.name, mPath, mJob.refName);
    }
}
