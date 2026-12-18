package com.gl4a.utils;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabGraphQLService;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import io.reactivex.Single;
import retrofit2.Response;

/**
 * THE milestone logic (#157, #327), shared by the milestone list, page and form: where a
 * milestone lives (derived in one place, from what GitLab gives), its status, dates, progress
 * and counts in GitLab web's words, who may manage it, and the counts the REST API lacks.
 */
public final class Milestones {

    private Milestones() {
    }

    /** Where a milestone list or milestone lives: a project or a group, by its full path. */
    public static final class Ref {
        public final boolean group;
        public final String path;

        public Ref(boolean group, String path) {
            this.group = group;
            this.path = path;
        }

        /** "projects/testg%2Foctolab" or "groups/naina", for {@code GitLabMilestoneService}. */
        public String restScope() {
            return (group ? "groups/" : "projects/") + Uri.encode(path);
        }

        /** The project's {owner, repo}; null for a group. */
        @Nullable
        public String[] ownerAndRepo() {
            int slash = path != null ? path.lastIndexOf('/') : -1;
            if (group || slash <= 0) return null;
            return new String[] { path.substring(0, slash), path.substring(slash + 1) };
        }
    }

    /**
     * Where {@code milestone} lives, from its web address (…/groups/a/b/-/milestones/3 or
     * …/a/b/-/milestones/3), which GitLab keeps current; {@code fallback} without one. A group's
     * list holds its projects' milestones too, so each row is opened where it lives.
     */
    public static Ref refOf(GitLabMilestone milestone, Ref fallback) {
        Ref ref = refFromWebUrl(milestone != null ? milestone.webUrl : null);
        return ref != null ? ref : fallback;
    }

    @Nullable
    public static Ref refFromWebUrl(@Nullable String webUrl) {
        if (TextUtils.isEmpty(webUrl)) return null;
        String instance = Gl4Application.get().getInstanceUrl();
        String path = webUrl.startsWith(instance + "/")
                ? webUrl.substring(instance.length() + 1) : Uri.parse(webUrl).getPath();
        if (path == null) return null;
        if (path.startsWith("/")) path = path.substring(1);
        int dash = path.indexOf("/-/");
        if (dash <= 0) return null;
        String container = path.substring(0, dash);
        if (container.startsWith("groups/")) {
            return new Ref(true, container.substring("groups/".length()));
        }
        return new Ref(false, container);
    }

    // ---------------------------------------------------------------------------------------
    // Opening a milestone wherever the app shows one (#370)
    // ---------------------------------------------------------------------------------------

    /**
     * The address that opens {@code milestone}'s page: GitLab's own web_url, which says whether
     * it's a project's or a group's; without one, built from {@code fallback} (where it was
     * shown, e.g. the issue's project) and its number, but only when the milestone says it
     * belongs to that kind of place. Null when neither is known: then nothing is tappable.
     */
    @Nullable
    public static String webUrlOf(@Nullable GitLabMilestone milestone, @Nullable Ref fallback) {
        if (milestone == null) return null;
        if (!TextUtils.isEmpty(milestone.webUrl)) return milestone.webUrl;
        if (fallback == null || TextUtils.isEmpty(fallback.path) || milestone.iid <= 0) {
            return null;
        }
        boolean known = fallback.group ? milestone.groupId != 0 : milestone.projectId != 0;
        if (!known) return null;
        return Gl4Application.get().getInstanceUrl() + "/"
                + (fallback.group ? "groups/" : "") + fallback.path
                + "/-/milestones/" + milestone.iid;
    }

    /**
     * Opens {@code milestone}'s page through the app's link handling, as any milestone link
     * (LinkParser → MilestoneActivity, project and group milestones alike). Does nothing
     * without an address ({@link #webUrlOf}).
     */
    public static void open(Context context, @Nullable GitLabMilestone milestone,
            @Nullable Ref fallback) {
        String url = webUrlOf(milestone, fallback);
        androidx.fragment.app.FragmentActivity activity = IntentUtils.findActivity(context);
        if (url != null && activity != null) {
            IntentUtils.openLinkInternallyOrExternally(activity, Uri.parse(url));
        }
    }

    /**
     * The link for a milestone's name in text (timeline events), in the app's link style;
     * null without an address ({@link #webUrlOf}).
     */
    @Nullable
    public static com.gl4a.widget.LinkSpan linkSpan(@Nullable GitLabMilestone milestone,
            @Nullable Ref fallback) {
        String url = webUrlOf(milestone, fallback);
        return url != null ? new com.gl4a.widget.LinkSpan(url) : null;
    }

    // ---------------------------------------------------------------------------------------
    // Status, dates, progress: as GitLab web (timeboxes_helper.rb, milestoneish.rb)
    // ---------------------------------------------------------------------------------------

    /** Today as "yyyy-MM-dd", on the phone's calendar; the milestone dates are compared to it. */
    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private static boolean isDate(@Nullable String date) {
        return date != null && date.length() >= 10;
    }

    /** Due date set and passed, as GitLab says it ("expired"), not the phone's date. */
    public static boolean isExpired(GitLabMilestone m) {
        return m.expired;
    }

    /** Start date set and still to come. */
    public static boolean isUpcoming(GitLabMilestone m) {
        return isDate(m.startDate) && m.startDate.substring(0, 10).compareTo(today()) > 0;
    }

    /** GitLab's badge: Closed, else Expired, else Upcoming, else Open. */
    public static String statusText(Context context, GitLabMilestone m) {
        if (m.isClosed()) return context.getString(R.string.milestone_status_closed);
        if (isExpired(m)) return context.getString(R.string.milestone_status_expired);
        if (isUpcoming(m)) return context.getString(R.string.milestone_status_upcoming);
        return context.getString(R.string.milestone_status_open);
    }

