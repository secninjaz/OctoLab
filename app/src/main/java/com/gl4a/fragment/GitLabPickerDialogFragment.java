package com.gl4a.fragment;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabMilestone;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabIssueService;
import com.gl4a.gitlab.service.GitLabProjectService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.InlineLoading;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.utils.WorkItemWidgets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import io.reactivex.Single;
import io.reactivex.disposables.Disposable;
import retrofit2.Response;

/**
 * THE way to pick a project's labels, milestones or members (#354): every such list (issue and
 * MR filters, an issue's labels, milestone and assignees) looks and behaves the same, whatever
 * its size. Pickers asked GitLab for one page of 100 and stopped there, so on a big project
 * (gitlab-org/gitlab) the labels ended at "Acc…"; asking for every page would cost dozens of
 * requests against gitlab.com's limit. Instead:
 * <ul>
 * <li>One request opens it: the first page of 100. The next page, as GitLab's X-Next-Page says,
 * is asked for only when the list is scrolled near its end; a short list has nothing more.</li>
 * <li>The search box at the top asks GitLab itself (labels {@code ?search=}, milestones
 * {@code ?search=}, members {@code ?query=}) after a short pause in typing; a newer search
 * cancels the one in flight.</li>
 * <li>The current selection is shown, checked, at the top, even if it's beyond the loaded pages,
 * and OK returns all of it, including what was never loaded.</li>
 * <li>Fixed entries ("Any label", "No milestone"…) stay at the top whatever the search.</li>
 * </ul>
 * The loaded list is kept per host and tag ({@link State}), so turning the screen or opening
 * the picker again asks GitLab nothing until the host {@link #forget}s it (refresh, labels or
 * milestones managed). Results go to the host activity's {@link Callback}, keyed by the tag.
 */
public class GitLabPickerDialogFragment extends DialogFragment {
    public static final int KIND_LABEL = 0;
    public static final int KIND_MILESTONE = 1;
    public static final int KIND_MEMBER = 2;
    // A work item's status, iteration and parent (#348), from GitLab's GraphQL by project path:
    // statuses as GitLab allows them for an issue there, open iterations, open parents of the
    // types given (e.g. epics); their pages by GraphQL's cursor
    public static final int KIND_STATUS = 3;
    public static final int KIND_ITERATION = 4;
    public static final int KIND_PARENT = 5;
    // A project's branches and tags by name (#372: the pipelines list's Branch name and Tag
    // name filters), GitLab's REST lists and search, as labels and milestones
    public static final int KIND_BRANCH = 6;
    public static final int KIND_TAG = 7;

    private static final int PER_PAGE = 100;
    private static final long SEARCH_DELAY_MS = 400;
    // How close to the end scrolling asks for the next page
    private static final int NEAR_END_ROWS = 10;

    private static final String KEY_KIND = "kind";
    private static final String KEY_PROJECT_ID = "project_id";
    private static final String KEY_PATH = "path";
    private static final String KEY_TYPES = "types";
    private static final String KEY_TITLE = "title";
    private static final String KEY_MULTI = "multi";
    private static final String KEY_FIXED = "fixed";
    private static final String KEY_SELECTED_FIXED = "selected_fixed";
    private static final String KEY_SELECTED = "selected";
    private static final String KEY_NEUTRAL = "neutral";
    private static final String STATE_PINNED = "pinned";
    private static final String STATE_SELECTED = "selected";

    public interface Callback {
        /**
         * Single choice: a fixed entry ({@code fixedIndex} from 0, {@code item} null) or an item
         * ({@code fixedIndex} -1).
         */
        void onPickerItemSelected(String tag, int fixedIndex, @Nullable Item item);

        /** Multiple choice, on OK: every selected item, also those never loaded. */
        default void onPickerItemsSelected(String tag, List<Item> items) {
        }

        /** The neutral button, e.g. "Manage labels". */
        default void onPickerNeutralButton(String tag) {
        }
    }

    /**
     * A radio-button picker: an item or one of {@code fixedEntries} is chosen with a tap.
     *
     * @param selectedFixed the selected fixed entry, or -1 when {@code selected} (or nothing) is
     * @param neutralResId a neutral button, or 0
     */
    public static <C extends FragmentActivity & Callback> void showSingle(C host, String tag,
            int kind, long projectId, @StringRes int titleResId, List<String> fixedEntries,
            int selectedFixed, @Nullable Item selected, @StringRes int neutralResId) {
        showSingle(host, tag, kind, projectId, null, null, titleResId, fixedEntries,
                selectedFixed, selected, neutralResId);
    }

