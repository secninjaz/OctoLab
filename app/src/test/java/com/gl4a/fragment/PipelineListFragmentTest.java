package com.gl4a.fragment;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A pipelines tab asks GitLab once, and only while it's the shown tab (#372): opened on a
 * link's tab, the first tab, resumed for a moment before the pager moves on, no longer is
 * when its deferred start runs, so it doesn't ask. Plain JUnit: no Android.
 */
public class PipelineListFragmentTest {

    @Test
    public void shouldStart__onlyTheShownTabThatHasntAsked() {
        assertTrue(PipelineListFragment.shouldStart(false, true));
        // Moved past before its start ran (a link's other tab): no request
        assertFalse(PipelineListFragment.shouldStart(false, false));
        // Already asked (shown before, or turned): never again by itself
        assertFalse(PipelineListFragment.shouldStart(true, true));
        assertFalse(PipelineListFragment.shouldStart(true, false));
    }
}
