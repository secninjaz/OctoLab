package com.gl4a.utils;

import java.util.ArrayList;
import java.util.List;

/**
 * A stylesheet made for a page of its own applied to one part of another page only (#392): the
 * app's comment look (MarkdownStyle.webViewCss) for the comments in the diff viewer, whose page
 * keeps its own look for the diff. Each rule's selectors are put under the scope: "body" is
 * the scope itself ("body>x" its children), anything else is looked for inside it. The rules
 * inside {@code @media}, {@code @supports} and the like are scoped the same way; other
 * at-rules (the fonts' {@code @font-face}, {@code @keyframes}) are kept as they are. Plain
 * Java, no Android.
 */
public final class CssScope {
    private CssScope() {
    }

    /** {@code css} with every rule applying only within {@code scope} (a selector). */
    public static String within(String css, String scope) {
        StringBuilder out = new StringBuilder(css.length() + css.length() / 2);
        int i = 0;
        int n = css.length();
        while (i < n) {
            int open = indexOutsideQuotes(css, '{', i);
            if (open < 0) {
                out.append(css, i, n);
                break;
            }
            int close = matchingBrace(css, open);
            if (close < 0) close = n - 1;
            String selectors = css.substring(i, open).trim();
            String block = css.substring(open, close + 1);
            if (selectors.startsWith("@")) {
                if (holdsRules(selectors)) {
                    // @media, @supports…: the rules inside it scoped the same way
                    out.append(selectors).append('{')
                            .append(within(css.substring(open + 1, close), scope))
                            .append('}');
                } else {
                    // @font-face, @keyframes, @page…: kept as they are
                    out.append(selectors).append(block);
                }
            } else {
                List<String> scoped = new ArrayList<>();
                for (String selector : splitSelectors(selectors)) {
                    scoped.add(scopeSelector(selector.trim(), scope));
                }
                out.append(selectors.isEmpty() ? "" : join(scoped)).append(block);
            }
            i = close + 1;
        }
        return out.toString();
    }

    /** One selector under {@code scope}. */
    static String scopeSelector(String selector, String scope) {
        if (selector.isEmpty()) return selector;
        for (String root : new String[] { "html", "body" }) {
            if (selector.equals(root)) return scope;
            if (selector.startsWith(root)) {
                char next = selector.charAt(root.length());
                if (next == '>' || next == ' ' || next == ':' || next == '.' || next == '['
                        || next == '#' || next == '+' || next == '~') {
                    return scope + selector.substring(root.length());
                }
            }
        }
        return scope + " " + selector;
    }

    /** The selectors of a rule, split at the commas outside brackets and parentheses. */
    static List<String> splitSelectors(String selectors) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        char quote = 0;
        for (int k = 0; k < selectors.length(); k++) {
            char c = selectors.charAt(k);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '(' || c == '[') {
                depth++;
            } else if (c == ')' || c == ']') {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(selectors.substring(start, k));
                start = k + 1;
            }
        }
        parts.add(selectors.substring(start));
        return parts;
    }

    /** Whether an at-rule's block holds style rules to scope (@media, @supports…). */
    static boolean holdsRules(String atRule) {
        String name = atRule.substring(1).split("[\\s({]", 2)[0]
                .toLowerCase(java.util.Locale.ROOT);
        return name.equals("media") || name.equals("supports") || name.equals("container")
                || name.equals("layer") || name.equals("document");
    }

    /** The brace closing the block opened at {@code open}, blocks inside it skipped. */
    private static int matchingBrace(String css, int open) {
        int depth = 0;
        char quote = 0;
        for (int k = open; k < css.length(); k++) {
            char c = css.charAt(k);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return k;
            }
        }
        return -1;
    }

    private static int indexOutsideQuotes(String css, char wanted, int from) {
        char quote = 0;
        for (int k = from; k < css.length(); k++) {
            char c = css.charAt(k);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == wanted) {
                return k;
            }
        }
        return -1;
    }

    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        return sb.toString();
    }
}
