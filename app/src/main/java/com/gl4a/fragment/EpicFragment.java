package com.gl4a.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.EditEpicCommentActivity;
import com.gl4a.activities.EpicActivity;
import com.gl4a.activities.IssueActivity;
import com.gl4a.adapter.RepositoryIssueAdapter;
import com.gl4a.gitlab.model.GitLabAwardEmoji;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabDiscussion;
import com.gl4a.gitlab.model.GitLabEpicDetailsResponse;
import com.gl4a.gitlab.model.GitLabGraphQLUser;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabEpicService;
import com.gl4a.model.TimelineItem;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.MaskedNames;
import com.gl4a.utils.NoteReactionsLoader;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.utils.WorkItemFeatures;
import com.gl4a.utils.WorkItemWidgets;
import com.gl4a.widget.ReactionBar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;
import retrofit2.Response;

/**
 * An epic's page (#312): the issue page, with what GitLab keeps for epics at the group. Its
 * description, labels, dates and child items above, its comments and reactions below.
 */
public class EpicFragment extends IssueFragmentBase {
    public static EpicFragment newInstance(GitLabIssue epic,
            IntentUtils.InitialCommentMarker initialComment) {
        return newInstance(epic, initialComment, true);
    }

    /**
     * @param canComment GitLab's userPermissions.createNote, for a group's own work item that
     *                   isn't an epic (#377); epics take comments as before
     */
    public static EpicFragment newInstance(GitLabIssue epic,
            IntentUtils.InitialCommentMarker initialComment, boolean canComment) {
        EpicFragment f = new EpicFragment();
        Bundle args = buildArgs(null, null, epic, false, initialComment);
        args.putBoolean(ARG_CAN_COMMENT, canComment);
        f.setArguments(args);
        return f;
    }

    private static final String ARG_CAN_COMMENT = "can_comment";

    /**
     * A group's own work item that isn't an epic, e.g. a group-level issue, opened from a link
     * (#377): read with GraphQL, as GitLab has no REST API for it. Shown as an epic is, without
     * what only epics have (child epics and issues), and read-only but for its comments
     * (writing, replying, editing and deleting, as GitLab allows each note) and reactions; its
     * full support is #380.
     */
    private boolean isGroupWorkItem() {
        return !mIssue.isEpic();
    }

    @Override
    protected boolean canComment() {
        return !mCommentingRefused && (getArguments() == null
                || getArguments().getBoolean(ARG_CAN_COMMENT, true));
    }

    // GitLab's details say the user may not comment on this epic (#378)
    private boolean mCommentingRefused;

    private GitLabEpicService service(boolean bypassCache) {
        return ServiceFactory.get(GitLabEpicService.class, bypassCache);
    }

    private String groupPath() {
        String path = mIssue.groupPath();
        return path != null ? path : "";
    }

    @Override
    protected void bindSpecialViews(View headerView) {
        headerView.findViewById(R.id.tv_pull).setVisibility(View.GONE);
        bindDates(headerView);
        if (isGroupWorkItem()) {
            // Its labels, assignees and rows came with it (EpicActivity): nothing more to ask
            return;
        }
        // One query for the epic's details and its children's label colours, shared
        Single<GitLabEpicDetailsResponse> details = queryDetails().cache();
        loadDetails(headerView, details);
        loadChildren(headerView, details);
    }

    /**
     * A group work item's rows (status, parent, weight, iteration, dates, health) from the
     * answer it was opened with, not asked again (#377); an epic binds its own.
     */
    @Override
    protected void loadWorkItemRows() {
        if (!isGroupWorkItem()) {
            super.loadWorkItemRows();
            return;
        }
        if (getActivity() instanceof EpicActivity) {
            WorkItemWidgets.Fields rows = ((EpicActivity) getActivity()).groupWorkItemRows();
            if (rows != null) showWorkItemRows(rows);
        }
    }

    /** Its rows and reactions once the page knows them, if its header is already there (#377). */
    public void showGroupWorkItemRows() {
        if (mListHeaderView != null && isGroupWorkItem()) {
            loadWorkItemRows();
            // Now known: not the empty answer from before they were (#378)
            forgetBodyAwardEmojis();
            loadIssueBodyReactions(mListHeaderView.findViewById(R.id.reactions));
        }
    }

