package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** A reaction GitLab says is there already counts as added, as in 1.6.6 (#378). */
public class ReactionAlreadyTakenTest {
    @Test
    public void alreadyTaken__done() {
        assertTrue(ApiHelpers.isAlreadyTaken(404, "404 Award Emoji Name has already been taken"));
        assertTrue(ApiHelpers.isAlreadyTaken(422, "Name has already been taken"));
    }

    @Test
    public void otherRefusals__shown() {
        assertFalse(ApiHelpers.isAlreadyTaken(404, "404 Not found"));
        assertFalse(ApiHelpers.isAlreadyTaken(403, "Name has already been taken"));
        assertFalse(ApiHelpers.isAlreadyTaken(404, null));
    }
}
