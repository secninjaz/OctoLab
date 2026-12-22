package com.gl4a.utils;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.webkit.WebResourceResponse;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.gl4a.R;

import java.io.IOException;
import java.util.Collections;
import java.util.Locale;

/**
 * THE look of GitLab content (descriptions, comments, notes), however it's shown: as Android
 * text (HtmlUtils), in the web view used for tables (HttpImageGetter) and as code lines with
 * +/- (DiffLines: diff snippets and suggested changes) all read it here, so a change made
 * here applies to every one (#251).
 * The values are the Android text rendering's, which is the reference look.
 */
public final class MarkdownStyle {
    /** Heading sizes, h1 to h6, relative to the body text. */
    public static final float[] HEADING_SIZES = { 1.75f, 1.5f, 1.25f, 1.1f, 1f, 0.9f };
    public static final float SMALL_TEXT_SIZE = 0.8f;
    public static final float BIG_TEXT_SIZE = 1.25f;
    /** Links are coloured, never underlined. */
    public static final boolean UNDERLINE_LINKS = false;
    /** The horizontal rule's colour. */
    public static final @ColorInt int RULE_COLOR = 0x60aaaaaa;
    /** android.text.style.BulletSpan's default bullet radius (px), which list bullets use. */
    private static final int BULLET_RADIUS_PX = 4;
    /** The gap between blocks: Android text leaves one blank line, about a line's height. */
    private static final float BLOCK_GAP_EM = 1.17f;
    /** Mentions (@user), as GitLab web's .gfm-project_member: 2px each side, 4px corners. */
    public static final int MENTION_PADDING_DP = 2;
    public static final int MENTION_RADIUS_DP = 4;

    // Code blocks and inline code with GitLab web's values (#365), in the light and the dark
    // theme. The Android text (HtmlUtils), the web view (webViewCss) and Markdown files and
    // READMEs (codeCss) all read them here. Sizes are in dp, which are CSS px in a web view.
    private static final @ColorInt int CODE_BLOCK_BACKGROUND_LIGHT = 0xffffffff;
    private static final @ColorInt int CODE_BLOCK_BACKGROUND_DARK = 0xff1d1f21;
    private static final @ColorInt int CODE_BLOCK_TEXT_LIGHT = 0xff3a383d;
    private static final @ColorInt int CODE_BLOCK_TEXT_DARK = 0xffc5c8c6;
    private static final @ColorInt int CODE_BLOCK_BORDER_LIGHT = 0xffdcdbd9;
    private static final @ColorInt int CODE_BLOCK_BORDER_DARK = 0xff4d4b4e;
    private static final @ColorInt int INLINE_CODE_BACKGROUND_LIGHT = 0xffecebea;
    private static final @ColorInt int INLINE_CODE_BACKGROUND_DARK = 0xff4d4b4e;
    private static final @ColorInt int INLINE_CODE_TEXT_LIGHT = 0xff18171d;
    private static final @ColorInt int INLINE_CODE_TEXT_DARK = 0xffffffff;
    public static final int CODE_RADIUS_DP = 4;
    public static final int CODE_BORDER_DP = 1;
    /** A code block's room inside its border, on every side. */
    public static final int CODE_BLOCK_PADDING_DP = 12;
    /** A code block's line height, relative to its text size (the text's). */
    public static final float CODE_BLOCK_LINE_HEIGHT = 1.6f;
    /** Inline code's size, relative to the text around it. */
    public static final float INLINE_CODE_SIZE = 0.9f;
    /**
     * Code blocks, a little under the text around them, as code lines with +/- (#365, user's
     * choice: GitLab web shows blocks at the text's size).
     */
    public static final float CODE_BLOCK_SIZE = 0.9f;
    /** Code lines with +/- (the code above a comment, Suggested change), as GitLab's diffs (#355). */
    public static final float DIFF_LINES_SIZE = CODE_BLOCK_SIZE;
    public static final int INLINE_CODE_PADDING_X_DP = 4;
    public static final int INLINE_CODE_PADDING_Y_DP = 2;

