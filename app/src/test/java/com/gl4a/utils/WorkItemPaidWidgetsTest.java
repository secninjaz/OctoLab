package com.gl4a.utils;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A server that doesn't know the paid tiers' widgets is remembered as such, only when GitLab
 * says a type or field doesn't exist (#378). Plain JUnit.
 */
public class WorkItemPaidWidgetsTest {

    private static Map<String, Object> error(String message) {
        Map<String, Object> error = new HashMap<>();
        error.put("message", message);
        return error;
    }

    @Test
    public void unknownPaidWidgetType__remembered() {
        assertTrue(WorkItemWidgets.anySchemaError(Collections.singletonList(
                error("No such type WorkItemWidgetStatus, so it can't be a fragment condition"))));
    }

    @Test
    public void otherErrors__notRemembered() {
        assertFalse(WorkItemWidgets.anySchemaError(Arrays.asList(
                error("Timeout on WorkItem.widgets"), error("Internal server error"))));
        assertFalse(WorkItemWidgets.anySchemaError(null));
    }
}