    /** GitLab's words where it doesn't let the user comment on a group work item (#377). */
    @Override
    protected int getCommentLockedHintResId() {
        return isGroupWorkItem() || mCommentingRefused ? R.string.work_item_comments_locked
                : super.getCommentLockedHintResId();
    }

    private void bindDates(View headerView) {
        // The issue page's dates row, shared (#344)
        bindDatesRow(mIssue.startDate, mIssue.dueDate);
    }

    /**
     * The epic's details query, its widgets asked with features or widgets as the server takes
     * them (#377); the child counts' types with their icon, to tell epics and issues apart
     * however an instance names its types.
     */
    // GitLab's queryComplexity for it on gitlab.com, gitlab-org &1 (129 children), 16 Dec 2026:
    // 60 asked with features, 41 with widgets (57 and 39 before userPermissions and the
    // discussion lock, #378), against limits of 200 signed out and 250 signed in
    static String detailsQuery(boolean features) {
        return "query($path: ID!, $iid: String!) { group(fullPath: $path) { workItem(iid: $iid) { "
                // Whether the user may comment: not on a locked epic but as a member, as GitLab
                // web shows (#378)
                + "userPermissions { createNote } "
                + WorkItemFeatures.select(features, false,
                        WorkItemFeatures.labels(
                                "labels { nodes { title color textColor description } }"),
                        WorkItemFeatures.assignees(
                                "assignees { nodes { id username name avatarUrl } }"),
                        WorkItemFeatures.hierarchy("parent { iid title webUrl }"
                                + " rolledUpCountsByType { workItemType { name iconName }"
                                + " countsByState { opened closed all } }"
                                + " children(first: 100) { nodes { "
                                + WorkItemFeatures.select(features, false, WorkItemFeatures.labels(
                                        "labels { nodes { title color textColor } }"))
                                + " } }"),
                        // Whether its discussion is locked: GitLab web then offers no
                        // reactions (work_item_award_emoji.vue), and GitLab refuses them to
                        // non-members (EpicPolicy, #378)
                        WorkItemFeatures.notes("discussionLocked"))
                + " } } }";
    }

    /**
     * What REST leaves out of an epic, in one GraphQL query of its work item: its labels with
     * their colours (REST names them only), assignees, parent, GitLab's child counts and the
     * children's label colours.
     */
    private Single<GitLabEpicDetailsResponse> queryDetails() {
        String path = mIssue.groupPath();
        if (path == null) {
            return Single.error(new IllegalStateException("Epic without a group path"));
        }
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", path);
        variables.put("iid", String.valueOf(mIssue.number()));
        return WorkItemWidgets.withWidgets(features -> {
            Map<String, Object> body = new HashMap<>();
            body.put("query", detailsQuery(features));
            body.put("variables", variables);
            return ServiceFactory.getGraphQL(com.gl4a.gitlab.service.GitLabGraphQLService.class)
                    .getEpicDetails(body)
                    .map(ApiHelpers::throwOnFailure);
        }, details -> details.errors);
    }

    private void loadDetails(View headerView, Single<GitLabEpicDetailsResponse> query) {
        query.compose(RxUtils::doInBackground)
                .subscribe(details -> {
                    if (!isAdded() || details.data == null || details.data.group == null
                            || details.data.group.workItem == null
                            || details.data.group.workItem.widgets() == null) {
                        return;
                    }
                    GitLabEpicDetailsResponse.Permissions permissions =
                            details.data.group.workItem.userPermissions;
                    if (permissions != null && Boolean.FALSE.equals(permissions.createNote)) {
                        // The comment box locked with GitLab's words, no reply, quote or
                        // reaction, as on a group-level issue (#378)
                        mCommentingRefused = true;
                        refreshCommentLock();
                    }
                    for (GitLabEpicDetailsResponse.Widget widget
                            : details.data.group.workItem.widgets()) {
                        if (widget == null) continue;
                        if (widget.labels != null && widget.labels.nodes != null) {
                            List<GitLabLabel> labels = new ArrayList<>();
                            for (GitLabEpicDetailsResponse.Label label : widget.labels.nodes) {
                                labels.add(label.toGitLabLabel());
                            }
                            fillLabels(labels);
                        }
                        if (widget.assignees != null && widget.assignees.nodes != null) {
                            List<GitLabUser> assignees = new ArrayList<>();
                            for (GitLabGraphQLUser user : widget.assignees.nodes) {
                                assignees.add(user.toGitLabUser());
                            }
                            bindAssignees(assignees);
                        }
                        if (Boolean.TRUE.equals(widget.discussionLocked)) {
                            // No reactions, as GitLab web (#378)
                            setReactionsAllowed(false);
                        }
                        bindParent(headerView, widget.parent);
                        if (widget.rolledUpCountsByType != null) {
                            bindChildCounts(headerView, widget.rolledUpCountsByType);
                        }
                    }
                }, error -> android.util.Log.d(com.gl4a.Gl4Application.LOG_TAG,
                        "Epic details unavailable", error));
    }