    /** The badge's colour, in both themes: info blue, warning, neutral or success green. */
    public static int statusColor(Context context, GitLabMilestone m) {
        if (m.isClosed()) return ContextCompat.getColor(context, R.color.issue_closed);
        if (isExpired(m)) return ContextCompat.getColor(context, R.color.milestone_expired);
        if (isUpcoming(m)) {
            return UiUtils.resolveColor(context, android.R.attr.textColorSecondary);
        }
        return ContextCompat.getColor(context, R.color.issue_open);
    }

    /** The status as a small outlined pill, as GitLab's badge. */
    public static void bindStatusBadge(TextView view, GitLabMilestone m) {
        Context context = view.getContext();
        int color = statusColor(context, m);
        view.setText(statusText(context, m));
        view.setTextColor(color);
        GradientDrawable pill = new GradientDrawable();
        float density = context.getResources().getDisplayMetrics().density;
        pill.setCornerRadius(10 * density);
        pill.setStroke(Math.max(1, Math.round(density)), color);
        view.setBackground(pill);
    }

    @Nullable
    private static String formatDate(@Nullable String date) {
        if (!isDate(date)) return null;
        try {
            SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            parser.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date parsed = parser.parse(date.substring(0, 10));
            DateFormat format = DateFormat.getDateInstance(DateFormat.MEDIUM);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            return format.format(parsed);
        } catch (ParseException e) {
            return null;
        }
    }

    /** A date as GitLab web shows it ("Nov 29, 2026"), in the form and charts; null if unset. */
    @Nullable
    public static String formatFormDate(@Nullable String date) {
        return formatDate(date);
    }

    /**
     * GitLab's date range: "Nov 29, 2026–Dec 30, 2026", or "expires on …" / "expired on …" with
     * only a due date, "starts on …" / "started on …" with only a start date; null without.
     */
    @Nullable
    public static String dateRange(Context context, GitLabMilestone m) {
        String start = formatDate(m.startDate);
        String due = formatDate(m.dueDate);
        if (start != null && due != null) {
            return context.getString(R.string.milestone_date_range, start, due);
        }
        if (due != null) {
            return context.getString(isExpired(m)
                    ? R.string.milestone_expired_on : R.string.milestone_expires_on, due);
        }
        if (start != null) {
            return context.getString(isUpcoming(m)
                    ? R.string.milestone_starts_on : R.string.milestone_started_on, start);
        }
        return null;
    }

    /** Closed of all work items in percent, rounded down as GitLab; null until counts are in. */
    @Nullable
    public static Integer percentComplete(GitLabMilestone m) {
        if (m.totalIssuesCount == null || m.closedIssuesCount == null) return null;
        if (m.totalIssuesCount <= 0) return 0;
        return m.closedIssuesCount * 100 / m.totalIssuesCount;
    }

    /** "45% complete"; null until counts are in. */
    @Nullable
    public static String progressText(Context context, GitLabMilestone m) {
        Integer percent = percentComplete(m);
        return percent != null
                ? context.getString(R.string.milestone_percent_complete, percent) : null;
    }

    /** "12 work items · 3 merge requests"; null until counts are in. */
    @Nullable
    public static String countsText(Context context, GitLabMilestone m) {
        if (m.totalIssuesCount == null) return null;
        String items = context.getResources().getQuantityString(R.plurals.issue,
                m.totalIssuesCount, m.totalIssuesCount);
        if (m.mergeRequestsCount == null) return items;
        return context.getString(R.string.milestone_counts, items,
                context.getResources().getQuantityString(R.plurals.pull_request,
                        m.mergeRequestsCount, m.mergeRequestsCount));
    }

    /** All work items closed, as GitLab's "complete?" (some, and all closed). */
    public static boolean isComplete(GitLabMilestone m) {
        return m.totalIssuesCount != null && m.closedIssuesCount != null
                && m.totalIssuesCount > 0 && m.totalIssuesCount.equals(m.closedIssuesCount);
    }

    // ---------------------------------------------------------------------------------------
    // Roles
    // ---------------------------------------------------------------------------------------

    /**
     * Whether the user may create, edit, close, reopen and delete milestones where
     * {@code ref} lives, as GitLab itself answers it ({@link UserPermissions}), so instance
     * admins and access through shared groups count too. GitLab grants milestones and labels
     * to the same roles (Planner, Reporter and up: config/authz/roles/planner.yml,
     * reporter.yml) and takes both away together (archived; work items and merge requests
     * both off: project_policy.rb), so a project's createLabel is the milestone permission.
     * Work items' adminIssue isn't: it goes when only work items are off. A group has no such
     * switch, and its adminIssue is granted with its milestones.
     */
    public static Single<Boolean> canManage(Ref ref, boolean force) {
        if (ref.group) {
            return UserPermissions.group(ref.path, force).map(p -> p.adminIssue);
        }
        return UserPermissions.project(ref.path, force).map(p -> p.createLabel);
    }

    /**
     * Whether a project milestone may be promoted, as GitLab offers it: the user may manage
     * the project's milestones and its group's (promote_milestone on both). From the same
     * request as {@link #canManage}. Never for group milestones.
     */
    public static Single<Boolean> canPromote(Ref ref, boolean force) {
        if (ref.group) return Single.just(false);
        return UserPermissions.project(ref.path, force)
                .map(p -> p.createLabel && p.groupAdminIssue);
    }

    // ---------------------------------------------------------------------------------------
    // Counts: one GraphQL query for a whole page, never one request per milestone
    // ---------------------------------------------------------------------------------------

    /**
     * At most this many milestones per counts query: each costs about 15 points of GitLab's
     * query complexity, which allows 250 (300 for admins), so a page of 20 in one query was
     * refused whole and no row had counts.
     */
    private static final int COUNTS_BATCH = 8;

    /**
     * Fills in each milestone's work item counts (GitLab's milestone statistics), merge request
     * count and the name of the project or group it belongs to: one GraphQL query per
     * {@link #COUNTS_BATCH} milestones, never one request per milestone. Blocking: call from a
     * background thread. Never throws: what GitLab doesn't answer stays null (its errors go to
     * the debug log), and the rows then show what they have.
     */
    public static List<GitLabMilestone> loadCounts(List<GitLabMilestone> milestones,
            Ref fallback) {
        if (milestones == null) return null;
        for (int from = 0; from < milestones.size(); from += COUNTS_BATCH) {
            loadCountsBatch(milestones.subList(from,
                    Math.min(milestones.size(), from + COUNTS_BATCH)), fallback);
        }
        return milestones;
    }

