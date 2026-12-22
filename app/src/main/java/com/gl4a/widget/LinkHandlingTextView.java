package com.gl4a.widget;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.net.Uri;
import android.text.Layout;
import android.text.Selection;
import android.text.Spannable;
import android.text.method.LinkMovementMethod;
import android.text.method.MovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.utils.IntentUtils;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.fragment.app.FragmentActivity;

public class LinkHandlingTextView extends AppCompatTextView {

    private static final LinkMovementMethod CHECKING_LINK_METHOD = new LinkMovementMethod() {
        @Override
        public boolean onTouchEvent(@NonNull TextView widget,
                @NonNull Spannable buffer, @NonNull MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_UP
                    && openOwnInstanceLink(widget, buffer, event)) {
                return true;
            }
            try {
                return super.onTouchEvent(widget, buffer, event);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(widget.getContext(), R.string.link_not_openable, Toast.LENGTH_LONG)
                        .show();
                return true;
            } catch (SecurityException e) {
                // some apps have intent filters set for the VIEW action for
                // internal, non-exported activities
                // -> ignore
                return true;
            }
        }
    };

    /**
     * A link Android made from plain text (autoLink: a project's URL, a profile's website, a
     * commit message) to a server the user has an account on: opened as links in rendered text
     * are, keeping the active account. Android would otherwise hand it back to the app as a link
     * from another app, which asks which account to use (#332). Other links open as before.
     */
    private static boolean openOwnInstanceLink(TextView widget, Spannable buffer,
            MotionEvent event) {
        Layout layout = widget.getLayout();
        if (layout == null) return false;
        int x = (int) event.getX() - widget.getTotalPaddingLeft() + widget.getScrollX();
        int y = (int) event.getY() - widget.getTotalPaddingTop() + widget.getScrollY();
        int offset = layout.getOffsetForHorizontal(layout.getLineForVertical(y), x);
        URLSpan[] spans = buffer.getSpans(offset, offset, URLSpan.class);
        if (spans.length == 0) return false;
        Uri uri = Uri.parse(spans[0].getURL());
        if (!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme())) return false;
        if (Gl4Application.get().getLoginsForInstanceHost(uri.getHost()).isEmpty()) return false;
        FragmentActivity activity = IntentUtils.findActivity(widget.getContext());
        if (activity == null) return false;
        Selection.removeSelection(buffer);
        IntentUtils.openLinkInternallyOrExternally(activity, uri);
        return true;
    }

    public LinkHandlingTextView(Context context) {
        super(context, null);
    }

    public LinkHandlingTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initAttributes(context, attrs, 0);
    }

    public LinkHandlingTextView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        initAttributes(context, attrs, defStyle);
    }

    private void initAttributes(Context context, AttributeSet attrs, int defStyle) {
        Resources.Theme theme = context.getTheme();
        boolean needsLinkHandling = false;

        // If text is selectable, TextView.onTouchEvent() triggers a link click action,
        // which might cause double link open actions. Since we don't need auto-linkification
        // (we install our own movement method), just turn off auto-installation of
        // LinkMovementMethod
        setLinksClickable(false);

        TypedArray a = theme.obtainStyledAttributes(attrs, R.styleable.LinkHandlingTextView, defStyle, 0);
        for (int i = 0; i < a.getIndexCount(); i++) {
            int attr = a.getIndex(i);
            if (attr == R.styleable.LinkHandlingTextView_needsLinkHandling) {
                needsLinkHandling = a.getBoolean(attr, false);
            }
        }
        a.recycle();

        boolean isAutoLinkEnabled = getAutoLinkMask() > 0;
        if (needsLinkHandling || isAutoLinkEnabled) {
            setMovementMethod(CHECKING_LINK_METHOD);
        }
    }

    // workaround for https://code.google.com/p/android/issues/detail?id=208169
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (isTextSelectable() && isEnabled()) {
            MovementMethod method = getMovementMethod();
            setMovementMethod(null);
            setMovementMethod(method);
        }
    }

    /**
     * A tap on a link (an image in a comment, a video, any link) opens it without first
     * focusing the text (#378, as in 567646d0, which a device showed works): focus is what
     * lets the text ask its parents to scroll (see {@link #requestRectangleOnScreen}), and on
     * a link it would ask to show the whole line of the link, for a picture its full height.
     * A long press still selects text as before.
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (mLinkMenuShown && (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL)) {
            // The touch whose long press showed a link's actions (#398) ends as cancelled:
            // it doesn't also open the link (the movement method opens it on the touch's end),
            // and the link's press highlight goes
            mLinkMenuShown = false;
            CharSequence text = getText();
            if (text instanceof Spannable) Selection.removeSelection((Spannable) text);
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            try {
                super.onTouchEvent(cancel);
            } finally {
                cancel.recycle();
            }
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP && !isFocused()
                && isFocusableInTouchMode() && isOnLink(event)) {
            setFocusableInTouchMode(false);
            try {
                return super.onTouchEvent(event);
            } finally {
                setFocusableInTouchMode(true);
            }
        }
        return super.onTouchEvent(event);
    }

    /** Whether {@code event} is on a link of the text. */
    private boolean isOnLink(MotionEvent event) {
        Layout layout = getLayout();
        CharSequence text = getText();
        if (layout == null || !(text instanceof Spannable)) return false;
        int x = (int) event.getX() - getTotalPaddingLeft() + getScrollX();
        int y = (int) event.getY() - getTotalPaddingTop() + getScrollY();
        int offset = layout.getOffsetForHorizontal(layout.getLineForVertical(y), x);
        return ((Spannable) text).getSpans(offset, offset, ClickableSpan.class).length > 0;
    }

    // The shared rule for the touch that gives the text focus (#378). Null while TextView's
    // constructor runs, which may already call the methods below (e.g. setText, focus)
    private final TouchScrollGuard mGuard =
            new TouchScrollGuard(this, TouchScrollGuard.APP_TEXT);

    // The touch under way's start, and whether its long press showed a link's actions (#398)
    private float mDownX;
    private float mDownY;
    private boolean mLinkMenuShown;

    /**
     * The text, focused by a touch (a long press, a tap), doesn't make the page scroll for that
     * touch (#378), by the rule all GitLab content shares ({@link TouchScrollGuard}).
     * Selectable text only asks its parents to scroll once it has focus
     * (TextView.bringPointIntoView: {@code if (requestRectWithoutFocus || isFocused())},
     * android14 TextView.java 11589-11606), from onPreDraw after any change of its selection
     * (8452-8474). Gaining focus sets one: the cursor at the touch, or the selection made
     * before it (Editor.onFocusChanged restores a selection set while unfocused, Editor.java
     * 1577-1613, which a link's press does, LinkMovementMethod.java 245 with TextView.java
     * 12509), and a long press takes focus itself (Editor.checkField, 2554-2560). The line
     * asked for then is the one under the finger, but for a picture it's its full height, and
     * a long press's word selection follows the finger (drag accelerator), so a scroll of the
     * page moved the selection across the text, which asked to scroll again. Lists and scroll
     * views don't scroll for the focus itself (TouchFocusLayoutManager,
     * TouchFocusNestedScrollView); this keeps the text from asking until that touch is over
     * and the next frame drawn. Later requests, e.g. dragging a selection handle to the edge
     * of the screen, scroll as before; so do those with a keyboard (not in touch mode).
     */
    @Override
    public boolean requestRectangleOnScreen(android.graphics.Rect rectangle, boolean immediate) {
        if (mGuard != null && !mGuard.allowsScroll("requestRectangleOnScreen")) return false;
        return super.requestRectangleOnScreen(rectangle, immediate);
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction,
            android.graphics.Rect previouslyFocusedRect) {
        // Before the text's own handling, which may already ask (deferred to its layout)
        if (focused) {
            if (com.gl4a.BuildConfig.DEBUG) {
                TouchScrollGuard.log(TouchScrollGuard.APP_TEXT + ": focus gained"
                        + (mGuard != null && mGuard.isTouching() ? " by touch" : ""));
            }
            if (mGuard != null) mGuard.hold("focus gained");
        }
        super.onFocusChanged(focused, direction, previouslyFocusedRect);
    }

    /**
     * The first long press on unfocused text selects, as the second does (#378): the text is
     * focused as the long press is recognised, before View's and Editor's own long-press
     * handling, so the selection always starts on focused text. It was focused inside
     * Editor.selectCurrentWordAndStartDrag (checkField, Editor.java 2554-2560), and on a merge
     * request's page the first long press selected nothing while the second, on focused text,
     * did. The focus comes during the touch, so the page still doesn't scroll for it.
     */
    @Override
    public boolean performLongClick() {
        if (com.gl4a.BuildConfig.DEBUG) {
            TouchScrollGuard.log(TouchScrollGuard.APP_TEXT + ": long press"
                    + (isFocused() ? " on focused text" : " on unfocused text"));
        }
        // A long press on a link with long-press actions, e.g. a commit link's "Copy short
        // ID" / "Copy full ID" (#398, LinkLongPress), shows them instead of selecting text;
        // elsewhere it selects as before. Only for a touch: the text isn't focused for it, so
        // it asks no scroll.
        if (mGuard != null && mGuard.isTouching()
                && LinkLongPress.showAt(this, mDownX, mDownY)) {
            mLinkMenuShown = true;
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            if (com.gl4a.BuildConfig.DEBUG) {
                TouchScrollGuard.log(TouchScrollGuard.APP_TEXT
                        + ": long press on a link, its actions shown");
            }
            return true;
        }
        if (!isFocused() && isTextSelectable() && isFocusableInTouchMode()
                && mGuard != null && mGuard.isTouching()) {
            requestFocus();
        }
        boolean handled = super.performLongClick();
        if (com.gl4a.BuildConfig.DEBUG) {
            TouchScrollGuard.log(TouchScrollGuard.APP_TEXT + ": long press "
                    + (hasSelection() ? "selected text" : "selected nothing")
                    + (isFocused() ? "" : ", not focused"));
        }
        return handled;
    }

    @Override
    protected void onDraw(android.graphics.Canvas canvas) {
        super.onDraw(canvas);
        if (mGuard != null) mGuard.afterDraw();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        // No touch end or draw comes any more to release a hold (#378)
        if (mGuard != null) mGuard.release("detached");
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        // Its window is gone (another screen on top, the app left): nothing to release a hold
        if (visibility == GONE && mGuard != null) mGuard.release("window gone");
    }

    @Override
    protected void onVisibilityChanged(@androidx.annotation.NonNull View changedView,
            int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE && mGuard != null) mGuard.release("no longer shown");
    }

    // workaround for https://code.google.com/p/android/issues/detail?id=191430
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (mGuard != null) mGuard.onTouchEvent(event);
        if (action == MotionEvent.ACTION_DOWN) {
            // Where a long press would be (#398): a long press needs the finger to stay put
            mDownX = event.getX();
            mDownY = event.getY();
            mLinkMenuShown = false;
        }
        int startSelection = getSelectionStart();
        int endSelection = getSelectionEnd();
        if (startSelection != endSelection && action == MotionEvent.ACTION_DOWN) {
            final CharSequence text = getText();
            setText(null);
            setText(text);
        }
        try {
            return super.dispatchTouchEvent(event);
        } finally {
            if (mGuard != null) mGuard.afterTouchEvent(event);
        }
    }
}
