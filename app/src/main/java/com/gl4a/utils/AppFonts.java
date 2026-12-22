package com.gl4a.utils;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.TextPaint;
import android.text.style.TypefaceSpan;
import android.webkit.WebResourceResponse;
import android.widget.TextView;

import androidx.annotation.FontRes;
import androidx.annotation.Nullable;
import androidx.annotation.StyleRes;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.widget.TextViewCompat;

import com.gl4a.R;

import java.util.Collections;

/**
 * GitLab's text font, GitLab Sans (based on Inter, SIL Open Font License 1.1,
 * assets/fonts/GitLabSans-OFL.txt), as on GitLab web (#379). The themes give it to every text
 * view (res/font/gitlab_sans, and gitlab_sans_medium for what Android shows in medium); this is
 * THE place for the rest: text drawn in code, text views styled in code, and web views. Code
 * stays in GitLab Mono (MarkdownStyle).
 */
public final class AppFonts {
    /** GitLab Sans in a page's CSS, then the font text had before, should a face not load. */
    public static final String CSS_FAMILY = "'GitLab Sans',sans-serif";

    /**
     * Where a web view finds the faces: the address Android reserves for an app's own files
     * (androidx.webkit's WebViewAssetLoader), which its web view answers (webFontResponse), as
     * GitLab Mono's (MarkdownStyle.fontResponse). One set of files for the Android text and
     * the web views alike.
     */
    private static final String WEB_URL_PREFIX = "https://appassets.androidplatform.net/res/font/";
    /** The faces: file, CSS style, CSS weights; GitLab's bold (600) for bold and bolder. */
    private static final String[][] WEB_FACES = {
            { "gitlab_sans_w400", "normal", "400" },
            { "gitlab_sans_w500", "normal", "500" },
            { "gitlab_sans_w600", "normal", "600 900" },
            { "gitlab_sans_w400_italic", "italic", "400" },
            { "gitlab_sans_w600_italic", "italic", "600 900" },
    };
    private static final int[] WEB_FACE_IDS = {
            R.font.gitlab_sans_w400,
            R.font.gitlab_sans_w500,
            R.font.gitlab_sans_w600,
            R.font.gitlab_sans_w400_italic,
            R.font.gitlab_sans_w600_italic,
    };

    private static final int[] TEXT_SCALE_X = { android.R.attr.textScaleX };
    private static final int[] TEXT_APPEARANCE = { android.R.attr.textAppearance };

    private static Typeface sText;
    private static Typeface sMedium;

    private AppFonts() {
    }

    /** GitLab Sans, with its own italic and bold, for text drawn in code. */
    public static synchronized Typeface text(Context context) {
        if (sText == null) {
            sText = load(context, R.font.gitlab_sans, Typeface.DEFAULT);
        }
        return sText;
    }

