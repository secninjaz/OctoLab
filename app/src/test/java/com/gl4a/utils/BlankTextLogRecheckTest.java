package com.gl4a.utils;

import android.os.Looper;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.fragment.app.FragmentActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.LooperMode;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A row seen blank while nothing is rendered for it yet is looked at again 10 s later and
 * logged then if it's still so (#376): that may be what a phone showed. One that rendered
 * meanwhile, or whose view shows another note by then, isn't logged.
 */
@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class BlankTextLogRecheckTest {
    /** A row whose origin the test sets, as a note's getter would report it. */
    private static final class TestRow extends BlankTextLog.Row {
        String from = HttpImageGetter.FROM_NONE;

        TestRow(String kind, long id) {
            super(kind, id, 290, false, null);
        }

        @Override
        String shownFrom() {
            return from;
        }
    }

    private TextView mView;

    @Before
    public void setUp() {
        DebugLogger.get().setEnabled(true);
        FragmentActivity activity = Robolectric.buildActivity(FragmentActivity.class)
                .setup().get();
        FrameLayout root = new FrameLayout(activity);
        mView = new TextView(activity);
        root.addView(mView);
        activity.setContentView(root);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        DebugLogger.get().setEnabled(false);
    }

    private static String log() throws Exception {
        // Lines are written off the main thread
        for (int i = 0; i < 50; i++) {
            Thread.sleep(10);
        }
        return DebugLogger.get().getText();
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) n++;
        return n;
    }

    private void later(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    @Test
    public void stillNotRendered_isLoggedOnce_afterTheDelay() throws Exception {
        BlankTextLog.watchRow(mView, new TestRow("system note", 910001));
        BlankTextLog.check(mView);
        BlankTextLog.check(mView);
        assertEquals(0, count(log(), "system note 910001"));
        later(BlankTextLog.RECHECK_DELAY_MS + 100);
        String log = log();
        assertEquals(log, 1, count(log, "blank row: system note 910001, source 290 chars,"
                + " shown 0 chars, from " + BlankTextLog.FROM_STUCK));
        // Seen blank again: not logged again
        BlankTextLog.check(mView);
        later(BlankTextLog.RECHECK_DELAY_MS + 100);
        assertEquals(1, count(log(), "system note 910001"));
    }

    @Test
    public void renderedMeanwhile_isNotLogged() throws Exception {
        TestRow row = new TestRow("system note", 910002);
        BlankTextLog.watchRow(mView, row);
        BlankTextLog.check(mView);
        row.from = HttpImageGetter.FROM_STORED;
        mView.setText("Ghost User changed this line");
        later(BlankTextLog.RECHECK_DELAY_MS + 100);
        assertEquals(0, count(log(), "910002"));
    }

    @Test
    public void viewShowingAnotherNoteSince_isNotLoggedForItsOldOne() throws Exception {
        BlankTextLog.watchRow(mView, new TestRow("system note", 910003));
        BlankTextLog.check(mView);
        // Bound to another note, also still on its way, before the look again
        BlankTextLog.watchRow(mView, new TestRow("system note", 910004));
        later(BlankTextLog.RECHECK_DELAY_MS + 100);
        assertEquals(0, count(log(), "910003"));
    }

    @Test
    public void recheckHoldsNoStrongReference() {
        Set<Class<?>> allowed = new HashSet<>(Arrays.asList(String.class, long.class,
                WeakReference.class));
        for (Field field : BlankTextLog.Recheck.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
            assertTrue("Recheck." + field.getName() + " is a " + field.getType().getName(),
                    allowed.contains(field.getType()));
        }
    }
}
