/*
 * Copyright 2012 GitHub Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.gl4a.utils;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Paint.Style;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.Html.ImageGetter;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.AlignmentSpan;
import android.text.style.BackgroundColorSpan;
import android.text.style.BulletSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineBackgroundSpan;
import android.text.style.LineHeightSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.ParagraphStyle;
import android.text.style.RelativeSizeSpan;
import android.text.style.ReplacementSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.SubscriptSpan;
import android.text.style.SuperscriptSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;

import com.gl4a.R;
import com.gl4a.widget.LinkSpan;

import org.ccil.cowan.tagsoup.HTMLSchema;
import org.ccil.cowan.tagsoup.Parser;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;

import java.io.IOException;
import java.io.StringReader;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import static android.graphics.Paint.Style.FILL;

public class HtmlUtils {
    public static void writeScriptInclude(StringBuilder builder, String scriptName) {
        builder.append("<script src='file:///android_asset/");
        builder.append(scriptName);
        builder.append(".js' type='text/javascript'></script>");
    }

    public static void writeCssInclude(StringBuilder builder, String cssType, String cssTheme) {
        builder.append("<link href='file:///android_asset/");
        builder.append(cssType);
        builder.append("-");
        builder.append(cssTheme);
        builder.append(".css' rel='stylesheet' type='text/css'/>");
        // GitLab's text font, GitLab Sans, which the stylesheets name (#379)
        builder.append("<style>").append(AppFonts.webFontFaceCss()).append("</style>");
    }

    /**
     * Blockquote: a bar plus a light tint, distinct from the timeline's thread and system-note
     * styling (#179).
     */
    private static class ReplySpan implements LeadingMarginSpan, LineBackgroundSpan {
        private final int mColor;
        private final int mMargin;
        private final int mSize;
        private final int mBackground;

        public ReplySpan(int margin, int size, int color, int background) {
            mColor = color;
            mMargin = margin;
            mSize = size;
            mBackground = background;
        }

        @Override
        public int getLeadingMargin(boolean first) {
            return mMargin;
        }

        public void drawLeadingMargin(Canvas c, Paint p, int x, int dir,
                int top, int baseline, int bottom, CharSequence text,
                int start, int end, boolean first, Layout layout) {
            final Style style = p.getStyle();
            final int color = p.getColor();

            p.setStyle(FILL);
            p.setColor(mColor);

            c.drawRect(x, top, x + dir * mSize, bottom, p);

            p.setStyle(style);
            p.setColor(color);
        }

        @Override
        public void drawBackground(Canvas c, Paint p, int left, int right, int top,
                int baseline, int bottom, CharSequence text, int start, int end, int lineNumber) {
            final int color = p.getColor();
            p.setColor(mBackground);
            c.drawRect(left, top, right, bottom, p);
            p.setColor(color);
        }
    }

    /**
     * An @mention (a user, a group or @all) as GitLab web shows it (#355): the name in the
     * mention colour on a rounded background, at the text's size, with a little room each side.
     * The link over it still opens the user or group.
     */
    private static class MentionSpan extends ReplacementSpan {
        private final int mTextColor;
        private final int mBackground;
        private final float mPadding;
        private final float mRadius;
        private final RectF mRect = new RectF();

        MentionSpan(int textColor, int background, float density) {
            mTextColor = textColor;
            mBackground = background;
            mPadding = MarkdownStyle.MENTION_PADDING_DP * density;
            mRadius = MarkdownStyle.MENTION_RADIUS_DP * density;
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end,
                Paint.FontMetricsInt fm) {
            // The line's height stays the text's
            if (fm != null) {
                paint.getFontMetricsInt(fm);
            }
            return Math.round(paint.measureText(text, start, end) + 2 * mPadding);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end,
                float x, int top, int y, int bottom, @NonNull Paint paint) {
            final int color = paint.getColor();
            final Style style = paint.getStyle();
            // Behind the text from its ascent to its descent, as a web page's inline background
            Paint.FontMetrics m = paint.getFontMetrics();
            mRect.set(x, y + m.ascent, x + paint.measureText(text, start, end) + 2 * mPadding,
                    y + m.descent);
            paint.setStyle(FILL);
            paint.setColor(mBackground);
            canvas.drawRoundRect(mRect, mRadius, mRadius, paint);
            paint.setColor(mTextColor);
            canvas.drawText(text, start, end, x + mPadding, y, paint);
            paint.setColor(color);
            paint.setStyle(style);
        }
    }

    /** A task list item's checkbox. */
    private static class CheckboxSpan extends ImageSpan {
        CheckboxSpan(Drawable d) {
            super(d, ImageSpan.ALIGN_BOTTOM);
        }
    }

    private static class CodeBlockSpan implements LineBackgroundSpan {
        private final int mColor;

        public CodeBlockSpan(int color) {
            mColor = color;
        }

        @Override
        public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline,
                int bottom, CharSequence text, int start, int end, int lnum) {
            final int paintColor = p.getColor();
            p.setColor(mColor);
            c.drawRect(left, top, right, bottom, p);
            p.setColor(paintColor);
        }
    }

    /**
     * {@code paint} in the code font (GitLab Mono), keeping the text's bold and italic, as
     * TypefaceSpan does for a font family (#365).
     */
    private static void applyCodeTypeface(Paint paint, Typeface codeTypeface) {
        Typeface old = paint.getTypeface();
        int oldStyle = old != null ? old.getStyle() : Typeface.NORMAL;
        Typeface typeface = Typeface.create(codeTypeface, oldStyle);
        int fake = oldStyle & ~typeface.getStyle();
        if ((fake & Typeface.BOLD) != 0) {
            paint.setFakeBoldText(true);
        }
        if ((fake & Typeface.ITALIC) != 0) {
            paint.setTextSkewX(-0.25f);
        }
        paint.setTypeface(typeface);
    }

    /** Text in the code font (GitLab Mono), as on GitLab web (#365). */
    private static class CodeTypefaceSpan extends MetricAffectingSpan {
        private final Typeface mTypeface;

        CodeTypefaceSpan(Typeface typeface) {
            mTypeface = typeface;
        }

        @Override
        public void updateDrawState(TextPaint tp) {
            applyCodeTypeface(tp, mTypeface);
        }

        @Override
        public void updateMeasureState(@NonNull TextPaint tp) {
            applyCodeTypeface(tp, mTypeface);
        }
    }

    /**
     * A code block as GitLab web shows it (#365): on GitLab's code background inside a thin
     * border with rounded corners, its text away from the border on the left and above the
     * first and below the last line, and its lines GitLab's line height apart. Long lines wrap,
     * as a TextView can't scroll a part of its text sideways. The box is drawn for each line,
     * its top corners on the first line and its bottom ones on the last, as a line background
     * so that selected text still shows selected.
     * <p>
     * Code lines with +/- (DiffLines, #355) have no room around them, as GitLab web's diff
     * tables: their colours and numbers start at the border, their first line at the box's top
     * and their last at its bottom. Where the view around them is the box (DiffLines.show), the
     * box isn't drawn here, only their line height.
     */
    private static class GitLabCodeBlockSpan
            implements LeadingMarginSpan, LineBackgroundSpan, LineHeightSpan.WithDensity {
        private final int mBackground;
        private final int mBorder;
        private final int mPadding;
        private final int mSidePadding;
        private final boolean mDrawBox;
        private final float mBorderWidth;
        private final float mRadius;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRect = new RectF();

        /**
         * @param padded whether the text has room around it; code lines with +/- (#355) have
         *               none, only the border's where the box is drawn here
         */
        GitLabCodeBlockSpan(int background, int border, float density, boolean padded,
                boolean drawBox) {
            mBackground = background;
            mBorder = border;
            mDrawBox = drawBox;
            mBorderWidth = Math.max(1f, MarkdownStyle.CODE_BORDER_DP * density);
            mRadius = MarkdownStyle.CODE_RADIUS_DP * density;
            mPadding = padded ? Math.round(MarkdownStyle.CODE_BLOCK_PADDING_DP * density)
                    : drawBox ? (int) Math.ceil(mBorderWidth) : 0;
            mSidePadding = padded ? mPadding : 0;
        }

        @Override
        public int getLeadingMargin(boolean first) {
            return mSidePadding;
        }

        /** The box's left edge on a line: right of the margins Layout puts before this one's. */
        float boxLeft(Spanned spanned, int start, int end, int left) {
            // E.g. a quote's or a list's
            boolean paragraphStart = start == 0 || spanned.charAt(start - 1) == '\n';
            float boxLeft = left;
            for (LeadingMarginSpan margin
                    : spanned.getSpans(start, end, LeadingMarginSpan.class)) {
                if (margin == this) {
                    break;
                }
                boxLeft += margin.getLeadingMargin(paragraphStart);
            }
            return boxLeft;
        }

        /** The border's width inside the box's edges; none where the box isn't drawn here. */
        float inset() {
            return mDrawBox ? mBorderWidth : 0;
        }

        /** The room above the first line and below the last. */
        int padding() {
            return mPadding;
        }

        /** The radius of the box's corners inside its border; 0 where the box isn't drawn here. */
        float innerRadius() {
            return mDrawBox ? Math.max(0f, mRadius - mBorderWidth) : 0f;
        }

        @Override
        public void drawLeadingMargin(Canvas c, Paint p, int x, int dir, int top, int baseline,
                int bottom, CharSequence text, int start, int end, boolean first,
                Layout layout) {
            // The box is drawn as the line's background
        }

        @Override
        public void drawBackground(Canvas c, Paint p, int left, int right, int top,
                int baseline, int bottom, CharSequence text, int start, int end, int lineNumber) {
            if (!mDrawBox || !(text instanceof Spanned)) {
                return;
            }
            Spanned spanned = (Spanned) text;
            boolean firstLine = start <= spanned.getSpanStart(this);
            boolean lastLine = end >= spanned.getSpanEnd(this);
            float boxLeft = boxLeft(spanned, start, end, left);
            // The block's box, reaching past this line where the block goes on, cut to the line
            float beyond = 2 * mRadius + mBorderWidth;
            c.save();
            c.clipRect(boxLeft, top, right, bottom);
            mRect.set(boxLeft, firstLine ? top : top - beyond, right,
                    lastLine ? bottom : bottom + beyond);
            mPaint.setStyle(Style.FILL);
            mPaint.setColor(mBackground);
            c.drawRoundRect(mRect, mRadius, mRadius, mPaint);
            float half = mBorderWidth / 2;
            mRect.inset(half, half);
            mPaint.setStyle(Style.STROKE);
            mPaint.setStrokeWidth(mBorderWidth);
            mPaint.setColor(mBorder);
            c.drawRoundRect(mRect, mRadius - half, mRadius - half, mPaint);
            c.restore();
        }

        @Override
        public void chooseHeight(CharSequence text, int start, int end, int spanstartv,
                int lineHeight, Paint.FontMetricsInt fm) {
            chooseHeight(text, start, end, spanstartv, lineHeight, fm, null);
        }

        @Override
        public void chooseHeight(CharSequence text, int start, int end, int spanstartv,
                int lineHeight, Paint.FontMetricsInt fm, TextPaint paint) {
            if (paint != null) {
                // GitLab's line height, the extra room shared above and below the text
                int extra = Math.round(MarkdownStyle.CODE_BLOCK_LINE_HEIGHT * paint.getTextSize())
                        - (fm.descent - fm.ascent);
                if (extra > 0) {
                    fm.ascent -= extra / 2;
                    fm.descent += extra - extra / 2;
                }
            }
            if (text instanceof Spanned) {
                Spanned spanned = (Spanned) text;
                if (start <= spanned.getSpanStart(this)) {
                    fm.ascent -= mPadding;
                }
                if (end >= spanned.getSpanEnd(this)) {
                    fm.descent += mPadding;
                }
            }
            fm.top = Math.min(fm.top, fm.ascent);
            fm.bottom = Math.max(fm.bottom, fm.descent);
        }
    }

    /**
     * A removed or added line of code lines with +/- (DiffLines, #355), as the web view shows
     * it (MarkdownStyle): its colour across the code box's whole width and the line's height,
     * inside its border and rounded corners; its line numbers, at the line's
     * start, on the darker tint of that colour from the border. A line that wraps (comments
     * shown as text) has its colour on every row, its numbers' tint on the first. A commented
     * line above a thread (any kind) also has the sides of GitLab's highlight box, and its top
     * or bottom on the first or last commented line (#355).
     */
    private static class DiffLineSpan implements LineBackgroundSpan {
        private final int mColor;
        private final int mNumberColor;
        private final int mNumberChars;
        private final Typeface mTypeface;
        private final TextPaint mMeasurePaint = new TextPaint();
        /** The highlight box's colour, 0 for none; its width; whether it starts or ends here. */
        private int mBorderColor;
        private float mBorderWidth;
        private boolean mBorderTop;
        private boolean mBorderBottom;
        private final Path mClip = new Path();
        private final RectF mClipRect = new RectF();

        DiffLineSpan(int color, int numberColor, int numberChars, Typeface typeface) {
            mColor = color;
            mNumberColor = numberColor;
            mNumberChars = numberChars;
            mTypeface = typeface;
        }

        /** In GitLab's highlight box of the commented lines (#355). */
        DiffLineSpan withBorder(int color, float width, boolean top, boolean bottom) {
            mBorderColor = color;
            mBorderWidth = width;
            mBorderTop = top;
            mBorderBottom = bottom;
            return this;
        }

        @Override
        public void drawBackground(Canvas c, Paint p, int left, int right, int top,
                int baseline, int bottom, CharSequence text, int start, int end, int lineNumber) {
            if (!(text instanceof Spanned)) {
                return;
            }
            Spanned spanned = (Spanned) text;
            float textLeft = left;
            float from = left;
            float to = right;
            boolean clipped = false;
            GitLabCodeBlockSpan[] boxes = spanned.getSpans(start, end, GitLabCodeBlockSpan.class);
            if (boxes.length > 0) {
                GitLabCodeBlockSpan box = boxes[0];
                textLeft = box.boxLeft(spanned, start, end, left);
                from = textLeft + box.inset();
                to = right - box.inset();
                boolean boxTop = start <= spanned.getSpanStart(box);
                boolean boxBottom = end >= spanned.getSpanEnd(box);
                if (boxTop) {
                    top += box.padding();
                }
                if (boxBottom) {
                    bottom -= box.padding();
                }
                float radius = box.innerRadius();
                if (radius > 0 && (boxTop || boxBottom)) {
                    // The first and the last line at the box's edge: inside its rounded corners
                    mClipRect.set(from, boxTop ? top : top - 2 * radius, to,
                            boxBottom ? bottom : bottom + 2 * radius);
                    mClip.reset();
                    mClip.addRoundRect(mClipRect, radius, radius, Path.Direction.CW);
                    c.save();
                    c.clipPath(mClip);
                    clipped = true;
                }
            }
            int color = p.getColor();
            p.setColor(mColor);
            c.drawRect(from, top, to, bottom, p);
            if (mNumberChars > 0 && start == spanned.getSpanStart(this)) {
                // The numbers as drawn: in the code font
                mMeasurePaint.set(p);
                applyCodeTypeface(mMeasurePaint, mTypeface);
                // At the lines' size, a little under the text's (#355)
                mMeasurePaint.setTextSize(p.getTextSize() * MarkdownStyle.DIFF_LINES_SIZE);
                float width = mMeasurePaint.measureText(text, start,
                        Math.min(end, start + mNumberChars));
                p.setColor(mNumberColor);
                c.drawRect(from, top, Math.max(from, textLeft + width), bottom, p);
            }
            if (mBorderColor != 0) {
                p.setColor(mBorderColor);
                c.drawRect(from, top, from + mBorderWidth, bottom, p);
                c.drawRect(to - mBorderWidth, top, to, bottom, p);
                if (mBorderTop && start <= spanned.getSpanStart(this)) {
                    c.drawRect(from, top, to, top + mBorderWidth, p);
                }
                if (mBorderBottom && end >= spanned.getSpanEnd(this)) {
                    c.drawRect(from, bottom - mBorderWidth, to, bottom, p);
                }
            }
            p.setColor(color);
            if (clipped) {
                c.restore();
            }
        }
    }

    /**
     * Short inline code as GitLab web shows it (#365): in the code font at GitLab's smaller
     * size, on GitLab's inline code background with rounded corners and a little room around
     * it; a link's code in the link's colour. It's drawn whole, so it's only for code short
     * enough never to need wrapping; the line's height stays the text's, as MentionSpan's.
     */
    private static class InlineCodeSpan extends ReplacementSpan {
        private final Typeface mTypeface;
        private final int mTextColor;
        private final int mBackground;
        private final boolean mInLink;
        private final float mPaddingX;
        private final float mPaddingY;
        private final float mRadius;
        private final TextPaint mCodePaint = new TextPaint();
        private final RectF mRect = new RectF();

        InlineCodeSpan(Typeface typeface, int textColor, int background, boolean inLink,
                float density) {
            mTypeface = typeface;
            mTextColor = textColor;
            mBackground = background;
            mInLink = inLink;
            mPaddingX = MarkdownStyle.INLINE_CODE_PADDING_X_DP * density;
            mPaddingY = MarkdownStyle.INLINE_CODE_PADDING_Y_DP * density;
            mRadius = MarkdownStyle.CODE_RADIUS_DP * density;
        }

        /** {@code paint} as the code is drawn: in the code font, at the code's size. */
        private TextPaint codePaint(Paint paint) {
            mCodePaint.set(paint);
            applyCodeTypeface(mCodePaint, mTypeface);
            mCodePaint.setTextSize(paint.getTextSize() * MarkdownStyle.INLINE_CODE_SIZE);
            return mCodePaint;
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end,
                Paint.FontMetricsInt fm) {
            // The line's height stays the text's
            if (fm != null) {
                paint.getFontMetricsInt(fm);
            }
            return Math.round(codePaint(paint).measureText(text, start, end) + 2 * mPaddingX);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end,
                float x, int top, int y, int bottom, @NonNull Paint paint) {
            TextPaint code = codePaint(paint);
            // Behind the code from its ascent to its descent and a little beyond, as a web
            // page's inline background with padding
            Paint.FontMetrics m = code.getFontMetrics();
            mRect.set(x, y + m.ascent - mPaddingY,
                    x + code.measureText(text, start, end) + 2 * mPaddingX,
                    y + m.descent + mPaddingY);
            code.setStyle(FILL);
            code.setColor(mBackground);
            canvas.drawRoundRect(mRect, mRadius, mRadius, code);
            code.setColor(mInLink && paint instanceof TextPaint
                    ? ((TextPaint) paint).linkColor : mTextColor);
            canvas.drawText(text, start, end, x + mPaddingX, y, code);
        }
    }

    private static class NumberedItemSpan implements LeadingMarginSpan {
        private final int mNumber;
        private final float mTextScaling;

        public NumberedItemSpan(int number, float textScaling) {
            mNumber = number;
            mTextScaling = textScaling;
        }

        private String getItemText() {
            return mNumber + ". ";
        }

        @Override
        public int getLeadingMargin(boolean first) {
            // Since we don't have access to the Paint object to measure text width here, we have to
            // compute the width in a more approximate way by taking into account the current text scaling
            return MarkdownStyle.numberedItemMarginPx(getItemText().length(), mTextScaling);
        }

        @Override
        public void drawLeadingMargin(Canvas c, Paint p, int x, int dir, int top, int baseline, int bottom,
                CharSequence text, int start, int end, boolean first, Layout l) {
            if (((Spanned) text).getSpanStart(this) == start) {
                Paint.Style previousStyle = p.getStyle();

                p.setStyle(Paint.Style.FILL);
                c.drawText(getItemText(), x + dir, bottom - p.descent(), p);

                p.setStyle(previousStyle);
            }
        }
    }

    private static class HorizontalLineSpan implements LineBackgroundSpan {
        private final int mColor;
        private final float mHeight;

        public HorizontalLineSpan(float height, int color) {
            mColor = color;
            mHeight = height;
        }

        @Override
        public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline,
                                   int bottom, CharSequence text, int start, int end, int lnum) {
            final int paintColor = p.getColor();
            final float centerY = (top + bottom) / 2;
            p.setColor(mColor);
            c.drawRect(left, centerY - mHeight / 2, right, centerY + mHeight / 2, p);
            p.setColor(paintColor);
        }
    }

    /** GitLab's HTML with each picture at its own address (HtmlAddresses, #378). */
    public static String withImageSources(String html) {
        return HtmlAddresses.withImageSources(html);
    }

    /**
     * Convert GitLab Flavored Markdown to HTML suitable for Android's Html.fromHtml().
     * Supports headings, bold, italic, strikethrough, inline code, fenced code blocks,
     * unordered/ordered lists, task lists, blockquotes, images, links, and horizontal rules.
     * Code blocks are extracted first so markdown syntax inside them is not processed.
     */
    public static String markdownToHtml(String markdown) {
        if (markdown == null) return "";

        java.util.ArrayList<String> codeBlocks = new java.util.ArrayList<>();
        java.util.ArrayList<String> inlineCodes = new java.util.ArrayList<>();

        // Step 1: extract fenced code blocks (protect their content)
        Matcher m = Pattern
                .compile("(?s)```[^\n]*\n(.*?)```").matcher(markdown);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String code = m.group(1)
                    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            codeBlocks.add("<pre><code>" + code + "</code></pre>");
            m.appendReplacement(sb,
                    Matcher.quoteReplacement(
                            "CB" + (codeBlocks.size() - 1) + ""));
        }
        m.appendTail(sb);
        String s = sb.toString();

        // Step 2: extract inline code spans
        m = Pattern.compile("`([^`\n]+)`").matcher(s);
        sb = new StringBuffer();
        while (m.find()) {
            String code = m.group(1)
                    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            inlineCodes.add("<code>" + code + "</code>");
            m.appendReplacement(sb,
                    Matcher.quoteReplacement(
                            "IC" + (inlineCodes.size() - 1) + ""));
        }
        m.appendTail(sb);
        s = sb.toString();

        // Step 2b: the HTML GitLab's Markdown allows that this rendering can't show, so it
        // isn't shown as text (#366): comments (e.g. <!--IssueSummary start-->) are left out,
        // and a collapsible section shows its summary in bold, then its content, open
        s = s.replaceAll("(?s)<!--.*?-->", "");
        s = s.replaceAll("(?is)<summary\\b[^>]*>\\s*(.*?)\\s*</summary>",
                "\n\n\u0002SB\u0003$1\u0002SE\u0003\n\n");
        s = s.replaceAll("(?i)</?details\\b[^>]*>", "\n\n");

        // Step 3: HTML-escape everything else
        s = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");

        // Step 4: apply markdown transforms (order matters)

        // Headings
        s = s.replaceAll("(?m)^######[ \t]+(.*?)$", "<h6>$1</h6>");
        s = s.replaceAll("(?m)^#####[ \t]+(.*?)$",  "<h5>$1</h5>");
        s = s.replaceAll("(?m)^####[ \t]+(.*?)$",   "<h4>$1</h4>");
        s = s.replaceAll("(?m)^###[ \t]+(.*?)$",    "<h3>$1</h3>");
        s = s.replaceAll("(?m)^##[ \t]+(.*?)$",     "<h2>$1</h2>");
        s = s.replaceAll("(?m)^#[ \t]+(.*?)$",      "<h1>$1</h1>");

        // Blockquotes (&gt; because we already HTML-escaped)
        s = s.replaceAll("(?m)^&gt;[ \t]?(.*?)$", "<blockquote>$1</blockquote>");

        // Horizontal rules
        s = s.replaceAll("(?m)^(-{3,}|\\*{3,}|_{3,})[ \t]*$", "<hr/>");

        // Task list items (before unordered list)
        s = s.replaceAll("(?m)^[ \t]*[-*][ \t]+\\[ \\][ \t]+(.*?)$",
                "<li>☐ $1</li>");
        s = s.replaceAll("(?m)^[ \t]*[-*][ \t]+\\[x\\][ \t]+(.*?)$",
                "<li>☑ $1</li>");

        // Ordered list items: 1. item
        s = s.replaceAll("(?m)^[ \t]*\\d+\\.[ \t]+(.*?)$", "<li>$1</li>");

        // Unordered list items
        s = s.replaceAll("(?m)^[ \t]*[-*][ \t]+(.*?)$", "<li>$1</li>");

        // Wrap consecutive <li> lines in <ul>
        s = s.replaceAll("(?m)((?:^<li>.*?</li>$\\n?)+)", "<ul>$1</ul>\n");

        // Bold: **text** or __text__
        s = s.replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>");
        s = s.replaceAll("__(.+?)__",          "<b>$1</b>");

        // Strikethrough: ~~text~~
        s = s.replaceAll("~~(.+?)~~", "<strike>$1</strike>");

        // Italic: *text* or _text_ (not preceded by same char)
        s = s.replaceAll("(?<![*])\\*(?![*])(.+?)(?<![*])\\*(?![*])", "<i>$1</i>");
        s = s.replaceAll("(?<!_)_(?!_)(.+?)(?<!_)_(?!_)", "<i>$1</i>");

        // Images: ![alt](url) — before links
        s = s.replaceAll("!\\[([^]]*)]\\(([^)]+)\\)", "<img src=\"$2\" alt=\"$1\"/>");

        // Links: [text](url)
        s = s.replaceAll("\\[([^]]+)]\\(([^)]+)\\)", "<a href=\"$2\">$1</a>");

        // Paragraphs: blank lines → paragraph break, single newlines → br
        s = s.replaceAll("(\n[ \t]*){2,}", "<p>");
        s = s.replace("\n", "<br/>");

        // Step 5: restore sections' summaries (step 2b), code blocks and inline codes
        s = s.replace("\u0002SB\u0003", "<b>").replace("\u0002SE\u0003", "</b>");
        for (int i = 0; i < codeBlocks.size(); i++) {
            s = s.replace("CB" + i + "", codeBlocks.get(i));
        }
        for (int i = 0; i < inlineCodes.size(); i++) {
            s = s.replace("IC" + i + "", inlineCodes.get(i));
        }

        return s;
    }

    /**
     * Rewrite relative URLs in HTML fetched e.g. from markdown files.
     */
    public static String rewriteRelativeUrls(final String html, final String repoUser,
            final String repoName, final String ref, final String folderPath) {
        final String instanceUrl = com.gl4a.Gl4Application.get().getInstanceUrl();
        final String baseUrl = instanceUrl + "/" + repoUser + "/" + repoName + "/-/blob/" + ref + "/" + folderPath;
        String rewrittenHtml = rewriteUrlsInAttribute("href", html, baseUrl);

        final String baseUrlForImages = instanceUrl + "/" + repoUser + "/" + repoName + "/-/raw/" + ref + "/" + folderPath;
        return rewriteUrlsInAttribute("src", rewrittenHtml, baseUrlForImages);
    }

    private static String rewriteUrlsInAttribute(String attribute, String html, String baseUrl) {
        final Matcher matcher = Pattern.compile("(" + attribute + ")=\"(\\S+)\"").matcher(html);
        StringBuffer sb = null; // lazy initialized only if there's any match
        while (matcher.find()) {
            String url = matcher.group(2);
            boolean isAbsoluteUrl = url.contains(":");
            boolean isAnchorUrl = url.startsWith("#");
            if (!isAbsoluteUrl && !isAnchorUrl) {
                if (url.startsWith("/")) {
                    url = baseUrl + url;
                } else {
                    url = baseUrl + "/" + url;
                }
            }
            if (sb == null) {
                sb = new StringBuffer(html.length());
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(1) + "=\"" + url + "\""));
        }
        if (sb == null) {
            // No match was found
            return html;
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /**
     * Encode HTML
     *
     * @param html
     * @param imageGetter
     * @return html
     */
    public static CharSequence encode(final Context context, final String html,
                                      final ImageGetter imageGetter) {
        if (TextUtils.isEmpty(html))
            return "";

        return Html.fromHtml(context, html, imageGetter);
    }

    /* a copy of the framework's HTML class, stripped down and extended for our use cases */
    private static class Html {
        private Html() { }

        /**
         * Lazy initialization holder for HTML parser.
         */
        private static class HtmlParser {
            private static final HTMLSchema schema = new HTMLSchema();
        }

        public static Spanned fromHtml(Context context,
                String source, android.text.Html.ImageGetter imageGetter) {
            Parser parser = new Parser();
            try {
                parser.setProperty(Parser.schemaProperty, HtmlParser.schema);
            } catch (org.xml.sax.SAXNotRecognizedException | org.xml.sax.SAXNotSupportedException e) {
                // Should not happen.
                throw new RuntimeException(e);
            }

            HtmlToSpannedConverter converter =
                    new HtmlToSpannedConverter(context, source, imageGetter, parser);
            return converter.convert();
        }
    }

    private static class HtmlToSpannedConverter implements ContentHandler {
        // Sizes, colours and margins: the one shared look of GitLab content (#251)
        private static final float[] HEADING_SIZES = MarkdownStyle.HEADING_SIZES;
        private static final float SMALL_TEXT_SIZE = MarkdownStyle.SMALL_TEXT_SIZE;
        /**
         * Inline code up to this part of the screen's width, without spaces, is drawn as
         * GitLab's rounded inline code; longer code is on the same background but can wrap.
         */
        private static final float INLINE_CODE_PILL_MAX_WIDTH = 0.6f;


        private final float mDividerHeight;
        private final float mDisplayTextScaling;
        private final int mBulletMargin;
        private final int mReplyMargin;
        private final int mReplyMarkerSize;
        private final int mReplyMarkerColor;
        private final int mReplyBackground;
        private final int mCodeBlockBackgroundColor;
        private final int mGitLabCodeBlockBackground;
        private final int mGitLabCodeBlockBorder;
        private final int mGitLabCodeBlockText;
        private final int mInlineCodeBackground;
        private final int mInlineCodeText;
        private final Typeface mCodeTypeface;
        private final float mDensity;
        /** Measures inline code as InlineCodeSpan draws it in the text's usual size. */
        private final Paint mInlineCodePaint;
        private final float mInlineCodePillMaxWidth;
        private final int mDiffAddColor;
        private final int mDiffRemoveColor;
        private final int mDiffAddNumberColor;
        private final int mDiffRemoveNumberColor;
        /** The diff colours of the code above a thread: its changed parts and highlight (#355). */
        private final MarkdownStyle mStyle;
        private final int mMentionTextColor;
        private final int mMentionBackground;
        private final boolean mDarkTheme;

        private final Context mContext;
        private final String mSource;
        private final XMLReader mReader;
        private final SpannableStringBuilder mSpannableStringBuilder;
        private final ImageGetter mImageGetter;

        private static Pattern sTextAlignPattern;
        private static Pattern sForegroundColorPattern;
        private static Pattern sBackgroundColorPattern;
        private static Pattern sTextDecorationPattern;

        private static Pattern getTextAlignPattern() {
            if (sTextAlignPattern == null) {
                sTextAlignPattern = Pattern.compile("(?:\\s+|\\A)text-align\\s*:\\s*(\\S*)\\b");
            }
            return sTextAlignPattern;
        }

        private static Pattern getForegroundColorPattern() {
            if (sForegroundColorPattern == null) {
                sForegroundColorPattern = Pattern.compile(
                        "(?:\\s+|\\A)color\\s*:\\s*(\\S*)\\b");
            }
            return sForegroundColorPattern;
        }

        private static Pattern getBackgroundColorPattern() {
            if (sBackgroundColorPattern == null) {
                sBackgroundColorPattern = Pattern.compile(
                        "(?:\\s+|\\A)background(?:-color)?\\s*:\\s*(\\S*)\\b");
            }
            return sBackgroundColorPattern;
        }

        private static Pattern getTextDecorationPattern() {
            if (sTextDecorationPattern == null) {
                sTextDecorationPattern = Pattern.compile(
                        "(?:\\s+|\\A)text-decoration\\s*:\\s*(\\S*)\\b");
            }
            return sTextDecorationPattern;
        }

        public HtmlToSpannedConverter(Context context, String source,
                ImageGetter imageGetter, Parser parser) {
            final Resources res = context.getResources();
            final MarkdownStyle style = MarkdownStyle.of(context);
            mDividerHeight = style.ruleHeightPx;
            mDisplayTextScaling = res.getDisplayMetrics().scaledDensity;
            mBulletMargin = style.bulletMarginPx;
            mReplyMargin = style.quoteMarginPx;
            mReplyMarkerSize = style.quoteBarPx;
            mReplyMarkerColor = style.quoteBar;
            mReplyBackground = style.quoteBackground;
            mCodeBlockBackgroundColor = style.codeBackground;
            mGitLabCodeBlockBackground = style.codeBlockBackground;
            mGitLabCodeBlockBorder = style.codeBlockBorder;
            mGitLabCodeBlockText = style.codeBlockText;
            mInlineCodeBackground = style.inlineCodeBackground;
            mInlineCodeText = style.inlineCodeText;
            mCodeTypeface = MarkdownStyle.codeTypeface(context);
            mDensity = res.getDisplayMetrics().density;
            mInlineCodePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            mInlineCodePaint.setTypeface(mCodeTypeface);
            mInlineCodePaint.setTextSize(style.bodyTextPx * MarkdownStyle.INLINE_CODE_SIZE);
            // Of the screen's shorter side, so it also fits once the phone is turned
            mInlineCodePillMaxWidth = INLINE_CODE_PILL_MAX_WIDTH * Math.min(
                    res.getDisplayMetrics().widthPixels, res.getDisplayMetrics().heightPixels);
            mDiffAddColor = style.diffAdd;
            mDiffRemoveColor = style.diffRemove;
            mDiffAddNumberColor = style.diffAddNumber;
            mDiffRemoveNumberColor = style.diffRemoveNumber;
            mStyle = style;
            mMentionTextColor = style.mentionText;
            mMentionBackground = style.mentionBackground;
            mDarkTheme = style.dark;

            mContext = context;
            mSource = source;
            mSpannableStringBuilder = new SpannableStringBuilder();
            mImageGetter = imageGetter;
            mReader = parser;
        }

        public Spanned convert() {
            mReader.setContentHandler(this);
            try {
                mReader.parse(new InputSource(new StringReader(mSource)));
            } catch (IOException e) {
                // We are reading from a string. There should not be IO problems.
                throw new RuntimeException(e);
            } catch (SAXException e) {
                // TagSoup doesn't throw parse exceptions.
                throw new RuntimeException(e);
            }

            // Replace the placeholders for leading margin spans in reverse order, so the leading
            // margins are drawn in order of tag start
            Object[] obj = mSpannableStringBuilder.getSpans(0,
                    mSpannableStringBuilder.length(), NeedsReversingSpan.class);
            for (int i = obj.length - 1; i >= 0; i--) {
                NeedsReversingSpan span = (NeedsReversingSpan) obj[i];
                int start = mSpannableStringBuilder.getSpanStart(span);
                int end = mSpannableStringBuilder.getSpanEnd(span);

                mSpannableStringBuilder.removeSpan(span);
                mSpannableStringBuilder.setSpan(span.actualSpan(), start, end,
                        Spannable.SPAN_INCLUSIVE_EXCLUSIVE);
            }

            // Fix flags and range for paragraph-type markup.
            obj = mSpannableStringBuilder.getSpans(0, mSpannableStringBuilder.length(), ParagraphStyle.class);
            for (Object span : obj) {
                if (span instanceof DiffLineSpan) {
                    // One line of code, up to its line break: not a whole paragraph (#355)
                    continue;
                }
                int start = mSpannableStringBuilder.getSpanStart(span);
                int end = mSpannableStringBuilder.getSpanEnd(span);

                // If the last line of the range is blank, back off by one.
                if (end - 2 >= 0 && (end - start) >= 2) {
                    if (mSpannableStringBuilder.charAt(end - 1) == '\n' &&
                            mSpannableStringBuilder.charAt(end - 2) == '\n') {
                        end--;
                    }
                }

                if (end == start) {
                    mSpannableStringBuilder.removeSpan(span);
                } else {
                    mSpannableStringBuilder.setSpan(span, start, end, Spannable.SPAN_PARAGRAPH);
                }
            }

            // Remove leading newlines
            while (mSpannableStringBuilder.length() > 0
                    && mSpannableStringBuilder.charAt(0) == '\n') {
                mSpannableStringBuilder.delete(0, 1);
            }

            // Remove trailing newlines
            int last = mSpannableStringBuilder.length() - 1;
            while (last >= 0 && mSpannableStringBuilder.charAt(last) == '\n') {
                mSpannableStringBuilder.delete(last, last + 1);
                last = mSpannableStringBuilder.length() - 1;
            }

            return mSpannableStringBuilder;
        }

        private void handleStartTag(String tag, Attributes attributes) {
            //noinspection StatementWithEmptyBody
            if (tag.equalsIgnoreCase("br")) {
                // We don't need to handle this. TagSoup will ensure that there's a </br> for each <br>
                // so we can safely emit the linebreaks when we handle the close tag.
            } else if (tag.equalsIgnoreCase("p")) {
                // A task's text stays beside its checkbox, also when GitLab puts it in a
                // paragraph (tasks in a loose list), as GitLab web shows it (#251)
                startBlockElement(attributes, followsCheckbox() ? 0 : 2);
                startCssStyle(attributes);
            } else if (tag.equalsIgnoreCase("ul")) {
                startBlockElement(attributes);
                start(new List());
            } else if (tag.equalsIgnoreCase("ol")) {
                startBlockElement(attributes);
                start(new List(parseIntAttribute(attributes, "start", 1)));
            } else if (tag.equalsIgnoreCase("li")) {
                startLi(attributes);
            } else if (tag.equalsIgnoreCase("input")) {
                if ("checkbox".equalsIgnoreCase(attributes.getValue("", "type"))) {
                    boolean checked = attributes.getIndex("", "checked") >= 0;
                    Drawable d = ContextCompat.getDrawable(mContext, checked
                            ? R.drawable.checkbox_checked_small
                            : R.drawable.checkbox_unchecked_small);
                    d.setBounds(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
                    ImageSpan span = new CheckboxSpan(d);

                    mSpannableStringBuilder.append("  ");
                    mSpannableStringBuilder.setSpan(span, mSpannableStringBuilder.length() - 2,
                            mSpannableStringBuilder.length() - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            } else if (tag.equalsIgnoreCase("div") || tag.equalsIgnoreCase("details")) {
                startBlockElement(attributes);
            } else if (tag.equalsIgnoreCase("summary")) {
                startBlockElement(attributes, 1);
            } else if (tag.equalsIgnoreCase("span")) {
                startSpan(attributes);
            } else if (tag.equalsIgnoreCase("hr")) {
                HorizontalLineSpan span = new HorizontalLineSpan(mDividerHeight, MarkdownStyle.RULE_COLOR);
                appendNewlines(1);
                mSpannableStringBuilder.append(' '); // enforce the following newline to be written
                appendNewlines(1);
                int len = mSpannableStringBuilder.length();
                mSpannableStringBuilder.setSpan(span, len - 2, len, Spannable.SPAN_INCLUSIVE_EXCLUSIVE);
            } else if (tag.equalsIgnoreCase("strong")) {
                start(new Bold());
            } else if (tag.equalsIgnoreCase("b")) {
                start(new Bold());
            } else if (tag.equalsIgnoreCase("em")) {
                start(new Italic());
            } else if (tag.equalsIgnoreCase("cite")) {
                start(new Italic());
            } else if (tag.equalsIgnoreCase("dfn")) {
                start(new Italic());
            } else if (tag.equalsIgnoreCase("i")) {
                start(new Italic());
            } else if (tag.equalsIgnoreCase("big")) {
                start(new Big());
            } else if (tag.equalsIgnoreCase("small")) {
                start(new Small());
            } else if (tag.equalsIgnoreCase("font")) {
                startFont(attributes);
            } else if (tag.equalsIgnoreCase("blockquote")) {
                startBlockquote(attributes);
            } else if (tag.equalsIgnoreCase("samp")) {
                start(new Monospace());
            } else if (tag.equalsIgnoreCase("pre")) {
                startBlockElement(attributes, 1);
                Pre pre = new Pre();
                // Code lines with +/- (DiffLines, #355)
                pre.diffLines = hasClass(attributes, "diff-lines");
                pre.box = !hasClass(attributes, "diff-lines-unboxed");
                start(pre);
            } else if (tag.equalsIgnoreCase("a")) {
                startA(attributes);
            } else if (tag.equalsIgnoreCase("u")) {
                start(new Underline());
            } else if (tag.equalsIgnoreCase("del")) {
                start(new Strikethrough());
            } else if (tag.equalsIgnoreCase("s")) {
                start(new Strikethrough());
            } else if (tag.equalsIgnoreCase("strike")) {
                start(new Strikethrough());
            } else if (tag.equalsIgnoreCase("sup")) {
                start(new Super());
            } else if (tag.equalsIgnoreCase("sub")) {
                start(new Sub());
            } else if (tag.equalsIgnoreCase("code") || tag.equalsIgnoreCase("tt")) {
                boolean inPre = getLast(Pre.class) != null;
                // GitHub code blocks have <code> tags inside a <pre> tag. In these cases, we ignore
                // <code> tags since the code block formatting is already applied by handling the <pre> tag.
                if (!inPre) {
                    start(new Code());
                }
            } else if (tag.length() == 2 &&
                    Character.toLowerCase(tag.charAt(0)) == 'h' &&
                    tag.charAt(1) >= '1' && tag.charAt(1) <= '6') {
                startHeading(attributes, tag.charAt(1) - '1');
            } else if (tag.equalsIgnoreCase("img")) {
                startImg(attributes, mImageGetter);
            } else if (tag.equalsIgnoreCase("video")) {
                appendVideoLink(attributes.getValue("src"), attributes.getValue("data-title"));
            } else if (tag.equalsIgnoreCase("table")) {
                appendNewlines(2);
                start(new Table());
            } else if (tag.equalsIgnoreCase("thead")) {
                start(new TableHead());
            } else if (tag.equalsIgnoreCase("tbody")) {
                // separator line after header already appended on </thead>
            } else if (tag.equalsIgnoreCase("tr")) {
                mSpannableStringBuilder.append("│ ");
            } else if (tag.equalsIgnoreCase("th")) {
                start(new Bold());
            } else if (tag.equalsIgnoreCase("td")) {
                String cssClass = attributes.getValue("class");
                if (cssClass != null) {
                    startCodeSnippetLineIfAppropriate(cssClass);
                }
            }
        }

        private void handleEndTag(String tag) {
            if (tag.equalsIgnoreCase("br")) {
                handleBr();
            } else if (tag.equalsIgnoreCase("p")) {
                endCssStyle();
                endBlockElement();
            } else if (tag.equalsIgnoreCase("ul")) {
                endBlockElement();
                end(List.class);
            } else if (tag.equalsIgnoreCase("ol")) {
                endBlockElement();
                end(List.class);
            } else if (tag.equalsIgnoreCase("li")) {
                endLi();
            } else if (tag.equalsIgnoreCase("div") ||
                       tag.equalsIgnoreCase("details") ||
                       tag.equalsIgnoreCase("summary")) {
                endBlockElement();
            } else if (tag.equalsIgnoreCase("span")) {
                endSpan();
            } else if (tag.equalsIgnoreCase("strong")) {
                end(Bold.class, new StyleSpan(Typeface.BOLD));
            } else if (tag.equalsIgnoreCase("b")) {
                end(Bold.class, new StyleSpan(Typeface.BOLD));
            } else if (tag.equalsIgnoreCase("em")) {
                end(Italic.class, new StyleSpan(Typeface.ITALIC));
            } else if (tag.equalsIgnoreCase("cite")) {
                end(Italic.class, new StyleSpan(Typeface.ITALIC));
            } else if (tag.equalsIgnoreCase("dfn")) {
                end(Italic.class, new StyleSpan(Typeface.ITALIC));
            } else if (tag.equalsIgnoreCase("i")) {
                end(Italic.class, new StyleSpan(Typeface.ITALIC));
            } else if (tag.equalsIgnoreCase("big")) {
                end(Big.class, new RelativeSizeSpan(MarkdownStyle.BIG_TEXT_SIZE));
            } else if (tag.equalsIgnoreCase("small")) {
                end(Small.class, new RelativeSizeSpan(SMALL_TEXT_SIZE));
            } else if (tag.equalsIgnoreCase("font")) {
                endFont();
            } else if (tag.equalsIgnoreCase("blockquote")) {
                endBlockquote();
            } else if (tag.equalsIgnoreCase("samp")) {
                end(Monospace.class, new TypefaceSpan("monospace"));
            } else if (tag.equalsIgnoreCase("pre")) {
                endCodeBlock();
            } else if (tag.equalsIgnoreCase("a")) {
                endA();
            } else if (tag.equalsIgnoreCase("u")) {
                end(Underline.class, new UnderlineSpan());
            } else if (tag.equalsIgnoreCase("del")) {
                end(Strikethrough.class, new StrikethroughSpan());
            } else if (tag.equalsIgnoreCase("s")) {
                end(Strikethrough.class, new StrikethroughSpan());
            } else if (tag.equalsIgnoreCase("strike")) {
                end(Strikethrough.class, new StrikethroughSpan());
            } else if (tag.equalsIgnoreCase("sup")) {
                end(Super.class, new SuperscriptSpan(), new RelativeSizeSpan(SMALL_TEXT_SIZE));
            } else if (tag.equalsIgnoreCase("sub")) {
                end(Sub.class, new SubscriptSpan(), new RelativeSizeSpan(SMALL_TEXT_SIZE));
            } else if (tag.equalsIgnoreCase("code") || tag.equalsIgnoreCase("tt")) {
                if (getLast(Pre.class) != null) {
                    // In a code snippet's row, as before
                    end(Code.class, new TypefaceSpan("monospace"), new BackgroundColorSpan(mCodeBlockBackgroundColor));
                } else {
                    endInlineCode();
                }
            } else if (tag.length() == 2 &&
                    Character.toLowerCase(tag.charAt(0)) == 'h' &&
                    tag.charAt(1) >= '1' && tag.charAt(1) <= '6') {
                endHeading();
            } else if (tag.equalsIgnoreCase("table")) {
                end(Table.class);
                appendNewlines(2);
            } else if (tag.equalsIgnoreCase("thead")) {
                end(TableHead.class);
                // Append separator row after header
                mSpannableStringBuilder.append('\n');
                mSpannableStringBuilder.append("\u251c\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2524");
            } else if (tag.equalsIgnoreCase("tbody")) {
                // nothing
            } else if (tag.equalsIgnoreCase("tr")) {
                mSpannableStringBuilder.append(" \u2502");
                mSpannableStringBuilder.append('\n');
                Code codeMark = getLast(Code.class);
                if (codeMark != null) {
                    endCodeSnippetLine(codeMark);
                }
            } else if (tag.equalsIgnoreCase("td")) {
                mSpannableStringBuilder.append(" \u2502 ");
            } else if (tag.equalsIgnoreCase("th")) {
                end(Bold.class, new StyleSpan(Typeface.BOLD));
                mSpannableStringBuilder.append(" \u2502 ");
            }
        }

        private void appendNewlines(int minNewline) {
            final int len = mSpannableStringBuilder.length();

            if (len == 0) {
                return;
            }

            int existingNewlines = 0;
            for (int i = len - 1; i >= 0 && mSpannableStringBuilder.charAt(i) == '\n'; i--) {
                existingNewlines++;
            }

            for (int j = existingNewlines; j < minNewline; j++) {
                mSpannableStringBuilder.append("\n");
            }
        }

        private void appendVideoLink(String videoUrl, String title) {
            if (videoUrl == null || videoUrl.startsWith("data:")) return;
            String source = HttpImageGetter.VIDEO_THUMBNAIL_PREFIX + videoUrl;
            Drawable thumbnail = mImageGetter != null && videoUrl.startsWith("http")
                    ? mImageGetter.getDrawable(source) : null;
            if (thumbnail != null) {
                // A thumbnail of the first frame above the name; both open the video in-app
                int start = mSpannableStringBuilder.length();
                mSpannableStringBuilder.append("\uFFFC");
                mSpannableStringBuilder.setSpan(new ImageSpan(thumbnail, source),
                        start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                mSpannableStringBuilder.setSpan(new LinkSpan(videoUrl),
                        start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                mSpannableStringBuilder.append("\n");
            }
            mSpannableStringBuilder.append("\uD83C\uDFA5 "); // movie camera emoji
            // The file's name, like GitLab's player title, instead of a generic label (#187)
            String name = title;
            if (android.text.TextUtils.isEmpty(name)) {
                String path = android.net.Uri.parse(videoUrl).getLastPathSegment();
                name = path != null ? path : null;
            }
            String videoLinkText = !android.text.TextUtils.isEmpty(name)
                    ? mContext.getString(R.string.view_video_named, name)
                    : mContext.getString(R.string.view_video);
            mSpannableStringBuilder.append(videoLinkText);
            mSpannableStringBuilder.setSpan(new LinkSpan(videoUrl),
                    mSpannableStringBuilder.length() - videoLinkText.length(),
                    mSpannableStringBuilder.length(),
                    Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
        }

        private void startBlockElement(Attributes attributes) {
            startBlockElement(attributes, 2);
        }

        /** Whether the text so far ends with a task's checkbox (and spaces). */
        private boolean followsCheckbox() {
            int len = mSpannableStringBuilder.length();
            CheckboxSpan[] spans = mSpannableStringBuilder.getSpans(Math.max(0, len - 3), len,
                    CheckboxSpan.class);
            for (CheckboxSpan span : spans) {
                int end = mSpannableStringBuilder.getSpanEnd(span);
                boolean onlySpaces = true;
                for (int i = end; i < len; i++) {
                    if (mSpannableStringBuilder.charAt(i) != ' ') {
                        onlySpaces = false;
                        break;
                    }
                }
                if (onlySpaces) {
                    return true;
                }
            }
            return false;
        }

        private void startBlockElement(Attributes attributes, int newlines) {
            appendNewlines(newlines);
            start(new BlockElement(newlines, getBlockElementTypeFor(attributes)));

            String style = attributes.getValue("", "style");
            String alignment = null;
            if (style != null) {
                Matcher m = getTextAlignPattern().matcher(style);
                if (m.find()) {
                    alignment = m.group(1);
                }
            }
            if (alignment == null) {
                // GitLab keeps HTML's align attribute, e.g. <p align="center"> (#254)
                alignment = attributes.getValue("", "align");
            }
            if (alignment != null) {
                if (alignment.equalsIgnoreCase("start") || alignment.equalsIgnoreCase("left")) {
                    start(new Alignment(Layout.Alignment.ALIGN_NORMAL));
                } else if (alignment.equalsIgnoreCase("center")) {
                    start(new Alignment(Layout.Alignment.ALIGN_CENTER));
                } else if (alignment.equalsIgnoreCase("end")
                        || alignment.equalsIgnoreCase("right")) {
                    start(new Alignment(Layout.Alignment.ALIGN_OPPOSITE));
                }
            }
        }

        private void endBlockElement() {
            BlockElement block = getLast(BlockElement.class);
            if (block != null) {
                appendNewlines(block.numNewlines());
                end(BlockElement.class, getSpansForBlockElementType(block.type()));
            }

            Alignment a = getLast(Alignment.class);
            if (a != null) {
                setSpanFromMark(a, new AlignmentSpan.Standard(a.alignment()));
            }
        }

        @NonNull
        private BlockElement.Type getBlockElementTypeFor(Attributes attributes) {
            String classAttribute = Optional.ofNullable(attributes.getValue("class")).orElse("");

            /*
             * GitHub's Markdown alerts are rendered as <div>s with ad hoc styling, as in the following example:
             * <div class="markdown-alert markdown-alert-note" dir="auto">
             *   <p class="markdown-alert-title" dir="auto"> [title] </p>
             *   <p dir="auto"> [content] </p>
             * </div>
             */
            var cssClasses = Arrays.asList(classAttribute.split(" "));
            if (cssClasses.contains("markdown-alert")) {
                return BlockElement.Type.Alert;
            } else if (cssClasses.contains("markdown-alert-title")) {
                return BlockElement.Type.AlertTitle;
            } else {
                return BlockElement.Type.Generic;
            }
        }

        private Object[] getSpansForBlockElementType(@NonNull BlockElement.Type type) {
            return switch (type) {
                case Alert -> new Object[] { new ReplySpan(mReplyMargin, mReplyMarkerSize, mReplyMarkerColor, mReplyBackground) };
                case AlertTitle -> new Object[] { new StyleSpan(Typeface.BOLD_ITALIC) };
                case Generic -> new Object[0];
            };
        }

        private void handleBr() {
            mSpannableStringBuilder.append('\n');
        }

        private void startLi(Attributes attributes) {
            ListItem item = new ListItem(getLast(List.class), attributes);
            startBlockElement(attributes, 1);
            start(item);
            startCssStyle(attributes);
        }

        private void endLi() {
            endCssStyle();
            endBlockElement();
            ListItem item = getLast(ListItem.class);
            if (item != null) {
                if (item.mOrdered) {
                    setSpanFromMark(item, new NumberedItemSpan(item.mPosition, mDisplayTextScaling));
                } else {
                    setSpanFromMark(item, new BulletSpan(mBulletMargin));
                }
            }
        }

        private void startBlockquote(Attributes attributes) {
            startBlockElement(attributes);
            start(new Blockquote());
        }

        private void endBlockquote() {
            endBlockElement();
            end(Blockquote.class, new ReplySpan(mReplyMargin, mReplyMarkerSize, mReplyMarkerColor,
                    mReplyBackground));
        }

        private void startHeading(Attributes attributes, int level) {
            startBlockElement(attributes);
            start(new Heading(level));
        }

        private void endHeading() {
            // RelativeSizeSpan and StyleSpan are CharacterStyles
            // Their ranges should not include the newlines at the end
            Heading h = getLast(Heading.class);
            if (h != null) {
                setSpanFromMark(h, new RelativeSizeSpan(HEADING_SIZES[h.level()]),
                        new StyleSpan(Typeface.BOLD));
            }

            endBlockElement();
        }

        /*
         * Embedded code snippets in comments (which include suggested changes) are rendered in an HTML table
         * in which every <tr> maps to a line of code, as you can see in the following example
         * taken from a suggested change snippet:
         * <tbody>
         *   <tr class="border-0">
         *     <td class="blob-num blob-num-deletion [...]" data-line-number=""></td>
         *     <td class="blob-code-deletion js-blob-code-deletion [...]"> [line of code] </td>
         *   </tr>
         *   <tr class="border-0">
         *     <td class="blob-num blob-num-addition [...]" data-line-number=""></td>
         *     <td class="blob-code-addition js-blob-code-addition [...]"> [line of code] </td>
         *   </tr>
         * </tbody>
         */
        private void startCodeSnippetLineIfAppropriate(String tdCssClass) {
            if (tdCssClass.contains("blob-num-addition")) {
                start(new Pre());
                start(new Code(mDiffAddColor));
                mSpannableStringBuilder.append('+');
            } else if (tdCssClass.contains("blob-num-deletion")) {
                start(new Pre());
                start(new Code(mDiffRemoveColor));
                mSpannableStringBuilder.append('-');
            } else if (tdCssClass.contains("blob-num")) {
                start(new Pre());
                start(new Code(mCodeBlockBackgroundColor));
            }
        }

        private void endCodeSnippetLine(Code codeMark) {
            mSpannableStringBuilder.removeSpan(getLast(Pre.class));
            setSpanFromMark(codeMark, new TypefaceSpan("monospace"), new CodeBlockSpan(codeMark.color()));
        }

        /** A code block (pre), as GitLab web shows it (#365). */
        private void endCodeBlock() {
            Pre pre = getLast(Pre.class);
            int start = pre != null ? mSpannableStringBuilder.getSpanStart(pre) : -1;
            endBlockElement();
            boolean diffLines = pre != null && pre.diffLines;
            end(Pre.class, new CodeTypefaceSpan(mCodeTypeface),
                    new GitLabCodeBlockSpan(mGitLabCodeBlockBackground, mGitLabCodeBlockBorder,
                            mDensity, !diffLines, pre == null || pre.box));
            int end = mSpannableStringBuilder.length();
            if (start >= 0 && start < end) {
                // A little under the text's size, code lines with +/- too (#355, #365)
                mSpannableStringBuilder.setSpan(
                        new RelativeSizeSpan(MarkdownStyle.CODE_BLOCK_SIZE), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (diffLines && start >= 0 && start < end) {
                // The lines' colours over the box: line backgrounds are drawn in the order
                // they were set, and the box was set after them
                for (DiffLineSpan line
                        : mSpannableStringBuilder.getSpans(start, end, DiffLineSpan.class)) {
                    int lineStart = mSpannableStringBuilder.getSpanStart(line);
                    int lineEnd = mSpannableStringBuilder.getSpanEnd(line);
                    int flags = mSpannableStringBuilder.getSpanFlags(line);
                    mSpannableStringBuilder.removeSpan(line);
                    mSpannableStringBuilder.setSpan(line, lineStart, lineEnd, flags);
                }
            }
            if (start >= 0 && start < end) {
                // GitLab's code text colour, under the syntax colours: spans of a higher
                // priority are applied first, so the tokens' own colours win
                mSpannableStringBuilder.setSpan(new ForegroundColorSpan(mGitLabCodeBlockText),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                                | (1 << Spanned.SPAN_PRIORITY_SHIFT));
            }
        }

        /**
         * Inline code, as GitLab web shows it (#365): short code (no spaces, a small part of
         * the screen wide) drawn whole on its rounded background; longer code, which must be
         * able to wrap, on the same background and in the same colours and size.
         */
        private void endInlineCode() {
            Code mark = getLast(Code.class);
            if (mark == null) {
                return;
            }
            int start = mSpannableStringBuilder.getSpanStart(mark);
            int end = mSpannableStringBuilder.length();
            // In a link, or holding one: the link's colour, as GitLab web
            Href href = getLast(Href.class);
            boolean inLink = (href != null && href.href() != null)
                    || (start < end && mSpannableStringBuilder.getSpans(start, end,
                            ClickableSpan.class).length > 0);
            if (start >= 0 && start < end && fitsInlineCodePill(start, end)) {
                setSpanFromMark(mark, new InlineCodeSpan(mCodeTypeface, mInlineCodeText,
                        mInlineCodeBackground, inLink, mDensity));
            } else if (inLink) {
                setSpanFromMark(mark, new CodeTypefaceSpan(mCodeTypeface),
                        new RelativeSizeSpan(MarkdownStyle.INLINE_CODE_SIZE),
                        new BackgroundColorSpan(mInlineCodeBackground));
            } else {
                setSpanFromMark(mark, new CodeTypefaceSpan(mCodeTypeface),
                        new RelativeSizeSpan(MarkdownStyle.INLINE_CODE_SIZE),
                        new BackgroundColorSpan(mInlineCodeBackground),
                        new ForegroundColorSpan(mInlineCodeText));
            }
        }

        /** Whether inline code fits on any line whole: no spaces, and short enough. */
        private boolean fitsInlineCodePill(int start, int end) {
            for (int i = start; i < end; i++) {
                if (Character.isWhitespace(mSpannableStringBuilder.charAt(i))) {
                    return false;
                }
            }
            // An image or label in it would be drawn over
            if (mSpannableStringBuilder.getSpans(start, end, ReplacementSpan.class).length > 0) {
                return false;
            }
            float width = mInlineCodePaint.measureText(mSpannableStringBuilder, start, end)
                    + 2 * MarkdownStyle.INLINE_CODE_PADDING_X_DP * mDensity;
            return width <= mInlineCodePillMaxWidth;
        }

        private <T> T getLast(Class<T> kind) {
        /*
         * This knows that the last returned object from getSpans()
         * will be the most recently added.
         */
            T[] objs = mSpannableStringBuilder.getSpans(0, mSpannableStringBuilder.length(), kind);

            if (objs.length == 0) {
                return null;
            } else {
                return objs[objs.length - 1];
            }
        }

        private void setSpanFromMark(Object mark, Object... spans) {
            int where = mSpannableStringBuilder.getSpanStart(mark);
            mSpannableStringBuilder.removeSpan(mark);
            int len = mSpannableStringBuilder.length();
            if (where != len) {
                for (Object span : spans) {
                    if (span instanceof LeadingMarginSpan) {
                        span = new NeedsReversingSpan(span);
                    }
                    mSpannableStringBuilder.setSpan(span, where, len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }

        private void start(Object mark) {
            int len = mSpannableStringBuilder.length();
            mSpannableStringBuilder.setSpan(mark, len, len, Spannable.SPAN_INCLUSIVE_EXCLUSIVE);
        }

        private void end(Class<?> kind, Object... spans) {
            Object obj = getLast(kind);
            if (obj != null) {
                setSpanFromMark(obj, spans);
            }
        }

        // GitLab's label references (~"label"), drawn as the app draws labels (#345): GitLab
        // sends <span class="gl-label"> holding the name in a coloured span, or for a scoped
        // label the scope in a coloured span and the value in another
        private static final class GlLabel {
            @androidx.annotation.Nullable Integer color;
            int split = -1;
        }

        // What each open <span> is: a label, a part inside one, or a styled span
        private final java.util.ArrayDeque<Object> mSpans = new java.util.ArrayDeque<>();
        private static final Object LABEL_PART = new Object();
        private static final Object CSS_SPAN = new Object();

        // A token in a code block GitLab highlighted, in GitLab's colours (#365)
        private static final class SyntaxToken {
            final SyntaxColors.Token token;

            SyntaxToken(SyntaxColors.Token token) {
                this.token = token;
            }
        }

        private static boolean hasClass(Attributes attributes, String name) {
            String classes = attributes.getValue("", "class");
            if (classes == null) return false;
            for (String c : classes.trim().split("\\s+")) {
                if (c.equals(name)) return true;
            }
            return false;
        }

        private void startSpan(Attributes attributes) {
            GlLabel label = getLast(GlLabel.class);
            if (label != null) {
                // A part of a label: its colour is the label's, its end the scope's end
                if (label.color == null) label.color = styleColor(attributes, true);
                mSpans.push(LABEL_PART);
            } else if (hasClass(attributes, "gl-label")) {
                GlLabel mark = new GlLabel();
                // A scoped label carries its colour as the text colour
                mark.color = styleColor(attributes, false);
                start(mark);
                mSpans.push(mark);
            } else if (getLast(Pre.class) != null && hasClass(attributes, "diff-line")) {
                // A line of code lines with +/- (#355); an unchanged one has no colour
                mSpans.push(startDiffLine(attributes));
            } else if (getLast(Pre.class) != null && hasClass(attributes, "diff-line-numbers")) {
                mSpans.push(DIFF_LINE_NUMBERS);
            } else if (getLast(DiffLine.class) != null
                    && getLast(DiffLine.class).inlineColor != 0 && hasClass(attributes, "idiff")) {
                // The changed part of a changed line (GitLab's inline diff, #355)
                InlineDiff mark = new InlineDiff(getLast(DiffLine.class).inlineColor);
                start(mark);
                mSpans.push(mark);
            } else {
                SyntaxToken syntax = startSyntaxToken(attributes);
                if (syntax != null) {
                    mSpans.push(syntax);
                    return;
                }
                startCssStyle(attributes);
                mSpans.push(CSS_SPAN);
            }
        }

        /**
         * A span in a code block with one of GitLab's syntax classes: started, in GitLab's
         * colours, up to SyntaxColors.MAX_SPANS_PER_BLOCK per block; past that it stays plain.
         */
        @androidx.annotation.Nullable
        private SyntaxToken startSyntaxToken(Attributes attributes) {
            String classes = attributes.getValue("", "class");
            if (classes == null) return null;
            Pre pre = getLast(Pre.class);
            if (pre == null || pre.syntaxTokens >= SyntaxColors.MAX_SPANS_PER_BLOCK) return null;
            SyntaxColors.Token token = SyntaxColors.of(classes, mDarkTheme);
            if (token == null || token.isPlain()) return null;
            pre.syntaxTokens++;
            SyntaxToken mark = new SyntaxToken(token);
            start(mark);
            return mark;
        }

        // A removed or added line of code lines with +/- (DiffLines, #355), and where its
        // numbers end once they're in
        private static final class DiffLine {
            final int color;
            final int numberColor;
            /** The colour of its changed part (GitLab's idiff), 0 for none (#355). */
            final int inlineColor;
            /** In the commented lines GitLab web highlights above a thread, and their edges. */
            boolean highlighted;
            boolean highlightStart;
            boolean highlightEnd;
            int numbersEnd = -1;

            DiffLine(int color, int numberColor, int inlineColor) {
                this.color = color;
                this.numberColor = numberColor;
                this.inlineColor = inlineColor;
            }
        }

        // The changed part of a changed line (#355)
        private static final class InlineDiff {
            final int color;

            InlineDiff(int color) {
                this.color = color;
            }
        }

        // The line numbers of a line of code lines with +/-, and an unchanged line (#355)
        private static final Object DIFF_LINE_NUMBERS = new Object();
        private static final Object PLAIN_DIFF_LINE = new Object();

        /**
         * A line of code lines with +/- (DiffLines' classes): a removed or added one started,
         * in the diff colours, and any commented line above a thread in GitLab's highlight's;
         * another unchanged one stays plain (nothing to end).
         */
        private Object startDiffLine(Attributes attributes) {
            boolean highlighted = hasClass(attributes, "diff-line-hll");
            DiffLine mark;
            if (hasClass(attributes, "diff-line-old")) {
                mark = highlighted
                        ? new DiffLine(mStyle.diffHighlightRemove,
                                mStyle.diffHighlightRemoveNumber, mStyle.diffRemoveInline)
                        : new DiffLine(mDiffRemoveColor, mDiffRemoveNumberColor,
                                mStyle.diffRemoveInline);
            } else if (hasClass(attributes, "diff-line-new")) {
                mark = highlighted
                        ? new DiffLine(mStyle.diffHighlightAdd, mStyle.diffHighlightAddNumber,
                                mStyle.diffAddInline)
                        : new DiffLine(mDiffAddColor, mDiffAddNumberColor, mStyle.diffAddInline);
            } else if (highlighted) {
                mark = new DiffLine(mStyle.diffHighlight, mStyle.diffHighlight, 0);
            } else {
                return PLAIN_DIFF_LINE;
            }
            mark.highlighted = highlighted;
            mark.highlightStart = hasClass(attributes, "diff-line-hll-start");
            mark.highlightEnd = hasClass(attributes, "diff-line-hll-end");
            start(mark);
            return mark;
        }

        /** The line's numbers are in: its numbers' tint ends here. */
        private void endDiffLineNumbers() {
            DiffLine line = getLast(DiffLine.class);
            if (line != null && line.numbersEnd < 0) {
                line.numbersEnd = mSpannableStringBuilder.length();
            }
        }

        private void endDiffLine(DiffLine mark) {
            int start = mSpannableStringBuilder.getSpanStart(mark);
            mSpannableStringBuilder.removeSpan(mark);
            int end = mSpannableStringBuilder.length();
            if (start < 0 || start >= end) return;
            int numberChars = mark.numbersEnd > start ? mark.numbersEnd - start : 0;
            DiffLineSpan span = new DiffLineSpan(mark.color, mark.numberColor,
                    numberChars, mCodeTypeface);
            if (mark.highlighted) {
                // GitLab's 1px box around the commented lines
                span.withBorder(mStyle.diffHighlightBorder, Math.max(1f, mDensity),
                        mark.highlightStart, mark.highlightEnd);
            }
            mSpannableStringBuilder.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        private void endInlineDiff(InlineDiff mark) {
            setSpanFromMark(mark, new BackgroundColorSpan(mark.color));
        }

        private void endSyntaxToken(SyntaxToken mark) {
            SyntaxColors.Token token = mark.token;
            java.util.List<Object> spans = new java.util.ArrayList<>(3);
            if (token.color != 0) spans.add(new ForegroundColorSpan(token.color));
            if (token.background != 0) spans.add(new BackgroundColorSpan(token.background));
            if (token.bold && token.italic) {
                spans.add(new StyleSpan(Typeface.BOLD_ITALIC));
            } else if (token.bold) {
                spans.add(new StyleSpan(Typeface.BOLD));
            } else if (token.italic) {
                spans.add(new StyleSpan(Typeface.ITALIC));
            }
            setSpanFromMark(mark, spans.toArray());
        }

        private void endSpan() {
            Object span = mSpans.isEmpty() ? CSS_SPAN : mSpans.pop();
            if (span == CSS_SPAN) {
                endCssStyle();
            } else if (span == LABEL_PART) {
                GlLabel label = getLast(GlLabel.class);
                if (label != null && label.split < 0) {
                    label.split = mSpannableStringBuilder.length();
                }
            } else if (span instanceof GlLabel) {
                endLabel((GlLabel) span);
            } else if (span instanceof SyntaxToken) {
                endSyntaxToken((SyntaxToken) span);
            } else if (span instanceof DiffLine) {
                endDiffLine((DiffLine) span);
            } else if (span instanceof InlineDiff) {
                endInlineDiff((InlineDiff) span);
            } else if (span == DIFF_LINE_NUMBERS) {
                endDiffLineNumbers();
            }
            // PLAIN_DIFF_LINE: nothing to end
        }

        @androidx.annotation.Nullable
        private Integer styleColor(Attributes attributes, boolean background) {
            String style = attributes.getValue("", "style");
            if (style == null) return null;
            Matcher m = (background ? getBackgroundColorPattern() : getForegroundColorPattern())
                    .matcher(style);
            return m.find() ? parseColor(m.group(1)) : null;
        }

        /** The label's text, "scope::value" for a scoped one, drawn as a label, link kept. */
        private void endLabel(GlLabel mark) {
            int start = mSpannableStringBuilder.getSpanStart(mark);
            mSpannableStringBuilder.removeSpan(mark);
            int end = mSpannableStringBuilder.length();
            if (start < 0 || start >= end) return;
            String text = mSpannableStringBuilder.subSequence(start, end).toString();
            String name = mark.split > start && mark.split < end
                    ? text.substring(0, mark.split - start) + "::"
                            + text.substring(mark.split - start)
                    : text;
            android.text.style.ClickableSpan[] links = mSpannableStringBuilder.getSpans(start,
                    end, android.text.style.ClickableSpan.class);
            for (Object link : links) mSpannableStringBuilder.removeSpan(link);
            mSpannableStringBuilder.replace(start, end, name);
            int nameEnd = start + name.length();
            for (Object link : links) {
                mSpannableStringBuilder.setSpan(link, start, nameEnd,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            com.gl4a.gitlab.model.GitLabLabel label = new com.gl4a.gitlab.model.GitLabLabel();
            label.name = name;
            label.color = mark.color != null
                    ? String.format("%06X", mark.color & 0xFFFFFF) : null;
            mSpannableStringBuilder.setSpan(
                    new com.gl4a.widget.IssueLabelSpan(mContext, label, false),
                    start, nameEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        private void startCssStyle(Attributes attributes) {
            String style = attributes.getValue("", "style");
            if (style != null) {
                Matcher m = getForegroundColorPattern().matcher(style);
                if (m.find()) {
                    Integer c = parseColor(m.group(1));
                    if (c != null) {
                        start(new Foreground(c));
                    }
                }

                m = getBackgroundColorPattern().matcher(style);
                if (m.find()) {
                    Integer c = parseColor(m.group(1));
                    if (c != null) {
                        start(new Background(c));
                    }
                }

                m = getTextDecorationPattern().matcher(style);
                if (m.find()) {
                    String textDecoration = m.group(1);
                    if (textDecoration.equalsIgnoreCase("line-through")) {
                        start(new Strikethrough());
                    }
                }
            }
        }

        private void endCssStyle() {
            Strikethrough s = getLast(Strikethrough.class);
            if (s != null) {
                setSpanFromMark(s, new StrikethroughSpan());
            }

            Background b = getLast(Background.class);
            if (b != null) {
                setSpanFromMark(b, new BackgroundColorSpan(b.backgroundColor()));
            }

            Foreground f = getLast(Foreground.class);
            if (f != null) {
                setSpanFromMark(f, new ForegroundColorSpan(f.foregroundColor()));
            }
        }

        private static Integer parseColor(String colorString) {
            if (colorString == null) {
                return null;
            }
            try {
                int color = Color.parseColor(colorString);
                return color | 0xff000000;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        private void startImg(Attributes attributes, ImageGetter img) {
            String src = attributes.getValue("", "src");
            Drawable d = img.getDrawable(src);

            int len = mSpannableStringBuilder.length();
            mSpannableStringBuilder.append("\uFFFC");

            mSpannableStringBuilder.setSpan(new ImageSpan(d, src), len, mSpannableStringBuilder.length(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        private void startFont(Attributes attributes) {
            String color = attributes.getValue("", "color");
            String face = attributes.getValue("", "face");

            if (!TextUtils.isEmpty(color)) {
                Integer c = parseColor(color);
                if (c != null) {
                    start(new Foreground(c));
                }
            }

            if (!TextUtils.isEmpty(face)) {
                start(new Font(face));
            }
        }

        private void endFont() {
            Font font = getLast(Font.class);
            if (font != null) {
                setSpanFromMark(font, new TypefaceSpan(font.face()));
            }

            Foreground foreground = getLast(Foreground.class);
            if (foreground != null) {
                setSpanFromMark(foreground, new ForegroundColorSpan(foreground.foregroundColor()));
            }
        }

        private void startA(Attributes attributes) {
            String href = attributes.getValue("", "href");
            // GitLab marks @mentions of users, groups and @all with this class (#355)
            start(new Href(href, hasClass(attributes, "gfm-project_member")));
        }

        private void endA() {
            Href h = getLast(Href.class);
            if (h != null) {
                if (h.href() != null && h.mention()) {
                    // The link as any other, drawn as a mention
                    setSpanFromMark(h, new LinkSpan(h.href()),
                            new MentionSpan(mMentionTextColor, mMentionBackground,
                                    mContext.getResources().getDisplayMetrics().density));
                } else if (h.href() != null) {
                    setSpanFromMark(h, new LinkSpan(h.href()));
                }
            }
        }

        public void setDocumentLocator(Locator locator) {
        }

        public void startDocument() throws SAXException {
        }

        public void endDocument() throws SAXException {
        }

        public void startPrefixMapping(String prefix, String uri) throws SAXException {
        }

        public void endPrefixMapping(String prefix) throws SAXException {
        }

        public void startElement(String uri, String localName, String qName, Attributes attributes)
                throws SAXException {
            handleStartTag(localName, attributes);
        }

        public void endElement(String uri, String localName, String qName) throws SAXException {
            handleEndTag(localName);
        }

        public void characters(char[] ch, int start, int length) throws SAXException {
            if (getLast(Pre.class) != null) {
                /* We're in a pre block, so keep whitespace intact. */
                for (int i = 0; i < length; i++) {
                    mSpannableStringBuilder.append(ch[i + start]);
                }
                return;
            }

            StringBuilder sb = new StringBuilder();
            /*
             * Ignore whitespace that immediately follows other whitespace;
             * newlines count as spaces.
             */
            for (int i = 0; i < length; i++) {
                char c = ch[i + start];

                if (c == ' ' || c == '\n') {
                    char pred;
                    int len = sb.length();

                    if (len == 0) {
                        len = mSpannableStringBuilder.length();

                        if (len == 0) {
                            pred = '\n';
                        } else {
                            pred = mSpannableStringBuilder.charAt(len - 1);
                        }
                    } else {
                        pred = sb.charAt(len - 1);
                    }

                    if (pred != ' ' && pred != '\n') {
                        sb.append(' ');
                    }
                } else {
                    sb.append(c);
                }
            }

            mSpannableStringBuilder.append(sb);
        }

        public void ignorableWhitespace(char[] ch, int start, int length) throws SAXException {
        }

        public void processingInstruction(String target, String data) throws SAXException {
        }

        public void skippedEntity(String name) throws SAXException {
        }

        private static int parseIntAttribute(Attributes attributes, String name, int defaultValue) {
            String value = attributes.getValue("", name);
            if (value != null) {
                try {
                    return Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    // fall through
                }
            }
            return defaultValue;
        }

        private static class Bold { }
        private static class Italic { }
        private static class Underline { }
        private static class Strikethrough { }
        private static class Big { }
        private static class Small { }
        private static class Monospace { }
        private static class Blockquote { }
        private static class Super { }
        private static class Sub { }
        private static class Pre {
            /** Its tokens coloured so far (#365). */
            int syntaxTokens;
            /** Code lines with +/- (DiffLines, #355). */
            boolean diffLines;
            /** Whether its box is drawn here, not by the view around the text (#355). */
            boolean box = true;
        }
        private static class Table { }
        private static class TableHead { }
        private record Font(String face) { }
        private record Href(String href, boolean mention) { }
        private record Foreground(int foregroundColor) { }
        private record Background(int backgroundColor) { }
        private record Heading(int level) { }
        private record Alignment(Layout.Alignment alignment) { }
        private record NeedsReversingSpan(Object actualSpan) { }

        private record Code(int color) {
            public Code() {
                this(0);
            }
        }

        private record BlockElement(int numNewlines, @NonNull BlockElement.Type type) {
            enum Type {
                Alert,
                AlertTitle,
                Generic
            }
        }

        private static class List {
            public final boolean mOrdered;
            public int mPosition = 0;

            public List() {
                mOrdered = false;
            }
            public List(int position) {
                mOrdered = true;
                mPosition = position;
            }
        }

        private static class ListItem {
            public final boolean mOrdered;
            public final int mPosition;

            public ListItem(List list, Attributes attrs) {
                mOrdered = list != null && list.mOrdered;
                int position = list != null ? list.mPosition : -1;
                if (mOrdered) {
                    position = parseIntAttribute(attrs, "value", position);
                }
                mPosition = position;
                if (list != null) {
                    list.mPosition = position + 1;
                }
            }
        }
    }
}

