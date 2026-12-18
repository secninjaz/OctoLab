package com.gl4a.utils;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * How the app asks for and reads a work item's widgets (#377): GitLab 19.7 deprecates
 * WorkItem.widgets (removed in 20.0) for features (18.9 and later). Answers as GitLab 19.6.2-ee
 * and gitlab.com gave them on 11 Dec 2026. Plain JUnit, no Android.
 */
public class WorkItemFeaturesTest {

    @org.junit.Before
    @After
    public void tearDown() {
        WorkItemFeatures.forgetAll();
    }

    // --- Building -----------------------------------------------------------------------------

    @Test
    public void select_widgets__asTheAppAskedBefore() {
        // The issue page's query as it was before #377, character for character
        assertEquals("widgets { type"
                + " ... on WorkItemWidgetHierarchy { parent { id title webUrl } }"
                + " ... on WorkItemWidgetStartAndDueDate { startDate dueDate } }",
                WorkItemFeatures.select(false, true,
                        WorkItemFeatures.hierarchy("parent { id title webUrl }"),
                        WorkItemFeatures.startAndDueDate("startDate dueDate")));
    }

    @Test
    public void select_features__oneFieldPerWidget() {
        assertEquals("features { hierarchy { parent { id title webUrl } }"
                + " startAndDueDate { startDate dueDate } }",
                WorkItemFeatures.select(true, true,
                        WorkItemFeatures.hierarchy("parent { id title webUrl }"),
                        WorkItemFeatures.startAndDueDate("startDate dueDate")));
    }

    @Test
    public void select_withoutType__noTypeUnderWidgets() {
        assertEquals("widgets { ... on WorkItemWidgetLabels { labels { nodes { title } } } }",
                WorkItemFeatures.select(false, false,
                        WorkItemFeatures.labels("labels { nodes { title } }")));
    }

    @Test
    public void select_nested__eachLevelTheSameWay() {
        String children = WorkItemFeatures.select(true, false,
                WorkItemFeatures.labels("labels { nodes { title } }"));
        assertEquals("features { hierarchy { children { nodes { features {"
                + " labels { labels { nodes { title } } } } } } } }",
                WorkItemFeatures.select(true, false, WorkItemFeatures.hierarchy(
                        "children { nodes { " + children + " } }")));
    }

    // --- Reading ------------------------------------------------------------------------------

    @Test
    public void widgetsOf_features__nonNullOnesWithTheirType() {
        Map<String, Object> features = new LinkedHashMap<>();
        features.put("status", map("status", map("name", "To do")));
        features.put("iteration", null);
        features.put("startAndDueDate", map("startDate", "2026-11-29", "dueDate", null));
        features.put("weight", map("type", "WEIGHT", "weight", 3));
        List<Map<String, Object>> widgets =
                WorkItemFeatures.widgetsOf(map("id", "gid://gitlab/WorkItem/1",
                        "features", features));
        assertEquals(3, widgets.size());
        assertEquals("STATUS", widgets.get(0).get("type"));
        assertEquals("START_AND_DUE_DATE", widgets.get(1).get("type"));
        assertTrue(widgets.get(1).containsKey("dueDate"));
        assertEquals("WEIGHT", widgets.get(2).get("type"));
        assertEquals(3, widgets.get(2).get("weight"));
    }

    @Test
    public void widgetsOf_widgets__asGitLabListedThem() {
        List<Object> list = new ArrayList<>();
        list.add(map("type", "LABELS", "labels", map("nodes", new ArrayList<>())));
        list.add(map("type", "NOTES"));
        list.add("not a widget");
        List<Map<String, Object>> widgets = WorkItemFeatures.widgetsOf(map("widgets", list));
        assertEquals(2, widgets.size());
        assertEquals("LABELS", widgets.get(0).get("type"));
    }

    @Test
    public void widgetsOf_neither__empty() {
        assertTrue(WorkItemFeatures.widgetsOf(null).isEmpty());
        assertTrue(WorkItemFeatures.widgetsOf(map("id", "x")).isEmpty());
        assertTrue(WorkItemFeatures.widgetsOf("x").isEmpty());
    }

    @Test
    public void widgetList__widgetsElseNonNullFeatures() {
        List<String> widgets = Arrays.asList("a", "b");
        assertSame(widgets, WorkItemFeatures.widgetList(widgets, "c"));
        assertEquals(Arrays.asList("c", "e"), WorkItemFeatures.widgetList(null, "c", null, "e"));
        assertNull(WorkItemFeatures.widgetList(null, (String) null));
    }

    @Test
    public void typeOf__asUnderWidgets() {
        assertEquals("STATUS", WorkItemFeatures.typeOf("status"));
        assertEquals("START_AND_DUE_DATE", WorkItemFeatures.typeOf("startAndDueDate"));
        assertEquals("HEALTH_STATUS", WorkItemFeatures.typeOf("healthStatus"));
    }