    private void bindParent(View headerView,
            @Nullable GitLabEpicDetailsResponse.Parent parent) {
        if (parent == null) return;
        // The issue page's parent row, shared (#344)
        bindParentRow(parent.title, parent.webUrl);
    }

    /** "5 epics · 5 issues · 2 of 10 closed" and its progress bar, GitLab's numbers. */
    private void bindChildCounts(View headerView,
            List<GitLabEpicDetailsResponse.TypeCount> counts) {
        int epics = 0, issues = 0, closed = 0, all = 0;
        for (GitLabEpicDetailsResponse.TypeCount count : counts) {
            if (count == null || count.countsByState == null || count.workItemType == null) {
                continue;
            }
            // By the type's icon, which stays when an instance renames its types (#377)
            String icon = count.workItemType.iconName;
            String name = count.workItemType.name;
            if (WorkItemFeatures.isType(icon, name, WorkItemFeatures.ICON_EPIC, "Epic")) {
                epics += count.countsByState.all;
            } else if (WorkItemFeatures.isType(icon, name, WorkItemFeatures.ICON_ISSUE,
                    "Issue")) {
                issues += count.countsByState.all;
            } else {
                continue;
            }
            closed += count.countsByState.closed;
            all += count.countsByState.all;
        }
        if (all == 0) return;
        List<String> parts = new ArrayList<>();
        if (epics > 0) {
            parts.add(getResources().getQuantityString(R.plurals.epic_child_epics, epics, epics));
        }
        if (issues > 0) {
            parts.add(getResources().getQuantityString(R.plurals.epic_child_issues, issues,
                    issues));
        }
        parts.add(getString(R.string.epic_children_closed, closed, all));
        ((TextView) headerView.findViewById(R.id.tv_children_counts))
                .setText(android.text.TextUtils.join(" · ", parts));
        android.widget.ProgressBar progress = headerView.findViewById(R.id.pb_children);
        progress.setMax(all);
        progress.setProgress(closed);
        headerView.findViewById(R.id.children_container).setVisibility(View.VISIBLE);
    }

    /**
     * The children's labels by name, with the colours GitLab's REST list of them leaves out
     * (the epic's child-issue list ignores with_labels_details).
     */
    private static Map<String, GitLabEpicDetailsResponse.Label> childLabels(
            GitLabEpicDetailsResponse details) {
        Map<String, GitLabEpicDetailsResponse.Label> labels = new HashMap<>();
        if (details.data == null || details.data.group == null
                || details.data.group.workItem == null
                || details.data.group.workItem.widgets() == null) {
            return labels;
        }
        for (GitLabEpicDetailsResponse.Widget widget : details.data.group.workItem.widgets()) {
            if (widget == null || widget.children == null || widget.children.nodes == null) {
                continue;
            }
            for (GitLabEpicDetailsResponse.WorkItem child : widget.children.nodes) {
                if (child == null || child.widgets() == null) continue;
                for (GitLabEpicDetailsResponse.Widget childWidget : child.widgets()) {
                    if (childWidget == null || childWidget.labels == null
                            || childWidget.labels.nodes == null) {
                        continue;
                    }
                    for (GitLabEpicDetailsResponse.Label label : childWidget.labels.nodes) {
                        if (label != null && label.title != null) labels.put(label.title, label);
                    }
                }
            }
        }
        return labels;
    }