    @SuppressWarnings("unchecked")
    private static void loadCountsBatch(List<GitLabMilestone> milestones, Ref fallback) {
        try {
            StringBuilder declarations = new StringBuilder();
            StringBuilder fields = new StringBuilder();
            Map<String, Object> variables = new HashMap<>();
            for (int i = 0; i < milestones.size(); i++) {
                GitLabMilestone m = milestones.get(i);
                Ref ref = refOf(m, fallback);
                if (ref == null || ref.path == null || m.title == null) continue;
                if (declarations.length() > 0) declarations.append(", ");
                declarations.append("$p").append(i).append(": ID!, $t").append(i)
                        .append(": String");
                variables.put("p" + i, ref.path);
                variables.put("t" + i, m.title);
                fields.append(" m").append(i).append(": milestone(id: \"gid://gitlab/Milestone/")
                        .append(m.id).append("\") { stats { totalIssuesCount closedIssuesCount }")
                        .append(" project { nameWithNamespace } group { fullName } }");
                if (ref.group) {
                    fields.append(" r").append(i).append(": group(fullPath: $p").append(i)
                            .append(") { mergeRequests(milestoneTitle: $t").append(i)
                            .append(", includeSubgroups: true) { count } }");
                } else {
                    fields.append(" r").append(i).append(": project(fullPath: $p").append(i)
                            .append(") { mergeRequests(milestoneTitle: $t").append(i)
                            .append(") { count } }");
                }
            }
            if (fields.length() == 0) return;
            Map<String, Object> body = new HashMap<>();
            body.put("query", "query(" + declarations + ") {" + fields + " }");
            body.put("variables", variables);
            Map<String, Object> answers = graphQL(body, "Milestone counts");
            if (answers == null) return;
            for (int i = 0; i < milestones.size(); i++) {
                GitLabMilestone m = milestones.get(i);
                Map<String, Object> node = child(answers, "m" + i);
                Map<String, Object> stats = child(node, "stats");
                m.totalIssuesCount = number(stats, "totalIssuesCount");
                m.closedIssuesCount = number(stats, "closedIssuesCount");
                Map<String, Object> project = child(node, "project");
                Map<String, Object> group = child(node, "group");
                Object name = project != null ? project.get("nameWithNamespace")
                        : group != null ? group.get("fullName") : null;
                m.containerName = name instanceof String ? (String) name : null;
                m.mergeRequestsCount = number(child(child(answers, "r" + i), "mergeRequests"),
                        "count");
            }
        } catch (Exception e) {
            Log.d(Gl4Application.LOG_TAG, "Milestone counts unavailable", e);
            DebugLogger.get().error(Gl4Application.LOG_TAG, "Milestone counts unavailable", e);
        }
    }

    /**
     * A GraphQL answer's data, or null; GitLab's errors (e.g. a query too complex) go to the
     * debug log, also with partial data, instead of vanishing.
     */
    @Nullable
    private static Map<String, Object> graphQL(Map<String, Object> body, String what) {
        return graphQLAnswer(body, what).data;
    }

    /** GitLab's answer: its data (null without), and its error messages as written ("" without). */
    private static final class Answer {
        @Nullable final Map<String, Object> data;
        final String errors;

        Answer(@Nullable Map<String, Object> data, String errors) {
            this.data = data;
            this.errors = errors;
        }
    }

    @SuppressWarnings("unchecked")
    private static Answer graphQLAnswer(Map<String, Object> body, String what) {
        Response<Map<String, Object>> response =
                ServiceFactory.getGraphQL(GitLabGraphQLService.class).rawQuery(body).blockingGet();
        Map<String, Object> payload = response.body();
        Object errors = payload != null ? payload.get("errors") : null;
        StringBuilder messages = new StringBuilder();
        // As GitLab wrote them, to tell which field it refused (not logged)
        StringBuilder raw = new StringBuilder();
        if (errors instanceof List && !((List<?>) errors).isEmpty()) {
            for (Object error : (List<?>) errors) {
                Object message = error instanceof Map ? ((Map<String, Object>) error).get("message")
                        : null;
                if (message != null) {
                    raw.append(message).append('\n');
                    if (messages.length() > 0) messages.append("; ");
                    // GitLab's words, without the names it quotes (paths, titles), as every
                    // GraphQL error is logged (#378)
                    messages.append(GraphQLErrors.loggable(String.valueOf(message)));
                }
            }
            // Debug builds log every GraphQL error already (DebugLoggingInterceptor): once
            if (!com.gl4a.BuildConfig.DEBUG) {
                DebugLogger.get().log(Gl4Application.LOG_TAG,
                        what + ": GitLab answered " + messages);
            }
        }
        Object data = payload != null ? payload.get("data") : null;
        if (!response.isSuccessful() || !(data instanceof Map)) {
            if (!response.isSuccessful()) {
                DebugLogger.get().log(Gl4Application.LOG_TAG,
                        what + ": HTTP " + response.code());
            }
            return new Answer(null, raw.toString());
        }
        return new Answer((Map<String, Object>) data, raw.toString());
    }

    // ---------------------------------------------------------------------------------------
    // A milestone's page: everything it shows, in two GraphQL requests sent together
    // ---------------------------------------------------------------------------------------

    /** A page of a milestone's section: its rows, its total and where the next page starts. */
    public static final class ItemsPage {
        public final List<GitLabIssue> items;
        public final int total;
        @Nullable public final Integer nextPage;
        @Nullable public final String nextCursor;

        public ItemsPage(List<GitLabIssue> items, int total, @Nullable Integer nextPage,
                @Nullable String nextCursor) {
            this.items = items;
            this.total = total;
            this.nextPage = nextPage;
            this.nextCursor = nextCursor;
        }
    }

