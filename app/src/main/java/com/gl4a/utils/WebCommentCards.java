package com.gl4a.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.gl4a.R;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * THE comment card in a web view (#392): the web equivalent of the Discussion tab's card
 * (row_timeline_comment, CommentViewHolder), for pages that show comments among other content,
 * e.g. the diff viewer's line comments. A thread's notes share one card, as on the Discussion
 * tab: the first note's avatar beside the card, each reply's small avatar in its header; the
 * author's name in bold, the time (StringUtils.formatRelativeTime), the body as GitLab's stored
 * HTML (or the app's own rendering), and the reactions as the ReactionBar shows them. Same
 * sizes, gaps and colours as the native card (timeline dimens, timeline_card colours). Avatars
 * load at AvatarHandler.webAvatarUrl, answered by AvatarHandler through WebViewImages. The page
 * styles the body itself (its class is the caller's, e.g. the scoped MarkdownStyle look).
 */
public final class WebCommentCards {
    private WebCommentCards() {
    }

    /** The class of a thread: the avatar column and its card. */
    public static final String THREAD_CLASS = "note-thread";

    /** One note of a card. */
    public static final class Note {
        /** The note element's own attributes (id, onclick…), already escaped; may be empty. */
        public String attributes = "";
        /** Extra classes of the note element (e.g. "highlighted"); may be empty. */
        public String classes = "";
        public String avatarSrc;
        public String name;
        @Nullable
        public String time;
        /** The body, as HTML ready for the page. */
        public String bodyHtml;
        public final List<Reaction> reactions = new ArrayList<>();
        /**
         * Its note ID, in a card whose actions go to the page's {@link #BRIDGE} ({@link
         * #thread(Thread, String, Icons)}): the author's avatar and name, the ⋯ menu, the
         * reactions and the React button.
         */
        public long id;
        /** On a thread's first note: "Resolved … by …" (CommentViewHolder.resolvedText). */
        @Nullable
        public String resolved;
        /** Whether the React button follows the reactions, as the ReactionBar shows it. */
        public boolean canReact;
    }

    /**
     * A thread's card whose actions go to the app (#392): its notes, its key (the page's
     * element IDs: letters, digits, '-' and '_'), whether its replies are collapsed, and its
     * toggle on the first note ("7 replies · …" / "Collapse replies").
     */
    public static final class Thread {
        public String key;
        public final List<Note> notes = new ArrayList<>();
        public boolean collapsed;
        @Nullable
        public Toggle toggle;
    }

    /** A thread's toggle: its text and, while collapsed, its reply authors' avatars. */
    public static final class Toggle {
        public String text;
        public final List<String> avatarSrcs = new ArrayList<>();
    }

    /** The card's icons, as pictures in the page ({@link ReactionIcons}): ⋯ and the chevron. */
    public static final class Icons {
        public final String overflow;
        public final String chevron;

        public Icons(String overflow, String chevron) {
            this.overflow = overflow;
            this.chevron = chevron;
        }

        public static Icons of(ReactionIcons icons) {
            return new Icons(icons.of(R.drawable.overflow, false),
                    icons.of(R.drawable.chevron_down, false));
        }
    }

    /**
     * The page's object the cards' actions call (DiffViewerActivity's): author(note),
     * menu(note), reaction(note, content), react(note), toggle(thread), line(index).
     */
    public static final String BRIDGE = "OctolabNotes";

    /** A reaction chip, as the ReactionBar shows it. */
    public static final class Reaction {
        public final String content;
        public final String iconSrc;
        public final int count;
        /** The viewer's own: in the accent colour, as the bar shows it. */
        public final boolean own;

        public Reaction(String content, String iconSrc, int count, boolean own) {
            this.content = content;
            this.iconSrc = iconSrc;
            this.count = count;
            this.own = own;
        }
    }

    /** The card's colours and text sizes, as CSS values. */
    public static final class Style {
        final String cardBackground;
        final String cardStroke;
        final String text;
        final String secondaryText;
        final String accent;
        final String nameSize;
        final String timeSize;

        public Style(String cardBackground, String cardStroke, String text,
                String secondaryText, String accent, String nameSize, String timeSize) {
            this.cardBackground = cardBackground;
            this.cardStroke = cardStroke;
            this.text = text;
            this.secondaryText = secondaryText;
            this.accent = accent;
            this.nameSize = nameSize;
            this.timeSize = timeSize;
        }

        /** The native card's, in {@code context}'s theme. */
        public static Style of(Context context) {
            return of(context, MarkdownStyle.of(context));
        }

        /** {@link #of(Context)}, with the page's MarkdownStyle already made for its theme. */
        public static Style of(Context context, MarkdownStyle markdown) {
            float density = context.getResources().getDisplayMetrics().density;
            float scaled = context.getResources().getDisplayMetrics().scaledDensity;
            return new Style(
                    css(ContextCompat.getColor(context, R.color.timeline_card_bg)),
                    css(ContextCompat.getColor(context, R.color.timeline_card_stroke)),
                    css(markdown.text),
                    css(UiUtils.resolveColor(context, android.R.attr.textColorSecondary)),
                    css(UiUtils.resolveColor(context, androidx.appcompat.R.attr.colorAccent)),
                    // textAppearanceSmall, the name's; TextAppearance.VerySmall (12sp), the time's
                    px(markdown.bodyTextPx / density),
                    px(12 * scaled / density));
        }
    }

    /**
     * The cards' style: sizes and gaps as row_timeline_comment's (24dp avatar 10dp down, 8dp
     * to the card, 12dp inside it, 20dp reply avatars 8dp from the name, 8dp between name and
     * time, 6dp above the body), the card's colours, 8dp corners, and the notes of a thread
     * one under the other in it, a line between them as the card's segments draw it.
     */
    public static String css(Style s) {
        return "." + THREAD_CLASS + "{display:flex;align-items:flex-start;white-space:normal"
                + ";line-height:normal}"
                + ".note-avatar{flex:none;width:24px!important;height:24px!important"
                + ";margin-top:10px;border-radius:50%}"
                + ".note-card{flex:1;min-width:0;margin-left:8px;background:" + s.cardBackground
                + ";border:1px solid " + s.cardStroke + ";border-radius:8px;overflow:hidden}"
                + ".note-card>.note{padding:12px}"
                + ".note-card>.note+.note{border-top:1px solid " + s.cardStroke + "}"
                + ".note-header{display:flex;align-items:center}"
                + ".note-reply-avatar{flex:none;width:20px!important;height:20px!important"
                + ";margin-right:8px;border-radius:50%}"
                + ".note-author{min-width:0;font-weight:bold;font-size:" + s.nameSize
                + ";color:" + s.text + ";overflow:hidden;display:-webkit-box"
                + ";-webkit-line-clamp:2;-webkit-box-orient:vertical}"
                + ".note-time{flex:none;margin-left:8px;font-size:" + s.timeSize
                + ";color:" + s.secondaryText + "}"
                + ".note-card .note-body{margin-top:6px}"
                + ".note-reactions{display:flex;flex-wrap:wrap;margin:2px 0 -8px -8px}"
                + ".note-reaction{display:inline-flex;align-items:center;padding:8px"
                + ";font-size:" + s.nameSize + ";color:" + s.secondaryText + "}"
                + ".note-reaction.own{color:" + s.accent + "}"
                + ".note-reaction>img{width:18px!important;height:18px!important"
                + ";margin-right:4px}"
                // The actions of a card that has them (#392), as the native card's
                + ".note-menu{flex:none;margin-left:auto;margin-right:-6px;padding-left:8px"
                + ";display:flex;align-items:center}"
                + ".note-menu>img{width:24px!important;height:24px!important}"
                + ".note-resolved{margin-top:2px;font-size:" + s.timeSize + ";color:"
                + s.secondaryText + "}"
                + ".note-resolved:empty,.note-reactions:empty,.note-toggle:empty{display:none}"
                + ".note-react{display:inline-flex;align-items:center;padding:8px}"
                + ".note-react>img{width:18px!important;height:18px!important}"
                + ".note-toggle{display:flex;align-items:center;padding:0 12px 12px 8px"
                + ";margin-top:-4px;font-size:" + s.nameSize + ";color:" + s.secondaryText + "}"
                + ".note-chevron{flex:none;width:20px!important;height:20px!important}"
                + "." + THREAD_CLASS + ".collapsed .note-chevron{transform:rotate(-90deg)}"
                + "." + THREAD_CLASS + ".collapsed .note-reply{display:none}"
                + ".note-toggle-avatars{display:flex;margin-left:4px}"
                + ".note-toggle-avatars>img{width:18px!important;height:18px!important"
                + ";border-radius:50%;margin-left:-4px}"
                + ".note-toggle-avatars>img:first-child{margin-left:0}"
                + ".note-toggle-text{flex:1;min-width:0;margin-left:6px;overflow:hidden"
                + ";display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical}"
                + ".note-card>.note-toggle+.note{border-top:1px solid " + s.cardStroke + "}";
    }

    /**
     * A thread's card whose actions go to the app's {@link #BRIDGE} (#392), as the Discussion
     * tab's card: the first note's avatar beside it, each reply's in its header; the author's
     * avatar and name, the ⋯ menu, each reaction and the React button, and the toggle, each
     * calling the app, which does what the Discussion tab does. Each part the app may change
     * has its own element ID ({@link #header}, {@link #reactions}, {@link #toggle}), so it's
     * changed without drawing the notes' bodies again.
     */
    public static String thread(Thread thread, String bodyClass, Icons icons) {
        if (thread.notes.isEmpty()) return "";
        String key = safe(thread.key);
        Note first = thread.notes.get(0);
        StringBuilder html = new StringBuilder();
        html.append("<div class=\"").append(THREAD_CLASS)
                .append(thread.collapsed ? " collapsed" : "").append("\" id=\"th")
                .append(key).append("\">")
                .append("<img class=\"note-avatar\" id=\"ta").append(key).append("\" src=\"")
                .append(escape(first.avatarSrc)).append("\" alt=\"\" onclick=\"")
                .append(call("author", first.id)).append("\">")
                .append("<div class=\"note-card\">");
        for (int i = 0; i < thread.notes.size(); i++) {
            Note note = thread.notes.get(i);
            html.append("<div class=\"note");
            if (i > 0) html.append(" note-reply");
            if (note.classes != null && !note.classes.isEmpty()) {
                html.append(' ').append(note.classes);
            }
            html.append("\" id=\"comment").append(note.id).append('"');
            if (note.attributes != null && !note.attributes.isEmpty()) {
                html.append(' ').append(note.attributes);
            }
            html.append("><div class=\"note-header\" id=\"nh").append(note.id).append("\">")
                    .append(header(note, i > 0, icons)).append("</div>");
            if (i == 0) {
                html.append("<div class=\"note-resolved\" id=\"nr").append(note.id)
                        .append("\">").append(escape(note.resolved)).append("</div>");
            }
            html.append("<div class=\"").append(bodyClass).append("\">")
                    .append(note.bodyHtml != null ? note.bodyHtml : "").append("</div>")
                    .append("<div class=\"note-reactions\" id=\"rx").append(note.id)
                    .append("\">").append(reactions(note, icons)).append("</div></div>");
            if (i == 0) {
                html.append("<div class=\"note-toggle\" id=\"tg").append(key)
                        .append("\" onclick=\"").append(call("toggle", key)).append("\">")
                        .append(toggle(thread.toggle, icons)).append("</div>");
            }
        }
        return html.append("</div></div>").toString();
    }

    /** A note's header: the reply's avatar, the author's name, the time, and ⋯. */
    public static String header(Note note, boolean reply, Icons icons) {
        StringBuilder html = new StringBuilder();
        String author = call("author", note.id);
        if (reply) {
            html.append("<img class=\"note-reply-avatar\" src=\"")
                    .append(escape(note.avatarSrc)).append("\" alt=\"\" onclick=\"")
                    .append(author).append("\">");
        }
        html.append("<span class=\"note-author\" onclick=\"").append(author).append("\">")
                .append(escape(note.name)).append("</span>");
        if (note.time != null) {
            html.append("<span class=\"note-time\">").append(escape(note.time))
                    .append("</span>");
        }
        return html.append("<span class=\"note-menu\" onclick=\"")
                .append(call("menu", note.id)).append("\"><img src=\"")
                .append(escape(icons.overflow)).append("\" alt=\"\"></span>").toString();
    }

    /** A note's reactions, each one tappable, and the React button after them. */
    public static String reactions(Note note, Icons icons) {
        if (note.reactions.isEmpty()) return "";
        StringBuilder html = new StringBuilder();
        for (Reaction reaction : note.reactions) {
            html.append("<span class=\"note-reaction").append(reaction.own ? " own" : "")
                    .append("\" title=\"").append(escape(reaction.content))
                    .append("\" onclick=\"").append(call("reaction", note.id, reaction.content))
                    .append("\"><img src=\"").append(escape(reaction.iconSrc))
                    .append("\" alt=\"").append(escape(reaction.content)).append("\">")
                    .append(reaction.count).append("</span>");
        }
        if (note.canReact) {
            html.append("<span class=\"note-react\" onclick=\"").append(call("react", note.id))
                    .append("\"><img src=\"").append(escape(icons.overflow))
                    .append("\" alt=\"\"></span>");
        }
        return html.toString();
    }

    /** A thread's toggle ({@link Toggle}); nothing for a thread without replies. */
    public static String toggle(@Nullable Toggle toggle, Icons icons) {
        if (toggle == null) return "";
        StringBuilder html = new StringBuilder("<img class=\"note-chevron\" src=\"")
                .append(escape(icons.chevron)).append("\" alt=\"\">");
        if (!toggle.avatarSrcs.isEmpty()) {
            html.append("<span class=\"note-toggle-avatars\">");
            for (String src : toggle.avatarSrcs) {
                html.append("<img src=\"").append(escape(src)).append("\" alt=\"\">");
            }
            html.append("</span>");
        }
        return html.append("<span class=\"note-toggle-text\">").append(escape(toggle.text))
                .append("</span>").toString();
    }

    /**
     * The page's functions the app changes a card's parts with ({@link #setScript}, {@link
     * #collapseScript}).
     */
    public static final String SCRIPT = "window.octolabSet=function(id,html){"
            + "var e=document.getElementById(id);if(e)e.innerHTML=html;};"
            + "window.octolabCollapse=function(key,on){"
            + "var e=document.getElementById('th'+key);if(e)e.classList.toggle('collapsed',on);};";

    /** Script: the page's element {@code id} gets {@code html} as its content. */
    public static String setScript(String id, String html) {
        return "window.octolabSet&&octolabSet(" + org.json.JSONObject.quote(id) + ","
                + org.json.JSONObject.quote(html) + ");";
    }

    /** Script: thread {@code key}'s replies collapsed or shown. */
    public static String collapseScript(String key, boolean collapsed) {
        return "window.octolabCollapse&&octolabCollapse(" + org.json.JSONObject.quote(safe(key))
                + "," + collapsed + ");";
    }

    /** What an action's tap does: the app's {@link #BRIDGE} called, the tap going no further. */
    static String call(String method, Object... args) {
        StringBuilder script = new StringBuilder("event.stopPropagation();").append(BRIDGE)
                .append('.').append(method).append('(');
        for (int i = 0; i < args.length; i++) {
            if (i > 0) script.append(',');
            script.append('\'').append(safe(String.valueOf(args[i]))).append('\'');
        }
        return script.append(')').toString();
    }

    /** {@code text} with only what's safe in an element ID and a script's quotes. */
    public static String safe(@Nullable String text) {
        return text == null ? "" : text.replaceAll("[^A-Za-z0-9_+\\-]", "");
    }

    /**
     * A thread's card, its notes in order (the first one's avatar beside the card, each
     * reply's in its header); the body in an element of class {@code bodyClass}.
     */
    public static String thread(List<Note> notes, String bodyClass) {
        StringBuilder html = new StringBuilder();
        if (notes.isEmpty()) return "";
        html.append("<div class=\"").append(THREAD_CLASS).append("\">")
                .append("<img class=\"note-avatar\" src=\"")
                .append(escape(notes.get(0).avatarSrc)).append("\" alt=\"\">")
                .append("<div class=\"note-card\">");
        for (int i = 0; i < notes.size(); i++) {
            Note note = notes.get(i);
            html.append("<div class=\"note");
            if (i > 0) html.append(" note-reply");
            if (note.classes != null && !note.classes.isEmpty()) {
                html.append(' ').append(note.classes);
            }
            html.append('"');
            if (note.attributes != null && !note.attributes.isEmpty()) {
                html.append(' ').append(note.attributes);
            }
            html.append("><div class=\"note-header\">");
            if (i > 0) {
                html.append("<img class=\"note-reply-avatar\" src=\"")
                        .append(escape(note.avatarSrc)).append("\" alt=\"\">");
            }
            html.append("<span class=\"note-author\">").append(escape(note.name))
                    .append("</span>");
            if (note.time != null) {
                html.append("<span class=\"note-time\">").append(escape(note.time))
                        .append("</span>");
            }
            html.append("</div><div class=\"").append(bodyClass).append("\">")
                    .append(note.bodyHtml != null ? note.bodyHtml : "").append("</div>");
            if (!note.reactions.isEmpty()) {
                html.append("<div class=\"note-reactions\">");
                for (Reaction reaction : note.reactions) {
                    html.append("<span class=\"note-reaction").append(reaction.own ? " own" : "")
                            .append("\" title=\"").append(escape(reaction.content))
                            .append("\"><img src=\"").append(escape(reaction.iconSrc))
                            .append("\" alt=\"").append(escape(reaction.content)).append("\">")
                            .append(reaction.count).append("</span>");
                }
                html.append("</div>");
            }
            html.append("</div>");
        }
        return html.append("</div></div>").toString();
    }

    /**
     * The ReactionBar's icons as the page shows them, made once per page: each icon in the
     * bar's colour (secondary text, the accent for the viewer's own), as a picture in the page
     * itself, so nothing is asked for.
     */
    public static final class ReactionIcons {
        private final Context mContext;
        private final Map<String, String> mMade = new HashMap<>();

        public ReactionIcons(Context context) {
            mContext = context;
        }

        public String of(@androidx.annotation.DrawableRes int icon, boolean own) {
            String key = icon + (own ? "o" : "");
            String made = mMade.get(key);
            if (made == null) {
                made = render(icon, own);
                mMade.put(key, made);
            }
            return made;
        }

        private String render(int icon, boolean own) {
            Drawable drawable = ContextCompat.getDrawable(mContext, icon);
            if (drawable == null) return "";
            drawable = drawable.mutate();
            drawable.setTint(UiUtils.resolveColor(mContext, own
                    ? androidx.appcompat.R.attr.colorAccent
                    : android.R.attr.textColorSecondary));
            int width = Math.max(drawable.getIntrinsicWidth(), 1);
            int height = Math.max(drawable.getIntrinsicHeight(), 1);
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            drawable.setBounds(0, 0, width, height);
            drawable.draw(new Canvas(bitmap));
            java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, png);
            return "data:image/png;base64," + android.util.Base64.encodeToString(
                    png.toByteArray(), android.util.Base64.NO_WRAP);
        }
    }

    static String escape(@Nullable String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    private static String css(@ColorInt int color) {
        return String.format(Locale.ROOT, "rgba(%d,%d,%d,%.3f)", Color.red(color),
                Color.green(color), Color.blue(color), Color.alpha(color) / 255f);
    }

    private static String px(float value) {
        return String.format(Locale.ROOT, "%.1fpx", value);
    }
}