    /**
     * GitLab web's code font, GitLab Mono (SIL Open Font License 1.1, assets/fonts/OFL.txt),
     * one asset for the Android text and the web views alike (#365).
     */
    private static final String CODE_FONT_ASSET = "fonts/GitLabMono.ttf";
    /** Where a page loaded from the app's assets finds it. */
    private static final String CODE_FONT_FILE_URL = "file:///android_asset/" + CODE_FONT_ASSET;
    /**
     * Where any other page finds it: a page with a web base URL, or none, may not load the
     * app's files, so its web view answers this address (fontResponse). The host is the
     * one Android reserves for an app's own files (androidx.webkit's WebViewAssetLoader).
     */
    private static final String CODE_FONT_WEB_URL =
            "https://appassets.androidplatform.net/assets/" + CODE_FONT_ASSET;
    /** The code font, then the monospace font code had before as the fallback. */
    private static final String CODE_FONT_FAMILY_CSS = "'GitLab Mono',monospace,monospace";
    private static Typeface sCodeTypeface;

    public final @ColorInt int text;
    public final @ColorInt int link;
    public final @ColorInt int quoteBar;
    public final @ColorInt int quoteBackground;
    public final @ColorInt int codeBackground;
    public final @ColorInt int codeBlockBackground;
    public final @ColorInt int codeBlockText;
    public final @ColorInt int codeBlockBorder;
    public final @ColorInt int inlineCodeBackground;
    public final @ColorInt int inlineCodeText;
    public final @ColorInt int diffAdd;
    public final @ColorInt int diffRemove;
    public final @ColorInt int diffAddNumber;
    public final @ColorInt int diffRemoveNumber;
    /** The changed part of a removed or added line (GitLab's idiff, #355). */
    public final @ColorInt int diffAddInline;
    public final @ColorInt int diffRemoveInline;
    /**
     * The commented lines above a thread, as GitLab web highlights them (diffs.scss, #355):
     * an unchanged line on 30% of GitLab's highlight over the code's background, a removed or
     * added one (and its numbers) on 10% of that over its own colour, all inside a thin box.
     */
    public final @ColorInt int diffHighlight;
    public final @ColorInt int diffHighlightAdd;
    public final @ColorInt int diffHighlightRemove;
    public final @ColorInt int diffHighlightAddNumber;
    public final @ColorInt int diffHighlightRemoveNumber;
    public final @ColorInt int diffHighlightBorder;
    public final @ColorInt int mentionText;
    public final @ColorInt int mentionBackground;
    /** The dark theme, where code blocks have GitLab's dark syntax colours (#365). */
    public final boolean dark;
    /** Quotes and alerts: the text's distance from the edge, and the bar's width (px). */
    public final int quoteMarginPx;
    public final int quoteBarPx;
    public final int bulletMarginPx;
    /** Body text size (px): textAppearanceSmall, which descriptions and comments use. */
    public final float bodyTextPx;
    public final float ruleHeightPx;
    private final float mDensity;
    private final float mScaledDensity;

