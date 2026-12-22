package com.gl4a.utils;

import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Debug log only (#376): a line when a timeline row that should show text (a system note, a
 * resource event, a comment) is laid out showing blank text, as some history entries were on
 * a phone without a known cause. Only the row's kind, its note or event ID, the length of
 * the text it was made from, the length of the text shown and where that came from are
 * logged: no text, addresses or names. Changes nothing shown; does nothing while the debug
 * log is off. Main thread only.
 */
public final class BlankTextLog {
    /** Where an event's text comes from: made by the app from the event's values. */
    static final String FROM_EVENT = "built locally";
    /** The note's screen is gone, so where its text came from can't be told. */
    static final String FROM_GETTER_GONE = "getter gone";

    /**
     * What a text view shows, for the log. Holds nothing that reaches the screen: the text
     * view is a weak key of {@link #sRows}, and a strong reference to the screen from here
     * would keep it and its views for ever (#376).
     */
    static class Row {
        final String kind;
        final long id;
        final int sourceLength;
        final boolean needsSource;
        // Null for an event, whose text the app builds itself
        @Nullable final WeakReference<HttpImageGetter> getter;
        // When it was first seen blank with nothing rendered yet (uptime ms); 0: not yet
        long firstNoneAt;

        Row(String kind, long id, int sourceLength, boolean needsSource,
                @Nullable HttpImageGetter getter) {
            this.kind = kind;
            this.id = id;
            this.sourceLength = sourceLength;
            this.needsSource = needsSource;
            this.getter = getter != null ? new WeakReference<>(getter) : null;
        }

        String shownFrom() {
            if (getter == null) return FROM_EVENT;
            HttpImageGetter imageGetter = getter.get();
            return imageGetter != null ? imageGetter.shownFrom(id) : FROM_GETTER_GONE;
        }
    }

    private static final Map<TextView, Row> sRows = new WeakHashMap<>();
    // Each row logged once, so a blank row doesn't fill the log as it's laid out again
    private static final Set<String> sLogged = new HashSet<>();
    private static final int MAX_LOGGED = 500;

    private static final View.OnLayoutChangeListener CHECK =
            (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                    check((TextView) v);

    private BlankTextLog() {
    }

    /** Whether the debug log is on: callers do nothing for this log while it's off. */
    public static boolean on() {
        return DebugLogger.get().isEnabled();
    }

    /**
     * {@code view} now shows the row {@code kind} {@code id}, made from text of
     * {@code sourceLength} characters, its text from {@code getter} (null for an event,
     * built by the app). {@code needsSource}: the row is only expected to show text when its
     * source has some (a comment); else always (a system note, an event).
     */
    public static void watch(@NonNull TextView view, @NonNull String kind, long id,
            int sourceLength, boolean needsSource, @Nullable HttpImageGetter getter) {
        if (!DebugLogger.get().isEnabled()) {
            // Off: what the view showed before isn't kept
            sRows.remove(view);
            return;
        }
        watchRow(view, new Row(kind, id, sourceLength, needsSource, getter));
    }

    /** {@link #watch} with its row made. */
    static void watchRow(@NonNull TextView view, @NonNull Row row) {
        if (sRows.put(view, row) == null) {
            view.addOnLayoutChangeListener(CHECK);
        }
    }

    /** The length of the text a row is made from: its stored HTML's, else its text's. */
    public static int sourceLength(@Nullable String storedHtml, @Nullable String text) {
        if (storedHtml != null) return storedHtml.length();
        return text != null ? text.length() : 0;
    }

    /**
     * The row {@code view} shows, if the log is on and the row is shown blank when it should
     * show text; else null.
     */
    @Nullable
    private static Row blankRow(TextView view) {
        Row row = sRows.get(view);
        if (row == null || !DebugLogger.get().isEnabled() || !view.isShown()) return null;
        CharSequence text = view.getText();
        if (text != null && TextUtils.getTrimmedLength(text) > 0) return null;
        if (row.needsSource && row.sourceLength <= 0) return null;
        return row;
    }

    static void check(TextView view) {
        Row row = blankRow(view);
        if (row == null) return;
        String from = row.shownFrom();
        if (HttpImageGetter.FROM_NONE.equals(from)) {
            // Still being rendered: blank only for the moment before its text comes, so
            // looked at again later; logged only if it's still so then (STUCK). A note whose
            // rendering is given up says so (HttpImageGetter.FROM_FAILED), and is logged
            if (row.firstNoneAt == 0) row.firstNoneAt = android.os.SystemClock.uptimeMillis();
            if (sPending.put(view, Boolean.TRUE) == null) {
                view.postDelayed(new Recheck(view, row.kind, row.id), RECHECK_DELAY_MS);
            }
            return;
        }
        log(view, row, from);
    }

    private static void log(TextView view, Row row, String from) {
        String key = row.kind + row.id;
        if (sLogged.size() >= MAX_LOGGED || !sLogged.add(key)) return;
        CharSequence text = view.getText();
        DebugLogger.get().logInBackground("Text", line(row.kind, row.id, row.sourceLength,
                text != null ? text.length() : 0, from));
    }

    /** A row seen blank with nothing rendered yet, logged if it's still so this much later. */
    static final long RECHECK_DELAY_MS = 10_000;
    /** Where a row is still blank with nothing rendered, {@link #RECHECK_DELAY_MS} later. */
    static final String FROM_STUCK = "still not rendered after 10 s";
    // The views with a look again pending, so only one is posted for each
    private static final Map<TextView, Boolean> sPending = new WeakHashMap<>();

    /**
     * The look again at a row seen blank with nothing rendered: the view held weakly, and the
     * row it showed by its kind and ID only, so it holds nothing of the screen.
     */
    static final class Recheck implements Runnable {
        private final WeakReference<TextView> mView;
        private final String mKind;
        private final long mId;

        Recheck(TextView view, String kind, long id) {
            mView = new WeakReference<>(view);
            mKind = kind;
            mId = id;
        }

        @Override
        public void run() {
            TextView view = mView.get();
            if (view == null) return;
            sPending.remove(view);
            Row row = blankRow(view);
            // Shown again for another note or event since: not this one's to log
            if (row == null || row.id != mId || !row.kind.equals(mKind)) return;
            if (HttpImageGetter.FROM_NONE.equals(row.shownFrom())) {
                log(view, row, FROM_STUCK);
            }
        }
    }

    /**
     * The logged line, e.g. "blank row: system note 45249, source 290 chars, shown 0 chars,
     * from stored HTML".
     */
    static String line(String kind, long id, int sourceLength, int shownLength, String from) {
        return "blank row: " + kind + " " + id + ", source " + sourceLength + " chars, shown "
                + shownLength + " chars, from " + from;
    }
}