    /** Child epics first, then issues, as GitLab web lists them, in the issue list's rows. */
    private void loadChildren(View headerView, Single<GitLabEpicDetailsResponse> details) {
        ViewGroup list = headerView.findViewById(R.id.children_list);
        // A spinner where the child items will be, while they and the epic's details (parent,
        // counts, labels) load (#321)
        com.gl4a.utils.InlineLoading.showIn(list);
        GitLabEpicService service = service(false);
        service.getChildEpics(mIssue.groupId, mIssue.number())
                .map(ApiHelpers::throwOnFailure)
                .zipWith(service.getChildIssues(mIssue.groupId, mIssue.number(), 1, 100)
                        .map(ApiHelpers::throwOnFailure), (epics, issues) -> {
                    List<GitLabIssue> all = new ArrayList<>(epics);
                    all.addAll(issues);
                    return all;
                })
                .zipWith(details.map(EpicFragment::childLabels)
                        .onErrorReturnItem(new HashMap<>()), (children, labels) -> {
                    for (GitLabIssue child : children) {
                        for (GitLabLabel label : child.labels()) {
                            GitLabEpicDetailsResponse.Label known = labels.get(label.name);
                            if (label.color == null && known != null) {
                                label.color = known.color;
                                label.textColor = known.textColor;
                            }
                        }
                    }
                    return children;
                })
                .compose(RxUtils::doInBackground)
                .subscribe(children -> {
                    if (!isAdded()) return;
                    list.removeAllViews();
                    if (children.isEmpty()) {
                        list.setVisibility(View.GONE);
                        return;
                    }
                    RepositoryIssueAdapter adapter = new RepositoryIssueAdapter(getActivity());
                    adapter.setHomePath(mIssue.groupPath());
                    adapter.addAll(children);
                    list.removeAllViews();
                    for (int i = 0; i < children.size(); i++) {
                        list.addView(makeChildRow(adapter, list, i, children.get(i)));
                    }
                    list.setVisibility(View.VISIBLE);
                    headerView.findViewById(R.id.children_container).setVisibility(View.VISIBLE);
                }, error -> {
                    list.removeAllViews();
                    list.setVisibility(View.GONE);
                    android.util.Log.d(com.gl4a.Gl4Application.LOG_TAG,
                            "Epic children unavailable", error);
                });
    }

    private View makeChildRow(RepositoryIssueAdapter adapter, ViewGroup parent, int position,
            GitLabIssue child) {
        RecyclerView.ViewHolder holder =
                adapter.onCreateViewHolder(parent, adapter.getItemViewType(position));
        adapter.onBindViewHolder(holder, position);
        View row = holder.itemView;
        if ("closed".equals(child.state())) {
            // The lists are split by state; here a closed child says so, in the closed colour
            TextView number = row.findViewById(R.id.tv_number);
            android.text.SpannableStringBuilder text =
                    new android.text.SpannableStringBuilder(number.getText()).append(" · ");
            int start = text.length();
            text.append(getString(R.string.state_closed_suffix));
            text.setSpan(new android.text.style.ForegroundColorSpan(UiUtils.resolveColor(
                    getActivity(), R.attr.colorIssueClosed)), start, text.length(), 0);
            number.setText(text);
        }
        row.setOnClickListener(v -> {
            Intent intent = child.isEpic()
                    ? EpicActivity.makeIntent(getActivity(), child.groupPath(), child.number())
                    : IssueActivity.makeIntent(getActivity(), child, child.projectId);
            if (intent != null) startActivity(intent);
        });
        return row;
    }

    @Override
    protected void assignHighlightColor() {
        if ("closed".equals(mIssue.state())) {
            setHighlightColors(R.attr.colorIssueClosed, R.attr.colorIssueClosedDark);
        } else {
            setHighlightColors(R.attr.colorIssueOpen, R.attr.colorIssueOpenDark);
        }
    }

    @Override
    protected Single<List<TimelineItem>> onCreateDataSingle(boolean bypassCache) {
        if (isGroupWorkItem()) {
            return groupWorkItemNotes(bypassCache);
        }
        GitLabEpicService service = service(bypassCache);
        long groupId = mIssue.groupId;
        long epicId = mIssue.id();
        return ApiHelpers.PageIterator
                .<GitLabDiscussion>toSingle(page -> service.getDiscussions(groupId, epicId,
                        (int) page, 100)
                        .map(response -> {
                            if (!response.isSuccessful() || response.body() == null) {
                                return Response.<GitLabPage<GitLabDiscussion>>error(
                                        response.errorBody(), response.raw());
                            }
                            return Response.success(ApiHelpers.toPage(response));
                        }))
                .map(GitLabDiscussion::flatten)
                // GitLab keeps an epic's comments on its work item, which GraphQL reads as an
                // issue: reactions and stored renderings in one query, as on issues (#162)
                .zipWith(NoteReactionsLoader.load(false, mIssue.workItemId, bypassCache),
                        NoteReactionsLoader::apply)
                .map(MaskedNames::unmask)
                .compose(RxUtils.<GitLabComment, TimelineItem>mapList(
                        c -> new TimelineItem.TimelineComment(c)))
                .subscribeOn(Schedulers.io());
    }

