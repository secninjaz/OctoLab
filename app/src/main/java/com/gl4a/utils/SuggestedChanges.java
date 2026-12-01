package com.gl4a.utils;

import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.Nullable;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabMarkdownResult;
import com.gl4a.gitlab.model.GitLabSuggestion;
import com.gl4a.gitlab.service.GitLabMarkdownService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.reactivex.Single;
import retrofit2.Response;

/**
 * THE way a suggested change (a ```suggestion block in a comment on a merge request's changes)
 * is shown, as GitLab web's "Suggested change" (#368): a header, the file's current lines in
 * red with their numbers in the old column ("-"), then the suggested lines in green with theirs
 * in the new column ("+"), in GitLab's syntax colours, in the look all code lines with +/-
 * share (DiffLines, #355).
 * <p>
 * GitLab sends the block as plain text in the comment's stored HTML ({@code language-suggestion});
 * the lines it replaces and the suggested ones come with the comment from the notes and
 * discussions API ({@code suggestions}), so the box is made from those, with no request. Only
 * the syntax colours need one: GitLab's markdown API colours all suggestions of a merge
 * request's comments at once, in the language of their file, and they're kept for the next
 * time. Where anything is missing, the comment shows GitLab's plain code block as before.
 */
public final class SuggestedChanges {
    /** The stored HTML's suggestion block, GitLab's code block of the "suggestion" language. */
    private static final Pattern SUGGESTION_BLOCK = Pattern.compile(
            "(?s)<pre\\b[^>]*\\blanguage-suggestion\\b[^>]*>.*?</pre>");
    /** The same, empty: a suggestion to remove the lines (```suggestion with nothing in it). */
    private static final Pattern EMPTY_SUGGESTION_BLOCK = Pattern.compile(
            "(?s)<pre\\b[^>]*\\blanguage-suggestion\\b[^>]*>\\s*(?:<code\\b[^>]*>\\s*</code>)?"
                    + "\\s*</pre>");
    /** A code block in the markdown API's HTML, and the HTML of its code. */
    private static final Pattern CODE_BLOCK = Pattern.compile(
            "(?s)<pre\\b[^>]*>\\s*<code\\b[^>]*>(.*?)</code>\\s*</pre>");
    /** One line of GitLab's coloured code: {@code <span class="line" …>…</span>}. */
    private static final Pattern CODE_LINE = Pattern.compile(
            "^<span\\b[^>]*\\bclass=\"line\"[^>]*>(.*)</span>$");
    /**
     * A suggestion block in a comment's Markdown: ```suggestion (or with more backticks, and
     * GitLab's lines above and below, e.g. ```suggestion:-2+0) up to its closing fence.
     */
    private static final Pattern SUGGESTION_FENCE = Pattern.compile(
            "(?m)^ {0,3}(`{3,})suggestion(?::[^\\n`]*)?[ \\t]*\\n[\\s\\S]*?^ {0,3}\\1`*[ \\t]*$\\n?");
    /** Where a suggestion goes in the app's own rendering of the Markdown, until it's there. */
    private static final String PLACEHOLDER = "OCTOLABSUGGESTION";
    /** Past this much code at once, the rest of it is shown without colours. */
    private static final int MAX_COLOURED_CHARS = 100_000;
    private static final int MAX_KEPT_BLOCKS = 500;

    /** Coloured code lines, by language and code, so they're asked for only once. */
    private static final Map<String, List<String>> sColoured = new HashMap<>();

    /** GitLab's code highlighter's (Rouge's) name of a file's language, by file extension. */
    private static final Map<String, String> LANGUAGES = new HashMap<>();
    /** The same, by file name, for files without an extension of their language. */
    private static final Map<String, String> FILE_LANGUAGES = new HashMap<>();

    private static void language(String rouge, String... extensions) {
        for (String extension : extensions) {
            LANGUAGES.put(extension, rouge);
        }
    }