    private MarkdownStyle(Context context) {
        Resources res = context.getResources();
        text = UiUtils.resolveColor(context, android.R.attr.textColorPrimary);
        link = UiUtils.resolveColor(context, android.R.attr.textColorLink);
        quoteBar = ContextCompat.getColor(context, R.color.quote_bar);
        quoteBackground = ContextCompat.getColor(context, R.color.quote_bg);
        codeBackground = UiUtils.resolveColor(context, R.attr.colorCodeBackground);
        diffAdd = ContextCompat.getColor(context, R.color.diff_add);
        diffRemove = ContextCompat.getColor(context, R.color.diff_remove);
        diffAddNumber = ContextCompat.getColor(context, R.color.diff_add_line_number);
        diffRemoveNumber = ContextCompat.getColor(context, R.color.diff_remove_line_number);
        mentionText = ContextCompat.getColor(context, R.color.mention_text);
        mentionBackground = ContextCompat.getColor(context, R.color.mention_bg);
        dark = res.getBoolean(R.bool.is_dark_theme);
        codeBlockBackground = dark ? CODE_BLOCK_BACKGROUND_DARK : CODE_BLOCK_BACKGROUND_LIGHT;
        codeBlockText = dark ? CODE_BLOCK_TEXT_DARK : CODE_BLOCK_TEXT_LIGHT;
        codeBlockBorder = dark ? CODE_BLOCK_BORDER_DARK : CODE_BLOCK_BORDER_LIGHT;
        inlineCodeBackground = dark ? INLINE_CODE_BACKGROUND_DARK : INLINE_CODE_BACKGROUND_LIGHT;
        inlineCodeText = dark ? INLINE_CODE_TEXT_DARK : INLINE_CODE_TEXT_LIGHT;
        diffAddInline = ContextCompat.getColor(context, R.color.diff_add_inline);
        diffRemoveInline = ContextCompat.getColor(context, R.color.diff_remove_inline);
        diffHighlight = androidx.core.graphics.ColorUtils.blendARGB(codeBlockBackground,
                ContextCompat.getColor(context, R.color.diff_highlight), 0.3f);
        diffHighlightAdd = androidx.core.graphics.ColorUtils.blendARGB(diffAdd,
                diffHighlight, 0.1f);
        diffHighlightRemove = androidx.core.graphics.ColorUtils.blendARGB(diffRemove,
                diffHighlight, 0.1f);
        diffHighlightAddNumber = androidx.core.graphics.ColorUtils.blendARGB(diffAddNumber,
                diffHighlight, 0.1f);
        diffHighlightRemoveNumber = androidx.core.graphics.ColorUtils.blendARGB(diffRemoveNumber,
                diffHighlight, 0.1f);
        diffHighlightBorder = ContextCompat.getColor(context, R.color.diff_highlight_border);
        quoteMarginPx = res.getDimensionPixelSize(R.dimen.reply_span_margin);
        quoteBarPx = res.getDimensionPixelSize(R.dimen.reply_span_size);
        bulletMarginPx = res.getDimensionPixelSize(R.dimen.bullet_span_margin);
        ruleHeightPx = res.getDimension(R.dimen.divider_span_height);
        mDensity = res.getDisplayMetrics().density;
        mScaledDensity = res.getDisplayMetrics().scaledDensity;
        android.util.TypedValue appearance = new android.util.TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.textAppearanceSmall, appearance, true);
        android.content.res.TypedArray a = context.obtainStyledAttributes(appearance.resourceId,
                new int[] { android.R.attr.textSize });
        bodyTextPx = a.getDimension(0, 14 * res.getDisplayMetrics().scaledDensity);
        a.recycle();
    }

    /**
     * The leading margin of a numbered list item showing {@code chars} characters ("1. "),
     * for the Android text's NumberedItemSpan and the web view's numbered lists alike.
     */
    public static int numberedItemMarginPx(int chars, float scaledDensity) {
        return 4 + Math.round(chars * 6 * scaledDensity);
    }

    /** The style in {@code context}'s theme. */
    public static MarkdownStyle of(Context context) {
        return new MarkdownStyle(context);
    }

    /**
     * THE page GitLab content is shown in, in any web view (descriptions, comments, the editor
     * preview, #266): its HTML with the shared stylesheet, tables wrapped so that only a table
     * wider than the screen scrolls sideways (#248).
     *
     * @param extraCss rules for this place only, e.g. the preview's padding; may be empty
     */
    public static String webViewPage(Context context, String html, String extraCss) {
        return webViewPage(context, html, extraCss, null);
    }

    /**
     * {@link #webViewPage(Context, String, String)}, its lazy pictures
     * (HtmlAddresses.withImageSources(String, boolean)) and video tiles loaded only as they
     * come near the view when {@code nearViewServer}, the server of the screen's account, is
     * given (HtmlAddresses.withNearViewLoading, #378): only for a web view that scrolls itself.
     */
    public static String webViewPage(Context context, String html, String extraCss,
            @androidx.annotation.Nullable String nearViewServer) {
        boolean lazy = nearViewServer != null;
        String body = HtmlAddresses.withScrollingTables(html);
        // Videos as the app's tile, opening in its player: the web view's own player
        // downloaded each one whole, on every showing (#378)
        body = HtmlAddresses.withVideoTiles(body, lazy);
        // Its lazy pictures and tiles loaded only as they come near the view (#378)
        if (lazy) body = HtmlAddresses.withNearViewLoading(body, nearViewServer);
        // Pictures from other servers are asked without the page's address, as the app asks
        // them for posted comments (#378)
        // The script says where its wide blocks are, so a fast swipe on one isn't taken by tabs
        // (#353), sizes its pictures as a posted comment's (IMAGE_SIZE_SCRIPT, #378), and takes
        // its "#x" links to their heading within the page (HeadingAnchors, #378)
        return "<html><head><meta name=\"referrer\" content=\"no-referrer\"><style>"
                + of(context).webViewCss() + extraCss
                + "</style></head><body>" + body
                // Pictures sized first, so the wide blocks are measured after them
                + "<script>" + IMAGE_SIZE_SCRIPT + HeadingAnchors.LINK_SCRIPT
                + SidewaysDrags.BLOCKS_SCRIPT
                + "</script></body></html>";
    }

    /**
     * THE size of a picture in a web view of GitLab's HTML (#378): its own, one of its pixels to
     * one of the screen's, as Android text shows it in a posted comment
     * (HttpImageGetter.fitToWidth), and only scaled down to the width ({@code max-width:100%;
     * height:auto} in {@link #webViewCss}). A web view lays out in CSS pixels, one per dp, so a
     * picture took devicePixelRatio times its size, e.g. a small project logo across the whole
     * width, blurry. Its width is set once it has loaded, from its own size; GitLab's width and
     * height attributes hold its place until then, as in a posted comment they're not used. A
     * picture given only a height (e.g. a badge, #297) keeps it, as before.
     */
    public static final String IMAGE_SIZE_SCRIPT = "(function(){"
            + "var r=window.devicePixelRatio||1;"
            // Not a placeholder waiting to come near the view (HtmlAddresses.loadedNearTheView)
            + "function fit(i){if(i.naturalWidth>0&&!i.hasAttribute('"
            + HtmlAddresses.NEAR_VIEW_SRC + "')"
            + "&&!(i.hasAttribute('height')&&!i.hasAttribute('width')))"
            + "i.style.width=(i.naturalWidth/r)+'px';}"
            + "var all=document.getElementsByTagName('img');"
            + "for(var k=0;k<all.length;k++){var i=all[k];"
            + "i.addEventListener('load',function(e){fit(e.target);});"
            + "if(i.complete)fit(i);}"
            + "})();";

    /**
     * The web view's stylesheet: the same look as the Android text, as CSS, for GitLab's HTML
     * and its class names (task lists, alerts, highlighted diffs). Only a table or code block
     * wider than the screen scrolls sideways, in its own box; the page itself never does.
     */
    public String webViewCss() {
        String textRgb = Color.red(text) + "," + Color.green(text) + "," + Color.blue(text);
        StringBuilder css = new StringBuilder(AppFonts.webFontFaceCss())
                .append("body{font-size:").append(dp(bodyTextPx)).append("px")
                // GitLab's text font, GitLab Sans, as on GitLab web (#379)
                .append(";font-family:").append(AppFonts.CSS_FAMILY)
                .append(";background:transparent;color:").append(css(text))
                .append(";margin:0;padding:0;overflow:hidden;overflow-wrap:break-word}")
                // Blocks one blank line apart, as Android text lays them out
                .append("p,ul,ol,blockquote,pre,.markdown-alert,details{margin:0 0 ")
                .append(BLOCK_GAP_EM).append("em 0}")
                .append("li>ul,li>ol{margin:").append(BLOCK_GAP_EM).append("em 0}")
                // A list item's paragraphs keep their gap, as in Android text (#254)
                .append("blockquote>:last-child,.markdown-alert>:last-child")
                .append("{margin-bottom:0}")
                // A collapsible section's title next to its ▶, as GitLab web, though GitLab
                // sends it as a paragraph (#342)
                .append("summary>p{display:inline;margin:0}")
                // Its title bold, as GitLab web; opened, a gap under it and its content
                // indented under the title's text (#342)
                .append("summary{font-weight:bold}")
                .append("details[open]>summary{margin-bottom:").append(BLOCK_GAP_EM)
                .append("em}")
                .append("details>:not(summary){margin-left:1em}")
                // Label references (~"label") as labels, as in Android text (#345): a pill;
                // a scoped one's value on the page inside a border of its colour
                .append(".gl-label{display:inline-flex;border-radius:1em;overflow:hidden;")
                .append("vertical-align:middle;font-size:0.85em;line-height:1.5}")
                .append(".gl-label a{text-decoration:none;display:inline-flex}")
                .append(".gl-label-text,.gl-label-text-scoped{padding:0 0.6em}")
                .append(".gl-label-text-light{color:#fff}.gl-label-text-dark{color:#1f1f1f}")
                .append(".gl-label-scoped{box-shadow:var(--label-inset-border)}")
                .append(".gl-label-text-scoped{color:").append(css(text)).append("}")
                .append("a,a:visited{color:").append(css(link))
                .append(";text-decoration:").append(UNDERLINE_LINKS ? "underline" : "none")
                .append("}")
                // @mentions (users, groups, @all) on GitLab's mention background, as GitLab
                // web and Android text show them (#355)
                .append("a.gfm-project_member,a.gfm-project_member:visited{padding:0 ")
                .append(MENTION_PADDING_DP).append("px;border-radius:").append(MENTION_RADIUS_DP)
                .append("px;color:").append(css(mentionText)).append(";background:")
                .append(css(mentionBackground)).append("}");
        for (int i = 0; i < HEADING_SIZES.length; i++) {
            css.append("h").append(i + 1).append("{font-size:").append(HEADING_SIZES[i])
                    .append("em;font-weight:bold}");
        }
        // No gap above the content's first block, e.g. a comment starting with a heading, as
        // GitLab web (.md *:first-child), and as Android text, which starts with no blank line
        // (#355). #content holds the editor preview's offline rendering.
        css.append("body>:first-child,#content>:first-child{margin-top:0}");
        css.append("small{font-size:").append(SMALL_TEXT_SIZE).append("em}")
                .append("big{font-size:").append(BIG_TEXT_SIZE).append("em}")
                .append("hr{border:0;height:").append(dp(ruleHeightPx)).append("px;background:")
                .append(css(RULE_COLOR)).append("}")
                // Quotes and alerts: a bar and a tint, as ReplySpan draws them
                .append("blockquote,.markdown-alert{padding:2px 0 2px ")
                .append(dp(quoteMarginPx - quoteBarPx)).append("px;border-left:")
                .append(dp(quoteBarPx)).append("px solid ").append(css(quoteBar))
                .append(";background:").append(css(quoteBackground)).append("}")
                .append(".markdown-alert-title{font-weight:bold;font-style:italic}")
                // Lists indented as BulletSpan and NumberedItemSpan indent them. Bullets are
                // drawn as BulletSpan draws them, a dot inside the indent: the browser's own
                // marker sits left of the indent and was cut off at the edge (#254)
                .append("ul{padding-left:").append(dp(2 * BULLET_RADIUS_PX + bulletMarginPx))
                .append("px;list-style:none}")
                .append("ul>li{position:relative}")
                .append("ul>li::before{content:'';position:absolute;left:-")
                .append(dp(2 * BULLET_RADIUS_PX + bulletMarginPx)).append("px;top:calc(")
                .append(BLOCK_GAP_EM / 2).append("em - ").append(dp(BULLET_RADIUS_PX))
                .append("px);width:").append(dp(2 * BULLET_RADIUS_PX)).append("px;height:")
                .append(dp(2 * BULLET_RADIUS_PX)).append("px;border-radius:50%")
                .append(";background:currentColor}")
                .append("ol{padding-left:").append(dp(numberedItemMarginPx(3, mScaledDensity)))
                .append("px}")
                // GitLab puts a loose task's text in a paragraph after its checkbox
                .append("li>input[type=checkbox]+p{display:inline}")
                .append("kbd,samp{font-family:monospace,monospace;font-size:1em}")
                // Code blocks and inline code as on GitLab web (#365)
                .append(codeCss(dark))
                // Diff lines in the colours diff threads use, across the whole line, out to
                // the code block's border
                .append("pre .gi,pre .gd{display:inline-block;min-width:100%;margin:0 -")
                .append(CODE_BLOCK_PADDING_DP).append("px;padding:0 ")
                .append(CODE_BLOCK_PADDING_DP).append("px}")
                .append("pre .gi{background:").append(css(diffAdd)).append("}")
                .append("pre .gd{background:").append(css(diffRemove)).append("}")
                .append(suggestionCss())
                .append(diffLinesCss())
                // Code in GitLab's syntax colours, as on GitLab web (#365)
                .append(SyntaxColors.gitLabCss(dark))
                .append(".table-scroll{overflow-x:auto;margin-bottom:12px}")
                // The text's size: without a doctype the page is in quirks mode, where a table
                // takes the browser's default size instead, larger than the text around it
                .append("table{border-collapse:collapse;width:100%;font-size:inherit}")
                .append("th,td{border:1px solid rgba(").append(textRgb)
                .append(",0.25);padding:6px 10px;text-align:left}")
                .append("th{background:rgba(").append(textRgb).append(",0.06);font-weight:bold}")
                .append("[align=center]{text-align:center}[align=right]{text-align:right}")
                .append("img,video{max-width:100%;height:auto}")
                .append("::-webkit-scrollbar{display:none}");
        return css.toString();
    }

    /**
     * {@link #webViewCss}, the look of GitLab content in a web view, for the part of another
     * page within {@code scope} only (CssScope), e.g. the diff viewer's comments, whose page
     * keeps its own look for the diff (#392).
     */
    public String webViewCssWithin(String scope) {
        return CssScope.within(webViewCss(), scope);
    }

    /**
     * Code blocks and inline code as GitLab web shows them (#365), in GitLab Mono, for any web
     * view: GitLab content in the shared page (webViewCss), Markdown files, READMEs and wikis.
     * A code block wider than the screen scrolls sideways in its box; inline code wraps.
     */
    public static String codeCss(boolean dark) {
        return codeFontFaceCss()
                + "code,tt,pre{font-family:" + CODE_FONT_FAMILY_CSS + "}"
                + "pre{color:" + css(dark ? CODE_BLOCK_TEXT_DARK : CODE_BLOCK_TEXT_LIGHT)
                + ";background:"
                + css(dark ? CODE_BLOCK_BACKGROUND_DARK : CODE_BLOCK_BACKGROUND_LIGHT)
                + ";border:" + CODE_BORDER_DP + "px solid "
                + css(dark ? CODE_BLOCK_BORDER_DARK : CODE_BLOCK_BORDER_LIGHT)
                + ";border-radius:" + CODE_RADIUS_DP + "px;padding:" + CODE_BLOCK_PADDING_DP
                + "px;line-height:" + CODE_BLOCK_LINE_HEIGHT
                + ";font-size:" + Math.round(CODE_BLOCK_SIZE * 100)
                + "%;white-space:pre;overflow-x:auto}"
                + "code,tt{color:" + css(dark ? INLINE_CODE_TEXT_DARK : INLINE_CODE_TEXT_LIGHT)
                + ";background:"
                + css(dark ? INLINE_CODE_BACKGROUND_DARK : INLINE_CODE_BACKGROUND_LIGHT)
                + ";padding:" + INLINE_CODE_PADDING_Y_DP + "px " + INLINE_CODE_PADDING_X_DP
                + "px;border-radius:" + CODE_RADIUS_DP + "px;font-size:"
                + Math.round(INLINE_CODE_SIZE * 100) + "%;white-space:pre-wrap"
                + ";-webkit-box-decoration-break:clone;box-decoration-break:clone}"
                // A code block's code has the block's look, and a link's code the link's colour
                + "pre code,pre tt{color:inherit;background:none;padding:0;border-radius:0"
                + ";font-size:inherit;white-space:inherit}"
                + "a>code,a>tt{color:inherit}";
    }

    /**
     * Code lines with +/- (DiffLines, #355): two number columns from the box's border, on the
     * darker tint of the line's colour over the line's whole height, and the line's colour
     * across the box's whole width, also when scrolled sideways; as Android text draws them
     * (HtmlUtils' DiffLineSpan).
     */
    private String diffLinesCss() {
        // No room around the lines, as GitLab web's diff tables: the first line at the box's
        // top, the last at its bottom (pre scrolls sideways, so its rounded corners cut them)
        return "pre.diff-lines{padding:0}"
                // The lines as wide as the widest, so each one's colour reaches the end when
                // the box is scrolled sideways, as in the code above a comment
                + "pre.diff-lines>code{display:inline-block;min-width:100%}"
                + "pre.diff-lines .diff-line{display:inline-block;min-width:100%"
                + ";box-sizing:border-box}"
                + "pre.diff-lines .diff-line-numbers{display:inline-block}"
                + "pre.diff-lines .diff-line-old{background:" + css(diffRemove) + "}"
                + "pre.diff-lines .diff-line-new{background:" + css(diffAdd) + "}"
                + "pre.diff-lines .diff-line-old .diff-line-numbers{background:"
                + css(diffRemoveNumber) + "}"
                + "pre.diff-lines .diff-line-new .diff-line-numbers{background:"
                + css(diffAddNumber) + "}"
                // The changed part of a changed line, and the commented lines (#355)
                + "pre.diff-lines .diff-line-old .idiff{background:" + css(diffRemoveInline) + "}"
                + "pre.diff-lines .diff-line-new .idiff{background:" + css(diffAddInline) + "}"
                + "pre.diff-lines .diff-line-hll,pre.diff-lines .diff-line-hll .diff-line-numbers"
                + "{background:" + css(diffHighlight) + "}"
                + "pre.diff-lines .diff-line-old.diff-line-hll{background:"
                + css(diffHighlightRemove) + "}"
                + "pre.diff-lines .diff-line-new.diff-line-hll{background:"
                + css(diffHighlightAdd) + "}"
                + "pre.diff-lines .diff-line-old.diff-line-hll .diff-line-numbers{background:"
                + css(diffHighlightRemoveNumber) + "}"
                + "pre.diff-lines .diff-line-new.diff-line-hll .diff-line-numbers{background:"
                + css(diffHighlightAddNumber) + "}"
                + "pre.diff-lines .diff-line-hll{box-shadow:inset 1px 0 " + css(diffHighlightBorder)
                + ",inset -1px 0 " + css(diffHighlightBorder) + "}"
                + "pre.diff-lines .diff-line-hll-start{box-shadow:inset 1px 0 "
                + css(diffHighlightBorder) + ",inset -1px 0 " + css(diffHighlightBorder)
                + ",inset 0 1px " + css(diffHighlightBorder) + "}"
                + "pre.diff-lines .diff-line-hll-end{box-shadow:inset 1px 0 "
                + css(diffHighlightBorder) + ",inset -1px 0 " + css(diffHighlightBorder)
                + ",inset 0 -1px " + css(diffHighlightBorder) + "}"
                + "pre.diff-lines .diff-line-hll-start.diff-line-hll-end{box-shadow:inset 1px 0 "
                + css(diffHighlightBorder) + ",inset -1px 0 " + css(diffHighlightBorder)
                + ",inset 0 1px " + css(diffHighlightBorder) + ",inset 0 -1px "
                + css(diffHighlightBorder) + "}";
    }

    /**
     * A code block's box (#365) for a view whose code, as Android text, scrolls sideways
     * inside it (DiffLines): GitLab's code background, thin border and rounded corners.
     */
    public android.graphics.drawable.GradientDrawable codeBlockBox() {
        android.graphics.drawable.GradientDrawable box =
                new android.graphics.drawable.GradientDrawable();
        box.setColor(codeBlockBackground);
        box.setStroke(Math.max(1, Math.round(CODE_BORDER_DP * mDensity)), codeBlockBorder);
        box.setCornerRadius(CODE_RADIUS_DP * mDensity);
        return box;
    }

    /**
     * A suggested change (SuggestedChanges), as GitLab web's "Suggested change" (#368): its
     * header and lines in one code box, the header above a thin line; its lines as all code
     * lines with +/- (DiffLines, #355).
     */
    private String suggestionCss() {
        String border = CODE_BORDER_DP + "px solid " + css(codeBlockBorder);
        return ".suggestion{margin:0 0 " + BLOCK_GAP_EM + "em 0;border:" + border
                + ";border-radius:" + CODE_RADIUS_DP + "px;background:"
                + css(codeBlockBackground) + ";overflow:hidden}"
                + ".suggestion-header{padding:8px " + CODE_BLOCK_PADDING_DP
                + "px;border-bottom:" + border + "}"
                // The header alone (a suggestion GitLab has no lines for): no line under it
                + ".suggestion-header:last-child{border-bottom:0}"
                + ".suggestion-applied{opacity:0.7}"
                + ".suggestion>pre{margin:0;border:0;border-radius:0}";
    }

    /**
     * Suggested changes (SuggestedChanges) on a page that isn't GitLab content's (webViewPage),
     * i.e. the diff viewer's comments (#368): the same look as there, its code box, font and
     * syntax colours included, for suggested changes only, so the page's own code (the diff)
     * keeps its look.
     */
    public String suggestionPageCss() {
        return codeFontFaceCss()
                + suggestionCss()
                + ".suggestion pre{display:block;min-width:0;font-family:" + CODE_FONT_FAMILY_CSS
                + ";color:" + css(codeBlockText) + ";padding:" + CODE_BLOCK_PADDING_DP
                + "px;line-height:" + CODE_BLOCK_LINE_HEIGHT
                + ";font-size:" + Math.round(CODE_BLOCK_SIZE * 100)
                + "%;white-space:pre;overflow-x:auto}"
                + ".suggestion pre code{font-family:inherit;color:inherit;background:none"
                + ";padding:0;font-size:inherit;white-space:inherit}"
                // After the box's padding above: the lines have none
                + diffLinesCss()
                + SyntaxColors.gitLabCss(dark, ".suggestion pre");
    }

    /** GitLab Mono, for the code font family (#365). */
    private static String codeFontFaceCss() {
        return "@font-face{font-family:'GitLab Mono';font-weight:100 900;src:url('"
                + CODE_FONT_FILE_URL + "') format('truetype'),url('" + CODE_FONT_WEB_URL
                + "') format('truetype')}";
    }

    /** The code font (GitLab Mono) for Android text, or monospace if it can't be read. */
    public static synchronized Typeface codeTypeface(Context context) {
        if (sCodeTypeface == null) {
            try {
                sCodeTypeface = Typeface.createFromAsset(
                        context.getApplicationContext().getAssets(), CODE_FONT_ASSET);
            } catch (RuntimeException e) {
                sCodeTypeface = Typeface.MONOSPACE;
            }
        }
        return sCodeTypeface;
    }

    /**
     * GitLab's fonts for a web view, when {@code url} asks for one: the code font for a page
     * that isn't loaded from the app's assets (codeCss), and the text font, GitLab Sans, for
     * any page (AppFonts.webFontFaceCss, #379); otherwise null, for the web view to load it as
     * before.
     */
    @Nullable
    public static WebResourceResponse fontResponse(Context context, Uri url) {
        WebResourceResponse textFont = AppFonts.webFontResponse(context, url);
        if (textFont != null) {
            return textFont;
        }
        if (!CODE_FONT_WEB_URL.equals(url.toString())) {
            return null;
        }
        try {
            // The page is of another origin, which may only use a font that allows it
            return new WebResourceResponse("font/ttf", null, 200, "OK",
                    Collections.singletonMap("Access-Control-Allow-Origin", "*"),
                    context.getAssets().open(CODE_FONT_ASSET));
        } catch (IOException e) {
            return null;
        }
    }

    /** The diff view's added and removed line backgrounds (diff-*.css classes) (#274). */
    public String diffViewCss() {
        return ".add{background-color:" + css(diffAdd) + "}"
                + ".remove{background-color:" + css(diffRemove) + "}";
    }

    /** px → CSS px, which are dp in a web view. */
    private String dp(float px) {
        return String.format(Locale.ROOT, "%.1f", px / mDensity);
    }

    private static String css(@ColorInt int color) {
        return String.format(Locale.ROOT, "rgba(%d,%d,%d,%.3f)", Color.red(color),
                Color.green(color), Color.blue(color), Color.alpha(color) / 255f);
    }
}
