package com.gl4a.utils;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * THE colours of code blocks, as on GitLab web (#365): GitLab's syntax highlighting classes
 * (Rouge's, in the HTML GitLab stores for descriptions and comments) with the colours of
 * GitLab's own themes, "white" in the light theme (highlight/_white_base.scss) and "dark" in
 * the dark theme (highlight/themes/dark.scss). The Android text (HtmlUtils), the web view
 * (MarkdownStyle) and Markdown files and READMEs (prettify's classes) all read it here.
 * Diff lines (.gi, .gd) are not in it: they keep the app's diff colours.
 */
public final class SyntaxColors {
    /** Past this many coloured tokens, the rest of a code block stays plain, so it's fast. */
    public static final int MAX_SPANS_PER_BLOCK = 2000;

    private static final int BOLD = 1;
    private static final int ITALIC = 2;
    /** No colour of its own: the text's. */
    private static final int TEXT = 0;

    /** One class's look in one theme. */
    public static final class Token {
        /** 0: the text's colour. */
        public final @ColorInt int color;
        /** 0: no background. */
        public final @ColorInt int background;
        public final boolean bold;
        public final boolean italic;

        Token(int color, int background, int flags) {
            this.color = color;
            this.background = background;
            this.bold = (flags & BOLD) != 0;
            this.italic = (flags & ITALIC) != 0;
        }

        /** Whether it leaves the text as it is (e.g. punctuation in the light theme). */
        public boolean isPlain() {
            return color == TEXT && background == 0 && !bold && !italic;
        }
    }

    private static final Map<String, Token> LIGHT = new HashMap<>();
    // In the table's order, so the stylesheet keeps it
    private static final Map<String, Token> DARK = new LinkedHashMap<>();

    /**
     * {@code classes}' colours: light (GitLab "white", which also makes some bold or italic),
     * then dark (GitLab "dark", which has no bold or italic).
     */
    private static void add(String classes, int light, int lightFlags, int dark) {
        add(classes, light, 0, lightFlags, dark);
    }

    private static void add(String classes, int light, int lightBackground, int lightFlags,
            int dark) {
        for (String c : classes.split(" ")) {
            LIGHT.put(c, new Token(light, lightBackground, lightFlags));
            DARK.put(c, new Token(dark, 0, 0));
        }
    }

    static {
        // Keywords
        add("k kd kp kr kc", TEXT, BOLD, 0xffb294bb);
        add("kn", TEXT, BOLD, 0xff8abeb7);
        add("kt nc", 0xff445588, BOLD, 0xfff0c674);
        // Names
        add("nf", 0xff990000, BOLD, 0xff81a2be);
        add("ne", 0xff990000, BOLD, 0xffcc6666);
        add("n", 0xff333333, 0, 0xffc5c8c6);
        add("na", 0xff008080, 0, 0xff81a2be);
        add("nb", 0xff0086b3, 0, 0xffc5c8c6);
        add("bp", 0xff999999, 0, 0xffc5c8c6);
        add("no", 0xff008080, 0, 0xffcc6666);
        add("nv vi vc vg", 0xff008080, 0, 0xffcc6666);
        add("nt", 0xff000080, 0, 0xff8abeb7);
        add("nn", 0xff555555, 0, 0xfff0c674);
        // Strings
        add("s s1 s2 sb sh sx", 0xffdd1144, 0, 0xffb5bd68);
        add("se si", 0xffdd1144, 0, 0xffde935f);
        add("sd", 0xffdd1144, 0, 0xff969896);
        add("sc", 0xffdd1144, 0, 0xffc5c8c6);
        add("sr", 0xff009926, 0, 0xffb5bd68);
        add("ss", 0xff990073, 0, 0xffb5bd68);
        // Numbers
        add("m mi mf mh mo il", 0xff009999, 0, 0xffde935f);
        // Comments
        add("c c1 cm cd", 0xff999988, ITALIC, 0xff969896);
        add("cs", 0xff999999, BOLD | ITALIC, 0xff969896);
        add("cp", 0xff999999, BOLD, 0xff969896);
        // Operators and punctuation
        add("o ow", TEXT, BOLD, 0xff8abeb7);
        add("p", TEXT, 0, 0xffc5c8c6);
        add("err", 0xffa61717, 0xffe3d2d2, 0, 0xffcc6666);
    }

    /** Prettify's classes (Markdown files and READMEs) and the GitLab class each looks like. */
    private static final String[][] PRETTIFY = {
            { "kwd", "k" }, { "str", "s" }, { "com", "c" }, { "typ", "kt" }, { "lit", "m" },
            { "fun", "nf" }, { "tag", "nt" }, { "atn", "na" }, { "atv", "s" }, { "pun", "p" },
            { "dec", "cp" },
    };

    private SyntaxColors() {
    }

    /** The look of the first of {@code classes} (as in a class attribute) GitLab colours. */
    @Nullable
    public static Token of(@Nullable String classes, boolean dark) {
        if (classes == null) return null;
        Map<String, Token> table = dark ? DARK : LIGHT;
        for (String c : classes.trim().split("\\s+")) {
            Token token = table.get(c);
            if (token != null) return token;
        }
        return null;
    }

    /** CSS for GitLab's classes inside a code block (descriptions and comments). */
    public static String gitLabCss(boolean dark) {
        return gitLabCss(dark, "pre");
    }

    /**
     * The same, for the code blocks {@code block} selects only, e.g. a suggested change's in
     * the diff viewer, whose page has code of its own (#368).
     */
    public static String gitLabCss(boolean dark, String block) {
        StringBuilder css = new StringBuilder();
        for (String c : DARK.keySet()) {
            appendRule(css, block + " ." + c, of(c, dark));
        }
        return css.toString();
    }

    /**
     * CSS for prettify's classes inside a code block (Markdown files and READMEs), in GitLab's
     * colours; prettify's plain text (pln) keeps the text's colour.
     */
    public static String prettifyCss(boolean dark) {
        StringBuilder css = new StringBuilder();
        for (String[] pair : PRETTIFY) {
            appendRule(css, "pre ." + pair[0], of(pair[1], dark));
        }
        return css.toString();
    }

    private static void appendRule(StringBuilder css, String selector, @Nullable Token token) {
        if (token == null) return;
        StringBuilder rule = new StringBuilder();
        if (token.color != TEXT) rule.append("color:").append(hex(token.color)).append(';');
        if (token.background != 0) {
            rule.append("background:").append(hex(token.background)).append(';');
        }
        if (token.bold) rule.append("font-weight:bold;");
        if (token.italic) rule.append("font-style:italic;");
        if (rule.length() > 0) css.append(selector).append('{').append(rule).append('}');
    }

    private static String hex(@ColorInt int color) {
        return String.format(Locale.ROOT, "#%06x", color & 0xffffff);
    }
}
