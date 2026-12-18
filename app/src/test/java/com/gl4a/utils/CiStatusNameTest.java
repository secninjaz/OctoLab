package com.gl4a.utils;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * How a CI status's look is read (#377): GitLab deprecates detailedStatus's icon, text and group
 * (16.4) for its name. Values as gitlab.com and GitLab 19.6.2-ee sent them on 11 Dec 2026.
 * Only the parts that need no Android.
 */
public class CiStatusNameTest {

    @Test
    public void iconOf_iconSent__GitLabsIcon() {
        // A failed job allowed to fail: name FAILED, GitLab's warning icon
        assertEquals("status_warning", CiStatus.iconOf("FAILED", "status_warning", true));
        assertEquals("status_success", CiStatus.iconOf("SUCCESS", "status_success", false));
        // Before GitLab 16.4: no name
        assertEquals("status_running", CiStatus.iconOf(null, "status_running", false));
    }

    @Test
    public void iconOf_noIcon__fromTheName() {
        assertEquals("status_success", CiStatus.iconOf("SUCCESS", null, false));
        assertEquals("status_warning", CiStatus.iconOf("SUCCESS_WITH_WARNINGS", null, false));
        assertEquals("status_failed", CiStatus.iconOf("FAILED", null, false));
        assertEquals("status_warning", CiStatus.iconOf("FAILED", "", true));
        assertEquals("status_running", CiStatus.iconOf("RUNNING", null, false));
        assertEquals("status_pending", CiStatus.iconOf("PENDING", null, false));
        assertEquals("status_pending", CiStatus.iconOf("WAITING_FOR_RESOURCE", null, false));
        assertEquals("status_preparing", CiStatus.iconOf("PREPARING", null, false));
        assertEquals("status_created", CiStatus.iconOf("CREATED", null, false));
        assertEquals("status_canceled", CiStatus.iconOf("CANCELED", null, false));
        assertEquals("status_canceled", CiStatus.iconOf("CANCELING", null, false));
        assertEquals("status_skipped", CiStatus.iconOf("SKIPPED", null, false));
        assertEquals("status_manual", CiStatus.iconOf("MANUAL", null, false));
        assertEquals("status_scheduled", CiStatus.iconOf("SCHEDULED", null, false));
        // One GitLab added since: GitLab's neutral look
        assertNull(CiStatus.iconOf("SOMETHING_NEW", null, false));
        assertNull(CiStatus.iconOf(null, null, false));
    }

    @Test
    public void from__readsTheName() {
        Map<String, Object> answer = new HashMap<>();
        answer.put("name", "SUCCESS_WITH_WARNINGS");
        answer.put("label", "passed with warnings");
        CiStatus.Status status = CiStatus.Status.from(answer);
        assertEquals("SUCCESS_WITH_WARNINGS", status.name);
        assertEquals("status_warning", status.iconName());
        assertTrue(status.hasWarnings());
        assertNull(CiStatus.Status.from("not a status"));
    }

    @Test
    public void hasWarnings__restsGroupToo() {
        // REST's detailed_status has no name
        assertTrue(new CiStatus.Status(null, null, null, "success-with-warnings").hasWarnings());
        assertTrue(new CiStatus.Status("status_warning", null, null, null).hasWarnings());
        assertFalse(new CiStatus.Status("status_success", "Passed", "passed", "success")
                .hasWarnings());
    }

    @Test
    public void fieldsAfter__whatTheServerLacks() {
        assertEquals(CiStatus.FIELDS_WITHOUT_NAME, CiStatus.fieldsAfter(
                "Field 'name' doesn't exist on type 'DetailedStatus' (Did you mean `label`?)"));
        assertEquals(CiStatus.FIELDS_WITHOUT_DEPRECATED, CiStatus.fieldsAfter(
                "Field 'icon' doesn't exist on type 'DetailedStatus'"));
        assertEquals(CiStatus.FIELDS_WITHOUT_DEPRECATED, CiStatus.fieldsAfter(
                "Field 'group' doesn't exist on type 'DetailedStatus'"));
        assertNull(CiStatus.fieldsAfter("Field 'name' doesn't exist on type 'CiJob'"));
        assertNull(CiStatus.fieldsAfter(null));
    }

    @Test
    public void fields__eachTheOthersWithoutSome() {
        assertEquals("detailedStatus { name icon text label group }", CiStatus.FIELDS);
        assertTrue(CiStatus.FIELDS.contains("icon text label group"));
        assertEquals("detailedStatus { icon text label group }", CiStatus.FIELDS_WITHOUT_NAME);
        assertEquals("detailedStatus { name label }", CiStatus.FIELDS_WITHOUT_DEPRECATED);
    }