    /**
     * A group work item's threads, 100 per GraphQL query, each note with its reactions, stored
     * rendering and who edited it, so nothing is asked a second time; a thread of more than
     * 100 notes has the rest asked alone (#377).
     */
    private Single<List<TimelineItem>> groupWorkItemNotes(boolean bypassCache) {
        String path = groupPath();
        int iid = mIssue.number();
        com.squareup.moshi.JsonAdapter<List<GitLabDiscussion>> adapter = ServiceFactory.moshi()
                .adapter(com.squareup.moshi.Types.newParameterizedType(List.class,
                        GitLabDiscussion.class));
        return Single.fromCallable(() -> {
                    List<com.gl4a.utils.GroupWorkItems.Thread> threads = new ArrayList<>();
                    // Fewer a page signed out, as GitLab takes (#378)
                    int threadsPerPage = com.gl4a.utils.GroupWorkItems.threadsPerPage(
                            com.gl4a.utils.GraphQLLimits.signedIn());
                    String after = null;
                    do {
                        Map<String, Object> item = notesPage(path, iid,
                                threadsPerPage, after, null);
                        List<com.gl4a.utils.GroupWorkItems.Thread> page =
                                com.gl4a.utils.GroupWorkItems.threads(item, after);
                        for (com.gl4a.utils.GroupWorkItems.Thread thread : page) {
                            while (thread.notesAfter != null) {
                                com.gl4a.utils.GroupWorkItems.addMoreNotes(thread, notesPage(
                                        path, iid, 1, thread.cursorBefore, thread.notesAfter));
                            }
                        }
                        threads.addAll(page);
                        after = com.gl4a.utils.GroupWorkItems.nextCursor(item);
                    } while (after != null);
                    List<GitLabDiscussion> discussions = adapter.fromJsonValue(
                            com.gl4a.utils.GroupWorkItems.toDiscussionsJson(threads));
                    // Not a comment GitLab answered it had deleted: right after the delete,
                    // gitlab.com's next read can still list it (#378)
                    withoutDeleted(discussions);
                    List<GitLabComment> comments = GitLabDiscussion.flatten(
                            discussions != null ? discussions : new ArrayList<>());
                    List<Map<String, Object>> notes = new ArrayList<>();
                    for (com.gl4a.utils.GroupWorkItems.Thread thread : threads) {
                        notes.addAll(thread.notes);
                    }
                    return NoteReactionsLoader.apply(comments,
                            NoteReactionsLoader.detailsOf(notes));
                })
                .map(MaskedNames::unmask)
                .compose(RxUtils.<GitLabComment, TimelineItem>mapList(
                        c -> new TimelineItem.TimelineComment(c)))
                .subscribeOn(Schedulers.io());
    }

    /**
     * The group work item's comments this page deleted (#378). gitlab.com answered the delete
     * (destroyNote, no errors), yet the reload 1.3 s later still listed the comment, which a
     * second delete then found gone ("does not exist", 1.6.7 test). Kept for the page's life,
     * so a reload never shows one again; the page's own copy, not GitLab's data otherwise.
     */
    private final java.util.Set<Long> mDeletedNoteIds =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    /** {@code discussions} without the notes this page deleted, and threads left empty. */
    private void withoutDeleted(@Nullable List<GitLabDiscussion> discussions) {
        if (discussions == null || mDeletedNoteIds.isEmpty()) return;
        java.util.Iterator<GitLabDiscussion> threads = discussions.iterator();
        while (threads.hasNext()) {
            GitLabDiscussion discussion = threads.next();
            if (discussion.notes == null) continue;
            discussion.notes.removeIf(
                    note -> note != null && mDeletedNoteIds.contains(note.id()));
            if (discussion.notes.isEmpty()) {
                threads.remove();
            } else if (discussion.notes.size() == 1) {
                // A thread left with one note shows as one, as GitLab's next answer will
                discussion.individualNote = true;
            }
        }
    }