    static {
        language("java", "java");
        language("kotlin", "kt", "kts");
        language("groovy", "groovy", "gradle");
        language("scala", "scala", "sc");
        language("ruby", "rb", "rake", "gemspec", "ru");
        language("python", "py", "pyw", "pyi");
        language("javascript", "js", "mjs", "cjs", "jsx");
        language("typescript", "ts", "mts", "cts", "tsx");
        language("vue", "vue");
        language("go", "go");
        language("rust", "rs");
        language("c", "c", "h");
        language("cpp", "cc", "cpp", "cxx", "hh", "hpp", "hxx");
        language("csharp", "cs");
        language("objective_c", "m", "mm");
        language("swift", "swift");
        language("dart", "dart");
        language("php", "php");
        language("perl", "pl", "pm");
        language("lua", "lua");
        language("r", "r");
        language("haskell", "hs");
        language("elixir", "ex", "exs");
        language("erlang", "erl", "hrl");
        language("clojure", "clj", "cljs", "cljc", "edn");
        language("shell", "sh", "bash", "zsh", "ksh");
        language("powershell", "ps1", "psm1");
        language("yaml", "yml", "yaml");
        language("json", "json");
        language("toml", "toml");
        language("ini", "ini", "cfg");
        language("properties", "properties");
        language("xml", "xml", "xsd", "xsl", "svg", "plist");
        language("html", "html", "htm");
        language("erb", "erb");
        language("haml", "haml");
        language("css", "css");
        language("scss", "scss");
        language("sass", "sass");
        language("sql", "sql");
        language("graphql", "graphql", "gql");
        language("protobuf", "proto");
        language("hcl", "tf", "hcl");
        language("markdown", "md", "markdown");
        language("tex", "tex");
        FILE_LANGUAGES.put("dockerfile", "docker");
        FILE_LANGUAGES.put("makefile", "make");
        FILE_LANGUAGES.put("gnumakefile", "make");
        FILE_LANGUAGES.put("cmakelists.txt", "cmake");
        FILE_LANGUAGES.put("gemfile", "ruby");
        FILE_LANGUAGES.put("rakefile", "ruby");
        FILE_LANGUAGES.put("podfile", "ruby");
        FILE_LANGUAGES.put("jenkinsfile", "groovy");
    }

    private SuggestedChanges() {
    }

    /**
     * The comments, with each suggested change in GitLab's stored HTML shown as GitLab web's
     * "Suggested change". Makes one request, for the syntax colours, only when there are
     * suggestions whose colours aren't kept yet; never fails: what can't be done stays as it was.
     */
    public static Single<List<GitLabComment>> apply(List<GitLabComment> comments) {
        return Single.fromCallable(() -> {
            showAll(comments);
            return comments;
        }).onErrorReturn(error -> {
            Log.w(Gl4Application.LOG_TAG, "Suggested changes not shown", error);
            return comments;
        });
    }

    /**
     * Has the syntax colours of the suggestions of the comments on {@code path} (all comments'
     * if null) ready for {@link #localHtml}: one request, only for colours not kept yet (e.g.
     * not already coloured for the merge request's Overview). Never fails.
     */
    public static Single<List<GitLabComment>> colour(List<GitLabComment> comments,
            @Nullable String path) {
        return Single.fromCallable(() -> {
            List<GitLabComment> onPath = new ArrayList<>();
            for (GitLabComment comment : comments) {
                if (path == null || TextUtils.equals(comment.path(), path)) {
                    onPath.add(comment);
                }
            }
            colourSuggestions(onPath, false);
            return comments;
        }).onErrorReturn(error -> {
            Log.w(Gl4Application.LOG_TAG, "Suggested changes not coloured", error);
            return comments;
        });
    }

    private static void showAll(List<GitLabComment> comments) {
        colourSuggestions(comments, true);
        for (GitLabComment comment : comments) {
            String html = hasSuggestions(comment)
                    ? withSuggestions(comment, header(), applied()) : null;
            if (html == null && isSuggestionNote(comment)) {
                // Can't be shown with its lines: an empty block (suggesting to remove the
                // lines) as GitLab web shows it without them, not as an empty code box
                html = withEmptyBlocksAsHeader(comment.storedHtml(), header());
            }
            if (html != null) {
                comment.withStoredHtml(html);
            }
        }
    }

    /**
     * Whether the comment is one GitLab shows suggested changes in (a comment on a merge
     * request's changes: the API sends its suggestions, maybe none) and its stored HTML has
     * a suggestion block.
     */
    private static boolean isSuggestionNote(GitLabComment comment) {
        String html = comment.storedHtml();
        return comment.suggestions != null && html != null
                && html.contains("language-suggestion");
    }

    /**
     * The stored HTML with each empty suggestion block as the "Suggested change" header alone,
     * as GitLab web shows a suggestion it has no lines for; null if there's none.
     */
    @Nullable
    private static String withEmptyBlocksAsHeader(String html, String header) {
        Matcher m = EMPTY_SUGGESTION_BLOCK.matcher(html);
        if (!m.find()) return null;
        return m.replaceAll(Matcher.quoteReplacement(headerOnlyHtml(header)));
    }

