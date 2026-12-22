package com.gl4a.adapter.timeline;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.view.ContextThemeWrapper;
import android.view.Menu;
import android.view.View;
import android.widget.PopupMenu;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.activities.UserActivity;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabReactions;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.model.TimelineItem;
import com.gl4a.utils.DiffComments;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.reactivex.Single;
import io.reactivex.android.plugins.RxAndroidPlugins;
import io.reactivex.plugins.RxJavaPlugins;
import io.reactivex.schedulers.Schedulers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The file view's comment cards behave as the Discussion tab's (#392): the author's avatar
 * and name open the profile, the ⋯ menu is the Discussion tab's for the user's role without
 * Reply and Edit (#399), reactions go through the shared reaction code and the screen's
 * requests, replies collapse by the Discussion tab's rule, and a line's marker opens its
 * threads.
 */
@RunWith(RobolectricTestRunner.class)
public class WebCommentThreadsTest {
    private static final String PATH = "app/build.gradle";
    private static final String ME = "me";

    private Activity mActivity;
    private Context mContext;
    private final List<String> mScripts = new ArrayList<>();
    private final FakeActions mActions = new FakeActions();
    // The comment a link opened the page at, if any
    private long mHighlighted = -1;

    /** The screen's part of the actions, as the file view's: it records what was asked. */
    private static final class FakeActions implements TimelineItemAdapter.OnCommentAction {
        final List<String> calls = new ArrayList<>();
        long nextReactionId = 900;

        @Override public void editComment(GitLabComment comment) { calls.add("edit"); }
        @Override public void deleteComment(GitLabComment comment) {
            calls.add("delete " + comment.id());
        }
        @Override public void quoteText(CharSequence text) { }
        @Override public void addText(CharSequence text) { }
        @Override public void onReplyCommentSelected(long replyToId) { }
        @Override public long getSelectedReplyCommentId() { return 0; }
        @Override public void replyToThread(GitLabComment comment) { calls.add("reply"); }
        @Override public String getSelectedReplyDiscussionId() { return null; }
        @Override public void resolveThread(GitLabComment comment, boolean resolve) {
            calls.add((resolve ? "resolve " : "unresolve ") + comment.discussionId());
        }
        @Override public String getShareSubject(GitLabComment comment) { return "s"; }
        @Override public Single<List<GitLabReaction>> loadReactionDetails(
                GitLabComment comment, boolean bypassCache) {
            calls.add("load reactions " + comment.id());
            return Single.just(new ArrayList<>());
        }
        @Override public Single<GitLabReaction> addReaction(GitLabComment comment,
                String content) {
            calls.add("add " + content + " " + comment.id());
            GitLabReaction r = new GitLabReaction();
            r.id = nextReactionId++;
            r.name = GitLabReaction.emojiNameOf(content);
            r.user = user(1, ME, "Me");
            return Single.just(r);
        }
        @Override public Single<Boolean> deleteReaction(GitLabComment comment,
                long reactionId) {
            calls.add("remove " + reactionId + " " + comment.id());
            return Single.just(true);
        }
    }

    @Before
    public void setUp() throws Exception {
        Gl4Application app = new Gl4Application() {
            @Override public boolean isAuthorized() { return true; }
            @Override public String getAuthLogin() { return ME; }
            @Override public String getUsernameForLogin(String login) { return ME; }
            @Override public String getInstanceUrlForLogin(String login) {
                return "https://gitlab.example.org";
            }
        };
        java.lang.reflect.Method attach =
                ContextWrapper.class.getDeclaredMethod("attachBaseContext", Context.class);
        attach.setAccessible(true);
        attach.invoke(app, RuntimeEnvironment.getApplication());
        setAppInstance(app);
        // No image client: the cards' row-less adapter must make no picture loader, which
        // would need one (TimelineItemAdapter.withoutRows)
        setImageClient(null);
        RxJavaPlugins.setIoSchedulerHandler(s -> Schedulers.trampoline());
        RxAndroidPlugins.setMainThreadSchedulerHandler(s -> Schedulers.trampoline());
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mContext = new ContextThemeWrapper(mActivity, R.style.AppTheme);
    }

    @After
    public void tearDown() throws Exception {
        setAppInstance(null);
        setImageClient(null);
        RxJavaPlugins.reset();
        RxAndroidPlugins.reset();
    }

    /** The image client the app makes as it starts, which a unit test doesn't. */
    private static void setImageClient(okhttp3.OkHttpClient client) throws Exception {
        java.lang.reflect.Field images =
                com.gl4a.ServiceFactory.class.getDeclaredField("sImageHttpClient");
        images.setAccessible(true);
        images.set(null, client);
    }

    private static void setAppInstance(Gl4Application app) throws Exception {
        java.lang.reflect.Field instance = Gl4Application.class.getDeclaredField("sInstance");
        instance.setAccessible(true);
        instance.set(null, app);
    }

    private static GitLabUser user(long id, String username, String name) {
        GitLabUser user = new GitLabUser();
        user.id = id;
        user.username = username;
        user.name = name;
        return user;
    }

    private static GitLabComment note(long id, String discussion, boolean reply,
            GitLabUser author, int newLine) {
        GitLabComment c = new GitLabComment();
        c.id = id;
        c.author = author;
        c.body = "note " + id;
        c.createdAt = "2026-12-01T10:00:00.000Z";
        c.diffPosition = new GitLabComment.DiffPosition();
        c.diffPosition.newPath = PATH;
        c.diffPosition.oldPath = PATH;
        c.diffPosition.newLine = newLine;
        c.withThread(discussion, reply);
        return c;
    }

    private WebCommentThreads threads(boolean mergeRequest) {
        WebCommentThreads threads = new WebCommentThreads(mContext, "group", "project",
                mergeRequest, mActions, new WebCommentThreads.Host() {
                    @Override public View anchor() { return new View(mContext); }
                    @Override public void runScript(String script) { mScripts.add(script); }
                    @Override public String bodyHtml(GitLabComment comment) {
                        return "<p>" + comment.body() + "</p>";
                    }
                    @Override public boolean isHighlighted(GitLabComment comment) {
                        return comment.id() == mHighlighted;
                    }
                });
        if (!mergeRequest) {
            // As a commit's file view: no Delete, no reactions to add (#392)
            threads.setCommentsEditable(false);
            threads.setReactionsAllowed(false);
            threads.setThreadsResolvable(false);
        }
        return threads;
    }

    /** A resolvable thread on line 3: mine, then two replies by others. */
    private List<GitLabComment> thread(boolean resolved) {
        GitLabUser other = user(2, "other", "Other Person");
        List<GitLabComment> notes = new ArrayList<>(Arrays.asList(
                note(101, "abc123", false, user(1, ME, "Me"), 3),
                note(102, "abc123", true, other, 3),
                note(103, "abc123", true, other, 3)));
        for (GitLabComment c : notes) {
            c.resolvable = true;
            c.resolved = resolved;
            if (resolved) {
                c.resolvedBy = other;
                c.resolvedAt = "2026-12-02T10:00:00.000Z";
            }
        }
        return notes;
    }

    private String page(WebCommentThreads threads, List<GitLabComment> comments) {
        List<GitLabComment> onLine = DiffComments.byLine(comments, PATH, null).get("n3");
        return WebCommentThreads.markerHtml(7, onLine)
                + threads.lineHtml(7, onLine, DiffComments.BODY_CLASS);
    }

    private static boolean shown(Menu menu, int id) {
        return menu.findItem(id) != null && menu.findItem(id).isVisible();
    }

    // ── The author tap ───────────────────────────────────────────────────────

    @Test
    public void avatarAndName_openTheProfile() {
        WebCommentThreads threads = threads(true);
        String html = page(threads, thread(false));
        // The avatar beside the card, the name, and each reply's avatar call the app
        assertTrue(html, html.contains("<img class=\"note-avatar\" id=\"taabc123\""));
        assertTrue(html, html.contains("alt=\"\" onclick=\"event.stopPropagation();OctolabNotes"
                + ".author('101')\""));
        assertTrue(html, html.contains("<span class=\"note-author\" onclick=\"event"
                + ".stopPropagation();OctolabNotes.author('102')\">Other Person</span>"));
        assertTrue(html, html.contains("<img class=\"note-reply-avatar\""));

        threads.onAuthor(102);
        Intent intent = Shadows.shadowOf(mActivity).getNextStartedActivity();
        assertNotNull(intent);
        assertEquals(UserActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals("other", intent.getStringExtra("login"));
        assertEquals(2L, intent.getLongExtra("user_id", -1));
    }

    // ── The ⋯ menu, as the Discussion tab's, without Reply and Edit ─────────

    @Test
    public void menu_ownComment_isTheDiscussionTabsWithoutReplyAndEdit() throws Exception {
        WebCommentThreads threads = threads(true);
        page(threads, thread(false));
        PopupMenu popup = threads.menu(101);
        Menu menu = popup.getMenu();
        assertTrue(shown(menu, R.id.share));
        assertTrue(shown(menu, R.id.react));
        assertTrue(shown(menu, R.id.delete));
        assertTrue(shown(menu, R.id.resolve_thread));
        assertEquals(mContext.getString(R.string.resolve_thread),
                menu.findItem(R.id.resolve_thread).getTitle().toString());
        // Not yet here (#399), and the file is the one shown
        assertFalse(shown(menu, R.id.reply));
        assertFalse(shown(menu, R.id.edit));
        assertFalse(shown(menu, R.id.view_in_file));

        // Every other item exactly as the Discussion tab's menu shows it for this comment
        PopupMenu discussionTab = new PopupMenu(mContext, new View(mContext));
        discussionTab.getMenuInflater().inflate(R.menu.comment_menu, discussionTab.getMenu());
        // The Discussion tab's adapter, with its rows' picture loader, as before
        setImageClient(new okhttp3.OkHttpClient());
        TimelineItemAdapter adapter = new TimelineItemAdapter(mContext, "group", "project", 0,
                true, false, mActions);
        CommentViewHolder.bindMenu(discussionTab.getMenu(), threads.shown(101),
                adapter.commentCallback(), "group", true);
        for (int id : new int[] { R.id.share, R.id.react, R.id.delete, R.id.resolve_thread }) {
            assertEquals(shown(discussionTab.getMenu(), id), shown(menu, id));
        }
        // ...where it offers Reply and Edit
        assertTrue(shown(discussionTab.getMenu(), R.id.reply));
        assertTrue(shown(discussionTab.getMenu(), R.id.edit));
    }

    @Test
    public void menu_someoneElsesComment_noDelete() {
        WebCommentThreads threads = threads(true);
        page(threads, thread(true));
        Menu menu = threads.menu(102).getMenu();
        assertTrue(shown(menu, R.id.share));
        assertTrue(shown(menu, R.id.react));
        assertFalse(shown(menu, R.id.delete));
        assertFalse(shown(menu, R.id.edit));
        assertFalse(shown(menu, R.id.reply));
        // Any comment of a resolvable thread, as the Discussion tab; resolved: Unresolve
        assertTrue(shown(menu, R.id.resolve_thread));
        assertEquals(mContext.getString(R.string.unresolve_thread),
                menu.findItem(R.id.resolve_thread).getTitle().toString());
    }

    @Test
    public void menu_whereGitLabSaysTheUserMayAdminTheNote_delete() {
        WebCommentThreads threads = threads(true);
        List<GitLabComment> notes = thread(false);
        notes.get(1).userCanAdmin = true;
        notes.get(0).userCanAdmin = false;
        page(threads, notes);
        assertTrue(shown(threads.menu(102).getMenu(), R.id.delete));
        assertFalse(shown(threads.menu(101).getMenu(), R.id.delete));
    }

    @Test
    public void menu_notResolvable_noResolve() {
        WebCommentThreads threads = threads(true);
        List<GitLabComment> notes = thread(false);
        for (GitLabComment c : notes) c.resolvable = false;
        page(threads, notes);
        assertFalse(shown(threads.menu(101).getMenu(), R.id.resolve_thread));
    }

    /** The Discussion tab's ⋯ for the comment, through its own adapter's callback. */
    private Menu discussionTabMenu(GitLabComment comment) throws Exception {
        PopupMenu popup = new PopupMenu(mContext, new View(mContext));
        popup.getMenuInflater().inflate(R.menu.comment_menu, popup.getMenu());
        setImageClient(new okhttp3.OkHttpClient());
        TimelineItemAdapter adapter = new TimelineItemAdapter(mContext, "group", "project", 0,
                true, false, mActions);
        CommentViewHolder.bindMenu(popup.getMenu(), new TimelineItem.TimelineComment(comment),
                adapter.commentCallback(), "group", true);
        return popup.getMenu();
    }

    @Test
    public void menu_gitLabSaysTheUserMayNotResolve_noResolve_hereAndOnTheDiscussionTab()
            throws Exception {
        // A non-member on gitlab.com: GitLab's resolveNote false on the thread (#386)
        WebCommentThreads threads = threads(true);
        List<GitLabComment> notes = thread(true);
        for (GitLabComment c : notes) c.userCanResolve = false;
        page(threads, notes);
        for (long id : new long[] { 101, 102, 103 }) {
            assertFalse(shown(threads.menu(id).getMenu(), R.id.resolve_thread));
        }
        assertFalse(shown(discussionTabMenu(notes.get(1)), R.id.resolve_thread));
        // The rest of the menu as before
        assertTrue(shown(threads.menu(102).getMenu(), R.id.share));
    }

    @Test
    public void menu_gitLabSaysTheUserMayResolve_resolveOnEveryNote() throws Exception {
        // The merge request's author, or a Developer: GitLab's resolveNote true (#386)
        WebCommentThreads threads = threads(true);
        List<GitLabComment> notes = thread(true);
        for (GitLabComment c : notes) c.userCanResolve = true;
        page(threads, notes);
        for (long id : new long[] { 101, 102, 103 }) {
            Menu menu = threads.menu(id).getMenu();
            assertTrue(shown(menu, R.id.resolve_thread));
            assertEquals(mContext.getString(R.string.unresolve_thread),
                    menu.findItem(R.id.resolve_thread).getTitle().toString());
        }
        assertTrue(shown(discussionTabMenu(notes.get(2)), R.id.resolve_thread));
    }

    @Test
    public void menu_permissionUnknown_resolveAsBefore() throws Exception {
        // REST only, an older server or GraphQL unavailable: offered as before (#386)
        WebCommentThreads threads = threads(true);
        List<GitLabComment> notes = thread(false);
        for (GitLabComment c : notes) assertNull(c.userCanResolve);
        page(threads, notes);
        assertTrue(shown(threads.menu(102).getMenu(), R.id.resolve_thread));
        assertTrue(shown(discussionTabMenu(notes.get(0)), R.id.resolve_thread));
    }

    @Test
    public void reloaded_withoutThePermission_keepsGitLabsEarlierWord() {
        // The file view reloads its threads from REST, which has no permission (#386)
        WebCommentThreads threads = threads(true);
        List<GitLabComment> notes = thread(false);
        for (GitLabComment c : notes) c.userCanResolve = false;
        page(threads, notes);
        threads.onReloaded(thread(false));
        assertFalse(shown(threads.menu(101).getMenu(), R.id.resolve_thread));
        // A reload that says it again takes GitLab's new word
        List<GitLabComment> now = thread(false);
        for (GitLabComment c : now) c.userCanResolve = true;
        threads.onReloaded(now);
        assertTrue(shown(threads.menu(101).getMenu(), R.id.resolve_thread));
    }

    @Test
    public void menu_commitFileView_onlyShare() {
        WebCommentThreads threads = threads(false);
        // Even a note saying it's resolvable: a commit's threads aren't resolved here
        List<GitLabComment> notes = thread(false);
        page(threads, notes);
        Menu menu = threads.menu(101).getMenu();
        assertTrue(shown(menu, R.id.share));
        assertFalse(shown(menu, R.id.delete));
        assertFalse(shown(menu, R.id.edit));
        assertFalse(shown(menu, R.id.reply));
        assertFalse(shown(menu, R.id.react));
        assertFalse(shown(menu, R.id.resolve_thread));
    }

    @Test
    public void menuItems_goToTheDiscussionTabsActions() {
        WebCommentThreads threads = threads(true);
        page(threads, thread(false));
        Menu menu = threads.menu(101).getMenu();
        menu.performIdentifierAction(R.id.delete, 0);
        menu.performIdentifierAction(R.id.resolve_thread, 0);
        assertEquals(Arrays.asList("delete 101", "resolve abc123"),
                mActions.calls.subList(mActions.calls.size() - 2, mActions.calls.size()));
    }

    // ── Reactions, through the shared reaction code ──────────────────────────

    @Test
    public void reactMenu_addsAndRemoves_throughTheSharedPath() {
        WebCommentThreads threads = threads(true);
        List<GitLabComment> notes = thread(false);
        notes.get(1).withReactions(GitLabReactions.builder().rocket(2).build());
        String html = page(threads, notes);
        // The reactions shown, each tappable, and the React button after them
        assertTrue(html, html.contains("OctolabNotes.reaction('102','rocket')"));
        assertTrue(html, html.contains("OctolabNotes.react('102')"));
        // No reactions: no bar, as the ReactionBar shows none; nothing asked meanwhile
        assertTrue(html, html.contains("<div class=\"note-reactions\" id=\"rx101\"></div>"));
        assertTrue(mActions.calls.toString(), mActions.calls.isEmpty());

        Menu menu = threads.menu(101).getMenu();
        // Who reacted, asked as the Discussion tab's ⋯ asks it
        assertEquals(Collections.singletonList("load reactions 101"), mActions.calls);
        Menu reactions = menu.findItem(R.id.react).getSubMenu();
        assertTrue(reactions.findItem(R.id.plus_one).isVisible());

        reactions.performIdentifierAction(R.id.plus_one, 0);
        assertEquals("add +1 101", mActions.calls.get(1));
        TimelineItem.TimelineComment shown = threads.shown(101);
        assertEquals(1, shown.comment().reactions().plusOne());
        assertTrue(shown.comment().viewerReactedContents().contains("+1"));
        String script = mScripts.get(mScripts.size() - 1);
        assertTrue(script, script.startsWith("window.octolabSet&&octolabSet(\"rx101\""));
        assertTrue(script, script.contains("note-reaction own"));
        assertTrue(script, script.contains("OctolabNotes.reaction('101','+1')"));

        // Again: the user's reaction removed, by its ID
        reactions.performIdentifierAction(R.id.plus_one, 0);
        assertEquals("remove 900 101", mActions.calls.get(2));
        assertEquals(0, shown.comment().reactions().plusOne());
        script = mScripts.get(mScripts.size() - 1);
        assertTrue(script, script.equals("window.octolabSet&&octolabSet(\"rx101\",\"\");"));
    }

    @Test
    public void commitFileView_reactionsShownButNotChanged() {
        WebCommentThreads threads = threads(false);
        List<GitLabComment> notes = thread(false);
        notes.get(0).withReactions(GitLabReactions.builder().plusOne(1).build());
        String html = page(threads, notes);
        assertTrue(html, html.contains("title=\"+1\""));
        assertFalse(html, html.contains("OctolabNotes.react('101')"));
        threads.onReaction(101, "+1");
        threads.onReact(101);
        assertTrue(mActions.calls.toString(), mActions.calls.isEmpty());
    }

    // ── Collapsing replies, the resolved line and the line's marker ─────────

    @Test
    public void resolvedThread_collapsed_withResolvedLine_togglesAsTheDiscussionTab() {
        WebCommentThreads threads = threads(true);
        String html = page(threads, thread(true));
        assertTrue(html, html.contains("<div class=\"note-thread collapsed\" id=\"thabc123\">"));
        assertTrue(html, html.contains("<div class=\"note-resolved\" id=\"nr101\">Resolved "));
        assertTrue(html, html.contains("by Other Person</div>"));
        assertTrue(html, html.contains("2 replies"));
        assertTrue(html, html.contains("OctolabNotes.toggle('abc123')"));
        // No "Resolved" on replies
        assertFalse(html, html.contains("id=\"nr102\""));

        threads.onToggle("abc123");
        String script = mScripts.get(mScripts.size() - 1);
        assertTrue(script, script.contains("octolabCollapse(\"abc123\",false)"));
        assertTrue(script, script.contains(mContext.getString(R.string.thread_collapse_replies)));
        threads.onToggle("abc123");
        script = mScripts.get(mScripts.size() - 1);
        assertTrue(script, script.contains("octolabCollapse(\"abc123\",true)"));
        assertTrue(script, script.contains("2 replies"));
    }

    @Test
    public void linkedReplyInAResolvedThread_threadExpandedAndHighlighted() {
        mHighlighted = 103;
        WebCommentThreads threads = threads(true);
        String html = page(threads, thread(true));
        assertTrue(html, html.contains("<div class=\"note-thread\" id=\"thabc123\">"));
        assertTrue(html, html.contains("<div class=\"note note-reply highlighted\" "
                + "id=\"comment103\">"));
    }

    @Test
    public void openThread_expanded() {
        WebCommentThreads threads = threads(true);
        String html = page(threads, thread(false));
        assertTrue(html, html.contains("<div class=\"note-thread\" id=\"thabc123\">"));
        assertTrue(html, html.contains("<div class=\"note-resolved\" id=\"nr101\"></div>"));
        assertTrue(html, html.contains(mContext.getString(R.string.thread_collapse_replies)));
    }

    @Test
    public void marker_firstCommentersAvatar_opensAndScrollsToTheThread() {
        WebCommentThreads threads = threads(true);
        String html = page(threads, thread(true));
        // The app's own address for the first commenter (#392: a token it made)
        assertTrue(html, html.startsWith("<img class=\"line-marker\" src=\""
                + com.gl4a.utils.AvatarHandler.webAvatarUrl(user(1, ME, "Me")) + "\""));
        assertTrue(html, html.contains("OctolabNotes.line('7')"));

        threads.onLine(7);
        String all = String.join("\n", mScripts);
        assertTrue(all, all.contains("octolabCollapse(\"abc123\",false)"));
        assertTrue(all, mScripts.get(mScripts.size() - 1).contains("scrollToElement('thabc123')"));
    }

    @Test
    public void handedOver_keepsWhoResolvedTheThread() {
        GitLabComment resolved = thread(true).get(0);
        resolved.resolvedByPush = true;
        android.os.Parcel parcel = android.os.Parcel.obtain();
        resolved.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        GitLabComment received = GitLabComment.CREATOR.createFromParcel(parcel);
        parcel.recycle();
        assertEquals("other", received.resolvedBy.login());
        assertEquals("2026-12-02T10:00:00.000Z", received.resolvedAt);
        assertTrue(received.resolvedByPush);
        assertEquals("abc123", received.discussionId());
    }

    @Test
    public void reloadedAfterResolving_resolvedLineAndCollapsing() {
        WebCommentThreads threads = threads(true);
        page(threads, thread(false));
        threads.onReloaded(thread(true));
        String script = mScripts.get(mScripts.size() - 1);
        assertTrue(script, script.contains("octolabSet(\"nr101\",\"Resolved "));
        assertTrue(script, script.contains("octolabCollapse(\"abc123\",true)"));
        assertNull(threads.shown(999));
    }
}