    /** One page of a group work item's threads (see GroupWorkItems.notesQuery). */
    private static Map<String, Object> notesPage(String path, int iid, int first,
            @Nullable String after, @Nullable String notesAfter) {
        // What the user may do with each note, signed in, where it can be used (#377)
        boolean withPermissions = com.gl4a.utils.GraphQLLimits.signedIn();
        Map<String, Object> variables = new HashMap<>();
        variables.put("path", path);
        variables.put("iid", String.valueOf(iid));
        variables.put("first", first);
        variables.put("after", after);
        variables.put("notesAfter", notesAfter);
        return com.gl4a.utils.GroupWorkItems.workItem(WorkItemWidgets.withWidgets(
                features -> WorkItemWidgets.graphQL(
                        com.gl4a.utils.GroupWorkItems.notesQuery(features, withPermissions),
                        variables),
                response -> response.get("errors")).blockingGet());
    }

    /** A comment, or a reply in a thread, on a group work item: GitLab's createNote (#377). */
    private Single<?> createGroupWorkItemNote(String comment) {
        return com.gl4a.utils.GraphQLNotes.create(WorkItemWidgets.workItemId(mIssue.workItemId),
                comment, mReplyToThread != null ? mReplyToThread.discussionId() : null);
    }

    @Override
    protected String getWorkItemContainer() {
        return "group";
    }

    @Nullable
    @Override
    protected String getWorkItemContainerPath() {
        return mIssue.groupPath();
    }

    /**
     * The epic's work item's stored description rendering (#377): GitLab deprecates
     * {@code group.epic} (17.5) for {@code group.workItem}.
     */
    @Override
    protected String getDescriptionHtmlQuery() {
        return "query($path: ID!, $iid: String!) { project: group(fullPath: $path) {"
                + " item: workItem(iid: $iid) { descriptionHtml } } }";
    }

    /** Servers without a group's workItem (older than GitLab 16.x): the epic's own. */
    @Nullable
    @Override
    protected String getDescriptionHtmlFallbackQuery() {
        return "query($path: ID!, $iid: ID!) { project: group(fullPath: $path) {"
                + " item: epic(iid: $iid) { descriptionHtml } } }";
    }

    /** Remembered per server, for good (#377). */
    @Override
    protected String getDescriptionHtmlCapability() {
        return "epic_description_from_epic";
    }

    @Nullable
    @Override
    protected String getDescriptionHtmlPath() {
        return mIssue.groupPath();
    }

    @Override
    public Single<?> onEditorDoSend(String comment) {
        if (isGroupWorkItem()) {
            return createGroupWorkItemNote(comment);
        }
        Map<String, Object> request = new HashMap<>();
        request.put("body", comment);
        if (mReplyToThread != null) {
            return service(false).addDiscussionNote(mIssue.groupId, mIssue.id(),
                    mReplyToThread.discussionId(), request)
                    .map(ApiHelpers::throwOnFailure);
        }
        return service(false).createComment(mIssue.groupId, mIssue.id(), request)
                .map(ApiHelpers::throwOnFailure);
    }

    @Override
    public void editComment(GitLabComment comment) {
        @AttrRes int highlightColorAttr = "closed".equals(mIssue.state())
                ? R.attr.colorIssueClosed : R.attr.colorIssueOpen;
        if (isGroupWorkItem()) {
            // GitLab's updateNote, in the issue page's editor; reloaded after, as there (#377)
            mEditLauncher.launch(com.gl4a.activities.EditGroupWorkItemCommentActivity.makeIntent(
                    getActivity(), comment.id(), comment.body(), highlightColorAttr));
            return;
        }
        mEditLauncher.launch(EditEpicCommentActivity.makeIntent(getActivity(), mIssue.groupId,
                mIssue.id(), comment.id(), comment.body(), highlightColorAttr));
    }

