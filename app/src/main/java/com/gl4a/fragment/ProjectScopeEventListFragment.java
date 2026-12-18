package com.gl4a.fragment;

import android.os.Bundle;

import com.gl4a.ServiceFactory;
import com.gl4a.utils.ActivityFeedOptions;
import com.gl4a.gitlab.model.GitLabEvent;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.service.GitLabProjectService;
import com.gl4a.gitlab.service.GitLabUserService;
import com.gl4a.utils.ApiHelpers;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;
import retrofit2.Response;

/**
 * Activity in your projects (GitLab's own, across them, then from the most active of them as
 * you scroll past what GitLab gives) or in your starred projects (built from
 * the most recent of them), as GitLab web's "Your projects" and "Starred projects" tabs.
 */
public class ProjectScopeEventListFragment extends EventListFragment {

    public static final String SCOPE_MEMBER  = "member";   // Your Projects
    public static final String SCOPE_STARRED = "starred";  // Starred projects

    private String mScope;

    public static ProjectScopeEventListFragment newInstance(String scope) {
        ProjectScopeEventListFragment f = new ProjectScopeEventListFragment();
        Bundle args = new Bundle();
        args.putString("scope", scope);
        f.setArguments(args);
        return f;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mScope = getArguments().getString("scope", SCOPE_MEMBER);
    }

    /**
     * Activity's Your projects and Starred tabs: the type filter, Issues kept on the device
     * (#377).
     */
    @Override
    protected boolean usesActivityFilter() {
        return true;
    }

    // Starred's merged activity, built on its first page and paged from for the next (#315)
    private volatile List<GitLabEvent> mStarredEvents;
    private static final int PER_PAGE = 25;

    @Override
    protected Single<Response<GitLabPage<GitLabEvent>>> loadRawPage(int page, boolean bypassCache) {
        if (!SCOPE_STARRED.equals(mScope)) {
            return loadMemberPage(page, bypassCache);
        }
        List<GitLabEvent> built = mStarredEvents;
        Single<List<GitLabEvent>> events = page == 1 || built == null
                ? loadStarredEvents(bypassCache).doOnSuccess(list -> mStarredEvents = list)
                : Single.just(built);
        return events.map(list -> Response.success(pageOf(list, page)));
    }

    // Your projects' state as you scroll past GitLab's own activity, new on its first page (#339)
    private volatile MemberFeed mMemberFeed;
    // GitLab's own activity stops at 20 items: then 5 of your projects a page, 10 events from
    // each a request, from your 20 most recently active projects (#339)
    private static final int PROJECTS_PER_ROUND = 5;
    private static final int EVENTS_PER_PROJECT = 10;
    private static final int MEMBER_PROJECTS = 20;

    private Single<Response<GitLabPage<GitLabEvent>>> loadMemberPage(int page, boolean bypassCache) {
        MemberFeed known = mMemberFeed;
        if (page > 1 && known == null) {
            // Nothing to continue from: the end (#339)
            return Single.just(Response.success(
                    new GitLabPage<GitLabEvent>(new ArrayList<>(), page, 0, page, 0)));
        }
        // A first page, opened or refreshed, starts again (#339)
        final MemberFeed feed = page == 1
                ? new MemberFeed(ActivityFeedOptions.isOldestFirst()) : known;
        if (page == 1) mMemberFeed = feed;
        if (page > 1 && feed.ownNextPage == 0) {
            return loadFromMemberProjects(feed, page, bypassCache);
        }
        final int ownPage = page == 1 ? 1 : feed.ownNextPage;
        GitLabUserService userService = ServiceFactory.get(GitLabUserService.class, bypassCache);
        // GitLab's own activity across your projects, as on GitLab web: one request a page,
        // not one per project and again for every page (#315)
        return userService.getEventsInOwnProjects(ownPage, PER_PAGE,
                        ActivityFeedOptions.queryParams())
                .<Response<GitLabPage<GitLabEvent>>>flatMap(response -> {
                    if (!response.isSuccessful()) {
                        return Single.just(Response.<GitLabPage<GitLabEvent>>error(
                                response.errorBody(), response.raw()));
                    }
                    GitLabPage<GitLabEvent> own = ApiHelpers.toPage(response);
                    List<GitLabEvent> items = own.items();
                    feed.ownNextPage = own.nextPage() > ownPage && !items.isEmpty()
                            ? own.nextPage() : 0;
                    if (items.isEmpty()) {
                        // Nothing at all, or GitLab's own ran out: from your projects (#339)
                        return page == 1 ? Single.just(Response.success(own))
                                : loadFromMemberProjects(feed, page, bypassCache);
                    }
                    // All GitLab sent counts as gone past, so your projects' events don't
                    // repeat it; with Issues only those GitLab sent either way are shown, so a
                    // page may show fewer, even none (#339, #377)
                    feed.shown(items);
                    if (feed.ownNextPage > 0) {
                        return Single.just(Response.success(ActivityFeedOptions.keptPage(own)));
                    }
                    List<GitLabEvent> kept = ActivityFeedOptions.kept(items);
                    // GitLab gives no more (20 at most): more from your projects on scroll (#339)
                    return Single.just(Response.success(new GitLabPage<GitLabEvent>(
                            kept, page, page + 1, page + 1, kept.size())));
                });
    }