    // --- Which way a server takes -------------------------------------------------------------

    @Test
    public void saysMissing_features__beforeGitLab18_9() {
        // As GitLab words it for a field WorkItem doesn't have
        List<Object> errors = Collections.singletonList(map(
                "message", "Field 'features' doesn't exist on type 'WorkItem'",
                "extensions", map("code", "undefinedField", "typeName", "WorkItem",
                        "fieldName", "features")));
        assertTrue(WorkItemFeatures.saysMissing(errors, true));
        assertFalse(WorkItemFeatures.saysMissing(errors, false));
    }

    @Test
    public void saysMissing_widgets__fromGitLab20() {
        assertTrue(WorkItemFeatures.saysMissing(
                "Field 'widgets' doesn't exist on type 'WorkItem' (Did you mean `features`?)",
                false));
        // By its code alone too
        assertTrue(WorkItemFeatures.saysMissing(Collections.singletonList(map(
                "message", "?", "extensions", map("code", "undefinedField",
                        "typeName", "WorkItem", "fieldName", "widgets"))), false));
    }

    @Test
    public void saysMissing_otherRefusals__not() {
        // A paid widget a Free server lacks: asked again without paid widgets, not the other way
        assertFalse(WorkItemFeatures.saysMissing(
                "Field 'status' doesn't exist on type 'WorkItemFeatures'", true));
        assertFalse(WorkItemFeatures.saysMissing(
                "No such type WorkItemWidgetStatus, so it can't be a fragment condition", false));
        assertFalse(WorkItemFeatures.saysMissing(null, true));
        assertFalse(WorkItemFeatures.saysMissing(Collections.emptyList(), true));
    }

    @Test
    public void usesFeatures__untilTheServerSaysOtherwise() {
        assertTrue(WorkItemFeatures.usesFeatures("https://old.example"));
        WorkItemFeatures.remember("https://old.example", false);
        assertFalse(WorkItemFeatures.usesFeatures("https://old.example"));
        assertTrue(WorkItemFeatures.usesFeatures("https://gitlab.com"));
        // Upgraded to GitLab 20.0: widgets refused, features again
        WorkItemFeatures.remember("https://old.example", true);
        assertTrue(WorkItemFeatures.usesFeatures("https://old.example"));
    }

    // --- Work item types ----------------------------------------------------------------------

    @Test
    public void isType__byIconWhateverTheName() {
        assertTrue(WorkItemFeatures.isType("work-item-epic", "Initiative",
                WorkItemFeatures.ICON_EPIC, "Epic"));
        assertFalse(WorkItemFeatures.isType("work-item-task", "Epic",
                WorkItemFeatures.ICON_EPIC, "Epic"));
        // No icon: by name, as before
        assertTrue(WorkItemFeatures.isType(null, "Issue", WorkItemFeatures.ICON_ISSUE, "Issue"));
        assertFalse(WorkItemFeatures.isType("", "Task", WorkItemFeatures.ICON_ISSUE, "Issue"));
    }

    @Test
    public void issueTypeNode__theIssueTypeAmongThem() {
        // As GitLab 19.6 lists a project's types
        List<Object> types = Arrays.asList(
                map("name", "Epic", "iconName", "work-item-epic"),
                map("name", "Incident", "iconName", "work-item-incident"),
                map("name", "Story", "iconName", "work-item-issue"),
                map("name", "Task", "iconName", "work-item-task"));
        assertEquals("Story", WorkItemFeatures.issueTypeNode(types).get("name"));
        assertEquals("Issue", WorkItemFeatures.issueTypeNode(Arrays.asList(
                map("name", "Task"), map("name", "Issue"))).get("name"));
        assertNull(WorkItemFeatures.issueTypeNode(Collections.singletonList(
                map("name", "Task", "iconName", "work-item-task"))));
        assertNull(WorkItemFeatures.issueTypeNode(null));
    }

    @Test
    public void issueTypeOf__fromTheIconElseTheName() {
        assertEquals("EPIC", WorkItemFeatures.issueTypeOf("work-item-epic", "Initiative"));
        assertEquals("TEST_CASE", WorkItemFeatures.issueTypeOf("work-item-test-case", "QA"));
        assertEquals("KEY_RESULT", WorkItemFeatures.issueTypeOf("work-item-keyresult", "KR"));
        // An icon that isn't an issue type: the name, as before
        assertEquals("KEY_RESULT", WorkItemFeatures.issueTypeOf("work-item-custom", "Key Result"));
        assertEquals("EPIC", WorkItemFeatures.issueTypeOf(null, "Epic"));
        assertNull(WorkItemFeatures.issueTypeOf(null, " "));
    }

    private static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }
}
