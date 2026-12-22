package com.gl4a.widget;

import android.content.Context;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatTextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A line of parts joined by a separator, such as a pipeline row's "#12 · branch · Push"
 * (PipelineAdapter, #390), that wraps onto more lines rather than cutting anything, and
 * wraps at its separators where it can: each part that fits on a line is kept whole, its
 * spaces and punctuation ("fix/issue-12-name") not broken. The longest part (the branch)
 * wraps inside itself, where its text allows, only where that takes fewer lines, and a part
 * longer than a whole line always does. A separator stays at the end of the line before a
 * break, never at the start of the next. Read as one item, the parts joined as they were
 * given. A part's spans (a shared row element's look) are kept.
 */
public class PartsTextView extends AppCompatTextView {
    private static final char NO_BREAK_SPACE = '\u00a0';
    /** No line break on either side of it; drawn as nothing. */
    private static final char WORD_JOINER = '\u2060';
    /**
     * Whether the longest part (the branch) may wrap inside itself where that saves a line
     * (#390). False: broken only at the separators even where that adds a line; a part
     * longer than a whole line still wraps inside itself, so nothing is cut.
     */
    private static final boolean WRAP_LONGEST_TO_SAVE_A_LINE = true;

    private List<CharSequence> mParts = Collections.emptyList();
    private String mSeparator = "";
    /** The width {@link #mBuiltText} was built for; NaN: none yet. */
    private float mBuiltWidth = Float.NaN;
    private CharSequence mBuiltText;

    public PartsTextView(Context context) {
        super(context);
    }

    public PartsTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** Shows the parts, joined by the separator (" · "), each with its spans. */
    public void setParts(List<? extends CharSequence> parts, String separator) {
        mParts = new ArrayList<>(parts);
        mSeparator = separator;
        setContentDescription(TextUtils.join(separator, parts));
        // Built for the width it has (a recycled row's), else every part kept whole until
        // the line's width is known
        float width = getWidth() > 0 ? textWidth(getWidth()) : Float.MAX_VALUE;
        mBuiltWidth = width;
        mBuiltText = build(width);
        setText(mBuiltText);
    }

    /** The parts as given, joined by the separator, as they're read out. */
    public String getPartsText() {
        return TextUtils.join(mSeparator, mParts);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (!mParts.isEmpty()) {
            float width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                    ? Float.MAX_VALUE : textWidth(MeasureSpec.getSize(widthMeasureSpec));
            // Built again only for another width, and set only when what fits changed
            if (width != mBuiltWidth) {
                CharSequence text = build(width);
                mBuiltWidth = width;
                // The same parts, so the same characters have the same spans
                if (!TextUtils.equals(text.toString(), mBuiltText.toString())) {
                    mBuiltText = text;
                    setText(text);
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    /** The text's width in a view this wide: without its padding. */
    private float textWidth(int viewWidth) {
        return viewWidth - getCompoundPaddingLeft() - getCompoundPaddingRight();
    }

    /**
     * The parts, each that fits in the width kept whole, the separators kept with them; the
     * longest part left to wrap inside itself where that takes fewer lines than wrapping only
     * at the separators, so the line grows no more than its text needs.
     */
    private CharSequence build(float width) {
        CharSequence atSeparators = build(width, -1);
        if (!WRAP_LONGEST_TO_SAVE_A_LINE || width == Float.MAX_VALUE || mParts.size() < 2) {
            return atSeparators;
        }
        int longest = 0;
        for (int i = 1; i < mParts.size(); i++) {
            if (mParts.get(i).length() > mParts.get(longest).length()) longest = i;
        }
        CharSequence inLongest = build(width, longest);
        if (TextUtils.equals(inLongest.toString(), atSeparators.toString())) {
            return atSeparators;
        }
        return lineCount(inLongest, (int) width) < lineCount(atSeparators, (int) width)
                ? inLongest : atSeparators;
    }

    /** The parts, each that fits in the width whole except {@code open}'s (-1: none). */
    private CharSequence build(float width, int open) {
        String separator = glued(mSeparator);
        // The separator's end as it's drawn at a line's end: its last space hangs
        String separatorShown = trimEnd(separator);
        SpannableStringBuilder out = new SpannableStringBuilder();
        for (int i = 0; i < mParts.size(); i++) {
            CharSequence part = mParts.get(i);
            boolean last = i == mParts.size() - 1;
            float needed = Layout.getDesiredWidth(
                    last ? part : TextUtils.concat(part, separatorShown), getPaint());
            out.append(i != open && needed <= width ? whole(part) : part);
            if (!last) out.append(separator);
        }
        return out;
    }

    /** The lines the text takes in the width, broken as this view breaks its lines. */
    private int lineCount(CharSequence text, int width) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), getPaint(),
                        Math.max(width, 0))
                .setBreakStrategy(getBreakStrategy())
                .setHyphenationFrequency(getHyphenationFrequency())
                .setIncludePad(getIncludeFontPadding())
                .build()
                .getLineCount();
    }

    /** The separator with no break before it: " · " → no-break space, "·", space. */
    private static String glued(String separator) {
        int start = 0;
        StringBuilder out = new StringBuilder();
        while (start < separator.length() && separator.charAt(start) == ' ') {
            out.append(NO_BREAK_SPACE);
            start++;
        }
        return out.append(separator, start, separator.length()).toString();
    }

    private static String trimEnd(String text) {
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == ' ') end--;
        return text.substring(0, end);
    }