    /**
     * Past GitLab's own activity: your 20 most recently active projects (asked once), then the
     * next events of the 5 of them whose next ones come first (at first the 5 most recently
     * active), merged in the list's order. Only events after the last one shown, not shown yet,
     * and none a project still to be asked could come before (#339).
     */
    private Single<Response<GitLabPage<GitLabEvent>>> loadFromMemberProjects(
            final MemberFeed feed, final int page, final boolean bypassCache) {
        if (feed.emptyPages > 0) {
            // The last page found nothing in its rounds, and the list asks for the next one
            // by itself while its end is in view: a pause first, longer each time, so pages
            // that find little can't add up to a burst of requests (#339)
            long wait = Math.min(feed.emptyPages, 3) * EMPTY_PAGE_PAUSE_SECONDS;
            return Single.timer(wait, java.util.concurrent.TimeUnit.SECONDS,
                            io.reactivex.schedulers.Schedulers.io())
                    .flatMap(t -> loadFromMemberProjects(feed, page, bypassCache, 1));
        }
        return loadFromMemberProjects(feed, page, bypassCache, 1);
    }

    private Single<Response<GitLabPage<GitLabEvent>>> loadFromMemberProjects(
            final MemberFeed feed, final int page, final boolean bypassCache, final int round) {
        if (feed.sources == null) {
            GitLabProjectService projectService =
                    ServiceFactory.get(GitLabProjectService.class, bypassCache);
            return projectService.listProjects(true, 1, MEMBER_PROJECTS, "last_activity_at",
                            "desc", null, true)
                    .<Response<GitLabPage<GitLabEvent>>>flatMap(response -> {
                        if (!response.isSuccessful()) {
                            return Single.just(Response.<GitLabPage<GitLabEvent>>error(
                                    response.errorBody(), response.raw()));
                        }
                        List<GitLabProject> projects = response.body() != null
                                ? response.body() : new ArrayList<GitLabProject>();
                        // Their paths are kept for the rows, as for Starred (#315)
                        com.gl4a.utils.ProjectPaths.putAll(projects);
                        List<MemberSource> sources = new ArrayList<>();
                        for (GitLabProject project : projects) {
                            // Nothing of a project comes after its last activity, or before
                            // it was created
                            sources.add(new MemberSource(project.id,
                                    feed.oldest ? project.createdAt : project.updatedAt));
                        }
                        feed.sources = sources;
                        return loadFromMemberProjects(feed, page, bypassCache);
                    });
        }
        final List<MemberSource> next = feed.nextSources(PROJECTS_PER_ROUND);
        if (next.isEmpty()) {
            List<GitLabEvent> rest = feed.takeReady();
            return Single.just(Response.success(
                    new GitLabPage<GitLabEvent>(rest, page, 0, page, rest.size())));
        }
        GitLabUserService userService = ServiceFactory.get(GitLabUserService.class, bypassCache);
        List<Single<Response<List<GitLabEvent>>>> calls = new ArrayList<>();
        for (MemberSource source : next) {
            calls.add(userService.getProjectEvents(source.projectId, source.nextPage,
                            EVENTS_PER_PROJECT, ActivityFeedOptions.queryParams())
                    .subscribeOn(Schedulers.io()));
        }
        return Single.<Response<List<GitLabEvent>>, Object[]>zip(calls, results -> results)
                .<Response<GitLabPage<GitLabEvent>>>flatMap(results -> {
                    for (int i = 0; i < results.length; i++) {
                        //noinspection unchecked
                        Response<List<GitLabEvent>> r = (Response<List<GitLabEvent>>) results[i];
                        if (!r.isSuccessful()) {
                            return Single.just(Response.<GitLabPage<GitLabEvent>>error(
                                    r.errorBody(), r.raw()));
                        }
                        feed.received(next.get(i),
                                r.body() != null ? r.body() : new ArrayList<GitLabEvent>());
                    }
                    List<GitLabEvent> ready = feed.takeReady();
                    boolean more = feed.hasMore();
                    if (ready.isEmpty() && more && round < MAX_ROUNDS_PER_PAGE) {
                        // Nothing in order yet: the next ones, so the list never stalls; a few
                        // rounds at most per page, so a filter that matches little can't send
                        // a burst of requests (gitlab.com's limit, #350) (#339)
                        return loadFromMemberProjects(feed, page, bypassCache, round + 1);
                    }
                    feed.emptyPages = ready.isEmpty() ? feed.emptyPages + 1 : 0;
                    return Single.just(Response.success(new GitLabPage<GitLabEvent>(ready,
                            page, more ? page + 1 : 0, more ? page + 1 : page, ready.size())));
                });
    }

