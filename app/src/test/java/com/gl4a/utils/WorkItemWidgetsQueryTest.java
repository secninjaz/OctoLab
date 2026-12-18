package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * The issue page's work item query, both ways (#377): with widgets exactly as the app asked
 * before, and with features as run against gitlab.com and GitLab 19.6.2-ee on 11 Dec 2026
 * (complexity 17 and 29). Plain JUnit: only the query's text.
 */
public class WorkItemWidgetsQueryTest {

    @Test
    public void paid_widgets__asBefore() {
        assertEquals("query($path: ID!, $iid: String!) { project: project(fullPath: $path) {"
                + " workItems(iid: $iid) { nodes { id widgets { type"
                + " ... on WorkItemWidgetStatus { status { id name } }"
                + " ... on WorkItemWidgetHierarchy { parent { id title webUrl } }"
                + " ... on WorkItemWidgetWeight { weight }"
                + " ... on WorkItemWidgetIteration { iteration { id title startDate dueDate } }"
                + " ... on WorkItemWidgetStartAndDueDate { startDate dueDate }"
                + " ... on WorkItemWidgetHealthStatus { healthStatus }"
                + " } } } } }",
                WorkItemWidgets.fieldsQuery("project", false, true));
    }

    @Test
    public void free_widgets__asBefore() {
        assertEquals("query($path: ID!, $iid: String!) { project: group(fullPath: $path) {"
                + " workItems(iid: $iid) { nodes { id widgets { type"
                + " ... on WorkItemWidgetHierarchy { parent { id title webUrl } }"
                + " ... on WorkItemWidgetStartAndDueDate { startDate dueDate }"
                + " } } } } }",
                WorkItemWidgets.fieldsQuery("group", false, false));
    }

    @Test
    public void paid_features() {
        assertEquals("query($path: ID!, $iid: String!) { project: project(fullPath: $path) {"
                + " workItems(iid: $iid) { nodes { id features {"
                + " status { status { id name } }"
                + " hierarchy { parent { id title webUrl } }"
                + " weight { weight }"
                + " iteration { iteration { id title startDate dueDate } }"
                + " startAndDueDate { startDate dueDate }"
                + " healthStatus { healthStatus }"
                + " } } } } }",
                WorkItemWidgets.fieldsQuery("project", true, true));
    }
}