    /** A day of GitLab's burnup data (milestone report): scope and completed, count and weight. */
    public static final class BurnPoint {
        public final String date;
        public final int scopeCount;
        public final int scopeWeight;
        public final int completedCount;
        public final int completedWeight;

        public BurnPoint(String date, int scopeCount, int scopeWeight, int completedCount,
                int completedWeight) {
            this.date = date;
            this.scopeCount = scopeCount;
            this.scopeWeight = scopeWeight;
            this.completedCount = completedCount;
            this.completedWeight = completedWeight;
        }
    }

    /** What a milestone's page shows, loaded when it opens (#157). */
    public static final class PageData {
        public final GitLabMilestone milestone;
        /** The sections' first pages by key ({@link #SECTION_KEYS}). */
        public final Map<String, ItemsPage> sections;
        /** The first {@link #PEOPLE_AND_LABELS_FIRST} work items, with labels and assignees. */
        public final ItemsPage items;
        /** GitLab's burnup data; null when GitLab has none (Free, no dates, an error). */
        @Nullable public final List<BurnPoint> burnup;
        // Participants' and Labels' work items read so far, one for both tabs, so a page read
        // for one is never asked again for the other (#374); kept with the page's data, so
        // turning the phone or coming back to the tab keeps what was scrolled to (#377)
        @Nullable private ItemsSoFar mItemsSoFar;

        PageData(GitLabMilestone milestone, Map<String, ItemsPage> sections, ItemsPage items,
                @Nullable List<BurnPoint> burnup) {
            this.milestone = milestone;
            this.sections = sections;
            this.items = items;
            this.burnup = burnup;
        }

        /**
         * Participants' and Labels' work items read so far, the same for both tabs; at first,
         * the page's {@link #items}. Main thread.
         */
        public ItemsSoFar itemsSoFar() {
            if (mItemsSoFar == null) mItemsSoFar = new ItemsSoFar(items);
            return mItemsSoFar;
        }
    }

    /**
     * Participants' or Labels' work items read so far: the page's first
     * {@link #PEOPLE_AND_LABELS_FIRST}, then a page of {@link #PEOPLE_AND_LABELS_PAGE_SIZE}
     * each time the list is scrolled to its end, up to {@link #MAX_PEOPLE_AND_LABELS_ITEMS}.
     * One for both tabs: a page is asked once, by whichever tab gets to its end first, and
     * both show it (#374). Main thread.
     */
    public static final class ItemsSoFar {
        /** Told when work items were added or a page asked for ended without them. */
        public interface Listener {
            void onItemsChanged();
        }

        public final List<GitLabIssue> items = new ArrayList<>();
        /** GitLab's count of the milestone's work items. */
        private int mTotal;
        @Nullable private String mCursor;
        // A page asked for by either tab: the other one waits for it instead of asking too
        private boolean mLoading;
        // The page asked for last failed: asked again only when the end of the list is
        // reached again or "Try again" tapped, not by itself (#374)
        private boolean mFailed;
        private final List<Listener> mListeners = new ArrayList<>();

        public ItemsSoFar(ItemsPage first) {
            items.addAll(first.items);
            mTotal = first.total;
            mCursor = first.nextCursor;
        }

        public void addListener(Listener listener) {
            if (!mListeners.contains(listener)) mListeners.add(listener);
        }

        public void removeListener(Listener listener) {
            mListeners.remove(listener);
        }

        /**
         * The next page is to be asked for, from {@link #cursor()}: false when either tab is
         * asking for it already, or there's none. Tells no one: what's shown stays the same,
         * but for a failed page asked for again, whose "Try again" turns to the spinner.
         */
        public boolean startLoading() {
            if (mLoading || !canLoadMore()) return false;
            mLoading = true;
            if (mFailed) {
                // Asked for again: the end's spinner in place of "Try again" (#374)
                mFailed = false;
                notifyChanged();
            }
            return true;
        }

        /** The page asked for failed: the same page is asked for again when retried. */
        public void fail() {
            mLoading = false;
            mFailed = true;
            notifyChanged();
        }

        /** Whether the page asked for last failed (and isn't being asked for again). */
        public boolean failed() {
            return mFailed;
        }

        /** Whether either tab is asking for the next page. */
        public boolean isLoading() {
            return mLoading;
        }

        /** The page asked for didn't come (cancelled or failed): it may be asked again. */
        public void stopLoading() {
            if (!mLoading) return;
            mLoading = false;
            notifyChanged();
        }

        /** The next page read from {@link #cursor()}. */
        public void add(ItemsPage page) {
            items.addAll(page.items);
            mCursor = page.nextCursor;
            mLoading = false;
            notifyChanged();
        }

        private void notifyChanged() {
            for (Listener listener : new ArrayList<>(mListeners)) listener.onItemsChanged();
        }

        /** Where the next page starts; null when GitLab has no more. */
        @Nullable
        public String cursor() {
            return mCursor;
        }

        /** GitLab's count, never fewer than those read. */
        public int total() {
            return Math.max(mTotal, items.size());
        }

        /** Whether GitLab has more than those read ("From the first … of … work items"). */
        public boolean partial() {
            return mCursor != null;
        }

        /** Whether the next page may be read: GitLab has more, and fewer than the most read. */
        public boolean canLoadMore() {
            return mCursor != null && items.size() < MAX_PEOPLE_AND_LABELS_ITEMS;
        }

        /**
         * Work items to ask for in the next page: {@link #PEOPLE_AND_LABELS_PAGE_SIZE}, the last
         * one only those left up to {@link #MAX_PEOPLE_AND_LABELS_ITEMS}, so it ends at exactly
         * that many (#374).
         */
        public int pageSize() {
            return Math.max(1, Math.min(PEOPLE_AND_LABELS_PAGE_SIZE,
                    MAX_PEOPLE_AND_LABELS_ITEMS - items.size()));
        }
    }

