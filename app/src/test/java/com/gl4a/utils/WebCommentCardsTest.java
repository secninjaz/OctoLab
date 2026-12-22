package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabReactions;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.widget.ReactionBar;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The file view's line comments in the Discussion tab's card (#392): a thread's notes in one
 * card, the first note's avatar beside it and each reply's in its header, all at the app's
 * avatar address (AvatarHandler); names, times, stored HTML and reactions where loaded. And
 * the Files tab's counts: only what the file view shows (no system notes, no outdated ones).
 */
@RunWith(RobolectricTestRunner.class)
public class WebCommentCardsTest {
    private static final String PATH = "app/src/main/res/xml/network_security_config.xml";
    private static final String HEAD = "9b9aec3f3c2ed7663aacc577203f90d2e910a6de";
    private static final String OLD_HEAD = "2c3d2278aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    private static GitLabUser user(long id, String username, String name) {
        GitLabUser user = new GitLabUser();
        user.id = id;
        user.username = username;
        user.name = name;
        user.avatarUrl = "/uploads/-/system/user/avatar/" + id + "/avatar.png";
        return user;
    }

    private static GitLabComment note(long id, String discussion, boolean reply,
            GitLabUser author, String head, int newLine, boolean system) {
        GitLabComment c = new GitLabComment();
        c.id = id;
        c.author = author;
        c.system = system;
        c.body = "note " + id;
        c.diffPosition = new GitLabComment.DiffPosition();
        c.diffPosition.newPath = PATH;
        c.diffPosition.oldPath = PATH;
        c.diffPosition.headSha = head;
        c.diffPosition.newLine = newLine;
        c.withThread(discussion, reply);
        c.withStoredHtml("<p data-sourcepos=\"1:1-1:8\" dir=\"auto\">note " + id + "</p>");
        return c;
    }

    /** MR 12's network_security_config.xml: two threads, five notes, one a system note. */
    private static List<GitLabComment> mr12() {
        GitLabUser duo = user(10, "GitLabDuo", "GitLab Duo");
        GitLabUser ghost = user(11, "ghost", "Ghost User");
        return new ArrayList<>(Arrays.asList(
                note(38677, "ea5736cf", false, duo, HEAD, 3, false),
                note(44504, "ea5736cf", true, ghost, HEAD, 3, false),
                note(38678, "95bca12e", false, duo, OLD_HEAD, 4, false),
                note(44527, "95bca12e", true, ghost, OLD_HEAD, 4, false),
                note(44759, "95bca12e", true, ghost, OLD_HEAD, 4, true)));
    }

    private static WebCommentCards.Style style() {
        return new WebCommentCards.Style("rgba(0,0,0,0.031)", "rgba(0,0,0,0.122)",
                "rgba(0,0,0,0.870)", "rgba(0,0,0,0.540)", "rgba(252,109,38,1.000)",
                "14.0px", "12.0px");
    }

    /** The page's cards for {@code comments} on the file, as the diff viewer builds them. */
    private static String cards(List<GitLabComment> comments) {
        StringBuilder html = new StringBuilder();
        Map<String, List<GitLabComment>> byLine = DiffComments.byLine(comments, PATH, HEAD);
        for (String key : new String[] { "n3", "n4" }) {
            List<GitLabComment> onLine = byLine.get(key);
            if (onLine == null) continue;
            for (List<GitLabComment> thread : DiffComments.threadsOf(onLine)) {
                List<WebCommentCards.Note> notes = new ArrayList<>();
                for (GitLabComment c : thread) {
                    WebCommentCards.Note n = new WebCommentCards.Note();
                    n.attributes = "id=\"comment" + c.id() + "\"";
                    n.avatarSrc = AvatarHandler.webAvatarUrl(c.user());
                    n.name = c.user().name();
                    n.time = "on 18 Mar";
                    n.bodyHtml = DiffComments.pageHtml(c.storedHtml(), "https://example.org");
                    for (ReactionBar.Chip chip : ReactionBar.shownChips(c.reactions())) {
                        boolean own = c.viewerReactedContents() != null
                                && c.viewerReactedContents().contains(chip.content);
                        n.reactions.add(new WebCommentCards.Reaction(chip.content,
                                "data:image/png;base64,AA", chip.count, own));
                    }
                    notes.add(n);
                }
                html.append(WebCommentCards.thread(notes, DiffComments.BODY_CLASS));
            }
        }
        return html.toString();
    }

    private static int count(String text, String part) {
        Matcher m = Pattern.compile(Pattern.quote(part)).matcher(text);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    @Test
    public void threadInOneCard_avatarBesideIt_replyAvatarInItsHeader() {
        String html = cards(mr12());
        // Only the current thread (the other is on an older version): one card, two notes
        assertEquals(html, 1, count(html, "class=\"note-thread\""));
        assertEquals(html, 1, count(html, "class=\"note-card\""));
        assertEquals(html, 1, count(html, "<div class=\"note\" id=\"comment"));
        assertEquals(html, 1, count(html, "<div class=\"note note-reply\" id=\"comment"));
        assertTrue(html, html.contains("id=\"comment38677\""));
        assertTrue(html, html.contains("id=\"comment44504\""));
        assertFalse(html, html.contains("comment38678"));
        assertFalse(html, html.contains("comment44759"));
        // The first note's avatar beside the card, the reply's in its header
        assertEquals(html, 1, count(html, "<img class=\"note-avatar\" src=\""
                + WebCommentCards.escape(AvatarHandler.webAvatarUrl(
                        user(10, "GitLabDuo", "GitLab Duo"))) + "\""));
        assertEquals(html, 1, count(html, "<div class=\"note note-reply\" id=\"comment44504\">"
                + "<div class=\"note-header\"><img class=\"note-reply-avatar\" src=\""
                + WebCommentCards.escape(AvatarHandler.webAvatarUrl(
                        user(11, "ghost", "Ghost User"))) + "\""));
        // Name and time in the header, GitLab's stored HTML in the body
        assertTrue(html, html.contains("<span class=\"note-author\">GitLab Duo</span>"
                + "<span class=\"note-time\">on 18 Mar</span>"));
        assertTrue(html, html.contains("<div class=\"note-body\"><p data-sourcepos="));
        // Not the old box with its grey header bar
        assertFalse(html, html.contains("class=\"comment"));
        assertFalse(html, html.contains("added a note"));
    }

    @Test
    public void twoThreadsOnALine_twoCards() {
        List<GitLabComment> comments = mr12();
        comments.add(note(50000, "ffff0000", false, user(12, "jay", "Jay B"), HEAD, 3, false));
        String html = cards(comments);
        assertEquals(html, 2, count(html, "class=\"note-thread\""));
        assertEquals(html, 2, count(html, "<img class=\"note-avatar\""));
        assertEquals(html, 1, count(html, "<img class=\"note-reply-avatar\""));
    }

    @Test
    public void avatarAddress_isTheApps_andStandsForTheUser() {
        String url = AvatarHandler.webAvatarUrl(user(10, "GitLabDuo", "GitLab Duo"));
        assertTrue(url, AvatarHandler.isWebAvatar(url));
        // A token the app made, not the user's details (#392)
        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(url);
        assertNull(parsed.queryParameter("id"));
        assertNull(parsed.queryParameter("url"));
        AvatarHandler.WebAvatar avatar = AvatarHandler.webAvatarOf(url);
        assertEquals(10, avatar.id);
        assertEquals("GitLabDuo", avatar.login);
        assertEquals("/uploads/-/system/user/avatar/10/avatar.png", avatar.url);
        // The same user keeps one address; another user gets another
        assertEquals(url, AvatarHandler.webAvatarUrl(user(10, "GitLabDuo", "GitLab Duo")));
        assertFalse(url.equals(AvatarHandler.webAvatarUrl(user(11, "ghost", "Ghost User"))));
        assertFalse(AvatarHandler.isWebAvatar("https://example.org/uploads/a.png"));
        assertTrue(AvatarHandler.isWebAvatar(AvatarHandler.webAvatarUrl(null)));
    }

    @Test
    public void forgedAvatarAddress_isRefused_andNothingIsKept() {
        android.content.Context context =
                org.robolectric.RuntimeEnvironment.getApplication();
        java.io.File kept = new java.io.File(context.getFilesDir(), "avatars");
        // A note's own HTML naming a victim's id with a foreign picture, the old way and
        // with a token the app never made
        String[] forged = {
                "https://" + AvatarHandler.WEB_AVATAR_HOST + "/user?id=10&login=GitLabDuo"
                        + "&url=https%3A%2F%2Fevil.example%2Fx.png",
                "https://" + AvatarHandler.WEB_AVATAR_HOST + "/user?t=0123456789abcdef"
                        + "&id=10&url=https%3A%2F%2Fevil.example%2Fx.png",
        };
        for (String url : forged) {
            assertNull(url, AvatarHandler.webAvatarOf(url));
            java.util.Set<String> failed = new java.util.HashSet<>();
            android.webkit.WebResourceResponse answer =
                    AvatarHandler.webAvatar(context, url, "me", failed);
            assertEquals(url, 404, answer.getStatusCode());
            assertEquals(url, -1, readByte(answer));
            assertTrue(url, failed.isEmpty());
        }
        String[] files = kept.list();
        assertTrue(files == null || files.length == 0);
    }

    private static int readByte(android.webkit.WebResourceResponse answer) {
        try {
            return answer.getData().read();
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void reactions_onlyWhenLoaded_inTheBarsOrder_ownMarked() {
        List<GitLabComment> comments = mr12();
        String without = cards(comments);
        assertFalse(without, without.contains("note-reactions"));

        comments.get(0).withReactions(GitLabReactions.builder().plusOne(3).rocket(1).build());
        comments.get(0).withViewerReactedContents(
                new java.util.HashSet<>(Arrays.asList("+1")));
        // Handed over to the file view as the opening screen loaded them
        HashMap<Long, int[]> handed = DiffComments.reactionsOf(comments, PATH);
        assertEquals(1, handed.size());
        // Only the opened file's, as its stored HTML
        assertTrue(DiffComments.reactionsOf(comments, "other.txt").isEmpty());
        List<GitLabComment> received = mr12();
        DiffComments.applyReactions(received, handed);
        assertNull(received.get(1).reactions());

        String html = cards(received);
        assertEquals(html, 1, count(html, "class=\"note-reactions\""));
        int plusOne = html.indexOf("<span class=\"note-reaction own\" title=\"+1\">");
        int rocket = html.indexOf("<span class=\"note-reaction\" title=\"rocket\">");
        assertTrue(html, plusOne >= 0 && rocket > plusOne);
        assertTrue(html, html.contains("alt=\"+1\">3</span>"));
        assertTrue(html, html.contains("alt=\"rocket\">1</span>"));
    }

    @Test
    public void filesTabCount_onlyWhatTheFileViewShows() {
        List<GitLabComment> comments = mr12();
        int before = 0;
        for (GitLabComment c : comments) if (PATH.equals(c.path())) before++;
        assertEquals(5, before);
        List<GitLabComment> shown = DiffComments.shownInFileView(comments, HEAD);
        assertEquals(2, shown.size());
        assertEquals(38677, shown.get(0).id());
        assertEquals(44504, shown.get(1).id());
        // A system note on the current version isn't counted either
        comments.add(note(60000, "abcd", false, user(11, "ghost", "Ghost"), HEAD, 3, true));
        assertEquals(2, DiffComments.shownInFileView(comments, HEAD).size());
        // Without a head to compare, only system notes are left out
        assertEquals(4, DiffComments.shownInFileView(mr12(), null).size());
    }

    @Test
    public void css_isTheNativeCardsLook() {
        String css = WebCommentCards.css(style());
        assertTrue(css, css.contains(".note-avatar{flex:none;width:24px!important"));
        assertTrue(css, css.contains("margin-top:10px"));
        assertTrue(css, css.contains(".note-card{flex:1;min-width:0;margin-left:8px"
                + ";background:rgba(0,0,0,0.031);border:1px solid rgba(0,0,0,0.122)"
                + ";border-radius:8px"));
        assertTrue(css, css.contains(".note-card>.note{padding:12px}"));
        assertTrue(css, css.contains(".note-reply-avatar{flex:none;width:20px!important"));
        assertTrue(css, css.contains(".note-reaction.own{color:rgba(252,109,38,1.000)}"));
        // The diff page keeps each thread in view when scrolled sideways, as the box was
        String page = DiffComments.pageCss("");
        assertTrue(page, page.contains(".diff-file>.note-thread{position:sticky;left:6px"));
    }

    @Test
    public void escapesNames() {
        WebCommentCards.Note n = new WebCommentCards.Note();
        n.avatarSrc = "https://x/a?b=1&c=2";
        n.name = "<script>\"x\"";
        String html = WebCommentCards.thread(Arrays.asList(n), "note-body");
        assertTrue(html, html.contains("&lt;script&gt;&quot;x&quot;"));
        assertTrue(html, html.contains("src=\"https://x/a?b=1&amp;c=2\""));
    }
}