    /**
     * The part with no line break inside it: no-break spaces, and a word joiner on each side
     * of punctuation and symbols in any script ("/", "-", "–", "«"), where Android would
     * otherwise break. Never before a combining mark, so a character stays with its marks;
     * letters are left as they are, so nothing they're drawn with is split.
     */
    static CharSequence whole(CharSequence part) {
        SpannableStringBuilder out = new SpannableStringBuilder(part);
        // From the end, so what's before is still as it was; spans kept around each change
        for (int i = out.length() - 1; i >= 0; i--) {
            char c = out.charAt(i);
            if (c == ' ') out.replace(i, i + 1, String.valueOf(NO_BREAK_SPACE));
            if (i > 0 && !isMark(c)
                    && (isPunctuation(c) || isPunctuation(baseBefore(out, i)))) {
                out.insert(i, String.valueOf(WORD_JOINER));
            }
        }
        return out;
    }

    /** The character before {@code at}, past the combining marks it carries. */
    private static char baseBefore(CharSequence text, int at) {
        int i = at - 1;
        while (i > 0 && isMark(text.charAt(i))) i--;
        return text.charAt(i);
    }

    /** Punctuation and symbols, in any script; not letters, digits, spaces or emoji. */
    private static boolean isPunctuation(char c) {
        switch (Character.getType(c)) {
            case Character.CONNECTOR_PUNCTUATION:
            case Character.DASH_PUNCTUATION:
            case Character.START_PUNCTUATION:
            case Character.END_PUNCTUATION:
            case Character.INITIAL_QUOTE_PUNCTUATION:
            case Character.FINAL_QUOTE_PUNCTUATION:
            case Character.OTHER_PUNCTUATION:
            case Character.MATH_SYMBOL:
            case Character.CURRENCY_SYMBOL:
            case Character.MODIFIER_SYMBOL:
                return true;
            default:
                return false;
        }
    }

    /** A combining mark, or a joiner or selector drawn with the character before it. */
    private static boolean isMark(char c) {
        switch (Character.getType(c)) {
            case Character.NON_SPACING_MARK:
            case Character.ENCLOSING_MARK:
            case Character.COMBINING_SPACING_MARK:
            case Character.FORMAT:
                return true;
            default:
                return false;
        }
    }
}