    /** GitLab Sans in medium, for what was drawn in sans-serif-medium. */
    public static synchronized Typeface medium(Context context) {
        if (sMedium == null) {
            sMedium = load(context, R.font.gitlab_sans_medium,
                    Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        return sMedium;
    }

    private static Typeface load(Context context, @FontRes int font, Typeface fallback) {
        try {
            Typeface typeface = ResourcesCompat.getFont(context.getApplicationContext(), font);
            return typeface != null ? typeface : fallback;
        } catch (Resources.NotFoundException e) {
            return fallback;
        }
    }

    /**
     * A text appearance for a text view styled in code, in GitLab Sans: an appearance without
     * a font of its own puts Android's font back. For appearances in the regular text font.
     * The narrower titles' textScaleX too, which Android leaves out of a text appearance
     * (#379); an appearance without one leaves the view's as it is, as before.
     */
    public static void setTextAppearance(TextView view, @StyleRes int appearance) {
        TextViewCompat.setTextAppearance(view, appearance);
        Typeface current = view.getTypeface();
        view.setTypeface(text(view.getContext()),
                current != null ? current.getStyle() : Typeface.NORMAL);
        TypedArray a = view.getContext().obtainStyledAttributes(appearance, TEXT_SCALE_X);
        if (a.hasValue(0)) {
            view.setTextScaleX(a.getFloat(0, 1f));
        }
        a.recycle();
    }

    /**
     * Fixed-width text in a whole text view, as before GitLab Sans: a commit's message (#273),
     * a SHA, a diff's lines, a log. THE way to set it, in code once the view is made (#379).
     * Not app:fontFamily="monospace" in a layout: the theme's GitLab Sans, which AppCompat
     * also finds through the view's text appearance, arrives a moment after the view is made,
     * and AppCompat then puts it over a font given by name. Usernames in running text use
     * ApiHelpers.formatUsername.
     */
    public static void setMonospace(TextView view) {
        view.setTypeface(Typeface.MONOSPACE);
        // At full width, also in a list row, whose other text is narrower (RowText, #379)
        view.setTextScaleX(1f);
    }

    /**
     * The narrower width of a list row's text (RowText, #379), for a row's text view its
     * layout can't style, such as one in a layout a page shares. The value comes from the
     * style, the one place it's set.
     */
    public static void setRowText(TextView view) {
        setScaleFrom(view, R.style.RowText);
    }

    /**
     * A list row's title (TextAppearance.ItemTitle, as work item and merge request rows'), for
     * a row's title its layout can't style, such as one in a layout a page shares (#379).
     */
    public static void setRowTitle(TextView view) {
        setTextAppearance(view, R.style.TextAppearance_ItemTitle);
    }

    /**
     * A list row's info line under its title (RowInfoText, as work item and merge request
     * rows' "!47014 on group/project"), for one its layout can't style, such as one in a
     * layout a page shares or a view made in code (#379). Size and width come from the style,
     * the one place they're set.
     */
    public static void setRowInfoText(TextView view) {
        TypedArray a = view.getContext().obtainStyledAttributes(R.style.RowInfoText,
                TEXT_APPEARANCE);
        int appearance = a.getResourceId(0, 0);
        a.recycle();
        if (appearance != 0) setTextAppearance(view, appearance);
        setRowText(view);
    }

    /**
     * A page's text at full width (PageText, #379), for a list row's layout a page shows as
     * its own content, such as the merge request page's pipeline widget's job rows: the page
     * stays as it was. The value comes from the style, the one place it's set.
     */
    public static void setPageText(TextView view) {
        setScaleFrom(view, R.style.PageText);
    }

    private static void setScaleFrom(TextView view, @StyleRes int style) {
        TypedArray a = view.getContext().obtainStyledAttributes(style, TEXT_SCALE_X);
        view.setTextScaleX(a.getFloat(0, 1f));
        a.recycle();
    }

    /**
     * Fixed-width text inside other text: a username (ApiHelpers.formatUsername), a commit's
     * short ID. THE fixed-width span: at full width, also in a list row's narrower text (#379).
     * Not parcel-safe: a Spanned that is parceled (copied to the clipboard, saved in a
     * Bundle) comes back with a plain TypefaceSpan, fixed-width but without the full-width
     * reset.
     */
    public static TypefaceSpan monospaceSpan() {
        return new MonospaceSpan();
    }

    private static final class MonospaceSpan extends TypefaceSpan {
        MonospaceSpan() {
            super("monospace");
        }

        @Override
        public void updateDrawState(TextPaint paint) {
            super.updateDrawState(paint);
            paint.setTextScaleX(1f);
        }

        @Override
        public void updateMeasureState(TextPaint paint) {
            super.updateMeasureState(paint);
            paint.setTextScaleX(1f);
        }
    }

    /** GitLab Sans' faces for a page's CSS; the page names it with CSS_FAMILY. */
    public static String webFontFaceCss() {
        StringBuilder css = new StringBuilder();
        for (String[] face : WEB_FACES) {
            css.append("@font-face{font-family:'GitLab Sans';font-style:").append(face[1])
                    .append(";font-weight:").append(face[2]).append(";src:url('")
                    .append(WEB_URL_PREFIX).append(face[0])
                    .append(".ttf') format('truetype')}");
        }
        return css.toString();
    }

    /**
     * A GitLab Sans face for a web view, when {@code url} asks for one (webFontFaceCss);
     * otherwise null, for the web view to load it as before.
     */
    @Nullable
    public static WebResourceResponse webFontResponse(Context context, Uri url) {
        String address = url.toString();
        if (!address.startsWith(WEB_URL_PREFIX)) {
            return null;
        }
        for (int i = 0; i < WEB_FACES.length; i++) {
            if (!address.equals(WEB_URL_PREFIX + WEB_FACES[i][0] + ".ttf")) {
                continue;
            }
            try {
                // The page is of another origin, which may only use a font that allows it
                return new WebResourceResponse("font/ttf", null, 200, "OK",
                        Collections.singletonMap("Access-Control-Allow-Origin", "*"),
                        context.getResources().openRawResource(WEB_FACE_IDS[i]));
            } catch (Resources.NotFoundException e) {
                return null;
            }
        }
        return null;
    }
}
