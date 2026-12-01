package com.gl4a.utils;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * THE look of code lines with +/- markers (#355), GitLab mobile's: in GitLab's code box and
 * font, each line with two narrow line number columns (old, new), the marker, then the code;
 * removed lines in red with only their old number, added lines in green with only their new
 * number, unchanged lines plain with both; the numbers on a darker tint of the line's colour,
 * the colours across the box's whole width, and long lines scrolling sideways. Both places
 * that show such lines use it: the code above a comment on a merge request's changes
 * (DiffSnippetLoader) and "Suggested change" (SuggestedChanges), whose current lines are
 * numbered in the old column and whose suggested lines in the new one, as GitLab web's.
 * Above a comment, the commented lines are highlighted as on GitLab web ({@link #highlightFrom})
 * and the changed part of a changed line (GitLab's "idiff" spans) is on a darker tint.
 * <p>
 * The lines are made once, as HTML ({@link #html}), and shown by whichever already shows
 * their place: a comment's web view with the shared stylesheet (MarkdownStyle), or Android
 * text (HtmlUtils, {@link #show}), which both read the same classes. The code above a comment
 * stays Android text in a sideways scrolling box, so a timeline doesn't load a web view more
 * for every thread on the changes.
 */
public final class DiffLines {
    private DiffLines() {
    }

    /** A line among the commented lines GitLab web highlights above a thread (#355). */
    static final int HIGHLIGHT = 1;
    /** The first and the last of them, where the highlight's box starts and ends. */
    static final int HIGHLIGHT_START = 2;
    static final int HIGHLIGHT_END = 4;

    /** One line: its marker ('+', '-' or ' '), its numbers (0 for none) and its code's HTML. */
    public static final class Line {
        final char type;
        final int oldNo;
        final int newNo;
        final String html;
        /** {@link #HIGHLIGHT} and its edges, or 0. */
        final int highlight;

        private Line(char type, int oldNo, int newNo, String html) {
            this(type, oldNo, newNo, html, 0);
        }

        private Line(char type, int oldNo, int newNo, String html, int highlight) {
            this.type = type;
            this.oldNo = oldNo;
            this.newNo = newNo;
            this.html = html;
            this.highlight = highlight;
        }

        /** A line of plain text. */
        public static Line ofText(char type, int oldNo, int newNo, String text) {
            return new Line(type, oldNo, newNo, TextUtils.htmlEncode(text));
        }

        /** A line of HTML, e.g. GitLab's syntax coloured code. */
        public static Line ofHtml(char type, int oldNo, int newNo, String html) {
            return new Line(type, oldNo, newNo, html);
        }
    }

    /**
     * The lines with those from {@code start} to the last highlighted as GitLab web highlights
     * the commented lines above a thread (diff_with_note.vue: from the comment's first line to
     * the commented one, the last); {@code start} is clamped to the lines.
     */
    public static List<Line> highlightFrom(List<Line> lines, int start) {
        List<Line> out = new java.util.ArrayList<>(lines.size());
        int last = lines.size() - 1;
        start = Math.max(0, Math.min(start, last));
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            int highlight = 0;
            if (i >= start) {
                highlight = HIGHLIGHT | (i == start ? HIGHLIGHT_START : 0)
                        | (i == last ? HIGHLIGHT_END : 0);
            }
            out.add(new Line(line.type, line.oldNo, line.newNo, line.html, highlight));
        }
        return out;
    }

    /**
     * Where GitLab web's highlight starts among {@code lines}, which end at the commented
     * line: the last line, or on a comment on several lines its first line
     * (position.line_range.start). That is matched by its numbers as GitLab web matches it
     * (diff_with_note.vue) when the lines end at the position's line, the first line when it
     * isn't among them; when they don't end there (GitLab's lines are those of the version the
     * thread was started on, the position may have moved to a later version's), as many lines
     * above the last as the range spans.
     */
    public static int highlightStart(List<Line> lines,
            com.gl4a.gitlab.model.GitLabComment.DiffPosition pos) {
        int last = lines.size() - 1;
        com.gl4a.gitlab.model.GitLabComment.LineRange range = pos != null ? pos.lineRange : null;
        if (last <= 0 || range == null || range.start == null) return last;
        com.gl4a.gitlab.model.GitLabComment.LinePoint start = range.start;
        Line end = lines.get(last);
        if (isLine(end.oldNo, pos.oldLine) && isLine(end.newNo, pos.newLine)) {
            if (start.oldLine == null && start.newLine == null) return last;
            boolean byOld = start.oldLine != null && !"new".equals(start.type);
            for (int i = 0; i <= last; i++) {
                Line line = lines.get(i);
                if (byOld ? line.oldNo == start.oldLine
                        : start.newLine != null && line.newNo == start.newLine) {
                    return i;
                }
            }
            return 0;
        }
        com.gl4a.gitlab.model.GitLabComment.LinePoint stop = range.end;
        int span = 0;
        if (stop != null && start.newLine != null && stop.newLine != null) {
            span = stop.newLine - start.newLine;
        } else if (stop != null && start.oldLine != null && stop.oldLine != null) {
            span = stop.oldLine - start.oldLine;
        }
        return Math.max(0, last - Math.max(0, span));
    }

    /** Whether a line's number (0: none) is a position's (null: none). */
    private static boolean isLine(int number, Integer position) {
        return position == null ? number == 0 : number == position;
    }

    /**
     * The lines as a code block in GitLab's box, for a comment's HTML (web view or Android
     * text alike).
     */
    public static String html(List<Line> lines) {
        return html(lines, true);
    }

    /**
     * @param box whether the code block draws its own box; not when the view around it does,
     *            so the box stays put while long lines scroll sideways inside it
     */
    private static String html(List<Line> lines, boolean box) {
        // Both number columns as wide as the longest number shown
        int width = 1;
        for (Line line : lines) {
            width = Math.max(width, Math.max(String.valueOf(line.oldNo).length(),
                    String.valueOf(line.newNo).length()));
        }
        String numbers = " %" + width + "s %" + width + "s ";
        StringBuilder html = new StringBuilder("<pre class=\"diff-lines")
                .append(box ? "" : " diff-lines-unboxed").append("\"><code>");
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (i > 0) html.append('\n');
            String kind = line.type == '+' ? "new" : line.type == '-' ? "old" : "same";
            html.append("<span class=\"diff-line diff-line-").append(kind)
                    .append((line.highlight & HIGHLIGHT) != 0 ? " diff-line-hll" : "")
                    .append((line.highlight & HIGHLIGHT_START) != 0 ? " diff-line-hll-start" : "")
                    .append((line.highlight & HIGHLIGHT_END) != 0 ? " diff-line-hll-end" : "")
                    .append("\">")
                    .append("<span class=\"diff-line-numbers\">")
                    .append(String.format(Locale.ROOT, numbers,
                            line.oldNo > 0 ? String.valueOf(line.oldNo) : "",
                            line.newNo > 0 ? String.valueOf(line.newNo) : ""))
                    .append("</span>").append(line.type).append(' ').append(line.html)
                    .append("</span>");
        }
        return html.append("</code></pre>").toString();
    }

    /**
     * Shows the lines in {@code view}, a text view filling a HorizontalScrollView (the code
     * above a comment): the scroll view is the code box, the text its lines, as Android text
     * in the caller's (themed) context.
     */
    public static void show(TextView view, List<Line> lines) {
        Context context = view.getContext();
        view.setText(HtmlUtils.encode(context, html(lines, false), null));
        View box = (View) view.getParent();
        box.setBackground(MarkdownStyle.of(context).codeBlockBox());
        // Inside the box's border
        int border = Math.max(1, Math.round(MarkdownStyle.CODE_BORDER_DP
                * context.getResources().getDisplayMetrics().density));
        box.setPadding(border, border, border, border);
        // The first line at the box's top and the last at its bottom, as on GitLab web: their
        // colours inside the box's rounded corners
        box.setClipToOutline(true);
    }
}