    /** "Suggested change" in the suggestion's box, with no lines under it. */
    private static String headerOnlyHtml(String header) {
        return "<div class=\"suggestion\"><div class=\"suggestion-header\"><strong>"
                + TextUtils.htmlEncode(header) + "</strong></div></div>";
    }

    private static String header() {
        return Gl4Application.get().getString(R.string.suggested_change);
    }

    private static String applied() {
        return Gl4Application.get().getString(R.string.suggestion_applied);
    }

    /**
     * Colours every suggestion's lines of the comments that have any, in one request, unless
     * they're kept already. {@code storedHtml}: only of comments whose stored HTML shows them.
     */
    private static void colourSuggestions(List<GitLabComment> comments, boolean storedHtml) {
        Map<String, Block> uncoloured = new LinkedHashMap<>();
        for (GitLabComment comment : comments) {
            if (storedHtml ? !hasSuggestions(comment)
                    : comment.suggestions == null || comment.suggestions.isEmpty()) {
                continue;
            }
            String language = languageOf(comment);
            if (language == null) continue;
            for (GitLabSuggestion suggestion : comment.suggestions) {
                addUncoloured(uncoloured, language, lines(suggestion.fromContent));
                addUncoloured(uncoloured, language, lines(suggestion.toContent));
            }
        }
        if (!uncoloured.isEmpty()) {
            colour(new ArrayList<>(uncoloured.values()));
        }
    }

    /**
     * A comment's Markdown as the app renders it itself (HtmlUtils.markdownToHtml), e.g. in
     * the diff viewer, with each suggestion block as "Suggested change", in the colours kept
     * by {@link #colour}; as before if the blocks and the suggestions don't match up.
     */
    public static String localHtml(GitLabComment comment) {
        String body = comment.body();
        List<GitLabSuggestion> suggestions = comment.suggestions;
        // Not a comment GitLab shows suggested changes in: as before
        if (body == null || suggestions == null) return comment.bodyHtml();
        String header = header();
        if (suggestions.isEmpty()) return withoutSuggestionLines(comment, header);
        String language = languageOf(comment);
        String applied = applied();
        List<String> blocks = new ArrayList<>();
        Matcher m = SUGGESTION_FENCE.matcher(body);
        StringBuffer markdown = new StringBuffer();
        while (m.find()) {
            if (blocks.size() >= suggestions.size()) {
                return withoutSuggestionLines(comment, header);
            }
            GitLabSuggestion suggestion = suggestions.get(blocks.size());
            if (suggestion.fromLine <= 0 || suggestion.fromContent == null) {
                return withoutSuggestionLines(comment, header);
            }
            // A paragraph of its own, for the box to take its place
            m.appendReplacement(markdown, Matcher.quoteReplacement(
                    "\n\n" + PLACEHOLDER + blocks.size() + "END\n\n"));
            blocks.add(suggestionHtml(suggestion, language, header, applied));
        }
        if (blocks.size() != suggestions.size()) return withoutSuggestionLines(comment, header);
        m.appendTail(markdown);
        return withBlocks(markdown.toString(), blocks);
    }

    /** The Markdown as the app renders it, with each placeholder replaced by its block. */
    private static String withBlocks(String markdown, List<String> blocks) {
        String html = HtmlUtils.markdownToHtml(markdown);
        for (int i = 0; i < blocks.size(); i++) {
            html = html.replace(PLACEHOLDER + i + "END", blocks.get(i));
        }
        return html;
    }

    /**
     * {@link #localHtml} when the suggestions can't be shown with their lines: as before, but
     * an empty suggestion block (suggesting to remove the lines) as GitLab web shows it
     * without them, the "Suggested change" header alone, not as an empty code box.
     */
    private static String withoutSuggestionLines(GitLabComment comment, String header) {
        Matcher m = SUGGESTION_FENCE.matcher(comment.body());
        List<String> blocks = new ArrayList<>();
        StringBuffer markdown = new StringBuffer();
        while (m.find()) {
            if (!isEmptyFence(m.group())) continue;
            m.appendReplacement(markdown, Matcher.quoteReplacement(
                    "\n\n" + PLACEHOLDER + blocks.size() + "END\n\n"));
            blocks.add(headerOnlyHtml(header));
        }
        if (blocks.isEmpty()) return comment.bodyHtml();
        m.appendTail(markdown);
        return withBlocks(markdown.toString(), blocks);
    }