    /**
     * The sections as GitLab web splits a milestone's: work items Unstarted (open and
     * unassigned), Ongoing (open and assigned), Completed (closed); merge requests Work in
     * progress, Waiting for merge, Rejected, Merged. Alias, kind, state, assignee wildcard.
     */
    public static final String[] SECTION_KEYS = { "u", "o", "d", "ru", "ro", "rc", "rm" };
    private static final String[][] SECTIONS = {
        { "u", "workItems", "opened", "NONE" },
        { "o", "workItems", "opened", "ANY" },
        { "d", "workItems", "closed", null },
        { "ru", "mergeRequests", "opened", "NONE" },
        { "ro", "mergeRequests", "opened", "ANY" },
        { "rc", "mergeRequests", "closed", null },
        { "rm", "mergeRequests", "merged", null },
    };
    public static final int SECTION_PAGE_SIZE = 20;
    /**
     * Rows of each section in the page's first request: with seven sections, the most that
     * keeps it 10% under GitLab's complexity limit of 250 (measured on gitlab.com: 225 with
     * 12, 249 with 1.6.6's 20; #377). With the work items' due date (#382), re-measured on
     * gitlab.com on 13 Dec 2026, the query as built, project's and group's milestones: 225
     * with features, 222 with widgets. With the merge requests' pipeline status (#382),
     * re-measured on gitlab.com on 14 Dec 2026, the same way: 237 with features, 234 with
     * widgets, 5% under the limit; the room left is less than 10%, so nothing more fits here.
     * "Show more" then reads {@link #SECTION_PAGE_SIZE} (35 for a merge request section).
     */
    public static final int SECTION_FIRST_ROWS = 12;
    /**
     * Work items read for Participants and Labels in the page's first request: the most that
     * keeps it 10% under GitLab's complexity limit of 250 with the burnup report (measured on
     * gitlab.com and GitLab 19.6.2-ee, project's and group's milestones, 11 Dec 2026: 225 with
     * features and 217 with widgets for 20; 248 and 234 for 1.6.6's 100; #377).
     */
    public static final int PEOPLE_AND_LABELS_FIRST = 20;
    /**
     * Work items read for Participants and Labels in each later page, as the list is
     * scrolled: the app's usual page of 100 (alone, complexity 60 with features, 46 with
     * widgets; #377).
     */
    public static final int PEOPLE_AND_LABELS_PAGE_SIZE = 100;
    /** The most work items read for Participants and Labels (1.6.6's ten pages of 100). */
    public static final int MAX_PEOPLE_AND_LABELS_ITEMS = 1000;

    // Fields kept to what the rows show, a row's state not asked: its section's filter says
    // it (GitLab's complexity limit of 250, #377)
    private static final String ROW_USER = " id username name avatarUrl";
    private static final String ROW_LABELS = " labels { nodes { title color textColor } }";
    private static final String PAGE = " count pageInfo { hasNextPage endCursor }";

    /**
     * A work item's row; its labels and due date widgets asked with features or widgets
     * (#377). Not its milestone: it's the page's own, so the rows don't repeat it (#382).
     */
    private static String workItemRows(boolean features) {
        return PAGE
                + " nodes { iid title webUrl createdAt userDiscussionsCount"
                + " namespace { id } author {" + ROW_USER + " } "
                + WorkItemFeatures.select(features, false,
                        WorkItemFeatures.labels(ROW_LABELS.trim()),
                        WorkItemFeatures.startAndDueDate("dueDate"))
                + " }";
    }

    /**
     * A merge request's row, with its head pipeline's status for the row's status icon, as
     * the merge request list's (#382): at its cheapest ({@link CiStatus#PIPELINE_FIELDS}),
     * GitLab's detailedStatus would take the page's first request over its complexity limit.
     * GitLab answers no pipeline where the user may not see it. Without {@code pipelines}
     * (a server that refused the page's first request over its complexity, {@link
     * #PIPELINES_CAPABILITY}), the rows as before, without the icon.
     */
    private static String mergeRequestRows(boolean pipelines) {
        return PAGE
                + " nodes { iid title webUrl createdAt userNotesCount"
                + (pipelines ? " headPipeline { " + CiStatus.PIPELINE_FIELDS + " }" : "")
                + " author {" + ROW_USER + " }" + ROW_LABELS + " }";
    }

    /**
     * Whether a server is asked for the merge request rows' pipeline status, kept for good
     * per server (ServerCapabilities): unless it refused the page's first request over its
     * complexity, which it then answered without them (#382). A missing icon never stops the
     * page from opening.
     */
    static final String PIPELINES_CAPABILITY = "milestone_mr_pipelines";

    private static String server() {
        // The work's own account's server, also if another became active meanwhile (#378)
        return com.gl4a.ServiceFactory.currentServer();
    }

    private static boolean asksPipelines() {
        return ServerCapabilities.getBoolean(server(), PIPELINES_CAPABILITY, true);
    }

    /** Whether GitLab refused a query over its complexity ("Query has complexity of 261…"). */
    static boolean isTooComplex(@Nullable String errors) {
        return errors != null && errors.contains("Query has complexity of");
    }

    // For Participants (assignees, as GitLab web's) and Labels (with descriptions); the
    // widgets asked with features or widgets (#377)
    private static String peopleAndLabels(boolean features) {
        return PAGE
                + " nodes { state "
                + WorkItemFeatures.select(features, false,
                        WorkItemFeatures.labels(
                                "labels { nodes { title color textColor description } }"),
                        WorkItemFeatures.assignees(
                                "assignees { nodes { id username name avatarUrl webUrl } }"))
                + " }";
    }

    /**
     * The work items for Participants and Labels, the same in the page's first request and
     * the later pages': {@code first} of them, from {@code $after} for a later page.
     */
    private static String peopleAndLabelsField(Ref ref, int first, boolean after,
            boolean features) {
        return " a: workItems(milestoneTitle: [$title],"
                + (ref.group ? " includeDescendants: true," : "")
                + " first: " + first + (after ? ", after: $after" : "") + ") {"
                + peopleAndLabels(features) + " }";
    }

