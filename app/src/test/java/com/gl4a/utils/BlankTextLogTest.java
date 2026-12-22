package com.gl4a.utils;

import org.junit.Test;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The debug log's blank-row line (#376) keeps no screen alive: what it remembers for a text
 * view (a weak key) holds nothing that reaches back to the screen, or the view would never
 * be let go and every timeline screen would leak while the log is on.
 */
public class BlankTextLogTest {

    @Test
    public void rowHoldsNoStrongReference() {
        Set<Class<?>> allowed = new HashSet<>(Arrays.asList(String.class, long.class,
                int.class, boolean.class, WeakReference.class));
        for (Field field : BlankTextLog.Row.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
            assertTrue("Row." + field.getName() + " is a " + field.getType().getName()
                    + ", which may hold the screen", allowed.contains(field.getType()));
        }
    }

    @Test
    public void eventRow_hasNoGetter_andSaysItsTextIsBuiltLocally() throws Exception {
        BlankTextLog.Row row = new BlankTextLog.Row("state event", 3637, 6, false, null);
        assertEquals(null, getterRef(row));
        assertEquals(BlankTextLog.FROM_EVENT, row.shownFrom());
    }

    @Test
    public void noteRow_whoseGetterWasCollected_saysSo() throws Exception {
        BlankTextLog.Row row = new BlankTextLog.Row("system note", 45249, 290, false, null);
        // As once the screen's getter has been collected: its reference cleared
        Field getter = BlankTextLog.Row.class.getDeclaredField("getter");
        getter.setAccessible(true);
        getter.set(row, new WeakReference<HttpImageGetter>(null));
        assertEquals(BlankTextLog.FROM_GETTER_GONE, row.shownFrom());
    }

    private static Object getterRef(BlankTextLog.Row row) throws Exception {
        Field getter = BlankTextLog.Row.class.getDeclaredField("getter");
        getter.setAccessible(true);
        return getter.get(row);
    }

    /** LogRedactorTest's samples are written out as plain text (CI builds that test alone);
     *  they must stay what line() writes (#376). */
    @Test
    public void redactorSamples_areWhatLineWrites() {
        assertEquals("blank row: system note 45249, source 290 chars, shown 0 chars, from stored HTML",
                BlankTextLog.line("system note", 45249, 290, 0, HttpImageGetter.FROM_STORED));
        assertEquals("blank row: state event 3637, source 6 chars, shown 1 chars, from built locally",
                BlankTextLog.line("state event", 3637, 6, 1, BlankTextLog.FROM_EVENT));
        assertEquals("blank row: comment 44946, source 50 chars, shown 0 chars, from kept rendering",
                BlankTextLog.line("comment", 44946, 50, 0, HttpImageGetter.FROM_KEPT));
        assertEquals("blank row: system note 44949, source 292 chars, shown 0 chars, from render failed",
                BlankTextLog.line("system note", 44949, 292, 0, HttpImageGetter.FROM_FAILED));
    }
}