    @Override
    protected Single<Response<Void>> doDeleteComment(GitLabComment comment) {
        if (isGroupWorkItem()) {
            // GitLab's destroyNote, after the issue page's confirmation, reloaded after (#377);
            // kept out of the reload if GitLab still lists it then (#378)
            return com.gl4a.utils.GraphQLNotes.destroy(comment.id())
                    .doOnSuccess(answer -> mDeletedNoteIds.add(comment.id()))
                    .map(answer -> Response.<Void>success(null));
        }
        return service(false).deleteComment(mIssue.groupId, mIssue.id(), comment.id());
    }

    @Override
    public void resolveThread(GitLabComment comment, boolean resolve) {
        if (comment.discussionId() == null) {
            return;
        }
        // GitLab's discussionToggleResolve, one request, then reloaded as on the issue page,
        // so the thread collapses or opens and shows "Resolved by" (#378). An epic's too: its
        // threads are resolvable where GitLab says so (a thread's DiscussionNotes), as GitLab
        // web offers it, and its REST API has no way to resolve one; a thread's ID is the same
        // in both APIs. The tap used to do nothing on an epic, though the menu offered it.
        com.gl4a.utils.GraphQLNotes.resolve(comment.discussionId(), resolve)
                .compose(RxUtils.wrapForBackgroundTask(getBaseActivity(),
                        R.string.resolving_thread_msg, R.string.error_resolve_thread))
                // Not reloaded once the page has gone (#389)
                .subscribe(result -> {
                    if (isAdded()) reloadEvents(false);
                }, error -> handleActionFailure("Updating the thread failed", error));
    }

    @Override
    public String getShareSubject(GitLabComment comment) {
        if (isGroupWorkItem()) {
            return getString(R.string.share_issue_subject, mIssue.number(), mIssue.title(),
                    groupPath());
        }
        return getString(R.string.share_epic_comment_subject, mIssue.number(), groupPath());
    }

    @Override
    public int getCommentEditorHintResId() {
        // A group's own work item (e.g. its issue): as the issue page says it for every
        // project work item (#377)
        return getCommentHint(isGroupWorkItem() ? R.string.issue_comment_hint
                : R.string.epic_comment_hint);
    }

    // Reactions, read as before (REST for the epic, the timeline's answer for its comments).
    // Added and removed with GraphQL's awardEmojiAdd and awardEmojiRemove (GraphQLReactions),
    // one request per tap, on the work item and its notes by their global IDs: GitLab's
    // Epics REST API is deprecated (17.0) for the work items API, and its award emoji writes
    // answered 404 on gitlab.com while reads worked (#378). A group's own work item that
    // isn't an epic has no REST API at all; who reacted comes from the answers the page was
    // loaded with (#377). The viewer's own reactions are kept by their emoji (idFor), as
    // GraphQL removes them by name.

    /** The work item the epic or group work item is, for GraphQL (#377). */
    private String workItemGid() {
        return WorkItemWidgets.workItemId(mIssue.workItemId);
    }

    /**
     * Whether the epic's own reactions go through GraphQL, on its work item: only where GitLab
     * says which that is. An older server's epic has none, and keeps 1.6.6's epics REST API,
     * with no request more (#378).
     */
    private boolean bodyReactionsByGraphQL() {
        return isGroupWorkItem() || mIssue.workItemId > 0;
    }

    @Override
    protected Single<Response<List<GitLabAwardEmoji>>> loadBodyAwardEmojis(boolean bypassCache) {
        if (isGroupWorkItem()) {
            List<GitLabAwardEmoji> known = getActivity() instanceof EpicActivity
                    ? ((EpicActivity) getActivity()).groupWorkItemReactions() : null;
            return Single.just(Response.success(withOwnIds(known)));
        }
        Single<Response<List<GitLabAwardEmoji>>> rest = service(bypassCache)
                .getAwardEmojis(mIssue.groupId, mIssue.number(), 1, 100);
        if (!bodyReactionsByGraphQL()) {
            // REST's own IDs, which its delete takes (#378)
            return rest;
        }
        return rest.map(response -> response.isSuccessful() && response.body() != null
                ? Response.success(withOwnIds(response.body())) : response);
    }

