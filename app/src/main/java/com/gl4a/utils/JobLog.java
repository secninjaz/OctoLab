package com.gl4a.utils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * THE job log converter (#171): a CI job's log as GitLab sends it (plain text with ANSI
 * colours and GitLab's section markers) into HTML as GitLab web shows it: GitLab's term-*
 * and xterm-* colour classes, bold, italic and underline; sections as collapsible headers
 * with their durations (collapsed where the job asked for it); line numbers; everything
 * HTML-escaped. A runner's timestamps (FF_TIMESTAMPS: "2026-12-01T08:39:03.374298Z 00O ")
 * are read as GitLab's (Ci::Ansi2json): taken off each line, "+" continued lines joined, and
 * each line's time kept in a column shown only with Show timestamps. Lines are numbered as
 * GitLab web numbers them: blank lines and section ends take no number. Plain Java, no
 * Android, so it can be tested on its own. The colours are in {@link #css()}, GitLab's
 * (page_bundles/xterm.scss, build.scss), with {@link #printCss()} for paper.
 */
public final class JobLog {
    private JobLog() {
    }

    // section_start:1796277491:prepare_executor[collapsed=true]\r\e[0K
    private static final Pattern SECTION = Pattern.compile(
            "section_(start|end):(\\d+):([A-Za-z0-9_.\\-]+)(\\[[^\\]]*\\])?\\r?(?:\\u001b\\[0?K)?");
    // Any escape sequence: CSI (colours, erase line), OSC (titles, links), or a lone escape
    private static final Pattern ESCAPE = Pattern.compile(
            "\\u001b\\[([0-9;?]*)([A-Za-z])|\\u001b\\][^\\u0007\\u001b]*(?:\\u0007|\\u001b\\\\)?"
            + "|\\u001b.?");

    // A runner's timestamp before each line (Gitlab::Ci::Trace::Stream): the time in UTC, the
    // stream (2 hex digits, E or O) and "+" when the line continues the one before it
    private static final Pattern TIMESTAMP_HEADER = Pattern.compile(
            "\\d{4}-[01][0-9]-[0-3][0-9]T[0-2][0-9]:[0-5][0-9]:[0-5][0-9]\\.[0-9]{6}Z"
            + " [0-9a-f]{2}[EO][+ ]");
    private static final int TIMESTAMP_LENGTH = 27;
    private static final int TIMESTAMP_HEADER_LENGTH = 32;

    private static final String[] COLORS = {
        "black", "red", "green", "yellow", "blue", "magenta", "cyan", "white"
    };

    /** The current text style, as GitLab's classes. */
    private static final class Style {
        String fg;
        String bg;
        String fgRgb;
        String bgRgb;
        boolean bold;
        boolean italic;
        boolean underline;
        boolean conceal;
        boolean cross;

        void reset() {
            fg = null;
            bg = null;
            fgRgb = null;
            bgRgb = null;
            bold = false;
            italic = false;
            underline = false;
            conceal = false;
            cross = false;
        }

        boolean isPlain() {
            return fg == null && bg == null && fgRgb == null && bgRgb == null && !bold
                    && !italic && !underline && !conceal && !cross;
        }

        String classes() {
            StringBuilder c = new StringBuilder();
            if (fg != null) c.append(fg).append(' ');
            if (bg != null) c.append(bg).append(' ');
            if (bold) c.append("term-bold ");
            if (italic) c.append("term-italic ");
            if (underline) c.append("term-underline ");
            if (conceal) c.append("term-conceal ");
            if (cross) c.append("term-cross ");
            return c.toString().trim();
        }

        String inlineStyle() {
            StringBuilder s = new StringBuilder();
            if (fgRgb != null) s.append("color:").append(fgRgb).append(';');
            if (bgRgb != null) s.append("background-color:").append(bgRgb).append(';');
            return s.toString();
        }
    }

    /** One section's start: where its header is, and its duration once its end is known. */
    private static final class Section {
        final String name;
        final long start;
        long seconds = -1;

        Section(String name, long start) {
            this.name = name;
            this.start = start;
        }
    }

    /** The log's lines as GitLab reads them, each with its time when the runner gave one. */
    static final class Lines {
        final String[] text;
        // "08:39:03" per line, or null; null altogether without timestamps
        final String[] times;
        final int count;

        Lines(String[] text, String[] times, int count) {
            this.text = text;
            this.times = times;
            this.count = count;
        }
    }

    /** Whether the log has a runner's timestamps, as GitLab tells: its first line has one. */
    public static boolean hasTimestamps(String log) {
        int end = log.indexOf('\n');
        String first = end >= 0 ? log.substring(0, end) : log;
        return TIMESTAMP_HEADER.matcher(first).lookingAt();
    }

    /**
     * The log's lines; with timestamps, as GitLab's converter reads them: each line's prefix
     * taken off and its time kept, and a line whose next one is marked "+" joined with it
     * (its time the first part's, as GitLab shows it).
     */
    static Lines readLines(String log) {
        String[] lines = log.split("\n", -1);
        // The last line is empty when the log ends with a line break
        int count = lines.length;
        if (count > 0 && lines[count - 1].isEmpty()) count--;
        if (!hasTimestamps(log)) return new Lines(lines, null, count);

        String[] text = new String[count];
        String[] times = new String[count];
        int n = 0;
        for (int i = 0; i < count; i++) {
            String line = lines[i];
            String time = null;
            if (hasTimestampPrefix(line)) {
                time = shortTime(line.substring(0, TIMESTAMP_LENGTH));
                line = line.substring(TIMESTAMP_HEADER_LENGTH);
            }
            if (i + 1 < count && isContinuation(lines[i + 1])) {
                StringBuilder joined = new StringBuilder(line);
                while (i + 1 < count && isContinuation(lines[i + 1])) {
                    i++;
                    joined.append(lines[i], TIMESTAMP_HEADER_LENGTH, lines[i].length());
                }
                line = joined.toString();
            }
            text[n] = line;
            times[n] = time;
            n++;
        }
        return new Lines(text, times, n);
    }

    /** GitLab's quick check for a timestamp prefix (Ansi2json::Converter). */
    private static boolean hasTimestampPrefix(String line) {
        return line.length() >= TIMESTAMP_HEADER_LENGTH
                && line.charAt(TIMESTAMP_LENGTH - 1) == 'Z' && line.charAt(4) == '-'
                && line.charAt(7) == '-' && line.charAt(10) == 'T' && line.charAt(13) == ':';
    }

    /** A line that continues the one before it: its prefix ends in "+". */
    private static boolean isContinuation(String line) {
        return hasTimestampPrefix(line) && line.charAt(TIMESTAMP_HEADER_LENGTH - 1) == '+';
    }

    /** "2026-12-01T08:39:03.374298Z" as GitLab web shows it: "08:39:03" (UTC). */
    static String shortTime(String timestamp) {
        return timestamp.length() == TIMESTAMP_LENGTH ? timestamp.substring(11, 19) : timestamp;
    }

    /**
     * The log as HTML: lines numbered from {@code firstLine}, sections as {@code <details>}
     * with a {@code <summary>} header, each line's time (if any) in a column the page shows
     * when the body has the class "ts". To go in a page with {@link #css()}.
     */
    public static String toHtml(String log, int firstLine) {
        Lines read = readLines(log);
        String[] lines = read.text;
        int count = read.count;

        List<Section> sections = pairSections(lines, count);
        int nextSection = 0;
        Deque<String> open = new ArrayDeque<>();

        StringBuilder out = new StringBuilder(log.length() + log.length() / 2);
        out.append("<div class='log'>");
        Style style = new Style();
        // As GitLab web's: only lines with something in them are shown and numbered
        int number = firstLine;
        for (int i = 0; i < count; i++) {
            String line = lines[i];
            String time = read.times != null ? read.times[i] : null;
            // Markers first: a line may end sections and start one, its header the rest
            Matcher m = SECTION.matcher(line);
            boolean header = false;
            String headerDuration = null;
            boolean collapsed = false;
            StringBuilder rest = new StringBuilder();
            int last = 0;
            while (m.find()) {
                rest.append(line, last, m.start());
                last = m.end();
                if ("end".equals(m.group(1))) {
                    if (open.contains(m.group(3))) {
                        // Closes it, and any left open inside it
                        while (!open.isEmpty()) {
                            String name = open.pop();
                            out.append("</div></details>");
                            if (name.equals(m.group(3))) break;
                        }
                    }
                } else {
                    Section section = nextSection < sections.size()
                            ? sections.get(nextSection++) : null;
                    header = true;
                    headerDuration = section != null && section.seconds >= 0
                            ? clock(section.seconds, false) : null;
                    collapsed = m.group(4) != null && m.group(4).contains("collapsed=true");
                    open.push(m.group(3));
                    // Text before the marker is a line of its own, as GitLab's; the header
                    // takes the next number
                    if (rest.length() > 0) {
                        if (appendLine(out, "l", number, time, rest.toString(), style, null)) {
                            number++;
                        }
                        rest.setLength(0);
                    }
                }
            }
            rest.append(line.substring(last));
            if (header) {
                out.append(collapsed ? "<details>" : "<details open>");
                out.append("<summary>");
                appendRow(out, "l h", number++, time, carriageReturns(rest.toString()), style,
                        headerDuration);
                out.append("</summary><div class='s'>");
            } else if (appendLine(out, "l", number, time, rest.toString(), style, null)) {
                number++;
            }
        }
        while (!open.isEmpty()) {
            open.pop();
            out.append("</div></details>");
        }
        out.append("</div>");
        return out.toString();
    }

    /** Each section start's duration, from its matching end, in the order they start. */
    private static List<Section> pairSections(String[] lines, int count) {
        List<Section> starts = new ArrayList<>();
        Deque<Section> open = new ArrayDeque<>();
        for (int i = 0; i < count; i++) {
            if (lines[i].indexOf("section_") < 0) continue;
            Matcher m = SECTION.matcher(lines[i]);
            while (m.find()) {
                long time;
                try {
                    time = Long.parseLong(m.group(2));
                } catch (NumberFormatException e) {
                    continue;
                }
                if ("start".equals(m.group(1))) {
                    Section section = new Section(m.group(3), time);
                    starts.add(section);
                    open.push(section);
                } else {
                    for (Section section : open) {
                        if (section.name.equals(m.group(3))) {
                            section.seconds = Math.max(0, time - section.start);
                            break;
                        }
                    }
                    while (!open.isEmpty()) {
                        if (open.pop().name.equals(m.group(3))) break;
                    }
                }
            }
        }
        return starts;
    }

    /**
     * A line, unless it's blank: GitLab web neither shows nor numbers those (its colour codes
     * still apply to the lines after it). Whether it was shown.
     */
    private static boolean appendLine(StringBuilder out, String cls, int number, String time,
            String text, Style style, String duration) {
        String shown = carriageReturns(text);
        if (stripEscapes(shown).isEmpty()) {
            appendText(new StringBuilder(), shown, style);
            return false;
        }
        appendRow(out, cls, number, time, shown, style, duration);
        return true;
    }

    /** A row: its number, its time (shown with Show timestamps) and its text. */
    private static void appendRow(StringBuilder out, String cls, int number, String time,
            String text, Style style, String duration) {
        out.append("<div class='").append(cls).append("'><span class='n'>").append(number)
                .append("</span>");
        if (time != null) out.append("<span class='t'>").append(time).append("</span>");
        out.append("<span class='c'>");
        appendText(out, text, style);
        out.append("</span>");
        if (duration != null) {
            out.append("<span class='d'>").append(duration).append("</span>");
        }
        out.append("</div>");
    }

    /** A line rewritten in place (progress): what a terminal ends up showing, its last part. */
    private static String carriageReturns(String text) {
        int cr = text.lastIndexOf('\r');
        if (cr < 0) return text;
        String after = text.substring(cr + 1);
        // "…\r" at the end (Windows line ends, markers) keeps what came before
        if (stripEscapes(after).isEmpty()) {
            String before = text.substring(0, cr);
            int previous = before.lastIndexOf('\r');
            return previous >= 0 ? before.substring(previous + 1) : before;
        }
        return after;
    }

    /** Text with its colour codes as GitLab's classes; the style carries over to next lines. */
    private static void appendText(StringBuilder out, String text, Style style) {
        Matcher m = ESCAPE.matcher(text);
        int last = 0;
        while (m.find()) {
            appendStyled(out, text.substring(last, m.start()), style);
            last = m.end();
            if (m.group(2) != null && "m".equals(m.group(2))) {
                applySgr(style, m.group(1));
            }
        }
        appendStyled(out, text.substring(last), style);
    }

    private static void appendStyled(StringBuilder out, String text, Style style) {
        if (text.isEmpty()) return;
        if (style.isPlain()) {
            escape(out, text);
            return;
        }
        out.append("<span");
        String classes = style.classes();
        if (!classes.isEmpty()) out.append(" class='").append(classes).append('\'');
        String inline = style.inlineStyle();
        if (!inline.isEmpty()) out.append(" style='").append(inline).append('\'');
        out.append('>');
        escape(out, text);
        out.append("</span>");
    }

    /** SGR parameters ("0;32;1", "38;5;208", "38;2;255;0;0") applied to the style. */
    private static void applySgr(Style style, String params) {
        if (params == null || params.isEmpty()) {
            style.reset();
            return;
        }
        String[] parts = params.split(";", -1);
        for (int i = 0; i < parts.length; i++) {
            int code;
            try {
                code = parts[i].isEmpty() ? 0 : Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (code == 0) {
                style.reset();
            } else if (code == 1) {
                style.bold = true;
            } else if (code == 3) {
                style.italic = true;
            } else if (code == 4) {
                style.underline = true;
            } else if (code == 8) {
                style.conceal = true;
            } else if (code == 9) {
                style.cross = true;
            } else if (code == 21 || code == 22) {
                style.bold = false;
            } else if (code == 23) {
                style.italic = false;
            } else if (code == 24) {
                style.underline = false;
            } else if (code == 28) {
                style.conceal = false;
            } else if (code == 29) {
                style.cross = false;
            } else if (code >= 30 && code <= 37) {
                style.fg = "term-fg-" + COLORS[code - 30];
                style.fgRgb = null;
            } else if (code == 39) {
                style.fg = null;
                style.fgRgb = null;
            } else if (code >= 40 && code <= 47) {
                style.bg = "term-bg-" + COLORS[code - 40];
                style.bgRgb = null;
            } else if (code == 49) {
                style.bg = null;
                style.bgRgb = null;
            } else if (code >= 90 && code <= 97) {
                style.fg = "term-fg-l-" + COLORS[code - 90];
                style.fgRgb = null;
            } else if (code >= 100 && code <= 107) {
                style.bg = "term-bg-l-" + COLORS[code - 100];
                style.bgRgb = null;
            } else if ((code == 38 || code == 48) && i + 1 < parts.length) {
                boolean fg = code == 38;
                if ("5".equals(parts[i + 1]) && i + 2 < parts.length) {
                    int n = parseColor(parts[i + 2]);
                    if (n >= 0) {
                        if (fg) {
                            style.fg = "xterm-fg-" + n;
                            style.fgRgb = null;
                        } else {
                            style.bg = "xterm-bg-" + n;
                            style.bgRgb = null;
                        }
                    }
                    i += 2;
                } else if ("2".equals(parts[i + 1]) && i + 4 < parts.length) {
                    int r = parseColor(parts[i + 2]);
                    int g = parseColor(parts[i + 3]);
                    int b = parseColor(parts[i + 4]);
                    if (r >= 0 && g >= 0 && b >= 0) {
                        String rgb = String.format(Locale.US, "#%02x%02x%02x", r, g, b);
                        if (fg) {
                            style.fg = null;
                            style.fgRgb = rgb;
                        } else {
                            style.bg = null;
                            style.bgRgb = rgb;
                        }
                    }
                    i += 4;
                }
            }
        }
    }

    private static int parseColor(String value) {
        try {
            int n = Integer.parseInt(value);
            return n >= 0 && n <= 255 ? n : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * The log as plain text ("Show complete raw"): no colours or markers, escaped. A runner's
     * timestamps are read as in {@link #toHtml}: taken off, continued lines joined, each
     * line's time in the column Show timestamps shows.
     */
    public static String toRawHtml(String log) {
        StringBuilder out = new StringBuilder(log.length() + 64);
        out.append("<pre class='raw'>");
        if (!hasTimestamps(log)) {
            String plain = SECTION.matcher(log).replaceAll("");
            escape(out, stripEscapes(plain).replace("\r\n", "\n"));
        } else {
            Lines read = readLines(log);
            for (int i = 0; i < read.count; i++) {
                if (read.times[i] != null) {
                    out.append("<span class='t'>").append(read.times[i]).append("</span>");
                }
                escape(out, stripEscapes(SECTION.matcher(read.text[i]).replaceAll("")));
                out.append('\n');
            }
        }
        out.append("</pre>");
        return out.toString();
    }

    /** Text without its escape sequences. */
    public static String stripEscapes(String text) {
        return ESCAPE.matcher(text).replaceAll("");
    }

    private static void escape(StringBuilder out, String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '&': out.append("&amp;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                case '\r': break;
                default:
                    // Other control characters (bells, backspaces) aren't shown
                    if (c < 0x20 && c != '\t') break;
                    out.append(c);
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // GitLab's colours
    // ---------------------------------------------------------------------------------------

    private static final String[] NORMAL = {
        "#000", "#df6d6d", "#4bb349", "#b2b215", "#4193e4", "#f330f3", "#1aa2a2", "#ccc"
    };
    private static final String[] BRIGHT = {
        "#918e95", "#ff6161", "#5cf759", "#cdcd1a", "#5797ff", "#ea4fea", "#00bdbd", "#fff"
    };

    /** GitLab's $builds-log-bg: the job log's terminal background. */
    public static final String LOG_BACKGROUND = "#111";
    // GitLab's line numbers and times on it (gl-text-neutral-400)
    private static final String LOG_GREY = "#89888d";
    /**
     * The log box's border, the same in both themes: GitLab's gray-500, a mid grey that shows
     * the box on a light page and on a dark one alike.
     */
    public static final String BOX_BORDER = "#737278";
    // The corners inside the border, for the bar and the log within it
    private static final int INNER_RADIUS =
            MarkdownStyle.CODE_RADIUS_DP - MarkdownStyle.CODE_BORDER_DP;
    // GitLab's log bar on top of the box, dark in both themes: its background (gray-950), its
    // bottom divider (gray-800), its text (gray-200), icons (gray-50) and links (blue-400)
    private static final String BAR_BACKGROUND = "#1f1e24";
    private static final String BAR_DIVIDER = "#3a383f";
    private static final String BAR_TEXT = "#bfbfc3";
    private static final String BAR_ICON = "#ececef";
    private static final String BAR_LINK = "#63a6e9";
    // A disabled button's icon (gray-600), as GitLab's disabled buttons on its dark bar
    private static final String BAR_DISABLED = "#626168";
    // The search field's background (alpha-dark-40, GitLab's dark controls)
    private static final String FIELD_BACKGROUND = "rgba(5,5,6,0.4)";
    // GitLab's search result lines (job-log-line-highlight: alpha-light-8); the result scrolled
    // to (alpha-light-16), which GitLab doesn't tell apart
    private static final String HIGHLIGHT = "rgba(255,255,255,0.08)";
    private static final String HIGHLIGHT_CURRENT = "rgba(255,255,255,0.16)";
    // GitLab's md width (768px), from which its bar shows its note and the search field
    private static final int BAR_MD = 768;

    // GitLab's icons (gitlab-org/gitlab-svgs, MIT), 16 units, for the log bar's buttons
    /** soft-wrap: the lines wrap. */
    public static final String ICON_SOFT_WRAP = "M 0 5 a 0.75 0.75 0 0 1 0.75 -0.75 h 11.5 a 3.75"
            + " 3.75 0 1 1 0 7.5 H 9.87 l 0.97 0.97 a 0.75 0.75 0 1 1 -1.06 1.06 l -2.25 -2.25 L 7"
            + " 11 l 0.53 -0.53 2.25 -2.25 a 0.75 0.75 0 1 1 1.06 1.06 l -0.97 0.97 h 2.38 a 2.25"
            + " 2.25 0 0 0 0 -4.5 H 0.75 A 0.75 0.75 0 0 1 0 5 Z m 6 6 a 0.75 0.75 0 0 0 -0.75"
            + " -0.75 H 0.75 a 0.75 0.75 0 0 0 0 1.5 h 4.5 A 0.75 0.75 0 0 0 6 11 Z";
    /** soft-unwrap: the lines don't wrap. */
    public static final String ICON_SOFT_UNWRAP = "M 0.75 4.25 a 0.75 0.75 0 0 0 0 1.5 h 14.5"
            + " a 0.75 0.75 0 0 0 0 -1.5 H 0.75 Z m 9 6 a 0.75 0.75 0 0 0 0 1.5 h 5.5 a 0.75 0.75"
            + " 0 0 0 0 -1.5 h -5.5 Z m -4.56 0 -0.97 -0.97 a 0.75 0.75 0 0 1 1.06 -1.06 l 2.25"
            + " 2.25 0.53 0.53 -0.53 0.53 -2.25 2.25 a 0.75 0.75 0 0 1 -1.06 -1.06 l 0.97 -0.97 H"
            + " 0.75 a 0.75 0.75 0 0 1 0 -1.5 h 4.44 Z";
    /** maximize: Show full screen. */
    public static final String ICON_MAXIMIZE = "M 15 5.25 a 0.75 0.75 0 0 1 -1.5 0 V 3.56 l"
            + " -3.22 3.22 a 0.75 0.75 0 1 1 -1.06 -1.06 l 3.22 -3.22 h -1.69 a 0.75 0.75 0 0 1 0"
            + " -1.5 H 15 v 4.25 Z M 3.81 13.5 l 2.97 -2.97 a 0.75 0.75 0 1 0 -1.06 -1.06 L 2.5"
            + " 12.69 v -1.94 a 0.75 0.75 0 0 0 -1.5 0 V 15 h 4.25 a 0.75 0.75 0 0 0 0 -1.5 H 3.81"
            + " Z";
    /** minimize: Exit full screen. */
    public static final String ICON_MINIMIZE = "M 14.78 2.28 a 0.75 0.75 0 0 0 -1.06 -1.06 L"
            + " 10.5 4.44 V 2.75 a 0.75 0.75 0 0 0 -1.5 0 V 7 h 4.25 a 0.75 0.75 0 0 0 0 -1.5 h"
            + " -1.69 l 3.22 -3.22 Z M 5.5 11.56 v 1.69 a 0.75 0.75 0 0 0 1.5 0 V 9 H 2.75 a 0.75"
            + " 0.75 0 0 0 0 1.5 h 1.69 l -3.22 3.22 a 0.75 0.75 0 1 0 1.06 1.06 l 3.22 -3.22 Z";
    /** search: GitLab's search box's Search button (GlSearchBoxByClick). */
    public static final String ICON_SEARCH = "M11.5 7a4.5 4.5 0 1 1-9 0 4.5 4.5 0 0 1 9 0Zm-.82"
            + " 4.74a6 6 0 1 1 1.06-1.06l3.04 3.04a.75.75 0 1 1-1.06 1.06l-3.04-3.04Z";
    /** clear: the search box's Clear button (GlClearIconButton). */
    public static final String ICON_CLEAR = "M8 16A8 8 0 1 0 8 0a8 8 0 0 0 0 16ZM4.22 4.22a.75.75"
            + " 0 0 1 1.06 0L8 6.94l2.72-2.72a.75.75 0 1 1 1.06 1.06L9.06 8l2.72 2.72a.75.75 0 1"
            + " 1-1.06 1.06L8 9.06l-2.72 2.72a.75.75 0 0 1-1.06-1.06L6.94 8 4.22 5.28a.75.75 0 0 1"
            + " 0-1.06Z";
    /** chevron-up: Scroll to previous result. */
    public static final String ICON_CHEVRON_UP = "M4.22 9.78a.75.75 0 0 0 1.06 0L8 7.06l2.72"
            + " 2.72a.75.75 0 1 0 1.06-1.06L8.53 5.47a.75.75 0 0 0-1.06 0L4.22 8.72a.75.75 0 0 0 0"
            + " 1.06Z";
    /** chevron-down: Scroll to next result. */
    public static final String ICON_CHEVRON_DOWN = "M4.22 6.22a.75.75 0 0 1 1.06 0L8 8.94l2.72"
            + "-2.72a.75.75 0 1 1 1.06 1.06l-3.25 3.25a.75.75 0 0 1-1.06 0L4.22 7.28a.75.75 0 0 1"
            + " 0-1.06Z";
    /** doc-code: Show complete raw. */
    public static final String ICON_DOC_CODE = "M12.5 14.5V6H9.75A1.75 1.75 0 0 1 8 4.25V1.5H3.5v13"
            + "h9Zm-.121-10L9.5 1.621V4.25c0 .138.112.25.25.25h2.629ZM2 1a1 1 0 0 1 1-1h6.586a1 1 0"
            + " 0 1 .707.293l3.414 3.414a1 1 0 0 1 .293.707V15a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V1Z"
            + "m5.75"
            + " 10.5a.75.75 0 0 0 0 1.5h2.5a.75.75 0 0 0 0-1.5h-2.5ZM6.28 6.22a.75.75 0 0 0-1.06"
            + " 1.06L6.44 8.5 5.22 9.72a.75.75 0 1 0 1.06 1.06l1.75-1.75.53-.53-.53-.53-1.75-1.75Z";
    /** scroll_up: Scroll to top. */
    public static final String ICON_SCROLL_UP = "M10 2a2 2 0 1 0-4 0 2 2 0 0 0 4 0Zm1.78 8.841a.75"
            + ".75 0 0 1-1.06 0l-1.97-1.97v6.379a.75.75 0 0 1-1.5 0V8.871l-1.97 1.97a.75.75 0 1 1"
            + "-1.06-1.06l3.25-3.25L8 6l.53.53 3.25 3.25a.75.75 0 0 1 0 1.061Z";
    /** scroll_down: Scroll to bottom. */
    public static final String ICON_SCROLL_DOWN = "M10 14a2 2 0 1 1-4 0 2 2 0 0 1 4 0Zm1.78-8.841"
            + "a.75.75 0 0 0-1.06 0l-1.97 1.97V.75a.75.75 0 0 0-1.5 0v6.379l-1.97-1.97a.75.75 0 0 0"
            + "-1.06 1.06l3.25 3.25L8 10l.53-.53 3.25-3.25a.75.75 0 0 0 0-1.061Z";

    /**
     * A button of the log bar: GitLab's icon (a path from above) in the bar's light colour,
     * its name for screen readers, and the script it runs. {@code cls} tells when it shows
     * (see {@link #css()}: "if-wrap", "if-nowrap", "if-full", "if-notfull").
     */
    public static String barButton(String cls, String label, String iconPath, String onClick) {
        return barButton(cls, label, iconPath, onClick, false);
    }

    /** A button of the log bar, disabled until the page's script says otherwise. */
    public static String barButton(String cls, String label, String iconPath, String onClick,
            boolean disabled) {
        StringBuilder out = new StringBuilder(iconPath.length() + 256);
        out.append("<button type='button' class='logbar-btn ").append(cls)
                .append("' aria-label='");
        escape(out, label);
        out.append("' title='");
        escape(out, label);
        out.append("' onclick='");
        escape(out, onClick);
        out.append('\'');
        if (disabled) out.append(" disabled");
        out.append("><svg viewBox='0 0 16 16' aria-hidden='true'><path fill-rule='evenodd' d='")
                .append(iconPath).append("'/></svg></button>");
        return out.toString();
    }

    /**
     * GitLab's search box in the log bar (GlSearchBoxByClick, "Search visible log output"):
     * the field with its Clear, its Search button, then Scroll to previous / next result
     * (disabled until there are results). Run by {@link #script()}.
     */
    public static String searchBox(String placeholder, String searchLabel, String clearLabel,
            String previousLabel, String nextLabel) {
        StringBuilder out = new StringBuilder(2048);
        out.append("<form class='logbar-search' action='#'><div class='logbar-field'>")
                .append("<input type='search' class='logbar-input' enterkeyhint='search'")
                .append(" autocomplete='off' autocapitalize='off' spellcheck='false'")
                .append(" placeholder='");
        escape(out, placeholder);
        out.append("' aria-label='");
        escape(out, placeholder);
        out.append("'>")
                .append(barButton("logbar-clear", clearLabel, ICON_CLEAR, "jobLog.clear()"))
                .append(barButton("js-search", searchLabel, ICON_SEARCH,
                        "jobLog.searchButton()"))
                .append("</div>")
                .append(barButton("js-prev", previousLabel, ICON_CHEVRON_UP, "jobLog.go(-1)",
                        true))
                .append(barButton("js-next", nextLabel, ICON_CHEVRON_DOWN, "jobLog.go(1)",
                        true))
                .append("</form>");
        return out.toString();
    }

    /**
     * The page's script for the log and its bar ("jobLog"), all in the page with no requests:
     * <ul>
     * <li>where the log opens, as GitLab web's: at its end, or at the line a link points to
     * (marked as GitLab marks it), or at the top for the raw log ({@code window.jobLogCfg}:
     * {@code line}, {@code top}); once the page has its size ({@code place()}, also called
     * by the app once the page shows)</li>
     * <li>the place kept when the page changes size (rotation, full screen, the keyboard) or
     * its lines do (Wrap lines, Show timestamps, full screen: {@code keep()}): the line at the
     * top stays there, the end stays the end</li>
     * <li>Scroll to top / bottom, disabled at the top / at the bottom as GitLab's</li>
     * <li>GitLab's search: the lines with the text (in any case, as GitLab's
     * toLocaleLowerCase), sections and timestamps aside, marked; the first scrolled to, under
     * the bar; Scroll to previous / next result, disabled at the first / last as GitLab's;
     * Enter goes to the next (after the last, the first). A result in a collapsed section
     * opens it. The count told by the app ({@code JobLogBar.searched}), as GitLab's toast</li>
     * </ul>
     */
    public static String script() {
        return SCRIPT;
    }

    private static final String SCRIPT = """
            (function(){
            var d=document,w=window,cfg=w.jobLogCfg||{};
            var box=d.querySelector('.logbox');if(!box)return;
            var bar=d.querySelector('.logbar'),rows=d.getElementsByClassName('l');
            var search=d.querySelector('.logbar-search');
            var field=d.querySelector('.logbar-field'),input=d.querySelector('.logbar-input');
            var results=[],idx=-1,term='',placed=false,anchor=null,ticking=false,timer=0;
            function q(s){return d.querySelector(s);}
            function app(){return w.JobLogBar;}
            function barH(){return bar&&bar.offsetHeight?bar.offsetHeight:0;}
            function y(){return w.pageYOffset||0;}
            function maxY(){return Math.max(0,d.documentElement.scrollHeight-w.innerHeight);}
            function atTop(){return y()<=0;}
            function atBottom(){return y()>=maxY()-1;}
            function narrow(){return w.matchMedia&&w.matchMedia('(max-width:767px)').matches;}
            function dis(s,v){var b=q(s);if(b)b.disabled=!!v;}
            function buttons(){
              dis('.js-top',atTop());dis('.js-bottom',atBottom());
              dis('.js-prev',!(idx>0));dis('.js-next',!(idx+1<results.length));
            }
            function scrollTo(t){w.scrollTo(w.pageXOffset||0,Math.max(0,Math.min(t,maxY())));}
            function openTo(el){
              for(var p=el.parentNode;p&&p!==box;p=p.parentNode){
                var h=p.firstElementChild;
                if(p.tagName==='DETAILS'&&!(h&&h.contains(el)))p.open=true;
              }
            }
            function toRow(el){openTo(el);scrollTo(el.getBoundingClientRect().top+y()-barH());}
            function rowAt(){
              var r=box.getBoundingClientRect(),top=barH()+2;
              if(r.top>top)return {y:y()};
              var x=r.left+Math.min(24,r.width/2);
              for(var i=0;i<4;i++){
                var e=d.elementFromPoint(x,top+i*4),l=e&&e.closest?e.closest('.l'):null;
                if(l)return {row:l,off:l.getBoundingClientRect().top};
              }
              return {f:maxY()?y()/maxY():0};
            }
            function record(){if(placed)anchor=atBottom()&&y()>0?{b:1}:rowAt();}
            function restore(){
              var a=anchor;if(!a)return;
              if(a.b)scrollTo(maxY());
              else if(a.row){if(a.row.getClientRects().length)
                scrollTo(y()+a.row.getBoundingClientRect().top-a.off);}
              else if(a.f!=null)scrollTo(a.f*maxY());
              else scrollTo(a.y);
            }
            function keep(fn){record();fn();restore();record();buttons();}
            function place(){
              if(placed||!w.innerHeight)return;
              placed=true;
              var row=cfg.line>0?rows[cfg.line-1]:null;
              if(row){row.classList.add('hash');toRow(row);}
              else if(!cfg.top)scrollTo(maxY());
              record();buttons();
            }
            function mark(i){
              if(results[idx])results[idx].classList.remove('cur');
              idx=i;results[i].classList.add('cur');toRow(results[i]);record();buttons();
            }
            function run(t){
              for(var i=0;i<results.length;i++)results[i].classList.remove('hl','cur');
              results=[];idx=-1;term=t;
              if(t){
                var low=t.toLocaleLowerCase();
                for(var j=0;j<rows.length;j++){
                  var c=rows[j].getElementsByClassName('c')[0];
                  if(c&&c.textContent.toLocaleLowerCase().indexOf(low)>=0){
                    rows[j].classList.add('hl');results.push(rows[j]);
                  }
                }
                for(var k=0;k<results.length;k++)openTo(results[k]);
                if(results.length)mark(0);
                if(app())app().searched(results.length,t);
              }
              buttons();
            }
            function enter(){
              var t=input.value;
              if(t&&t===term&&results.length)mark((idx+1)%results.length);else run(t);
            }
            function setOpen(o){if(search)search.classList.toggle('open',!!o);}
            function onScroll(){
              if(!ticking){
                ticking=true;w.requestAnimationFrame(function(){ticking=false;buttons();});
              }
              clearTimeout(timer);timer=setTimeout(record,150);
            }
            w.addEventListener('scroll',onScroll,{passive:true});
            w.addEventListener('resize',function(){
              clearTimeout(timer);if(!placed)place();else{restore();record();}buttons();
            });
            box.addEventListener('toggle',function(){buttons();},true);
            if(input){
              input.addEventListener('input',function(){
                field.classList.toggle('has-value',!!input.value);
              });
              input.addEventListener('keydown',function(e){
                if(e.key==='Enter'||e.keyCode===13){e.preventDefault();enter();}
              });
              // A keyboard whose Enter comes as no key (229) still submits the form
              search.addEventListener('submit',function(e){e.preventDefault();enter();});
            }
            w.jobLog={
              place:place,keep:keep,
              top:function(){scrollTo(0);record();buttons();},
              bottom:function(){scrollTo(maxY());record();buttons();},
              go:function(s){var i=idx+s;if(i>=0&&i<results.length)mark(i);},
              searchButton:function(){
                if(narrow()&&!search.classList.contains('open')){
                  setOpen(true);input.focus();return;
                }
                if(!input.value&&narrow()){run('');setOpen(false);input.blur();return;}
                run(input.value);
              },
              clear:function(){
                input.value='';field.classList.remove('has-value');run('');
                if(narrow()){setOpen(false);input.blur();}else input.focus();
              }
            };
            place();
            })();
            """;

    /**
     * The log's look, as GitLab web's job log: its terminal box ($builds-log-bg, white text)
     * the same in both themes ("logbox": a border and corners as the shared code blocks',
     * GitLab's dark log bar "logbar" on top, sticky, the log scrolling sideways in
     * "logscroll"), GitLab's term-* colours, bold coloured text in the bright colour,
     * xterm's 256 colours, line numbers and times in GitLab's grey and the section headers'
     * arrows and durations. Lines don't wrap unless the body has the class "wrap" (Wrap
     * lines); times show only when it has the class "ts" (Show timestamps).
     */
    public static String css() {
        StringBuilder css = new StringBuilder();
        css.append(".log{font-family:monospace;font-size:13px;line-height:1.5;")
                .append("background:").append(LOG_BACKGROUND).append(";color:#fff;")
                .append("padding:8px 0;display:inline-block;")
                .append("min-width:100%;box-sizing:border-box}")
                // The box: the shared code blocks' border and corners, in one grey for both
                // themes; the log scrolls sideways inside it, under its bar
                // Nearly the page's whole width: into the page's side margins, 4px from each edge
                .append(".logbox{margin:8px -12px;background:").append(LOG_BACKGROUND)
                .append(";border:").append(MarkdownStyle.CODE_BORDER_DP).append("px solid ")
                .append(BOX_BORDER).append(";border-radius:")
                .append(MarkdownStyle.CODE_RADIUS_DP).append("px}")
                .append(".logscroll{overflow-x:auto;border-radius:0 0 ")
                .append(INNER_RADIUS).append("px ").append(INNER_RADIUS).append("px}")
                // GitLab's log bar: dark, on top of the box and of the screen while the box
                // is on it; its note on the left, its search and buttons on the right, on a
                // second row when they don't fit (flex-wrap, as GitLab's)
                .append(".logbar{position:-webkit-sticky;position:sticky;top:0;z-index:1;")
                .append("display:flex;flex-wrap:wrap;align-items:center;gap:4px 8px;")
                .append("min-height:40px;padding:2px 2px 2px 12px;")
                .append("background:").append(BAR_BACKGROUND).append(";border-bottom:1px solid ")
                .append(BAR_DIVIDER).append(";border-radius:").append(INNER_RADIUS).append("px ")
                .append(INNER_RADIUS).append("px 0 0;color:").append(BAR_TEXT)
                .append(";font-size:13px}")
                // GitLab shows the note only from its md width (gl-hidden @md/panel:gl-block,
                // gl-truncate); below it, on a phone, the bar has only its controls
                .append(".logbar-note{display:none;flex:1 1 0;min-width:0;padding:4px 0;")
                .append("white-space:nowrap;overflow:hidden;text-overflow:ellipsis}")
                .append("@media (min-width:").append(BAR_MD).append("px){")
                .append(".logbar-note{display:block}}")
                .append(".logbar-note a{color:").append(BAR_LINK).append('}')
                .append(".logbar .utc{display:none}.ts .logbar .utc{display:inline}")
                .append(".logbar-tools{display:flex;flex-wrap:wrap;align-items:center;")
                .append("justify-content:flex-end;gap:4px 8px;flex:1 1 auto;min-width:0}")
                .append("@media (min-width:").append(BAR_MD).append("px){")
                .append(".logbar-tools{flex:0 1 auto}}")
                .append(".logbar-btns{display:flex;align-items:center}")
                .append(".logbar-btn{display:flex;align-items:center;justify-content:center;")
                .append("flex-shrink:0;width:40px;height:40px;margin:0;padding:0;border:0;")
                .append("border-radius:4px;background:none;color:").append(BAR_ICON)
                .append(";-webkit-tap-highlight-color:transparent}")
                .append(".logbar-btn:active{background:").append(BAR_DIVIDER).append('}')
                .append(".logbar-btn:disabled{color:").append(BAR_DISABLED)
                .append(";background:none}")
                .append(".logbar-btn svg{width:16px;height:16px;fill:currentColor}")
                // GitLab's search box (GlSearchBoxByClick) in its dark colours: the field, its
                // Clear inside it when there's text, its Search button after it; then Scroll
                // to previous / next result. On a phone (below md) only the Search button,
                // which opens the box on a row of its own
                .append(".logbar-search{display:flex;align-items:center;flex:1 1 240px;")
                .append("min-width:0;margin:0}")
                .append(".logbar-field{display:flex;align-items:center;flex:1 1 auto;")
                .append("min-width:0;height:40px;box-sizing:border-box;border:1px solid ")
                .append(BOX_BORDER).append(";border-radius:4px;background:")
                .append(FIELD_BACKGROUND).append('}')
                .append(".logbar-field:focus-within{border-color:").append(BAR_ICON).append('}')
                .append(".logbar-input{flex:1 1 auto;min-width:0;height:100%;margin:0;")
                .append("padding:0 4px 0 8px;border:0;outline:none;background:none;color:")
                .append(BAR_ICON).append(";font:inherit;font-size:14px;")
                .append("-webkit-appearance:none;appearance:none}")
                .append(".logbar-input::placeholder{color:").append(LOG_GREY).append('}')
                .append(".logbar-input::-webkit-search-cancel-button{display:none}")
                .append(".logbar-field .logbar-clear{display:none;width:36px;height:38px;color:")
                .append(BAR_TEXT).append('}')
                .append(".logbar-field.has-value .logbar-clear{display:flex}")
                .append(".logbar-field .logbar-btn.js-search{height:38px}")
                .append("@media (max-width:").append(BAR_MD - 1).append("px){")
                .append(".logbar-search:not(.open){flex:0 0 auto}")
                .append(".logbar-search:not(.open) .logbar-field{border-color:transparent;")
                .append("background:none}")
                .append(".logbar-search:not(.open) .logbar-input,")
                .append(".logbar-search:not(.open) .logbar-clear,")
                .append(".logbar-search:not(.open) .js-prev,")
                .append(".logbar-search:not(.open) .js-next{display:none!important}")
                .append(".logbar-search.open{flex:1 1 100%}}")
                // Search results as GitLab marks them (job-log-line-highlight): the line
                // between two bars in its text colour on a lighter background; also the line
                // a link points to. The result scrolled to, a little lighter still
                .append(".l.hl,.l.hash{border-left:2px solid currentColor;")
                .append("border-right:2px solid currentColor;padding-left:6px;padding-right:6px;")
                .append("background:").append(HIGHLIGHT).append('}')
                .append(".l.cur{background:").append(HIGHLIGHT_CURRENT).append('}')
                // Each toggle's icon shows its state, as GitLab's: soft-wrap or soft-unwrap,
                // maximize or minimize
                .append(".logbar .if-wrap,.logbar .if-full{display:none}")
                .append(".wrap .logbar .if-wrap,.full .logbar .if-full{display:flex}")
                .append(".wrap .logbar .if-nowrap,.full .logbar .if-notfull{display:none}")
                .append(".l{display:flex;padding:1px 4px}")
                .append(".n{color:").append(LOG_GREY)
                // As narrow as three digits, so the text gets the width
                .append(";min-width:3ch;padding-right:4px;margin-right:6px;text-align:right;")
                .append("flex-shrink:0;user-select:none;-webkit-user-select:none}")
                .append(".t{display:none;color:").append(LOG_GREY)
                .append(";padding-right:8px;margin-right:8px;flex-shrink:0;")
                .append("user-select:none;-webkit-user-select:none}")
                .append(".raw .t{padding-right:0}")
                .append(".ts .t{display:inline}")
                .append(".c{flex-grow:1;white-space:pre}")
                .append(".wrap .c{white-space:pre-wrap;word-break:break-all;min-width:0}")
                .append(".wrap .log{display:block}")
                .append("summary{list-style:none;cursor:pointer}")
                .append("summary::-webkit-details-marker{display:none}")
                .append(".h{position:relative}")
                .append(".h .n::before{content:'\\25B8';position:absolute;left:4px}")
                .append("details[open]>summary .h .n::before{content:'\\25BE'}")
                .append(".d{margin-left:8px;padding:0 6px;border-radius:8px;font-size:11px;")
                .append("background:#333;")
                .append("align-self:flex-start;flex-shrink:0}")
                .append(".raw{font-family:monospace;font-size:13px;white-space:pre;margin:0}")
                .append(".wrap .raw{white-space:pre-wrap;word-break:break-all}")
                .append(".term-bold{font-weight:bold}.term-italic{font-style:italic}")
                .append(".term-conceal{visibility:hidden}.term-underline{text-decoration:underline}")
                .append(".term-cross{text-decoration:line-through}");
        for (int i = 0; i < COLORS.length; i++) {
            String name = COLORS[i];
            css.append(".term-fg-").append(name).append("{color:").append(NORMAL[i]).append('}')
                    .append(".term-bold.term-fg-").append(name).append("{color:")
                    .append(BRIGHT[i]).append('}')
                    .append(".term-bg-").append(name).append("{background-color:")
                    .append(NORMAL[i]).append('}')
                    .append(".term-fg-l-").append(name).append("{color:").append(BRIGHT[i])
                    .append('}')
                    .append(".term-bg-l-").append(name).append("{background-color:")
                    .append(BRIGHT[i]).append('}');
        }
        for (int i = 0; i < 256; i++) {
            String color = xterm(i);
            css.append(".xterm-fg-").append(i).append("{color:").append(color).append('}')
                    .append(".xterm-bg-").append(i).append("{background-color:").append(color)
                    .append('}');
        }
        return css.toString();
    }

    /**
     * On paper, after {@link #css()}: the log dark on white like the printed files' code, in
     * one block that breaks across pages (an inline block went whole to the next page) with
     * its lines wrapped; GitLab's colours kept, those meant for a dark background (white,
     * light grey) printed black, and coloured backgrounds printed.
     */
    public static String printCss() {
        return ".logbox{background:#fff;border-color:#dcdcde}.logbar{display:none}"
                + ".logscroll{overflow:visible}"
                + ".log{display:block;background:#fff;color:#000;"
                + "-webkit-print-color-adjust:exact;print-color-adjust:exact}"
                + ".c,.raw{white-space:pre-wrap;word-break:break-all;min-width:0}"
                + ".n,.t{color:#737278}"
                + ".d{background:#ececef}"
                + ".l{break-inside:avoid}"
                + ".term-fg-white,.term-fg-l-white,.term-bold.term-fg-white,.xterm-fg-7,"
                + ".xterm-fg-15,.xterm-fg-231,.xterm-fg-255{color:#000}";
    }

    /**
     * A duration as GitLab's log sections and job lists show it: "01:52", "00:01:52" with
     * hours (always, or when there are any).
     */
    public static String clock(long seconds, boolean withHours) {
        long abs = Math.abs(seconds);
        long h = abs / 3600;
        long m = abs % 3600 / 60;
        long s = abs % 60;
        if (withHours || h > 0) {
            return String.format(Locale.US, "%02d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    /** xterm's 256 colours, as GitLab's table: its 16, the 6x6x6 cube, then the greys. */
    static String xterm(int n) {
        if (n < 8) return NORMAL[n];
        if (n < 16) return BRIGHT[n - 8];
        if (n < 232) {
            int c = n - 16;
            int[] steps = { 0, 0x5f, 0x87, 0xaf, 0xd7, 0xff };
            return String.format(Locale.US, "#%02x%02x%02x", steps[c / 36], steps[c / 6 % 6],
                    steps[c % 6]);
        }
        int grey = 8 + (n - 232) * 10;
        return String.format(Locale.US, "#%02x%02x%02x", grey, grey, grey);
    }
}
