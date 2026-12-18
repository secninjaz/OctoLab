package com.gl4a.fragment;

import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.activities.MilestoneActivity;
import com.gl4a.activities.UserActivity;
import com.gl4a.adapter.IssueAdapter;
import com.gl4a.adapter.IssueLabelAdapter;
import com.gl4a.adapter.RepositoryIssueAdapter;
import com.gl4a.adapter.RootAdapter;
import com.gl4a.adapter.UserAdapter;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.utils.HttpImageGetter;
import com.gl4a.utils.InlineLoading;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.Milestones;
import com.gl4a.utils.RxUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;

/**
 * One tab of a milestone's page (#157, #327), as on GitLab web:
 * <ul>
 * <li>Work items: the milestone's dates, progress, counts, description and burn charts at
 * the top, as the issue page's description, then Unstarted (open and unassigned), Ongoing (open and
 * assigned) and Completed (closed), each with its count;</li>
 * <li>Merge requests: Work in progress, Waiting for merge, Rejected and Merged;</li>
 * <li>Participants: the people its work items are assigned to, as GitLab web's;</li>
 * <li>Labels: the labels of its work items, with their open and closed counts.</li>
 * </ul>
 * Rows are the shared issue, user and label rows; section headers the app's section header
 * (row_search_section). Everything comes with the page ({@link MilestoneActivity#pageData}),
 * so the tabs show at once; "Show more" asks for a section's next page, and Participants and
 * Labels read further work items when the end of their list comes into view, as the app's
 * paged lists (PagedDataBaseFragment).
 */
