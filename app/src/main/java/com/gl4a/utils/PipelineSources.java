package com.gl4a.utils;

import androidx.annotation.Nullable;

/**
 * THE reading of a pipeline's or job's source as GitLab sends it ("push", "schedule",
 * "merge_request_event"...) (#377). Every screen asks here instead of comparing itself.
 *
 * GitLab's full list: CiPipelineSources (Enums::Ci::Pipeline.sources): unknown, push, web,
 * trigger, schedule, api, external, pipeline, chat, webide, merge_request_event,
 * external_pull_request_event, parent_pipeline, ondemand_dast_scan, ondemand_dast_validation,
 * security_orchestration_policy, container_registry_push, duo_workflow,
 * pipeline_execution_policy_schedule, dependency_management_security_update; a job's
 * (CiJobSource) adds scan_execution_policy, pipeline_execution_policy and
 * security_scan_profiles. Names as GitLab web's pipeline source filter has them
 * (ci/pipelines_page/tokens/constants.js, CE and EE); those it has no name for, and any new
 * one, in readable words.
 */
public final class PipelineSources {
    public static final String SCHEDULE = "schedule";
    public static final String MERGE_REQUEST_EVENT = "merge_request_event";

    private PipelineSources() {
    }

    public static boolean isSchedule(@Nullable String source) {
        return SCHEDULE.equalsIgnoreCase(source);
    }

    public static boolean isMergeRequestEvent(@Nullable String source) {
        return MERGE_REQUEST_EVENT.equalsIgnoreCase(source);
    }

    /** GitLab web's name for a source; "" for none. */
    public static String name(@Nullable String source) {
        if (source == null || source.trim().isEmpty()) return "";
        switch (source.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "push": return "Push";
            case "web": return "Web";
            case "trigger": return "Trigger";
            case "schedule": return "Schedule";
            case "api": return "API";
            case "external": return "External";
            case "pipeline": return "Pipeline";
            case "chat": return "Chat";
            case "webide": return "Web IDE";
            case "merge_request_event": return "Merge Request";
            case "external_pull_request_event": return "External Pull Request";
            case "parent_pipeline": return "Parent Pipeline";
            case "duo_workflow": return "Agent Session";
            case "dependency_management_security_update":
                return "Dependency Management Security Update";
            case "ondemand_dast_scan": return "On-Demand DAST Scan";
            case "ondemand_dast_validation": return "On-Demand DAST Validation";
            case "security_orchestration_policy": return "Security Policy";
            default: return words(source.trim());
        }
    }

    /** "container_registry_push" → "Container registry push". */
    static String words(String source) {
        String spaced = source.replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