    /** One section's list, filtered as GitLab web splits it; {@code after} for a later page. */
    private static String sectionField(Ref ref, String[] section, @Nullable String after,
            int first, boolean features, boolean pipelines) {
        boolean workItems = "workItems".equals(section[1]);
        StringBuilder field = new StringBuilder(" ").append(section[0]).append(": ")
                .append(section[1]);
        field.append(workItems ? "(milestoneTitle: [$title]," : "(milestoneTitle: $title,");
        if (ref.group) {
            field.append(workItems ? " includeDescendants: true," : " includeSubgroups: true,");
        }
        field.append(" state: ").append(section[2]).append(',');
        if (section[3] != null) {
            field.append(" assigneeWildcardId: ").append(section[3]).append(',');
        }
        field.append(" sort: LABEL_PRIORITY_ASC, first: ").append(first);
        if (after != null) field.append(", after: $after");
        field.append(") {").append(workItems ? workItemRows(features)
                : mergeRequestRows(pipelines))
                .append(" }");
        return field.toString();
    }

    private static String container(Ref ref) {
        return ref.group ? "group" : "project";
    }

    /**
     * Everything a milestone's page shows, in TWO GraphQL requests sent together (GitLab's
     * complexity limit of 250 allows no fewer; measured on gitlab.com on 11 Dec 2026, for a
     * project's and a group's milestone: the summary 225 with features and 217 with widgets,
     * the burnup report alone costing 188; the sections 225 either way, #377; the sections
     * with the work items' due date, #382, on 13 Dec 2026: 225 with features, 222 with
     * widgets; with the merge requests' pipeline status, #382, on 14 Dec 2026: 237 with
     * features, 234 with widgets):
     * <ol>
     * <li>its statistics, burnup report and its first {@link #PEOPLE_AND_LABELS_FIRST} work
     * items' labels and assignees, for Participants and Labels (more read as they're
     * scrolled, {@link #loadPeopleAndLabels});</li>
     * <li>the first page of each section of Work items and Merge requests, and the merge
     * request count (here since features cost more than widgets did, #377).</li>
     * </ol>
     * The milestone given gets its counts filled in.
     */
    public static Single<PageData> loadPage(Ref ref, GitLabMilestone milestone) {
        Single<Map<String, Object>> summary = Single.fromCallable(
                () -> nonNull(loadSummary(ref, milestone)))
                .subscribeOn(io.reactivex.schedulers.Schedulers.io());
        Single<Map<String, Object>> sections = Single.fromCallable(
                () -> nonNull(loadSections(ref, milestone)))
                .subscribeOn(io.reactivex.schedulers.Schedulers.io());
        return Single.zip(summary, sections, (first, second) -> toPageData(milestone, first,
                second));
    }

    /**
     * The sections request, with the merge requests' pipeline status unless the server is
     * remembered without it. A server that refuses it over its complexity (an older or
     * self-hosted GitLab counting it higher than gitlab.com's 237) is asked once more without
     * the pipeline status and, if it answers that, remembered so: later pages are asked the
     * smaller way at once. Servers that answer the first get no extra request (#382).
     */
    @Nullable
    private static Map<String, Object> loadSections(Ref ref, GitLabMilestone m) {
        boolean pipelines = asksPipelines();
        Answer answer = widgetsAnswer(features -> sectionsRequest(ref, m, features, pipelines),
                "Milestone sections");
        if (answer.data == null && pipelines && isTooComplex(answer.errors)) {
            DebugLogger.get().log(Gl4Application.LOG_TAG, "Milestone sections: asked again"
                    + " without the merge requests' pipeline status");
            answer = widgetsAnswer(features -> sectionsRequest(ref, m, features, false),
                    "Milestone sections");
            if (answer.data != null) {
                ServerCapabilities.putBoolean(server(), PIPELINES_CAPABILITY, false);
            }
        }
        return answer.data;
    }

    private static Map<String, Object> nonNull(@Nullable Map<String, Object> data)
            throws java.io.IOException {
        if (data == null) throw new java.io.IOException("GitLab didn't answer for the milestone");
        return data;
    }

    /**
     * The summary request; the burnup report is a paid tiers' field (GitLab EE): when GitLab
     * refuses the request over it, it's asked once more without, so the page opens without
     * the chart rather than not at all.
     */
    @Nullable
    private static Map<String, Object> loadSummary(Ref ref, GitLabMilestone m) {
        // A server without it (GitLab CE) is asked without it from then on, not twice for
        // every milestone (#378)
        String server = com.gl4a.ServiceFactory.currentServer();
        if (ServerCapabilities.is(server, REPORT_CAPABILITY, "none")) {
            return widgetsAnswer(features -> summaryRequest(ref, m, false, features),
                    "Milestone page").data;
        }
        Answer answer = widgetsAnswer(features -> summaryRequest(ref, m, true, features),
                "Milestone page");
        if (answer.data == null && answer.errors.contains("report")) {
            if (ServerCapabilities.isSchemaError(answer.errors)) {
                ServerCapabilities.put(server, REPORT_CAPABILITY, "none");
            }
            answer = widgetsAnswer(features -> summaryRequest(ref, m, false, features),
                    "Milestone page");
        }
        return answer.data;
    }

    /** What's remembered of a server without milestones' burnup report (#378). */
    private static final String REPORT_CAPABILITY = "milestone_report";

    /** A request whose query asks for work items' widgets one way or the other (#377). */
    private interface WidgetsRequest {
        Map<String, Object> body(boolean features);
    }

    /**
     * {@link #graphQLAnswer} for a query asking for work items' widgets, with features or
     * widgets as the server takes them; when GitLab says that way doesn't exist, once more the
     * other way, remembered for the server (WorkItemWidgets.withWidgets, blocking).
     */
    private static Answer widgetsAnswer(WidgetsRequest request, String what) {
        boolean features = WorkItemWidgets.usesFeatures();
        Answer answer = graphQLAnswer(request.body(features), what);
        if (answer.data == null && WorkItemWidgets.switchIfMissing(answer.errors, features)) {
            answer = graphQLAnswer(request.body(!features), what);
        }
        return answer;
    }

