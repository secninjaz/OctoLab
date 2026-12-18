package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pipeline and job sources as GitLab web names them (#377), from CiPipelineSources and
 * CiJobSource (19.6 and gitlab.com 19.7). Plain JUnit, no Android.
 */
public class PipelineSourcesTest {

    @Test
    public void gitLabsNames() {
        assertEquals("Push", PipelineSources.name("push"));
        assertEquals("API", PipelineSources.name("api"));
        assertEquals("Web IDE", PipelineSources.name("webide"));
        assertEquals("Merge Request", PipelineSources.name("merge_request_event"));
        assertEquals("External Pull Request",
                PipelineSources.name("external_pull_request_event"));
        assertEquals("Parent Pipeline", PipelineSources.name("parent_pipeline"));
        assertEquals("Agent Session", PipelineSources.name("duo_workflow"));
        assertEquals("On-Demand DAST Scan", PipelineSources.name("ondemand_dast_scan"));
        assertEquals("Security Policy", PipelineSources.name("security_orchestration_policy"));
        assertEquals("Dependency Management Security Update",
                PipelineSources.name("dependency_management_security_update"));
        // As the enum's name too
        assertEquals("Schedule", PipelineSources.name("SCHEDULE"));
    }

    @Test
    public void withoutAName__readableWords() {
        assertEquals("Container registry push", PipelineSources.name("container_registry_push"));
        assertEquals("Pipeline execution policy schedule",
                PipelineSources.name("pipeline_execution_policy_schedule"));
        assertEquals("Scan execution policy", PipelineSources.name("scan_execution_policy"));
        assertEquals("Unknown", PipelineSources.name("unknown"));
        assertEquals("Some new source", PipelineSources.name("some_new_source"));
        assertEquals("", PipelineSources.name(null));
    }

    @Test
    public void comparisons() {
        assertTrue(PipelineSources.isSchedule("schedule"));
        assertFalse(PipelineSources.isSchedule("push"));
        assertFalse(PipelineSources.isSchedule(null));
        assertTrue(PipelineSources.isMergeRequestEvent("merge_request_event"));
        assertFalse(PipelineSources.isMergeRequestEvent("external_pull_request_event"));
    }
}