public class MilestoneTabFragment extends LoadingListFragmentBase implements
        RootAdapter.OnScrolledToFooterListener {
    public static final int TAB_WORK_ITEMS = 0;
    public static final int TAB_MERGE_REQUESTS = 1;
    public static final int TAB_PARTICIPANTS = 2;
    public static final int TAB_LABELS = 3;

    private int mTab;
    private Milestones.Ref mRef;
    private String mTitle;

    private final List<Section> mSections = new ArrayList<>();
    // Work items: the milestone's dates, progress, counts, description and burn charts at its
    // top, as the issue page's description at the top of its list (#157)
    private SummaryAdapter mSummary;
    private Milestones.PageData mData;
    private HttpImageGetter mImageGetter;
    private boolean mBurnup;
    private boolean mByWeight;
    private final CompositeDisposable mSubscriptions = new CompositeDisposable();
    private UserAdapter mUserAdapter;
    private IssueLabelAdapter mLabelAdapter;

    // Participants and Labels: the work items read so far, their total and the next page,
    // the same for both tabs, so a page read for one is never asked again for the other
    // (#374); kept with the page's data so turning the phone keeps them (#377)
    private Milestones.ItemsSoFar mItems;
    private final Milestones.ItemsSoFar.Listener mItemsListener = this::onItemsChanged;
    // The page this tab asked for, while it's read; the other tab waits for it (#374)
    private Disposable mItemsRequest;
    // The end of the list: the shared spinner while more may be read, "Try again" in its
    // place after a page failed (#374)
    private View mItemsFooter;
    private View mItemsLoadingView;
    private View mItemsRetry;
    // Scrolled since the rows last changed: the end coming into view then is reached again,
    // not the list redrawn after a failed page, which would ask for it again and again
    private boolean mItemsScrolled;
    // Participants or Labels: their note and spinner are added only while shown, as the
    // issue page's loading row: a hidden row in a list still takes its space
    private RootAdapter<?, ?> mItemsAdapter;
    private TextView mItemsNote;
    private RecyclerView mItemsList;

    public static MilestoneTabFragment newInstance(int tab, Milestones.Ref ref, String title) {
        MilestoneTabFragment f = new MilestoneTabFragment();
        Bundle args = new Bundle();
        args.putInt("tab", tab);
        args.putBoolean("group", ref.group);
        args.putString("path", ref.path);
        args.putString("title", title);
        f.setArguments(args);
        return f;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        Bundle args = requireArguments();
        mTab = args.getInt("tab");
        mRef = new Milestones.Ref(args.getBoolean("group"), args.getString("path"));
        mTitle = args.getString("title");
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void onRecyclerViewInflated(RecyclerView view, LayoutInflater inflater) {
        super.onRecyclerViewInflated(view, inflater);
        mSections.clear();
        if (mTab == TAB_PARTICIPANTS || mTab == TAB_LABELS) {
            RootAdapter<?, ?> adapter;
            if (mTab == TAB_PARTICIPANTS) {
                mUserAdapter = new UserAdapter(view.getContext());
                mUserAdapter.setOnItemClickListener(this::openUser);
                adapter = mUserAdapter;
            } else {
                // Read-only here: no Edit / Delete menu, as GitLab's Labels tab
                mLabelAdapter = new IssueLabelAdapter(view.getContext(), null);
                adapter = mLabelAdapter;
            }
            // "From the first 20 of 57 work items" while GitLab has more, in the app's section
            // header; no button: the next ones load by themselves (#377)
            mItemsNote = (TextView) inflater.inflate(R.layout.row_search_section, view, false)
                    .findViewById(R.id.tv_title);
            View noteRow = (View) mItemsNote.getParent();
            noteRow.findViewById(R.id.tv_show_all).setVisibility(View.GONE);
            mItemsAdapter = adapter;
            mItemsList = view;
            // The shared spinner at the end while more may be read, as the app's paged lists
            // (PagedDataBaseFragment): when it comes into view, the next page is read, also
            // when the list doesn't fill the screen (#377). After a page failed, "Try again"
            // in its place, as the sections' "Show more": tapped, or the end reached again,
            // only that page is asked for again (#374)
            LinearLayout footer = new LinearLayout(view.getContext());
            footer.setOrientation(LinearLayout.VERTICAL);
            footer.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            mItemsLoadingView = InlineLoading.create(footer);
            footer.addView(mItemsLoadingView);
            TextView retry = (TextView) inflater.inflate(R.layout.row_milestone_more, footer,
                    false);
            retry.setText(R.string.try_again);
            retry.setOnClickListener(v -> loadMoreItems(true));
            footer.addView(retry);
            mItemsRetry = retry;
            mItemsFooter = footer;
            view.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                    if (dy != 0) mItemsScrolled = true;
                }
            });
            view.setAdapter(adapter);
            return;
        }
        ConcatAdapter concat = new ConcatAdapter();
        if (mTab == TAB_WORK_ITEMS) {
            mImageGetter = new HttpImageGetter(view.getContext());
            if (!mRef.group) mImageGetter.setProjectPath(mRef.path);
            mSummary = new SummaryAdapter();
            concat.addAdapter(mSummary);
        }
        if (mTab == TAB_MERGE_REQUESTS) {
            addSection(concat, "ru", R.string.milestone_mr_unassigned);
            addSection(concat, "ro", R.string.milestone_mr_assigned);
            addSection(concat, "rc", R.string.milestone_mr_closed);
            addSection(concat, "rm", R.string.milestone_mr_merged);
        } else {
            addSection(concat, "u", R.string.milestone_unstarted);
            addSection(concat, "o", R.string.milestone_ongoing);
            addSection(concat, "d", R.string.milestone_completed);
        }
        view.setAdapter(concat);
    }

    private void addSection(ConcatAdapter concat, String key, @StringRes int title) {
        Section section = new Section(key, title);
        // The shared issue rows; in a group's milestone, each says which project it's from
        IssueAdapter rows = mRef.group
                ? new RepositoryIssueAdapter(requireContext())
                : new IssueAdapter(requireContext());
        rows.setOnItemClickListener(this::openItem);
        section.rows = rows;
        section.header = new SectionHeaderAdapter(section);
        section.footer = new SectionFooterAdapter(section);
        concat.addAdapter(section.header);
        concat.addAdapter(rows);
        concat.addAdapter(section.footer);
        mSections.add(section);
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setContentShown(false);
        FragmentActivity activity = getActivity();
        if (activity instanceof MilestoneActivity) {
            // The page's data, as soon as it's there and after each refresh
            mSubscriptions.add(((MilestoneActivity) activity).pageData()
                    .subscribe(this::bind, error -> { }));
        }
    }

    @Override
    public void onRefresh() {
        // The page loads everything again and hands it over (pageData)
        if (getView() == null) return;
        mSubscriptionsMore.clear();
        cancelItemsRequest();
        setContentShown(false);
    }

    // "Show more" and further work items, cancelled with the view or by a refresh
    private final CompositeDisposable mSubscriptionsMore = new CompositeDisposable();

    @Override
    public void onDestroyView() {
        if (mImageGetter != null) {
            mImageGetter.destroy();
            mImageGetter = null;
        }
        mSubscriptions.clear();
        mSubscriptionsMore.clear();
        if (mItems != null) mItems.removeListener(mItemsListener);
        cancelItemsRequest();
        mItemsList = null;
        super.onDestroyView();
    }

    @Override
    protected int getEmptyTextResId() {
        return mTab == TAB_LABELS ? R.string.milestone_no_labels
                : mTab == TAB_PARTICIPANTS ? R.string.milestone_no_participants : 0;
    }

    private void bind(Milestones.PageData data) {
        if (getView() == null) return;
        mData = data;
        // From none to one the first time: the whole (single) item
        if (mSummary != null) mSummary.notifyDataSetChanged();
        mSubscriptionsMore.clear();
        if (mTab == TAB_PARTICIPANTS || mTab == TAB_LABELS) {
            // The page's first work items, or all read so far by either tab, before the
            // phone was turned or the tab's view made again; a refresh's new data starts from
            // its first
            cancelItemsRequest();
            if (mItems != null) mItems.removeListener(mItemsListener);
            mItems = data.itemsSoFar();
            mItems.addListener(mItemsListener);
            fillPeopleOrLabels();
        } else {
            for (Section section : mSections) {
                Milestones.ItemsPage page = data.sections.get(section.key);
                if (page != null) section.fill(page, true);
            }
        }
        setContentShown(true);
        updateEmptyState();
    }

    private void loadMore(Section section) {
        if (section.loading || section.nextCursor == null) return;
        section.loading = true;
        section.footer.notifyItemChanged(0);
        final String cursor = section.nextCursor;
        final String title = mTitle;
        final Milestones.Ref ref = mRef;
        mSubscriptionsMore.add(Single.fromCallable(
                        () -> Milestones.loadSectionPage(ref, title, section.key, cursor))
                .compose(RxUtils::doInBackground)
                .subscribe(page -> {
                    section.loading = false;
                    section.fill(page, false);
                }, error -> {
                    section.loading = false;
                    section.footer.notifyItemChanged(0);
                    // What's shown stays; only the message says it failed
                    handleActionFailure("Loading more milestone items failed", error);
                }));
    }

    /** Whether Participants and Labels may read further work items. */
    private boolean canLoadMoreItems() {
        return mItems != null && mItems.canLoadMore();
    }

    /**
     * No rows yet, but more may be read: the list stays, with its note and the spinner, or
     * "Try again" after a failed page; "No participants" / "No labels" once none can be (#374).
     */
    @Override
    protected boolean hasMoreToLoad() {
        return (mTab == TAB_PARTICIPANTS || mTab == TAB_LABELS) && canLoadMoreItems();
    }

    /**
     * Participants and Labels: the end of the list (the spinner) came into view. Only on the
     * tab being looked at: the pager lays out the other tabs too, and only the current one is
     * resumed; {@link #onResume} catches up when the tab is opened. After a failed page, only
     * when scrolled to it again (#374).
     */
    @Override
    public void onScrolledToFooter() {
        if (isResumed()) loadMoreItems(mItemsScrolled);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mItemsList == null) return;
        // After this layout: the spinner shown means the end of the list is in view
        mItemsList.post(() -> {
            if (isResumed() && mItemsList != null && mItemsFooter != null
                    && mItemsFooter.getParent() == mItemsList) {
                loadMoreItems(false);
            }
        });
    }

    /**
     * Participants and Labels: the next work items, one request, when the end of the list is
     * in view. Called while the list binds its rows, so it changes no rows itself: the spinner
     * is already there while more may be read. After a failed page, only {@code retry}: "Try
     * again" tapped or the end scrolled to again (#374).
     */
    private void loadMoreItems(boolean retry) {
        if (mItems == null || (mItems.failed() && !retry)) return;
        // Not while either tab is asking for the next page: both show it when it comes (#374)
        if (!mItems.startLoading()) return;
        final Milestones.ItemsSoFar items = mItems;
        final String cursor = items.cursor();
        // 100, the last page only those left up to 1,000 (#374)
        final int first = items.pageSize();
        final String title = mTitle;
        final Milestones.Ref ref = mRef;
        mItemsRequest = Single.fromCallable(
                        () -> Milestones.loadPeopleAndLabels(ref, title, cursor, first))
                .compose(RxUtils::doInBackground)
                .subscribe(page -> {
                    mItemsRequest = null;
                    // Into the work items it was asked for, for both tabs (onItemsChanged);
                    // cancelled on a refresh
                    items.add(page);
                }, error -> {
                    // What's shown stays, still "From the first …", with "Try again" at the
                    // end in both tabs (onItemsChanged); the message as for the sections' "Show
                    // more", and the same page asked for again when retried (#374)
                    mItemsRequest = null;
                    items.fail();
                    handleActionFailure("Loading more milestone items failed", error);
                });
    }

    /** The page this tab asked for, not read after all: either tab may ask for it again. */
    private void cancelItemsRequest() {
        if (mItemsRequest == null) return;
        mItemsRequest.dispose();
        mItemsRequest = null;
        if (mItems != null) mItems.stopLoading();
    }

    /** Work items read, by this tab or the other one: the rows from all of them (#374). */
    private void onItemsChanged() {
        if (getView() == null || mItemsAdapter == null) return;
        if (mItems.isLoading()) {
            // A failed page asked for again, maybe while the list binds its rows: only the
            // end's spinner in place of "Try again", no rows changed
            updateItemsFooter();
            return;
        }
        fillPeopleOrLabels();
    }

    /** The end of the list: "Try again" after a failed page, else the spinner (#374). */
    private void updateItemsFooter() {
        boolean failed = mItems.failed();
        mItemsLoadingView.setVisibility(failed ? View.GONE : View.VISIBLE);
        mItemsRetry.setVisibility(failed ? View.VISIBLE : View.GONE);
    }

    /**
     * Participants (the assignees of its work items, as GitLab web's) or Labels (with their
     * open and closed work items), from the work items read so far.
     */
    private void fillPeopleOrLabels() {
        // "From the first N of M work items" while GitLab has more; the spinner at the end
        // while more may be read, which reads the next ones when it comes into view, or "Try
        // again" after a failed page (added and removed, not hidden: a hidden row still takes
        // its space; inside the footer, one of the two shown)
        boolean more = canLoadMoreItems();
        updateItemsFooter();
        mItemsScrolled = false;
        mItemsAdapter.setFooterView(more ? mItemsFooter : null, more ? this : null);
        View noteRow = (View) mItemsNote.getParent();
        mItemsAdapter.setHeaderView(mItems.partial() ? noteRow : null);
        mItemsNote.setText(getString(R.string.milestone_first_items, mItems.items.size(),
                mItems.total()));
        if (mTab == TAB_PARTICIPANTS) {
            Map<Long, GitLabUser> people = new LinkedHashMap<>();
            for (GitLabIssue issue : mItems.items) {
                if (issue.assignees == null) continue;
                for (GitLabUser user : issue.assignees) {
                    if (user != null && !people.containsKey(user.id)) people.put(user.id, user);
                }
            }
            mUserAdapter.clear();
            mUserAdapter.addAll(people.values());
        } else {
            Map<String, GitLabLabel> labels = new LinkedHashMap<>();
            for (GitLabIssue issue : mItems.items) {
                if (issue.labelNames == null) continue;
                boolean closed = "closed".equals(issue.state);
                for (GitLabLabel label : issue.labelNames) {
                    if (label == null || label.name == null) continue;
                    GitLabLabel counted = labels.get(label.name);
                    if (counted == null) {
                        counted = GitLabLabel.builder().name(label.name).color(label.color)
                                .build();
                        counted.textColor = label.textColor;
                        counted.description = label.description;
                        counted.openIssuesCount = 0;
                        counted.closedIssuesCount = 0;
                        labels.put(label.name, counted);
                    }
                    if (closed) {
                        counted.closedIssuesCount++;
                    } else {
                        counted.openIssuesCount++;
                    }
                }
            }
            List<GitLabLabel> sorted = new ArrayList<>(labels.values());
            java.util.Collections.sort(sorted, (a, b) -> a.name.compareToIgnoreCase(b.name));
            mLabelAdapter.clear();
            mLabelAdapter.addAll(sorted);
        }
        updateEmptyState();
    }

    private void openUser(GitLabUser user) {
        FragmentActivity activity = getActivity();
        if (activity == null) return;
        android.content.Intent intent = UserActivity.makeIntent(activity, user);
        if (intent != null) startActivity(intent);
    }

    private void openItem(GitLabIssue item) {
        FragmentActivity activity = getActivity();
        if (activity == null || item.webUrl == null) return;
        // Through the app's link handling, so issues and merge requests open where every
        // link to them opens
        IntentUtils.openLinkInternallyOrExternally(activity, Uri.parse(item.webUrl));
    }

    /** One of GitLab web's columns: its count and the rows loaded so far. */
    private static final class Section {
        final String key;
        @StringRes final int title;
        IssueAdapter rows;
        SectionHeaderAdapter header;
        SectionFooterAdapter footer;
        int total;
        String nextCursor;
        boolean loading;

        Section(String key, @StringRes int title) {
            this.key = key;
            this.title = title;
        }

        void fill(Milestones.ItemsPage page, boolean first) {
            if (first) {
                rows.clear();
                loading = false;
            }
            rows.addAll(page.items);
            total = Math.max(page.total, rows.getCount());
            nextCursor = page.nextCursor;
            header.notifyItemChanged(0);
            footer.notifyItemChanged(0);
        }
    }

    private static class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(View view) {
            super(view);
        }
    }

    /** A section's title and count ("Unstarted · 1"), as the app's section headers. */
    private final class SectionHeaderAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final Section mSection;

        SectionHeaderAdapter(Section section) {
            mSection = section;
        }

        @NonNull
        @Override
        public SimpleHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.row_search_section, parent, false);
            view.findViewById(R.id.tv_show_all).setVisibility(View.GONE);
            return new SimpleHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull SimpleHolder holder, int position) {
            TextView title = holder.itemView.findViewById(R.id.tv_title);
            title.setText(getString(R.string.milestone_section_title,
                    getString(mSection.title), mSection.total));
        }

        @Override
        public int getItemCount() {
            return 1;
        }
    }

    /** "Show more" under a section with more, the shared spinner while it loads. */
    private final class SectionFooterAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final Section mSection;

        SectionFooterAdapter(Section section) {
            mSection = section;
        }

        @NonNull
        @Override
        public SimpleHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout container = new LinearLayout(parent.getContext());
            container.setOrientation(LinearLayout.VERTICAL);
            container.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            View spinner = InlineLoading.create(container);
            spinner.setId(R.id.progress);
            container.addView(spinner);
            TextView more = (TextView) LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.row_milestone_more, container, false);
            container.addView(more);
            return new SimpleHolder(container);
        }

        @Override
        public void onBindViewHolder(@NonNull SimpleHolder holder, int position) {
            View spinner = holder.itemView.findViewById(R.id.progress);
            TextView more = holder.itemView.findViewById(R.id.tv_more);
            boolean hasMore = mSection.nextCursor != null;
            spinner.setVisibility(mSection.loading ? View.VISIBLE : View.GONE);
            more.setVisibility(hasMore && !mSection.loading ? View.VISIBLE : View.GONE);
            more.setText(getString(R.string.milestone_show_more, mSection.rows.getCount(),
                    mSection.total));
            more.setOnClickListener(v -> loadMore(mSection));
        }

        @Override
        public int getItemCount() {
            return 1;
        }
    }

    /**
     * The top of Work items: the dates, the progress, the counts, the description (GitLab's
     * rendering, the shared renderer), the burndown and burnup charts and GitLab's note when
     * all work items are closed, in GitLab web's order.
     */
    private final class SummaryAdapter extends RecyclerView.Adapter<SimpleHolder> {
        @NonNull
        @Override
        public SimpleHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new SimpleHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.milestone_summary, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull SimpleHolder holder, int position) {
            if (mData == null) return;
            bindSummary(holder.itemView, mData);
        }

        @Override
        public int getItemCount() {
            return mData != null ? 1 : 0;
        }
    }

    private void bindSummary(View view, Milestones.PageData data) {
        android.content.Context context = view.getContext();
        com.gl4a.gitlab.model.GitLabMilestone m = data.milestone;
        setTextOrHide(view.findViewById(R.id.tv_dates), Milestones.dateRange(context, m));

        Integer percent = Milestones.percentComplete(m);
        view.findViewById(R.id.progress_row).setVisibility(percent != null
                ? View.VISIBLE : View.GONE);
        if (percent != null) {
            ((android.widget.ProgressBar) view.findViewById(R.id.progress)).setProgress(percent);
            ((TextView) view.findViewById(R.id.tv_progress))
                    .setText(Milestones.progressText(context, m));
        }

        String counts = null;
        if (m.totalIssuesCount != null && m.closedIssuesCount != null) {
            counts = context.getString(R.string.milestone_work_items_open_closed,
                    m.totalIssuesCount - m.closedIssuesCount, m.closedIssuesCount);
            if (m.mergeRequestsCount != null) {
                counts = context.getString(R.string.milestone_counts, counts,
                        context.getResources().getQuantityString(R.plurals.pull_request,
                                m.mergeRequestsCount, m.mergeRequestsCount));
            }
        }
        setTextOrHide(view.findViewById(R.id.tv_counts), counts);

        // The description, as GitLab renders it; none if empty
        View description = view.findViewById(R.id.description_container);
        if (TextUtils.isEmpty(m.description()) || mImageGetter == null) {
            description.setVisibility(View.GONE);
        } else {
            description.setVisibility(View.VISIBLE);
            mImageGetter.bindMarkdown(view.findViewById(R.id.tv_desc), m.description(),
                    "milestone:" + mRef.path + ":" + m.iid);
        }

        bindBurnCharts(view, data);

        // GitLab's note, for those who may close it
        FragmentActivity activity = getActivity();
        boolean canManage = activity instanceof MilestoneActivity
                && ((MilestoneActivity) activity).canManage();
        boolean suggestClosing = !m.isClosed() && Milestones.isComplete(m) && canManage;
        setTextOrHide(view.findViewById(R.id.tv_complete), suggestClosing
                ? context.getString(mRef.group ? R.string.milestone_complete_group
                        : R.string.milestone_complete_project) : null);
    }

    private static void setTextOrHide(TextView view, CharSequence text) {
        view.setText(text);
        view.setVisibility(text != null ? View.VISIBLE : View.GONE);
    }

    /** GitLab's burndown and burnup charts; hidden without GitLab's report or anything to draw. */
    private void bindBurnCharts(View view, Milestones.PageData data) {
        View card = view.findViewById(R.id.burn_charts);
        com.gl4a.widget.BurnChartView chart = view.findViewById(R.id.burn_chart);
        boolean show = data.burnup != null && !data.burnup.isEmpty()
                && data.milestone.startDate != null && data.milestone.dueDate != null;
        if (show) {
            chart.setData(data.burnup, data.milestone.startDate, data.milestone.dueDate);
            // Nothing to draw yet (the start date is still to come): no empty box
            show = chart.hasPoints();
        }
        card.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        TextView burndown = view.findViewById(R.id.chart_burndown);
        TextView burnup = view.findViewById(R.id.chart_burnup);
        TextView count = view.findViewById(R.id.chart_count);
        TextView weight = view.findViewById(R.id.chart_weight);
        burndown.setOnClickListener(v -> { mBurnup = false; updateBurnChart(view); });
        burnup.setOnClickListener(v -> { mBurnup = true; updateBurnChart(view); });
        count.setOnClickListener(v -> { mByWeight = false; updateBurnChart(view); });
        weight.setOnClickListener(v -> { mByWeight = true; updateBurnChart(view); });
        updateBurnChart(view);
    }

    /** The chosen chart and measure, the choices marked as the app's text buttons. */
    private void updateBurnChart(View view) {
        ((com.gl4a.widget.BurnChartView) view.findViewById(R.id.burn_chart))
                .setMode(mBurnup, mByWeight);
        markChoice(view.findViewById(R.id.chart_burndown), !mBurnup);
        markChoice(view.findViewById(R.id.chart_burnup), mBurnup);
        markChoice(view.findViewById(R.id.chart_count), !mByWeight);
        markChoice(view.findViewById(R.id.chart_weight), mByWeight);
    }

    private void markChoice(TextView choice, boolean chosen) {
        // The chosen one in the accent, as MoreButton's text (?attr/colorAccent)
        choice.setTextColor(com.gl4a.utils.UiUtils.resolveColor(choice.getContext(), chosen
                ? androidx.appcompat.R.attr.colorAccent : android.R.attr.textColorSecondary));
        choice.setSelected(chosen);
    }
}