    /** Whether a suggestion block's Markdown, fences included, has nothing between them. */
    private static boolean isEmptyFence(String block) {
        String[] lines = block.trim().split("\n", -1);
        for (int i = 1; i < lines.length - 1; i++) {
            if (!lines[i].trim().isEmpty()) return false;
        }
        return true;
    }

    /** Whether the comment has suggestions and GitLab's stored HTML shows them as code. */
    private static boolean hasSuggestions(GitLabComment comment) {
        String html = comment.storedHtml();
        return comment.suggestions != null && !comment.suggestions.isEmpty()
                && html != null && html.contains("language-suggestion");
    }

    /** The language GitLab colours the comment's file's code in, or null if not known. */
    @Nullable
    private static String languageOf(GitLabComment comment) {
        String path = comment.diffPosition != null && comment.diffPosition.newPath != null
                ? comment.diffPosition.newPath : comment.path();
        if (TextUtils.isEmpty(path)) return null;
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        String language = FILE_LANGUAGES.get(name);
        if (language != null) return language;
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? LANGUAGES.get(name.substring(dot + 1)) : null;
    }

    /** A suggestion's old or new content as lines; none for no content. */
    private static List<String> lines(@Nullable String content) {
        List<String> lines = new ArrayList<>();
        if (TextUtils.isEmpty(content)) return lines;
        String text = content.endsWith("\n")
                ? content.substring(0, content.length() - 1) : content;
        for (String line : text.split("\n", -1)) {
            lines.add(line.endsWith("\r") ? line.substring(0, line.length() - 1) : line);
        }
        return lines;
    }

    /** Lines of code in one language, coloured together. */
    private static final class Block {
        final String language;
        final List<String> lines;
        final String key;

        Block(String language, List<String> lines) {
            this.language = language;
            this.lines = lines;
            this.key = key(language, lines);
        }
    }

    private static String key(String language, List<String> lines) {
        return language + '\n' + TextUtils.join("\n", lines);
    }

    private static void addUncoloured(Map<String, Block> blocks, String language,
            List<String> lines) {
        if (lines.isEmpty()) return;
        Block block = new Block(language, lines);
        if (coloured(block.key) == null) {
            blocks.put(block.key, block);
        }
    }

    @Nullable
    private static List<String> coloured(String key) {
        synchronized (sColoured) {
            return sColoured.get(key);
        }
    }

    /**
     * Colours the blocks with GitLab's markdown API, all in one request, each as a code block
     * of its language, and keeps GitLab's coloured lines. Blocks it can't colour stay plain.
     */
    private static void colour(List<Block> blocks) {
        StringBuilder markdown = new StringBuilder();
        List<Block> sent = new ArrayList<>();
        for (Block block : blocks) {
            String code = TextUtils.join("\n", block.lines);
            if (markdown.length() + code.length() > MAX_COLOURED_CHARS) break;
            // A fence longer than any run of backticks in the code, so the code can't end it
            int run = longestBacktickRun(code);
            StringBuilder fence = new StringBuilder("```");
            while (fence.length() <= run) {
                fence.append('`');
            }
            markdown.append(fence).append(block.language).append('\n').append(code)
                    .append('\n').append(fence).append("\n\n");
            sent.add(block);
        }
        if (sent.isEmpty()) return;
        Map<String, Object> body = new HashMap<>();
        body.put("text", markdown.toString());
        body.put("gfm", true);
        String html;
        try {
            Response<GitLabMarkdownResult> response =
                    ServiceFactory.get(GitLabMarkdownService.class, false)
                            .render(body).blockingGet();
            if (!response.isSuccessful() || response.body() == null
                    || response.body().html == null) {
                Log.w(Gl4Application.LOG_TAG, "Suggested changes not coloured: HTTP "
                        + response.code());
                return;
            }
            html = response.body().html;
        } catch (RuntimeException e) {
            Log.w(Gl4Application.LOG_TAG, "Suggested changes not coloured", e);
            return;
        }
        // GitLab's HTML may write newlines as &#x000A; (#254)
        html = html.replaceAll("(?i)&#x0*a;|&#0*10;", "\n");
        List<String> codes = new ArrayList<>();
        Matcher m = CODE_BLOCK.matcher(html);
        while (m.find()) {
            codes.add(m.group(1));
        }
        // Each block came back as one code block, in order; otherwise none is trusted
        if (codes.size() != sent.size()) {
            Log.w(Gl4Application.LOG_TAG, "Suggested changes not coloured: " + codes.size()
                    + " code blocks for " + sent.size());
            return;
        }
        synchronized (sColoured) {
            if (sColoured.size() + sent.size() > MAX_KEPT_BLOCKS) {
                sColoured.clear();
            }
            for (int i = 0; i < sent.size(); i++) {
                Block block = sent.get(i);
                List<String> lines = colouredLines(codes.get(i), block.lines.size());
                if (lines == null) {
                    // Not as many lines as sent: plain, and not asked for again
                    lines = new ArrayList<>(block.lines.size());
                    for (String line : block.lines) lines.add(TextUtils.htmlEncode(line));
                }
                sColoured.put(block.key, lines);
            }
        }
    }