    /**
     * A radio-button picker of a work item's status, iteration or parent (#348), from the
     * project at {@code projectPath}; {@code types} the parent types, e.g. "EPIC", else null.
     */
    public static <C extends FragmentActivity & Callback> void showSingle(C host, String tag,
            int kind, long projectId, @Nullable String projectPath,
            @Nullable List<String> types, @StringRes int titleResId, List<String> fixedEntries,
            int selectedFixed, @Nullable Item selected, @StringRes int neutralResId) {
        ArrayList<Item> selection = new ArrayList<>();
        if (selected != null && selectedFixed < 0) selection.add(selected);
        show(host, tag, kind, projectId, projectPath, types, titleResId, false, fixedEntries,
                selectedFixed, selection, neutralResId);
    }

    /** A checkbox picker with OK and Cancel. */
    public static <C extends FragmentActivity & Callback> void showMulti(C host, String tag,
            int kind, long projectId, @StringRes int titleResId, List<Item> selected,
            @StringRes int neutralResId) {
        show(host, tag, kind, projectId, null, null, titleResId, true, Collections.emptyList(),
                -1, new ArrayList<>(selected), neutralResId);
    }

    private static void show(FragmentActivity host, String tag, int kind, long projectId,
            @Nullable String projectPath, @Nullable List<String> types,
            @StringRes int titleResId, boolean multi, List<String> fixedEntries,
            int selectedFixed, ArrayList<Item> selected, @StringRes int neutralResId) {
        Bundle args = new Bundle();
        args.putInt(KEY_KIND, kind);
        args.putLong(KEY_PROJECT_ID, projectId);
        args.putString(KEY_PATH, projectPath);
        args.putStringArrayList(KEY_TYPES, types != null ? new ArrayList<>(types) : null);
        args.putInt(KEY_TITLE, titleResId);
        args.putBoolean(KEY_MULTI, multi);
        args.putStringArrayList(KEY_FIXED, new ArrayList<>(fixedEntries));
        args.putInt(KEY_SELECTED_FIXED, selectedFixed);
        args.putParcelableArrayList(KEY_SELECTED, selected);
        args.putInt(KEY_NEUTRAL, neutralResId);
        GitLabPickerDialogFragment f = new GitLabPickerDialogFragment();
        f.setArguments(args);
        // Once: a second quick tap opened a second picker sharing the first one's list
        if (host.getSupportFragmentManager().findFragmentByTag(tag) != null) return;
        f.show(host.getSupportFragmentManager(), tag);
    }

    /** Drops the list kept for {@code tag}, so the picker asks GitLab again when next opened. */
    public static void forget(FragmentActivity host, String tag) {
        state(host, tag).reset();
    }

    private static State state(FragmentActivity host, String tag) {
        return new ViewModelProvider(host).get("GitLabPicker:" + tag, State.class);
    }

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mSearchRunnable = this::applySearch;
    private final Runnable mOnStateChanged = this::updateRows;

    private State mState;
    private boolean mMulti;
    private List<String> mFixed;
    private int mSelectedFixed;
    // The selection as it was opened, plus what's checked while searching: shown at the top of
    // the plain list, so it's there even if beyond the loaded pages, and not again in its page
    private ArrayList<Item> mPinned;
    // The selection as it was opened: those stay pinned when unchecked
    private final Set<String> mInitialKeys = new HashSet<>();
    private final LinkedHashMap<String, Item> mSelected = new LinkedHashMap<>();
    private EditText mSearchView;
    private RecyclerView mList;
    private final RowAdapter mAdapter = new RowAdapter();

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Bundle args = requireArguments();
        int kind = args.getInt(KEY_KIND);
        long projectId = args.getLong(KEY_PROJECT_ID);
        String projectPath = args.getString(KEY_PATH);
        ArrayList<String> types = args.getStringArrayList(KEY_TYPES);
        mMulti = args.getBoolean(KEY_MULTI);
        mFixed = args.getStringArrayList(KEY_FIXED);
        mSelectedFixed = args.getInt(KEY_SELECTED_FIXED, -1);

        ArrayList<Item> selected = savedInstanceState != null
                ? savedInstanceState.getParcelableArrayList(STATE_SELECTED)
                : args.getParcelableArrayList(KEY_SELECTED);
        for (Item item : selected) mSelected.put(item.key(), item);
        ArrayList<Item> initial = args.getParcelableArrayList(KEY_SELECTED);
        if (initial != null) {
            for (Item item : initial) mInitialKeys.add(item.key());
        }
        mPinned = savedInstanceState != null
                ? savedInstanceState.getParcelableArrayList(STATE_PINNED)
                : new ArrayList<>(selected);