    // At most this many rounds of requests for one page (each one request per project)
    private static final int MAX_ROUNDS_PER_PAGE = 3;
    // The pause before a page after one that found nothing, times how many in a row (max 3)
    private static final long EMPTY_PAGE_PAUSE_SECONDS = 20;

    /** One of your projects past GitLab's own activity (#339). */
    private static final class MemberSource {
        final long projectId;
        // Nothing not yet asked of it comes before this in the list's order; null: not known
        String bound;
        // Its next page of events; 0: no more
        int nextPage = 1;

        MemberSource(long projectId, String bound) {
            this.projectId = projectId;
            this.bound = bound;
        }
    }

    /** What Your projects has shown and still has, as you scroll (#339). */
    private static final class MemberFeed {
        final boolean oldest;
        // GitLab's own next page; 0: no more
        int ownNextPage;
        final Set<Long> shownIds = new HashSet<>();
        // The last time shown, in the list's order
        String last;
        // Your projects, once asked
        List<MemberSource> sources;
        // Asked but not yet in order to show
        final List<GitLabEvent> waiting = new ArrayList<>();
        // Pages in a row that found nothing to show
        int emptyPages;
        final Set<Long> waitingIds = new HashSet<>();
        // A filter kept on the device (Issues, #377)
        final boolean filtered = ActivityFeedOptions.filtersOnDevice();

        MemberFeed(boolean oldest) {
            this.oldest = oldest;
        }

        /** Below 0: a comes before b in the list, newest or oldest first as chosen (#336). */
        int order(String a, String b) {
            return oldest ? a.compareTo(b) : b.compareTo(a);
        }

        void shown(List<GitLabEvent> events) {
            for (GitLabEvent e : events) {
                shownIds.add(e.id);
                if (e.createdAt != null && (last == null || order(e.createdAt, last) > 0)) {
                    last = e.createdAt;
                }
            }
        }

        /** The projects still with events, those whose next ones come first. */
        List<MemberSource> nextSources(int count) {
            List<MemberSource> active = new ArrayList<>();
            for (MemberSource s : sources) {
                if (s.nextPage > 0) active.add(s);
            }
            active.sort((a, b) -> {
                if (a.bound == null || b.bound == null) {
                    return a.bound == null ? (b.bound == null ? 0 : -1) : 1;
                }
                return order(a.bound, b.bound);
            });
            return active.size() > count ? new ArrayList<>(active.subList(0, count)) : active;
        }

        void received(MemberSource source, List<GitLabEvent> events) {
            source.nextPage = events.size() < EVENTS_PER_PROJECT ? 0 : source.nextPage + 1;
            for (GitLabEvent e : events) {
                if (e.createdAt != null
                        && (source.bound == null || order(e.createdAt, source.bound) > 0)) {
                    source.bound = e.createdAt;
                }
                if (shownIds.contains(e.id) || waitingIds.contains(e.id)) continue;
                // Only those the filter keeps; the others still move the project on (#377)
                if (filtered && !ActivityFeedOptions.keeps(e)) continue;
                // Only after the last one shown, so the list stays in order
                if (last != null && e.createdAt != null && order(e.createdAt, last) < 0) continue;
                waiting.add(e);
                waitingIds.add(e.id);
            }
        }

