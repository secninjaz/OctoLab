package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabComment;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The diff viewer's comments as every other comment (#392): each under the line GitLab gives
 * it, in GitLab's stored HTML where the app has it, asked for only where it hasn't. Plain JUnit.
 */
public class DiffCommentsTest {
    private static final String PATH = "app/products/page.tsx";
    private static final String SERVER = "https://gitlab.example.com";

    /** A file's patch as GitLab sends it: two hunks, far into the file. */
    private static final String[] PATCH = {
            "@@ -13,4 +13,4 @@ import FAQSchema from '@/components/seo/FAQSchema'",
            " import a",
            "-import b",
            "+import c",
            " import d",
            "@@ -203,4 +203,5 @@ export default function Page() {",
            "   <div>",
            "-    <Old />",
            "+    <New />",
            "+    <Added />",
            "   </div>",
            "\\ No newline at end of file",
    };

    private static GitLabComment note(long id, String path, Integer oldLine, Integer newLine) {
        GitLabComment c = new GitLabComment();
        c.id = id;
        c.diffPosition = new GitLabComment.DiffPosition();
        c.diffPosition.newPath = path;
        c.diffPosition.oldPath = path;
        c.diffPosition.oldLine = oldLine;
        c.diffPosition.newLine = newLine;
        return c;
    }

    /** Each line's key, numbered as the diff viewer numbers the lines. */
    private static List<String> keysOf(String[] patch) {
        List<String> keys = new ArrayList<>();
        int left = -1, right = -1;
        for (String line : patch) {
            if (line.startsWith("@@")) {
                int[] numbers = StringUtils.extractDiffHunkLineNumbers(line);
                left = numbers[0];
                right = numbers[1];
            } else if (line.startsWith("+")) {
                ++right;
            } else if (line.startsWith("-")) {
                ++left;
            } else {
                ++left;
                ++right;
            }
            keys.add(DiffComments.lineKey(line, left, right));
        }
        return keys;
    }

    @Test
    public void lineKeys_newNumberForAddedAndUnchanged_oldForRemoved_noneForMetaLines() {
        assertEquals(Arrays.asList(null, "n13", "o14", "n14", "n15",
                        null, "n203", "o204", "n204", "n205", "n206", null),
                keysOf(PATCH));
    }

    @Test
    public void commentOnLine206_showsUnderThatLine_notUnderThe207thLineOfThePatch() {
        // GitLab's position: new_line 206 in the file. The viewer looked it up as the 207th
        // line of the patch, which has 12, so it never showed (#392)
        GitLabComment onAdded = note(1, PATH, null, 206);
        GitLabComment onRemoved = note(2, PATH, 204, null);
        GitLabComment onUnchanged = note(3, PATH, 13, 13);
        Map<String, List<GitLabComment>> byLine = DiffComments.byLine(
                Arrays.asList(onAdded, onRemoved, onUnchanged), PATH);
        List<String> keys = keysOf(PATCH);
        assertEquals(Arrays.asList(onAdded), byLine.get(keys.get(10)));
        assertEquals("   </div>", PATCH[10]);
        assertEquals(Arrays.asList(onRemoved), byLine.get(keys.get(7)));
        assertEquals("-    <Old />", PATCH[7]);
        assertEquals(Arrays.asList(onUnchanged), byLine.get(keys.get(1)));
        // The added line 204 isn't the removed line 204
        assertNull(byLine.get(keys.get(8)));
    }

    @Test
    public void byLine_onlyThisFile_inOrder_severalOnALine() {
        GitLabComment first = note(1, PATH, null, 204);
        GitLabComment other = note(2, "other.ts", null, 204);
        GitLabComment second = note(3, PATH, null, 204);
        GitLabComment general = new GitLabComment();
        general.id = 4;
        Map<String, List<GitLabComment>> byLine = DiffComments.byLine(
                Arrays.asList(first, other, second, general), PATH);
        assertEquals(1, byLine.size());
        assertEquals(Arrays.asList(first, second), byLine.get("n204"));
    }

    @Test
    public void aLinesComments_threadByThread_inTheOrderTheThreadsStart() {
        GitLabComment a1 = note(1, PATH, null, 204).withThread("A", false);
        GitLabComment b1 = note(2, PATH, null, 204).withThread("B", false);
        GitLabComment a2 = note(3, PATH, null, 204).withThread("A", true);
        GitLabComment loose = note(4, PATH, null, 204);
        GitLabComment b2 = note(5, PATH, null, 204).withThread("B", true);
        assertEquals(Arrays.asList(a1, a2, b1, b2, loose), DiffComments.byLine(
                Arrays.asList(a1, b1, a2, loose, b2), PATH).get("n204"));
    }

