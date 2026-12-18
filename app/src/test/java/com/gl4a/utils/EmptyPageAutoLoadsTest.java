package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The limit on what a list loads by itself (#377): every page loaded without your scroll
 * counts, whatever it showed; at most 3, then it waits for your scroll, which loads one page
 * and up to 3 more by themselves. Plain JUnit.
 */
public class EmptyPageAutoLoadsTest {

    @Test
    public void atMostThree_byItself_whateverTheyShowed() {
        EmptyPageAutoLoads loads = new EmptyPageAutoLoads();
        loads.reset();
        // Pages with one or two rows count as much as empty ones
        assertTrue(loads.mayLoad());
        assertTrue(loads.mayLoad());
        assertTrue(loads.mayLoad());
        assertFalse(loads.mayLoad());
        assertFalse(loads.mayLoad());
    }

    @Test
    public void yourScroll_loadsOne_thenThreeMoreByThemselves() {
        EmptyPageAutoLoads loads = new EmptyPageAutoLoads();
        for (int i = 0; i < 3; i++) loads.mayLoad();
        assertFalse(loads.mayLoad());
        loads.scrolled();
        assertTrue(loads.hasScrolled());
        // Yours
        assertTrue(loads.mayLoad());
        assertFalse(loads.hasScrolled());
        // Then three by themselves
        assertTrue(loads.mayLoad());
        assertTrue(loads.mayLoad());
        assertTrue(loads.mayLoad());
        assertFalse(loads.mayLoad());
    }

    @Test
    public void newLoad_startsAgain() {
        EmptyPageAutoLoads loads = new EmptyPageAutoLoads();
        for (int i = 0; i < 4; i++) loads.mayLoad();
        loads.reset();
        assertTrue(loads.mayLoad());
    }

    @Test
    public void mentionedTab_fourRequests() {
        EmptyPageAutoLoads requests =
                new EmptyPageAutoLoads(MentionedTodos.MAX_CHAINED_REQUESTS);
        for (int i = 0; i < 4; i++) {
            assertTrue(requests.canLoadMore());
            requests.count();
        }
        assertFalse(requests.canLoadMore());
        requests.reset();
        assertTrue(requests.canLoadMore());
    }

    @Test
    public void keptWhenThePhoneTurns() {
        EmptyPageAutoLoads loads = new EmptyPageAutoLoads();
        for (int i = 0; i < 3; i++) loads.mayLoad();
        loads.scrolled();
        EmptyPageAutoLoads turned = new EmptyPageAutoLoads();
        turned.restore(loads.state());
        assertArrayEquals(loads.state(), turned.state());
        assertTrue(turned.hasScrolled());
        turned = new EmptyPageAutoLoads();
        loads.mayLoad();
        for (int i = 0; i < 3; i++) loads.mayLoad();
        turned.restore(loads.state());
        assertFalse(turned.mayLoad());
    }
}
