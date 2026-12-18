package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * How the action_name GitLab sends with an event is read (#377), with values from
 * app/models/event.rb and gitlab.com's events (e.g. {"action_name":"accepted",
 * "target_type":"MergeRequest"} for a merge). Plain JUnit, no Android.
 */
public class EventActionsTest {

    @Test
    public void merge__acceptedAsGitLabSendsIt_andMerged() {
        assertEquals(EventActions.Kind.MERGED, EventActions.kind("accepted"));
        assertEquals(EventActions.Kind.MERGED, EventActions.kind("merged"));
        assertTrue(EventActions.isMerged("accepted"));
        assertFalse(EventActions.isMerged("opened"));
    }

    @Test
    public void everyGitLabAction__known() {
        assertEquals(EventActions.Kind.OPENED, EventActions.kind("opened"));
        assertEquals(EventActions.Kind.CREATED, EventActions.kind("created"));
        assertEquals(EventActions.Kind.CREATED, EventActions.kind("added"));
        assertEquals(EventActions.Kind.IMPORTED, EventActions.kind("imported"));
        assertEquals(EventActions.Kind.UPDATED, EventActions.kind("updated"));
        assertEquals(EventActions.Kind.CLOSED, EventActions.kind("closed"));
        assertEquals(EventActions.Kind.REOPENED, EventActions.kind("reopened"));
        assertEquals(EventActions.Kind.APPROVED, EventActions.kind("approved"));
        assertEquals(EventActions.Kind.COMMENTED, EventActions.kind("commented on"));
        assertEquals(EventActions.Kind.COMMENTED, EventActions.kind("commented"));
        assertEquals(EventActions.Kind.PUSHED, EventActions.kind("pushed to"));
        assertEquals(EventActions.Kind.PUSHED, EventActions.kind("pushed new"));
        assertEquals(EventActions.Kind.JOINED, EventActions.kind("joined"));
        assertEquals(EventActions.Kind.LEFT, EventActions.kind("left"));
        assertEquals(EventActions.Kind.EXPIRED,
                EventActions.kind("removed due to membership expiration from"));
        assertEquals(EventActions.Kind.EXPIRED, EventActions.kind("expired"));
        assertEquals(EventActions.Kind.DESTROYED, EventActions.kind("destroyed"));
        assertEquals(EventActions.Kind.DESTROYED, EventActions.kind("deleted"));
        assertEquals(EventActions.Kind.DESTROYED, EventActions.kind("removed"));
        assertEquals(EventActions.Kind.TRANSFERRED, EventActions.kind("transferred"));
    }

    // gitlab.com: {"action_name":"deleted","push_data":{"action":"removed","ref_type":"branch"}}
    @Test
    public void pushAction__removedAsGitLabSendsIt() {
        assertTrue(EventActions.isRefRemoved("removed"));
        assertTrue(EventActions.isRefRemoved("deleted"));
        assertFalse(EventActions.isRefRemoved("pushed"));
        assertTrue(EventActions.isRefCreated("created"));
        assertFalse(EventActions.isRefCreated("pushed"));
        assertFalse(EventActions.isRefCreated(null));
    }

    @Test
    public void unknownOrNone__other_readable() {
        assertEquals(EventActions.Kind.OTHER, EventActions.kind("archived"));
        assertEquals(EventActions.Kind.OTHER, EventActions.kind(null));
        assertEquals("Some new action", EventActions.sentence("some_new_action"));
        assertEquals("Commented on", EventActions.sentence("commented on"));
        assertEquals("", EventActions.sentence(null));
        assertEquals("", EventActions.sentence(" "));
    }
}