        /** What can be shown now: nothing a project still to be asked could come before. */
        List<GitLabEvent> takeReady() {
            String horizon = null;
            boolean unknown = false;
            for (MemberSource s : sources) {
                if (s.nextPage == 0) continue;
                if (s.bound == null) {
                    unknown = true;
                } else if (horizon == null || order(s.bound, horizon) < 0) {
                    horizon = s.bound;
                }
            }
            List<GitLabEvent> ready = new ArrayList<>();
            if (unknown) return ready;
            waiting.sort((a, b) -> {
                if (a.createdAt == null || b.createdAt == null) {
                    return a.createdAt == null ? (b.createdAt == null ? 0 : 1) : -1;
                }
                return order(a.createdAt, b.createdAt);
            });
            for (GitLabEvent e : waiting) {
                if (horizon != null && e.createdAt != null
                        && order(e.createdAt, horizon) > 0) break;
                ready.add(e);
            }
            waiting.subList(0, ready.size()).clear();
            for (GitLabEvent e : ready) waitingIds.remove(e.id);
            shown(ready);
            return ready;
        }

        boolean hasMore() {
            if (!waiting.isEmpty()) return true;
            for (MemberSource s : sources) {
                if (s.nextPage > 0) return true;
            }
            return false;
        }
    }

    /**
     * GitLab has no single request for starred projects' activity: the 10 most recent of the 20
     * starred projects, merged, newest first. Their paths are kept for the rows.
     */
    private Single<List<GitLabEvent>> loadStarredEvents(boolean bypassCache) {
        GitLabProjectService projectService = ServiceFactory.get(GitLabProjectService.class, bypassCache);
        GitLabUserService userService = ServiceFactory.get(GitLabUserService.class, bypassCache);
        return projectService.getStarredProjects(true, 1, 20)
                .<List<GitLabEvent>>flatMap(projectsResponse -> {
                    if (!projectsResponse.isSuccessful() || projectsResponse.body() == null
                            || projectsResponse.body().isEmpty()) {
                        return Single.<List<GitLabEvent>>just(new ArrayList<>());
                    }
                    List<GitLabProject> projects = projectsResponse.body();
                    com.gl4a.utils.ProjectPaths.putAll(projects);
                    int limit = Math.min(projects.size(), 10);
                    List<Single<List<GitLabEvent>>> eventSingles = new ArrayList<>();
                    for (int i = 0; i < limit; i++) {
                        long projectId = projects.get(i).id();
                        eventSingles.add(
                                userService.getProjectEvents(projectId, 1, 10,
                                                ActivityFeedOptions.queryParams())
                                        .subscribeOn(Schedulers.io())
                                        .map(r -> r.isSuccessful() && r.body() != null
                                                ? r.body() : new ArrayList<GitLabEvent>())
                        );
                    }
                    return Single.<List<GitLabEvent>, List<GitLabEvent>>zip(eventSingles, results -> {
                        List<GitLabEvent> merged = new ArrayList<>();
                        for (Object r : results) {
                            //noinspection unchecked
                            // Only those a filter kept on the device keeps: each project's
                            // 10 latest events of any kind, as GitLab can't filter issues sent
                            // as work items (#377)
                            merged.addAll(ActivityFeedOptions.kept((List<GitLabEvent>) r));
                        }
                        // Newest first, or oldest first as chosen (#336)
                        boolean oldest = ActivityFeedOptions.isOldestFirst();
                        merged.sort((a, b) -> {
                            if (a.createdAt == null || b.createdAt == null) return 0;
                            return oldest ? a.createdAt.compareTo(b.createdAt)
                                    : b.createdAt.compareTo(a.createdAt);
                        });
                        return merged;
                    });
                });
    }

    private static GitLabPage<GitLabEvent> pageOf(List<GitLabEvent> merged, int page) {
        int from = (page - 1) * PER_PAGE;
        int to = Math.min(from + PER_PAGE, merged.size());
        List<GitLabEvent> pageItems = from < merged.size()
                ? new ArrayList<>(merged.subList(from, to)) : new ArrayList<>();
        int totalPages = (int) Math.ceil(merged.size() / (double) PER_PAGE);
        int nextPage = page < totalPages ? page + 1 : 0;
        return new GitLabPage<>(pageItems, page, nextPage, totalPages, merged.size());
    }
}
