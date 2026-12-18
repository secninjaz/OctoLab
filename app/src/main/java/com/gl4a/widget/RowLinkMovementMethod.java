package com.gl4a.widget;

import android.text.Layout;
import android.text.Spannable;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.MotionEvent;
import android.widget.TextView;

/**
 * Links inside a list row's text (#376): a tap on a link opens the link, any other tap on the
 * text goes to the row, so the whole row still opens its item. The plain LinkMovementMethod
 * keeps every touch on its text, so a row whose title has links couldn't be tapped there.
 */
public final class RowLinkMovementMethod extends LinkMovementMethod {
    private static RowLinkMovementMethod sInstance;

    public static RowLinkMovementMethod getInstance() {
        if (sInstance == null) sInstance = new RowLinkMovementMethod();
        return sInstance;
    }

    @Override
    public boolean onTouchEvent(TextView widget, Spannable buffer, MotionEvent event) {
        return linkAt(widget, buffer, event) && super.onTouchEvent(widget, buffer, event);
    }

    private static boolean linkAt(TextView widget, Spannable buffer, MotionEvent event) {
        Layout layout = widget.getLayout();
        if (layout == null) return false;
        int x = (int) event.getX() - widget.getTotalPaddingLeft() + widget.getScrollX();
        int y = (int) event.getY() - widget.getTotalPaddingTop() + widget.getScrollY();
        int line = layout.getLineForVertical(y);
        // Past the end of a line isn't on its last character
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return false;
        int offset = layout.getOffsetForHorizontal(line, x);
        return buffer.getSpans(offset, offset, ClickableSpan.class).length > 0;
    }
}