    private static int longestBacktickRun(String code) {
        int longest = 0;
        int run = 0;
        for (int i = 0; i < code.length(); i++) {
            run = code.charAt(i) == '`' ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        return longest;
    }

    /** A coloured code block's lines, each without its line wrapper; null if not as many. */
    @Nullable
    private static List<String> colouredLines(String code, int count) {
        String[] parts = code.split("\n", -1);
        int length = parts.length;
        if (length == count + 1 && parts[length - 1].isEmpty()) length--;
        if (length != count) return null;
        List<String> lines = new ArrayList<>(count);
        for (int i = 0; i < length; i++) {
            Matcher m = CODE_LINE.matcher(parts[i]);
            lines.add(m.matches() ? m.group(1) : parts[i]);
        }
        return lines;
    }

    /**
     * The comment's stored HTML with each suggestion block as GitLab web's "Suggested change";
     * null if the blocks and the suggestions don't match up, so it stays as it was.
     */
    @Nullable
    private static String withSuggestions(GitLabComment comment, String header,
            String applied) {
        String html = comment.storedHtml();
        List<GitLabSuggestion> suggestions = comment.suggestions;
        Matcher m = SUGGESTION_BLOCK.matcher(html);
        int count = 0;
        while (m.find()) count++;
        if (count != suggestions.size()) return null;
        String language = languageOf(comment);
        m.reset();
        StringBuffer out = new StringBuffer();
        int i = 0;
        while (m.find()) {
            GitLabSuggestion suggestion = suggestions.get(i++);
            if (suggestion.fromLine <= 0 || suggestion.fromContent == null) return null;
            m.appendReplacement(out, Matcher.quoteReplacement(
                    suggestionHtml(suggestion, language, header, applied)));
        }
        m.appendTail(out);
        return out.toString();
    }

    /**
     * One suggestion, as GitLab web shows it: "Suggested change" ("Applied" once applied), then
     * the current lines with their numbers in the old column, then the suggested lines with
     * theirs in the new column, both numbered from the first line it replaces, as GitLab web's
     * suggestion diff (old_line / new_line); in the shared look of code lines with +/-
     * (DiffLines, #355).
     */
    private static String suggestionHtml(GitLabSuggestion suggestion,
            @Nullable String language, String header, String applied) {
        List<String> oldLines = lines(suggestion.fromContent);
        List<String> newLines = lines(suggestion.toContent);
        StringBuilder html = new StringBuilder("<div class=\"suggestion\">")
                .append("<div class=\"suggestion-header\"><strong>")
                .append(TextUtils.htmlEncode(header)).append("</strong>");
        if (suggestion.applied) {
            html.append("<span class=\"suggestion-applied\"> · ")
                    .append(TextUtils.htmlEncode(applied)).append("</span>");
        }
        html.append("</div>");
        List<DiffLines.Line> lines = new ArrayList<>();
        addLines(lines, oldLines, language, '-', suggestion.fromLine);
        addLines(lines, newLines, language, '+', suggestion.fromLine);
        return html.append(DiffLines.html(lines)).append("</div>").toString();
    }

    /** The lines, in their syntax colours where kept, numbered on their side from the first. */
    private static void addLines(List<DiffLines.Line> out, List<String> lines,
            @Nullable String language, char marker, int firstNumber) {
        if (lines.isEmpty()) return;
        List<String> coloured = language != null ? coloured(key(language, lines)) : null;
        for (int i = 0; i < lines.size(); i++) {
            int number = firstNumber + i;
            int oldNo = marker == '-' ? number : 0;
            int newNo = marker == '+' ? number : 0;
            out.add(coloured != null
                    ? DiffLines.Line.ofHtml(marker, oldNo, newNo, coloured.get(i))
                    : DiffLines.Line.ofText(marker, oldNo, newNo, lines.get(i)));
        }
    }
}