    /** The summary request's query; package-private for its test (#377). */
    static String summaryQuery(Ref ref, boolean withReport, boolean features) {
        return "query($path: ID!, " + (withReport ? "$rpath: String, " : "")
                + "$title: String!, $id: MilestoneID!) {"
                + " m: milestone(id: $id) { stats { totalIssuesCount closedIssuesCount }"
                + (withReport ? " report(fullPath: $rpath) { error { code message }"
                        + " burnupTimeSeries { date scopeCount scopeWeight completedCount"
                        + " completedWeight } }" : "")
                + " }"
                + " c: " + container(ref) + "(fullPath: $path) {"
                + peopleAndLabelsField(ref, PEOPLE_AND_LABELS_FIRST, false, features)
                + " } }";
    }

    /**
     * A later page of Participants' and Labels' work items, {@code first} of them
     * ({@link ItemsSoFar#pageSize}); package-private for its test.
     */
    static String peopleAndLabelsPageQuery(Ref ref, int first, boolean features) {
        return "query($path: ID!, $title: String!, $after: String) {"
                + " c: " + container(ref) + "(fullPath: $path) {"
                + peopleAndLabelsField(ref, first, true, features)
                + " } }";
    }

    private static Map<String, Object> summaryRequest(Ref ref, GitLabMilestone m,
            boolean withReport, boolean features) {
        String query = summaryQuery(ref, withReport, features);
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", ref.path);
        if (withReport) variables.put("rpath", ref.path);
        variables.put("title", m.title);
        variables.put("id", "gid://gitlab/Milestone/" + m.id);
        Map<String, Object> body = new HashMap<>();
        body.put("query", query);
        body.put("variables", variables);
        return body;
    }

    /** The sections request's query; package-private for its test (#382). */
    static String sectionsQuery(Ref ref, boolean features, boolean pipelines) {
        StringBuilder fields = new StringBuilder();
        for (String[] section : SECTIONS) {
            fields.append(sectionField(ref, section, null, SECTION_FIRST_ROWS, features,
                    pipelines));
        }
        // The merge request count: in the summary, it would take that one over GitLab's
        // complexity limit with features (#377)
        fields.append(" mr: mergeRequests(milestoneTitle: $title")
                .append(ref.group ? ", includeSubgroups: true" : "").append(") { count }");
        return "query($path: ID!, $title: String!) { c: " + container(ref)
                + "(fullPath: $path) {" + fields + " } }";
    }

    private static Map<String, Object> sectionsRequest(Ref ref, GitLabMilestone m,
            boolean features, boolean pipelines) {
        String query = sectionsQuery(ref, features, pipelines);
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", ref.path);
        variables.put("title", m.title);
        Map<String, Object> body = new HashMap<>();
        body.put("query", query);
        body.put("variables", variables);
        return body;
    }