    /** Copies of {@code known}, the viewer's own kept by their emoji (GraphQLReactions). */
    private static List<GitLabAwardEmoji> withOwnIds(@Nullable List<GitLabAwardEmoji> known) {
        String ownLogin = com.gl4a.utils.Accounts.myUsername();
        List<GitLabAwardEmoji> emojis = new ArrayList<>();
        if (known == null) return emojis;
        for (GitLabAwardEmoji e : known) {
            GitLabAwardEmoji copy = new GitLabAwardEmoji();
            copy.name = e.name;
            copy.user = e.user;
            copy.createdAt = e.createdAt;
            long own = com.gl4a.utils.GraphQLReactions.idFor(e.name, e.user, ownLogin);
            copy.id = own != 0 ? own : e.id;
            emojis.add(copy);
        }
        return emojis;
    }

    @Override
    public Single<GitLabReaction> addReaction(ReactionBar.Item item, String content) {
        if (!bodyReactionsByGraphQL()) {
            Map<String, Object> body = new HashMap<>();
            body.put("name", mapContentToEmojiName(content));
            return com.gl4a.utils.RestReactions.added(
                            service(false).addAwardEmoji(mIssue.groupId, mIssue.number(), body),
                            (String) body.get("name"),
                            Single.defer(() -> loadReactionDetails(item, true)))
                    .compose(RxUtils::doInBackground);
        }
        return com.gl4a.utils.GraphQLReactions.add(workItemGid(),
                        mapContentToEmojiName(content))
                .compose(RxUtils::doInBackground);
    }

    @Override
    public Single<Boolean> deleteReaction(ReactionBar.Item item, long reactionId) {
        if (!bodyReactionsByGraphQL()) {
            return com.gl4a.utils.RestReactions.removed(reactionId,
                            id -> service(false).deleteAwardEmoji(mIssue.groupId,
                                    mIssue.number(), id),
                            Single.defer(() -> loadReactionDetails(item, true)))
                    .compose(RxUtils::doInBackground);
        }
        return com.gl4a.utils.GraphQLReactions.removeOwn(workItemGid(), reactionId)
                .compose(RxUtils::doInBackground);
    }

    @Override
    public Single<List<GitLabReaction>> loadReactionDetails(GitLabComment comment,
            boolean bypassCache) {
        // Who reacted, as GitLab answered with the note: no request (#377, #378)
        if (isGroupWorkItem() || comment.reactionDetails() != null) {
            return Single.just(com.gl4a.utils.GraphQLReactions.withOwnIds(
                    comment.reactionDetails(), com.gl4a.utils.Accounts.myUsername()));
        }
        return service(bypassCache).getNoteAwardEmojis(mIssue.groupId, mIssue.number(),
                        comment.id(), 1, 50)
                .map(EpicFragment::toReactions)
                .map(reactions -> com.gl4a.utils.GraphQLReactions.withOwnIds(ownByEmoji(reactions),
                        com.gl4a.utils.Accounts.myUsername()))
                .compose(RxUtils::doInBackground);
    }

    /** REST's reactions with the viewer's own ID cleared, so it's kept by its emoji. */
    private static List<GitLabReaction> ownByEmoji(List<GitLabReaction> reactions) {
        String ownLogin = com.gl4a.utils.Accounts.myUsername();
        for (GitLabReaction r : reactions) {
            if (ApiHelpers.loginEquals(r.user, ownLogin)) r.id = 0;
        }
        return reactions;
    }

    @Override
    public Single<GitLabReaction> addReaction(GitLabComment comment, String content) {
        return com.gl4a.utils.GraphQLReactions.add(
                        com.gl4a.utils.GraphQLReactions.noteId(comment.id()),
                        mapContentToEmojiName(content))
                .compose(RxUtils::doInBackground);
    }

    @Override
    public Single<Boolean> deleteReaction(GitLabComment comment, long reactionId) {
        return com.gl4a.utils.GraphQLReactions.removeOwn(
                        com.gl4a.utils.GraphQLReactions.noteId(comment.id()), reactionId)
                .compose(RxUtils::doInBackground);
    }

    private static List<GitLabReaction> toReactions(Response<List<GitLabAwardEmoji>> response) {
        List<GitLabReaction> result = new ArrayList<>();
        if (response.isSuccessful() && response.body() != null) {
            for (GitLabAwardEmoji e : response.body()) {
                GitLabReaction r = new GitLabReaction();
                r.id = e.id;
                r.name = e.name;
                r.user = e.user;
                r.createdAt = e.createdAt;
                result.add(r);
            }
        }
        return result;
    }
}