    @Test
    public void byLine_andTheCount_oneRule_noSystemNotes() {
        GitLabComment comment = note(1, PATH, null, 204);
        comment.diffPosition.headSha = "aaa";
        GitLabComment system = note(2, PATH, null, 204);
        system.diffPosition.headSha = "aaa";
        system.system = true;
        GitLabComment outdated = note(3, PATH, null, 204);
        outdated.diffPosition.headSha = "old";
        // On the file but on no line (e.g. a comment on the whole file): not shown, not counted
        GitLabComment noLine = note(4, PATH, null, null);
        noLine.diffPosition.headSha = "aaa";
        List<GitLabComment> all = Arrays.asList(comment, system, outdated, noLine);
        assertEquals(1, DiffComments.byLine(all, PATH, "aaa").size());
        // What the file view shows is what the Files tab counts (#392)
        assertEquals(Arrays.asList(comment), DiffComments.byLine(all, PATH, "aaa").get("n204"));
        assertEquals(DiffComments.shownInFileView(all, "aaa"),
                DiffComments.byLine(all, PATH, "aaa").get("n204"));
        // A commit (no head): system notes still left out of both
        assertEquals(Arrays.asList(comment, outdated),
                DiffComments.byLine(all, PATH, null).get("n204"));
        assertEquals(2, DiffComments.shownInFileView(all, null).size());
    }

    @Test
    public void outdatedComments_hidden_asOnGitLabsChangesTab() {
        GitLabComment current = note(1, PATH, null, 204);
        current.diffPosition.headSha = "aaa";
        GitLabComment outdated = note(2, PATH, null, 204);
        outdated.diffPosition.headSha = "old";
        GitLabComment noSha = note(3, PATH, null, 204);
        List<GitLabComment> all = Arrays.asList(current, outdated, noSha);
        assertEquals(Arrays.asList(current, noSha),
                DiffComments.byLine(all, PATH, "aaa").get("n204"));
        assertEquals(Arrays.asList(1L, 3L), DiffComments.withoutStoredHtml(all, PATH, "aaa"));
        // No head to compare (a commit): all shown, as before
        assertEquals(all, DiffComments.byLine(all, PATH, null).get("n204"));
        assertEquals(all, DiffComments.byLine(all, PATH, "").get("n204"));
    }

    @Test
    public void storedHtml_handedOverForThisFilesLineComments_only() {
        GitLabComment withHtml = note(1, PATH, null, 204).withStoredHtml("<p>a</p>");
        GitLabComment without = note(2, PATH, null, 205);
        GitLabComment otherFile = note(3, "other.ts", null, 1).withStoredHtml("<p>c</p>");
        GitLabComment general = new GitLabComment().withStoredHtml("<p>d</p>");
        general.id = 4;
        HashMap<Long, String> html = DiffComments.storedHtmlOf(
                Arrays.asList(withHtml, without, otherFile, general), PATH);
        assertEquals(1, html.size());
        assertEquals("<p>a</p>", html.get(1L));
        assertTrue(DiffComments.storedHtmlOf(null, PATH).isEmpty());
    }

    @Test
    public void onlyTheCommentsWithoutStoredHtml_areAskedFor() {
        GitLabComment handedOver = note(1, PATH, null, 204);
        GitLabComment missing = note(2, PATH, 204, null);
        GitLabComment otherFile = note(3, "other.ts", null, 1);
        List<GitLabComment> comments = Arrays.asList(handedOver, missing, otherFile);
        Map<Long, String> html = new HashMap<>();
        html.put(1L, "<p>a</p>");
        DiffComments.applyStoredHtml(comments, html);
        assertEquals("<p>a</p>", handedOver.storedHtml());
        assertEquals(Arrays.asList(2L), DiffComments.withoutStoredHtml(comments, PATH));
        // All handed over: no request at all
        missing.withStoredHtml("<p>b</p>");
        assertTrue(DiffComments.withoutStoredHtml(comments, PATH).isEmpty());
    }

    @Test
    public void pageHtml_picturesAtTheirAddress_lazy_absolute_videosAsTiles() {
        String stored = "<p><a class=\"no-attachment-icon\" href=\"/g/p/-/uploads/1/a.png\">"
                + "<img src=\"data:image/gif;base64,R0\" alt=\"a\" class=\"lazy\""
                + " data-src=\"/g/p/-/uploads/1/a.png\"></a></p>"
                + "<video src=\"/g/p/-/uploads/2/b.mp4\" data-title=\"b\"></video>";
        String html = DiffComments.pageHtml(stored, SERVER);
        assertTrue(html, html.contains("src=\"" + SERVER + "/g/p/-/uploads/1/a.png\""));
        assertTrue(html, html.contains("href=\"" + SERVER + "/g/p/-/uploads/1/a.png\""));
        assertTrue(html, html.contains(HtmlAddresses.LAZY));
        assertFalse(html, html.contains("data-src"));
        assertFalse(html, html.contains("<video"));
        assertTrue(html, html.contains(HtmlAddresses.TILE_HOST));
    }

    @Test
    public void pageHtml_wideTablesScrollInTheirBox() {
        String html = DiffComments.pageHtml("<table><tr><td>a</td></tr></table>", SERVER);
        assertEquals("<div class=\"table-scroll\"><table><tr><td>a</td></tr></table></div>",
                html);
    }

    @Test
    public void pageCss_commentLookWithinTheComment_diffKeepsItsOwn() {
        String css = DiffComments.pageCss(CssScope.within("pre{white-space:pre}", ".note-body"));
        assertTrue(css, css.contains(".note-body pre{white-space:pre}"));
        assertTrue(css, css.contains(".diff-file{display:table;min-width:100%"));
        assertTrue(css, css.contains(".note-body pre{display:block;min-width:0}"));
        assertFalse(css, css.contains("}pre{"));
    }
}