        mState = state(requireActivity(), getTag());
        if (mState.kind != kind || mState.projectId != projectId
                || !java.util.Objects.equals(mState.projectPath, projectPath)
                || !java.util.Objects.equals(mState.types, types)) {
            mState.reset();
            mState.kind = kind;
            mState.projectId = projectId;
            mState.projectPath = projectPath;
            mState.types = types;
        }
        if (savedInstanceState == null) {
            // Opened anew: the plain list, as kept or loaded now, and no search
            mState.setQuery("");
            mState.failed = false;
        }
        mState.onChange = mOnStateChanged;

        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_gitlab_picker, null);
        mSearchView = view.findViewById(R.id.search);
        mSearchView.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                mHandler.removeCallbacks(mSearchRunnable);
                mHandler.postDelayed(mSearchRunnable, SEARCH_DELAY_MS);
            }
        });
        mList = view.findViewById(R.id.list);
        mList.setLayoutManager(new LinearLayoutManager(requireContext()));
        mList.setAdapter(mAdapter);
        mList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                // Scrolled near the end: the next page. Only when the user scrolls, so laying
                // out the list never asks for page after page by itself.
                LinearLayoutManager lm = (LinearLayoutManager) recyclerView.getLayoutManager();
                if (dy > 0 && lm != null && lm.findLastVisibleItemPosition()
                        >= mAdapter.getItemCount() - NEAR_END_ROWS) {
                    loadMore();
                }
            }
        });
        updateRows();
        loadMore();

        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext())
                .setTitle(args.getInt(KEY_TITLE))
                .setView(view)
                .setNegativeButton(R.string.cancel, null);
        if (mMulti) {
            builder.setPositiveButton(R.string.ok, (dialog, which) ->
                    callback().onPickerItemsSelected(getTag(),
                            new ArrayList<>(mSelected.values())));
        }
        int neutralResId = args.getInt(KEY_NEUTRAL);
        if (neutralResId != 0) {
            builder.setNeutralButton(neutralResId, (dialog, which) ->
                    callback().onPickerNeutralButton(getTag()));
        }
        AlertDialog dialog = builder.create();
        // The list stays above the keyboard while searching
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return dialog;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putParcelableArrayList(STATE_SELECTED, new ArrayList<>(mSelected.values()));
        outState.putParcelableArrayList(STATE_PINNED, mPinned);
    }

    @Override
    public void onDestroy() {
        mHandler.removeCallbacks(mSearchRunnable);
        if (mState != null && mState.onChange == mOnStateChanged) {
            mState.onChange = null;
        }
        super.onDestroy();
    }

    private Callback callback() {
        return (Callback) requireActivity();
    }

    private void applySearch() {
        if (mSearchView == null) return;
        if (mState.setQuery(mSearchView.getText().toString().trim())) {
            updateRows();
            mList.scrollToPosition(0);
            loadMore();
        }
    }

    /** The current list's next page, unless it's loading, failed or there's none. */
    private void loadMore() {
        final State state = mState;
        final Listing listing = state.current();
        if (state.request != null || state.failed || listing.next == 0) return;
        Single<Chunk> request = isGraphQLKind(state.kind)
                ? graphQLPage(state.kind, state.projectPath, state.types,
                        state.query.isEmpty() ? null : state.query, listing.cursor)
                : page(state.kind, state.projectId,
                        state.query.isEmpty() ? null : state.query, listing.next)
                        .map(page -> new Chunk(page.items(),
                                page.next() != null ? page.next() : 0, null));
        state.request = request
                .compose(RxUtils::doInBackground)
                .subscribe(page -> {
                    state.request = null;
                    // Once each: GitLab's members/all lists someone once per way they're a
                    // member (e.g. through two invited groups), and pages can overlap
                    for (Item item : page.items) {
                        if (listing.keys.add(item.key())) listing.items.add(item);
                    }
                    listing.next = page.next;
                    listing.cursor = page.cursor;
                    state.changed();
                }, error -> {
                    state.request = null;
                    state.failed = true;
                    state.changed();
                });
    }

    /** One page of up to 100 of the kind's list, as GitLab answers it; all when search is null. */
    private static Single<GitLabPage<Item>> page(int kind, long projectId,
            @Nullable String search, int page) {
        if (kind == KIND_MEMBER) {
            return pageOf(ServiceFactory.get(GitLabProjectService.class, false)
                    .getAllMembers(projectId, search, page, PER_PAGE), Item::of);
        } else if (kind == KIND_BRANCH) {
            return pageOf(ServiceFactory.get(GitLabProjectService.class, false)
                    .searchBranches(projectId, search, page, PER_PAGE),
                    branch -> Item.ofRef(KIND_BRANCH, branch.name));
        } else if (kind == KIND_TAG) {
            return pageOf(ServiceFactory.get(GitLabProjectService.class, false)
                    .searchTags(projectId, search, page, PER_PAGE),
                    tag -> Item.ofRef(KIND_TAG, tag.name));
        } else if (kind == KIND_MILESTONE) {
            return pageOf(ServiceFactory.get(GitLabIssueService.class, false)
                    .getMilestones(projectId, "active", search, page, PER_PAGE), Item::of);
        }
        return pageOf(ServiceFactory.get(GitLabIssueService.class, false)
                .getLabels(projectId, search, page, PER_PAGE), Item::of);
    }

    private static <T> Single<GitLabPage<Item>> pageOf(Single<Response<List<T>>> call,
            Function<T, Item> toItem) {
        return call.<GitLabPage<Item>>map(response -> {
            ApiHelpers.throwOnFailure(response);
            return new ApiHelpers.PageAdapter<>(ApiHelpers.toPage(response), toItem);
        });
    }

    /** A page as the list takes it: its items, the next page (0: none) and GraphQL's cursor. */
    private static final class Chunk {
        final List<Item> items;
        final int next;
        final String cursor;

        Chunk(List<Item> items, int next, @Nullable String cursor) {
            this.items = items != null ? items : new ArrayList<>();
            this.next = next;
            this.cursor = cursor;
        }
    }

    private static boolean isGraphQLKind(int kind) {
        return kind == KIND_STATUS || kind == KIND_ITERATION || kind == KIND_PARENT;
    }

    // The statuses GitLab allows for an issue in the project, its own lifecycle's (#348); of
    // the project's types, the issue's, picked by its icon (WorkItemFeatures.issueTypeNode):
    // GitLab deprecates asking for it by name: ISSUE (19.0, #377)
    private static final String STATUSES_QUERY =
            "query($path: ID!) { project(fullPath: $path) { workItemTypes {"
            + " nodes { name iconName widgetDefinitions { type"
            + " ... on WorkItemWidgetDefinitionStatus { allowedStatuses { id name color } }"
            + " } } } } }";

    // Open iterations, current and upcoming, of the project's groups, by cadence as GitLab
    private static final String ITERATIONS_QUERY =
            "query($path: ID!, $search: String, $after: String) { project(fullPath: $path) {"
            + " iterations(state: opened, search: $search, in: [TITLE, CADENCE_TITLE],"
            + " includeAncestors: true, sort: CADENCE_AND_DUE_DATE_ASC, first: 100,"
            + " after: $after) { nodes { id title startDate dueDate iterationCadence { title } }"
            + " pageInfo { hasNextPage endCursor } } } }";

    // Open work items of the parent types (e.g. epics) in the project's group and above
    private static final String PARENTS_QUERY =
            "query($path: ID!, $types: [IssueType!], $search: String, $after: String) {"
            + " project(fullPath: $path) { group { workItems(types: $types, search: $search,"
            + " state: opened, includeAncestors: true, first: 100, after: $after) {"
            + " nodes { id title reference(full: true) } pageInfo { hasNextPage endCursor } } } } }";

    /**
     * One page of statuses, iterations or parents over GraphQL (#348): GitLab searches
     * iterations and parents; the few statuses are all in one answer, searched here.
     */
    @SuppressWarnings("unchecked")
    private static Single<Chunk> graphQLPage(int kind, @Nullable String projectPath,
            @Nullable List<String> types, @Nullable String search, @Nullable String cursor) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", projectPath != null ? projectPath : "");
        if (search != null) variables.put("search", search);
        if (cursor != null) variables.put("after", cursor);
        if (kind == KIND_STATUS) {
            return WorkItemWidgets.graphQL(STATUSES_QUERY, variables).map(response -> {
                List<Item> items = new ArrayList<>();
                Map<String, Object> issueType = com.gl4a.utils.WorkItemFeatures.issueTypeNode(
                        WorkItemWidgets.at(response, "data", "project", "workItemTypes",
                                "nodes"));
                Object definitions = issueType != null
                        ? issueType.get("widgetDefinitions") : null;
                if (definitions instanceof List) {
                    for (Object definition : (List<?>) definitions) {
                        Object statuses = definition instanceof Map
                                ? ((Map<String, Object>) definition).get("allowedStatuses")
                                : null;
                        if (!(statuses instanceof List)) continue;
                        for (Object s : (List<?>) statuses) {
                            if (!(s instanceof Map)) continue;
                            Map<String, Object> status = (Map<String, Object>) s;
                            String id = WorkItemWidgets.stringOf(status.get("id"));
                            String name = WorkItemWidgets.stringOf(status.get("name"));
                            if (id == null || name == null) continue;
                            if (search != null && !name.toLowerCase(Locale.getDefault())
                                    .contains(search.toLowerCase(Locale.getDefault()))) {
                                continue;
                            }
                            items.add(Item.ofStatus(id, name,
                                    WorkItemWidgets.stringOf(status.get("color"))));
                        }
                    }
                }
                return new Chunk(items, 0, null);
            });
        }
        final boolean iterations = kind == KIND_ITERATION;
        if (!iterations) {
            variables.put("types", types != null ? types : Collections.singletonList("EPIC"));
        }
        return WorkItemWidgets.graphQL(iterations ? ITERATIONS_QUERY : PARENTS_QUERY, variables)
                .map(response -> {
                    Object connection = iterations
                            ? WorkItemWidgets.at(response, "data", "project", "iterations")
                            : WorkItemWidgets.at(response, "data", "project", "group",
                                    "workItems");
                    List<Item> items = new ArrayList<>();
                    // A project in a user's namespace has no group, so no epics
                    if (!(connection instanceof Map)) return new Chunk(items, 0, null);
                    Map<String, Object> page = (Map<String, Object>) connection;
                    Object nodes = page.get("nodes");
                    if (nodes instanceof List) {
                        for (Object n : (List<?>) nodes) {
                            if (!(n instanceof Map)) continue;
                            Map<String, Object> node = (Map<String, Object>) n;
                            String id = WorkItemWidgets.stringOf(node.get("id"));
                            if (id == null) continue;
                            if (iterations) {
                                String name = WorkItemWidgets.iterationName(
                                        com.gl4a.Gl4Application.get(),
                                        WorkItemWidgets.stringOf(node.get("title")),
                                        WorkItemWidgets.stringOf(node.get("startDate")),
                                        WorkItemWidgets.stringOf(node.get("dueDate")));
                                Object cadence = node.get("iterationCadence");
                                items.add(Item.ofIteration(id, name != null ? name : id,
                                        cadence instanceof Map ? WorkItemWidgets.stringOf(
                                                ((Map<String, Object>) cadence).get("title"))
                                                : null));
                            } else {
                                String title = WorkItemWidgets.stringOf(node.get("title"));
                                items.add(Item.ofParent(id, title != null ? title : id,
                                        WorkItemWidgets.stringOf(node.get("reference"))));
                            }
                        }
                    }
                    Object hasNext = WorkItemWidgets.at(page, "pageInfo", "hasNextPage");
                    String endCursor = WorkItemWidgets.stringOf(
                            WorkItemWidgets.at(page, "pageInfo", "endCursor"));
                    boolean more = Boolean.TRUE.equals(hasNext) && endCursor != null;
                    // "next" only says there's more; the cursor says where
                    return new Chunk(items, more ? 1 : 0, endCursor);
                });
    }

    private void onRowClicked(Row row) {
        // The loading row isn't a choice: tapping it chose "nothing" and cleared the value
        if (row.type == Row.LOADING) return;
        if (row.type == Row.MESSAGE) {
            // Couldn't load: try again
            if (mState.failed) {
                mState.failed = false;
                updateRows();
                loadMore();
            }
            return;
        }
        if (!mMulti) {
            callback().onPickerItemSelected(getTag(), row.fixedIndex, row.item);
            dismiss();
            return;
        }
        if (row.item == null) return;
        String key = row.item.key();
        if (mSelected.remove(key) == null) {
            mSelected.put(key, row.item);
            if (!mState.query.isEmpty() && !containsKey(mPinned, key)) {
                // Checked in a search: at the top of the plain list with the rest
                mPinned.add(row.item);
            }
        } else if (!mInitialKeys.contains(key)) {
            // Unchecked again: back in its own place, not left pinned at the top
            for (int i = mPinned.size() - 1; i >= 0; i--) {
                if (mPinned.get(i).key().equals(key)) mPinned.remove(i);
            }
        }
        mAdapter.notifyItemChanged(mAdapter.rows.indexOf(row));
    }

    private static boolean containsKey(List<Item> items, String key) {
        for (Item item : items) {
            if (item.key().equals(key)) return true;
        }
        return false;
    }

    private void updateRows() {
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < mFixed.size(); i++) {
            rows.add(new Row(Row.FIXED, i, null));
        }
        int itemRows = 0;
        Listing listing = mState.current();
        if (mState.query.isEmpty()) {
            Set<String> pinnedKeys = new HashSet<>();
            for (Item item : mPinned) {
                pinnedKeys.add(item.key());
                rows.add(new Row(Row.ITEM, -1, item));
                itemRows++;
            }
            for (Item item : listing.items) {
                if (pinnedKeys.contains(item.key())) continue;
                rows.add(new Row(Row.ITEM, -1, item));
                itemRows++;
            }
        } else {
            for (Item item : listing.items) {
                rows.add(new Row(Row.ITEM, -1, item));
                itemRows++;
            }
        }
        if (mState.failed) {
            rows.add(new Row(Row.MESSAGE, -1, null));
        } else if (listing.next != 0) {
            rows.add(new Row(Row.LOADING, -1, null));
        } else if (itemRows == 0) {
            rows.add(new Row(Row.MESSAGE, -1, null));
        }
        mAdapter.setRows(rows);
    }

    /**
     * What an empty list says: "Nothing found" for a search, else that there are none to
     * choose from and where, so an empty group doesn't look like a failed search.
     */
    @StringRes
    private int emptyMessage() {
        if (!mState.query.isEmpty()) return R.string.picker_nothing_found;
        switch (mState.kind) {
            case KIND_LABEL: return R.string.picker_none_labels;
            case KIND_MILESTONE: return R.string.picker_none_milestones;
            case KIND_MEMBER: return R.string.picker_none_members;
            case KIND_STATUS: return R.string.picker_none_statuses;
            case KIND_ITERATION: return R.string.picker_none_iterations;
            case KIND_PARENT: return R.string.picker_none_parents;
            case KIND_BRANCH: return R.string.picker_none_branches;
            case KIND_TAG: return R.string.picker_none_tags;
            default: return R.string.picker_nothing_found;
        }
    }

    private boolean isChecked(Row row) {
        if (row.type == Row.FIXED) return row.fixedIndex == mSelectedFixed;
        return mSelected.containsKey(row.item.key());
    }

    private static final class Row {
        static final int FIXED = 0;
        static final int ITEM = 1;
        static final int LOADING = 2;
        static final int MESSAGE = 3;

        final int type;
        final int fixedIndex;
        final Item item;

        Row(int type, int fixedIndex, Item item) {
            this.type = type;
            this.fixedIndex = fixedIndex;
            this.item = item;
        }
    }

    private final class RowAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        List<Row> rows = new ArrayList<>();

        @SuppressWarnings("NotifyDataSetChanged")
        void setRows(List<Row> newRows) {
            rows = newRows;
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            View view;
            if (type == Row.LOADING) {
                view = InlineLoading.create(parent);
            } else if (type == Row.MESSAGE) {
                view = inflater.inflate(R.layout.row_gitlab_picker_message, parent, false);
            } else {
                view = inflater.inflate(R.layout.row_gitlab_picker, parent, false);
            }
            RecyclerView.ViewHolder holder = new RecyclerView.ViewHolder(view) {
            };
            view.setOnClickListener(v -> {
                int position = holder.getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION) onRowClicked(rows.get(position));
            });
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Row row = rows.get(position);
            View view = holder.itemView;
            if (row.type == Row.LOADING) {
                return;
            }
            if (row.type == Row.MESSAGE) {
                ((TextView) view).setText(mState.failed
                        ? R.string.picker_load_failed : emptyMessage());
                return;
            }
            Context context = view.getContext();
            view.findViewById(R.id.radio).setVisibility(mMulti ? View.GONE : View.VISIBLE);
            view.findViewById(R.id.check).setVisibility(mMulti ? View.VISIBLE : View.GONE);
            boolean checked = isChecked(row);
            ((android.widget.CompoundButton) view.findViewById(
                    mMulti ? R.id.check : R.id.radio)).setChecked(checked);
            // The row is what's tapped: screen readers hear it as checked or not
            final boolean rowChecked = checked;
            androidx.core.view.ViewCompat.setAccessibilityDelegate(view,
                    new androidx.core.view.AccessibilityDelegateCompat() {
                        @Override
                        public void onInitializeAccessibilityNodeInfo(@NonNull View host,
                                @NonNull androidx.core.view.accessibility
                                        .AccessibilityNodeInfoCompat info) {
                            super.onInitializeAccessibilityNodeInfo(host, info);
                            info.setCheckable(true);
                            info.setChecked(rowChecked);
                        }
                    });

            ImageView avatar = view.findViewById(R.id.avatar);
            TextView text = view.findViewById(R.id.text);
            Item item = row.item;
            if (item != null && item.kind == KIND_MEMBER) {
                GitLabUser user = item.toUser();
                avatar.setVisibility(View.VISIBLE);
                AvatarHandler.assignAvatar(avatar, user);
                text.setText(ApiHelpers.getUserNameWithLogin(context, user));
            } else {
                avatar.setVisibility(View.GONE);
                if (item == null) {
                    text.setText(mFixed.get(row.fixedIndex));
                } else if (item.kind == KIND_LABEL) {
                    // As labels show everywhere: GitLab's pill (#341)
                    text.setText(UiUtils.formatLabelList(context,
                            Collections.singletonList(item.toLabel())));
                } else if (item.kind == KIND_STATUS && item.color != null) {
                    // A status with its colour's dot, as GitLab shows it (#348)
                    android.text.SpannableStringBuilder status =
                            new android.text.SpannableStringBuilder("\u25CF ");
                    try {
                        status.setSpan(new android.text.style.ForegroundColorSpan(
                                android.graphics.Color.parseColor(item.color)), 0, 1,
                                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    } catch (IllegalArgumentException ignored) {
                        // a colour Android can't read: the dot in the text's
                    }
                    status.append(item.name);
                    text.setText(status);
                } else if (item.detail != null) {
                    // An iteration's cadence, a parent's reference, smaller after it (#348)
                    android.text.SpannableStringBuilder withDetail =
                            new android.text.SpannableStringBuilder(item.name).append("  ");
                    int start = withDetail.length();
                    withDetail.append(item.detail);
                    withDetail.setSpan(new android.text.style.RelativeSizeSpan(0.8f), start,
                            withDetail.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    withDetail.setSpan(new android.text.style.ForegroundColorSpan(
                            UiUtils.resolveColor(context, android.R.attr.textColorSecondary)),
                            start, withDetail.length(),
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    text.setText(withDetail);
                } else {
                    text.setText(item.name);
                }
            }
        }
    }

    /** A list as loaded so far; {@code next} is the page to ask for, 0 when all are loaded. */
    static final class Listing {
        final List<Item> items = new ArrayList<>();
        final Set<String> keys = new HashSet<>();
        int next = 1;
        // GraphQL's cursor for the next page, for statuses, iterations and parents (#348)
        String cursor;
    }

    /**
     * What a host's picker has loaded, kept in the host's ViewModel: turning the screen or opening
     * the picker again shows it without asking GitLab, and a page on its way still arrives.
     */
    public static class State extends ViewModel {
        int kind = -1;
        long projectId;
        String projectPath;
        List<String> types;
        final Listing plain = new Listing();
        String query = "";
        Listing found;
        boolean failed;
        Disposable request;
        Runnable onChange;

        Listing current() {
            return query.isEmpty() ? plain : found;
        }

        /** Whether the query changed; a search in flight is cancelled, its answer not wanted. */
        boolean setQuery(String newQuery) {
            if (newQuery.equals(query)) return false;
            cancel();
            failed = false;
            query = newQuery;
            found = newQuery.isEmpty() ? null : new Listing();
            return true;
        }

        void changed() {
            if (onChange != null) onChange.run();
        }

        void reset() {
            cancel();
            plain.items.clear();
            plain.keys.clear();
            plain.next = 1;
            plain.cursor = null;
            query = "";
            found = null;
            failed = false;
        }

        private void cancel() {
            if (request != null) {
                request.dispose();
                request = null;
            }
        }

        @Override
        protected void onCleared() {
            cancel();
            onChange = null;
        }
    }

    /**
     * A label, milestone or member as the picker keeps it: enough to show it and to give the
     * host back the GitLabLabel, GitLabMilestone or GitLabUser it had, across screen turns.
     */
    public static class Item implements Parcelable {
        public final int kind;
        public final long id;
        public final int iid;
        /** A label's name, a milestone's title, a member's display name. */
        public final String name;
        public final String color;
        public final String textColor;
        public final String username;
        public final String avatarUrl;
        /** A status's, iteration's or parent's GraphQL global ID (#348). */
        public final String gid;
        /** Shown smaller after the name: an iteration's cadence, a parent's reference. */
        public final String detail;

        private Item(int kind, long id, int iid, String name, String color, String textColor,
                String username, String avatarUrl, String gid, String detail) {
            this.kind = kind;
            this.id = id;
            this.iid = iid;
            this.name = name;
            this.color = color;
            this.textColor = textColor;
            this.username = username;
            this.avatarUrl = avatarUrl;
            this.gid = gid;
            this.detail = detail;
        }

        public static Item of(GitLabLabel label) {
            return new Item(KIND_LABEL, label.id, 0, label.name, label.color, label.textColor,
                    null, null, null, null);
        }

        public static Item of(GitLabMilestone milestone) {
            return new Item(KIND_MILESTONE, milestone.id, milestone.iid, milestone.title, null,
                    null, null, null, null, null);
        }

        public static Item of(GitLabUser user) {
            return new Item(KIND_MEMBER, user.id, 0, user.name, null, null, user.username,
                    user.avatarUrl, null, null);
        }

        /** A work item status, by its global ID; {@code color} as GitLab's "#1f75cb". */
        public static Item ofStatus(String gid, String name, @Nullable String color) {
            return new Item(KIND_STATUS, 0, 0, name, color, null, null, null, gid, null);
        }

        /** An iteration, by its global ID: its title or dates, and its cadence. */
        public static Item ofIteration(String gid, String name, @Nullable String cadence) {
            return new Item(KIND_ITERATION, 0, 0, name, null, null, null, null, gid, cadence);
        }

        /** A parent work item, by its global ID: its title and reference. */
        public static Item ofParent(String gid, String title, @Nullable String reference) {
            return new Item(KIND_PARENT, 0, 0, title, null, null, null, null, gid, reference);
        }

        /** A branch or a tag ({@link #KIND_BRANCH}, {@link #KIND_TAG}), by its name. */
        public static Item ofRef(int kind, String name) {
            return new Item(kind, 0, 0, name, null, null, null, null, null, null);
        }

        /**
         * The same label, milestone or member: labels and milestones by name, as the filters
         * know them, so a filter's value alone matches its loaded item.
         */
        public String key() {
            if (kind == KIND_LABEL) return "l:" + name;
            if (kind == KIND_MILESTONE) return "m:" + name;
            if (kind == KIND_STATUS) return "s:" + gid;
            if (kind == KIND_ITERATION) return "i:" + gid;
            if (kind == KIND_PARENT) return "p:" + gid;
            if (kind == KIND_BRANCH) return "b:" + name;
            if (kind == KIND_TAG) return "t:" + name;
            // Usernames are matched as GitLab does, whatever their case
            return "u:" + (username != null ? username.toLowerCase(java.util.Locale.ROOT) : null);
        }

        public GitLabLabel toLabel() {
            GitLabLabel label = new GitLabLabel();
            label.id = id;
            label.name = name;
            label.color = color;
            label.textColor = textColor;
            return label;
        }

        public GitLabMilestone toMilestone() {
            GitLabMilestone milestone = new GitLabMilestone();
            milestone.id = id;
            milestone.iid = iid;
            milestone.title = name;
            return milestone;
        }

        public GitLabUser toUser() {
            GitLabUser user = GitLabUser.create(username, id);
            user.name = name;
            user.avatarUrl = avatarUrl;
            return user;
        }

        protected Item(Parcel in) {
            kind = in.readInt();
            id = in.readLong();
            iid = in.readInt();
            name = in.readString();
            color = in.readString();
            textColor = in.readString();
            username = in.readString();
            avatarUrl = in.readString();
            gid = in.readString();
            detail = in.readString();
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            dest.writeInt(kind);
            dest.writeLong(id);
            dest.writeInt(iid);
            dest.writeString(name);
            dest.writeString(color);
            dest.writeString(textColor);
            dest.writeString(username);
            dest.writeString(avatarUrl);
            dest.writeString(gid);
            dest.writeString(detail);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        public static final Creator<Item> CREATOR = new Creator<Item>() {
            @Override
            public Item createFromParcel(Parcel in) {
                return new Item(in);
            }

            @Override
            public Item[] newArray(int size) {
                return new Item[size];
            }
        };
    }
}