    private static Map<String, Object> pipeline(String status, Boolean warnings) {
        Map<String, Object> answer = new HashMap<>();
        answer.put("status", status);
        answer.put("warnings", warnings);
        return answer;
    }

    /**
     * A milestone's merge request rows (#382): Pipeline.status and warnings read as GitLab's
     * detailedStatus name, so the icon is the merge request list's. Pairs as gitlab.com sent
     * them for the same pipelines on 14 Dec 2026 (gitlab-org/gitlab-runner).
     */
    @Test
    public void ofPipeline__asDetailedStatusName() {
        assertEquals("headPipeline fields", "status warnings", CiStatus.PIPELINE_FIELDS);
        CiStatus.Status passed = CiStatus.Status.ofPipeline(pipeline("SUCCESS", false));
        assertEquals("SUCCESS", passed.name);
        assertEquals("status_success", passed.iconName());
        assertFalse(passed.hasWarnings());
        CiStatus.Status warned = CiStatus.Status.ofPipeline(pipeline("SUCCESS", true));
        assertEquals("SUCCESS_WITH_WARNINGS", warned.name);
        assertEquals("status_warning", warned.iconName());
        assertTrue(warned.hasWarnings());
        // Warnings only make a pass a warning, as GitLab's detailedStatus
        assertEquals("FAILED", CiStatus.Status.ofPipeline(pipeline("FAILED", true)).name);
        assertEquals("status_failed",
                CiStatus.Status.ofPipeline(pipeline("FAILED", true)).iconName());
        assertEquals("status_running",
                CiStatus.Status.ofPipeline(pipeline("RUNNING", false)).iconName());
        assertEquals("status_canceled",
                CiStatus.Status.ofPipeline(pipeline("CANCELING", null)).iconName());
        // No pipeline (or none the user may see): no icon
        assertNull(CiStatus.Status.ofPipeline(null));
        assertNull(CiStatus.Status.ofPipeline(new HashMap<>()));
    }

    /**
     * The row's description in GitLab's detailedStatus text, as the merge request list's rows
     * get it from GitLab (#382): every PipelineStatusEnum name and SUCCESS_WITH_WARNINGS, from
     * GitLab's lib/gitlab/ci/status (Passed, Failed, Running, Canceled and Skipped also as
     * gitlab.com answered them on 14 Dec 2026).
     */
    @Test
    public void pipelineText__gitLabsDetailedStatusText() {
        String[][] expected = {
            { "CREATED", "Created" },
            { "WAITING_FOR_RESOURCE", "Waiting" },
            { "PREPARING", "Preparing" },
            { "WAITING_FOR_CALLBACK", "Waiting" },
            { "PENDING", "Pending" },
            { "RUNNING", "Running" },
            { "FAILED", "Failed" },
            { "SUCCESS", "Passed" },
            { "CANCELING", "Canceling" },
            { "CANCELED", "Canceled" },
            { "SKIPPED", "Skipped" },
            // A pipeline's own extended statuses (Pipeline::Blocked, Pipeline::Delayed)
            { "MANUAL", "Blocked" },
            { "SCHEDULED", "Delayed" },
            { "SUCCESS_WITH_WARNINGS", "Warning" },
        };
        for (String[] pair : expected) {
            assertEquals(pair[0], pair[1], CiStatus.pipelineText(pair[0]));
        }
        assertNull(CiStatus.pipelineText("SOMETHING_NEW"));
        assertNull(CiStatus.pipelineText(null));
    }

    @Test
    public void ofPipeline__textAsTheMergeRequestList() {
        assertEquals("Passed", CiStatus.Status.ofPipeline(pipeline("SUCCESS", false)).text);
        assertEquals("Warning", CiStatus.Status.ofPipeline(pipeline("SUCCESS", true)).text);
        assertEquals("Failed", CiStatus.Status.ofPipeline(pipeline("FAILED", true)).text);
        assertEquals("Waiting",
                CiStatus.Status.ofPipeline(pipeline("WAITING_FOR_RESOURCE", false)).text);
        // One GitLab added since: no text, its name in words instead (displayText)
        CiStatus.Status unknown = CiStatus.Status.ofPipeline(pipeline("SOMETHING_NEW", false));
        assertNull(unknown.text);
        assertEquals("SOMETHING_NEW", unknown.name);
    }
}