    private static PageData toPageData(GitLabMilestone m, Map<String, Object> summary,
            Map<String, Object> sectionData) {
        Map<String, Object> node = child(summary, "m");
        Map<String, Object> stats = child(node, "stats");
        m.totalIssuesCount = number(stats, "totalIssuesCount");
        m.closedIssuesCount = number(stats, "closedIssuesCount");
        Map<String, Object> c = child(summary, "c");
        m.mergeRequestsCount = number(child(child(sectionData, "c"), "mr"), "count");

        List<BurnPoint> burnup = null;
        Map<String, Object> report = child(node, "report");
        if (report != null && child(report, "error") == null
                && report.get("burnupTimeSeries") instanceof List) {
            burnup = new ArrayList<>();
            for (Object point : (List<?>) report.get("burnupTimeSeries")) {
                if (!(point instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> p = (Map<String, Object>) point;
                String date = string(p, "date");
                if (date == null) continue;
                burnup.add(new BurnPoint(date, intOf(p, "scopeCount"), intOf(p, "scopeWeight"),
                        intOf(p, "completedCount"), intOf(p, "completedWeight")));
            }
        }

        Map<String, ItemsPage> sections = new HashMap<>();
        Map<String, Object> sc = child(sectionData, "c");
        for (String[] section : SECTIONS) {
            sections.put(section[0], toItemsPage(child(sc, section[0]), section[2]));
        }
        return new PageData(m, sections, toItemsPage(child(c, "a"), null), burnup);
    }

    private static int intOf(Map<String, Object> map, String key) {
        Integer value = number(map, key);
        return value != null ? value : 0;
    }

    /**
     * A connection's page; {@code sectionState} a section's filter ("opened", "closed",
     * "merged"), its rows' state, which isn't asked for them; null where the rows say it.
     */
    @SuppressWarnings("unchecked")
    private static ItemsPage toItemsPage(@Nullable Map<String, Object> connection,
            @Nullable String sectionState) {
        List<GitLabIssue> items = new ArrayList<>();
        if (connection == null) return new ItemsPage(items, 0, null, null);
        Object nodes = connection.get("nodes");
        if (nodes instanceof List) {
            for (Object node : (List<?>) nodes) {
                if (node instanceof Map) {
                    items.add(toIssue((Map<String, Object>) node, sectionState));
                }
            }
        }
        Integer count = number(connection, "count");
        Map<String, Object> pageInfo = child(connection, "pageInfo");
        String cursor = pageInfo != null && Boolean.TRUE.equals(pageInfo.get("hasNextPage"))
                && pageInfo.get("endCursor") instanceof String
                ? (String) pageInfo.get("endCursor") : null;
        return new ItemsPage(items, count != null ? count : items.size(), null, cursor);
    }

    /**
     * The next page of a section ("Show more"), as the page's first: one small request.
     * Blocking; throws when GitLab refuses.
     */
    public static ItemsPage loadSectionPage(Ref ref, String title, String key, String after)
            throws Exception {
        String[] section = sectionOf(key);
        // As the page's first rows: with the pipeline status where the server is asked it
        boolean pipelines = asksPipelines();
        return loadConnection(features -> sectionPageQuery(ref, section, after, features,
                pipelines),
                ref, title, after, key, section[2], "Milestone section");
    }

    /**
     * A section's later page's query ("Show more"), from {@code after} when there is one;
     * package-private for its test (#382).
     */
    static String sectionPageQuery(Ref ref, String[] section, @Nullable String after,
            boolean features, boolean pipelines) {
        return "query($path: ID!, $title: String!, $after: String) {"
                + " c: " + container(ref) + "(fullPath: $path) {"
                + sectionField(ref, section, after, SECTION_PAGE_SIZE, features, pipelines)
                + " } }";
    }

    /** A section by its key ({@link #SECTION_KEYS}); package-private for its test. */
    static String[] sectionOf(String key) {
        for (String[] s : SECTIONS) {
            if (s[0].equals(key)) return s;
        }
        throw new IllegalArgumentException(key);
    }

    /**
     * The next {@code first} work items for Participants and Labels
     * ({@link ItemsSoFar#pageSize}), as the page's first: one small request. Blocking; throws
     * when GitLab refuses.
     */
    public static ItemsPage loadPeopleAndLabels(Ref ref, String title, String after, int first)
            throws Exception {
        return loadConnection(features -> peopleAndLabelsPageQuery(ref, first, features),
                ref, title, after, "a", null, "Milestone people and labels");
    }

    /** A query, built with features or widgets (#377). */
    private interface WidgetsQuery {
        String query(boolean features);
    }

    private static ItemsPage loadConnection(WidgetsQuery query, Ref ref, String title,
            String after, String alias, @Nullable String sectionState, String what)
            throws Exception {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", ref.path);
        variables.put("title", title);
        variables.put("after", after);
        Map<String, Object> connection = child(child(widgetsAnswer(features -> {
            Map<String, Object> body = new HashMap<>();
            body.put("query", query.query(features));
            body.put("variables", variables);
            return body;
        }, what).data, "c"), alias);
        if (connection == null) {
            throw new java.io.IOException("GitLab didn't list the milestone's items");
        }
        return toItemsPage(connection, sectionState);
    }

    /** A work item or merge request as the shared issue rows show it. */
    @SuppressWarnings("unchecked")
    private static GitLabIssue toIssue(Map<String, Object> node,
            @Nullable String sectionState) {
        GitLabIssue issue = new GitLabIssue();
        Object iid = node.get("iid");
        try {
            issue.iid = iid != null ? Integer.parseInt(String.valueOf(iid)) : 0;
        } catch (NumberFormatException e) {
            issue.iid = 0;
        }
        issue.title = string(node, "title");
        // A section's rows: its filter; else work items say OPEN / CLOSED, merge requests
        // opened / closed / merged
        Object state = sectionState != null ? sectionState : node.get("state");
        issue.state = "CLOSED".equals(state) || "closed".equals(state) ? "closed"
                : "merged".equals(state) ? "merged" : "opened";
        issue.webUrl = string(node, "webUrl");
        issue.createdAt = string(node, "createdAt");
        Integer discussions = number(node, "userDiscussionsCount");
        if (discussions == null) discussions = number(node, "userNotesCount");
        issue.commentsCount = discussions != null ? discussions : 0;
        // A group's work item (an epic) shows as one: & and its group
        String namespace = string(child(node, "namespace"), "id");
        if (namespace != null && namespace.startsWith("gid://gitlab/Group/")) {
            try {
                issue.groupId = Long.parseLong(namespace.substring(namespace.lastIndexOf('/') + 1));
            } catch (NumberFormatException ignored) {
                // not a group
            }
        }
        issue.author = toUser(child(node, "author"));
        // A merge request's pipeline status, for the row's icon (#382)
        issue.pipelineStatus = CiStatus.Status.ofPipeline(node.get("headPipeline"));
        issue.labelNames = new ArrayList<>();
        issue.assignees = new ArrayList<>();
        // A merge request's labels are its own field; a work item's are in its widgets,
        // either way GitLab was asked (#377)
        addLabels(issue, child(node, "labels"));
        for (Map<String, Object> w : WorkItemFeatures.widgetsOf(node)) {
            addLabels(issue, child(w, "labels"));
            // The row's due date (#382)
            if (w.containsKey("dueDate")) issue.dueDate = string(w, "dueDate");
            for (Map<String, Object> user : nodes(child(w, "assignees"))) {
                GitLabUser u = toUser(user);
                if (u != null) issue.assignees.add(u);
            }
        }
        return issue;
    }

    private static void addLabels(GitLabIssue issue, @Nullable Map<String, Object> labels) {
        for (Map<String, Object> label : nodes(labels)) {
            GitLabLabel l = GitLabLabel.builder().name(string(label, "title"))
                    .color(string(label, "color")).build();
            l.textColor = string(label, "textColor");
            l.description = string(label, "description");
            issue.labelNames.add(l);
        }
    }

    @Nullable
    private static GitLabUser toUser(@Nullable Map<String, Object> node) {
        if (node == null) return null;
        GitLabUser user = new GitLabUser();
        String id = string(node, "id");
        if (id != null) {
            try {
                user.id = Long.parseLong(id.substring(id.lastIndexOf('/') + 1));
            } catch (NumberFormatException ignored) {
                // no number
            }
        }
        user.username = string(node, "username");
        user.name = string(node, "name");
        user.avatarUrl = string(node, "avatarUrl");
        user.webUrl = string(node, "webUrl");
        return user;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> nodes(@Nullable Map<String, Object> connection) {
        List<Map<String, Object>> result = new ArrayList<>();
        Object nodes = connection != null ? connection.get("nodes") : null;
        if (nodes instanceof List) {
            for (Object node : (List<?>) nodes) {
                if (node instanceof Map) result.add((Map<String, Object>) node);
            }
        }
        return result;
    }

    @Nullable
    private static String string(@Nullable Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof String ? (String) value : null;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static Map<String, Object> child(@Nullable Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    @Nullable
    private static Integer number(@Nullable Map<String, Object> map, String key) {
        Object value = map != null ? map.get(key) : null;
        return value instanceof Number ? ((Number) value).intValue() : null;
    }
}
