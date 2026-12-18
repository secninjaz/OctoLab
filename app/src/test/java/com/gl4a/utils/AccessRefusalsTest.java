package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The app asks only what each account's access allows, once (#378). Plain JUnit. */
public class AccessRefusalsTest {

    @Test
    public void adminsOnly__askedOnlyForAnAdmin() {
        assertTrue(AccessRefusals.shouldAsk(true, true, false));
        assertFalse(AccessRefusals.shouldAsk(true, false, false));
        // Not known yet (no "who am I" answer since the update): not asked
        assertFalse(AccessRefusals.shouldAsk(true, null, false));
    }

    @Test
    public void refusedOnce__notAskedAgain() {
        assertFalse(AccessRefusals.shouldAsk(true, true, true));
        assertFalse(AccessRefusals.shouldAsk(false, null, true));
    }

    @Test
    public void forEveryone__asked() {
        assertTrue(AccessRefusals.shouldAsk(false, null, false));
        assertTrue(AccessRefusals.shouldAsk(false, false, false));
    }

    @Test
    public void refusals__401And403Only() {
        assertTrue(AccessRefusals.isRefusal(401));
        assertTrue(AccessRefusals.isRefusal(403));
        assertFalse(AccessRefusals.isRefusal(404));
        assertFalse(AccessRefusals.isRefusal(500));
        assertFalse(AccessRefusals.isRefusal(429));
    }

    @Test
    public void groupEpics__byTopLevelGroup() {
        assertEquals("group_epics:parent", AccessRefusals.groupEpics("Parent/child/grand"));
        assertEquals("group_epics:solo", AccessRefusals.groupEpics("solo"));
    }
}
