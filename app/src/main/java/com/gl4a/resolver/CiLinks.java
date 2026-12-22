package com.gl4a.resolver;

import java.util.List;

/**
 * Which in-app page a pipeline or job link opens (#171), from the parts of its path after the
 * project: /-/pipelines/12 (and its tabs /builds, /failures, /test_report), /-/jobs/34 and
 * /-/jobs/34/raw; the project's pipelines list, /-/pipelines (#372). Anything else there (a
 * job's artifacts, a new pipeline, charts…) stays in the browser for now. Plain Java, so it's tested on its own
 * (LinkParserTest).
 */
public final class CiLinks {
    private CiLinks() {
    }

    public static final int KIND_PIPELINE = 1;
    public static final int KIND_JOB = 2;

    /** The pipeline page's tabs, in its order. */
    public static final int TAB_PIPELINE = 0;
    public static final int TAB_JOBS = 1;
    public static final int TAB_FAILED = 2;
    public static final int TAB_TESTS = 3;

    /** Where a link goes: a pipeline (and its tab) or a job, by its ID. */
    public static final class Target {
        public final int kind;
        public final long id;
        public final int tab;

        Target(int kind, long id, int tab) {
            this.kind = kind;
            this.id = id;
            this.tab = tab;
        }
    }

    /**
     * @param parts the link's path segments
     * @param dashIndex where its "-" is (the project's path before it)
     * @return the page, or null to open the link in the browser
     */
    public static Target parse(List<String> parts, int dashIndex) {
        if (dashIndex < 0 || parts.size() < dashIndex + 3) return null;
        String action = parts.get(dashIndex + 1);
        long number = number(parts.get(dashIndex + 2));
        String sub = parts.size() > dashIndex + 3 ? parts.get(dashIndex + 3) : null;
        if (number <= 0) return null;
        switch (action) {
            case "pipelines": {
                int tab = tabOf(sub);
                return tab >= 0 ? new Target(KIND_PIPELINE, number, tab) : null;
            }
            case "jobs":
            case "builds":
                // The log as text opens the job's page, which shows it; artifacts and the
                // rest stay in the browser
                if (sub == null || sub.isEmpty() || "raw".equals(sub)) {
                    return new Target(KIND_JOB, number, 0);
                }
                return null;
            default:
                return null;
        }
    }

    /**
     * Whether the link is a project's pipelines list, /-/pipelines (its tab and filters in its
     * query), which the app has (#372); /-/pipelines/new, /charts and the rest aren't.
     */
    public static boolean isList(List<String> parts, int dashIndex) {
        return dashIndex >= 0 && parts.size() == dashIndex + 2
                && "pipelines".equals(parts.get(dashIndex + 1));
    }

    /** A pipeline page's tab from its address; -1 for a page the app doesn't have. */
    static int tabOf(String sub) {
        if (sub == null || sub.isEmpty() || "dag".equals(sub)) return TAB_PIPELINE;
        switch (sub) {
            case "builds": return TAB_JOBS;
            case "failures": return TAB_FAILED;
            case "test_report": return TAB_TESTS;
            default: return -1;
        }
    }

    /**
     * Whether an old link without "/-/" (/group/project/pipelines/12, /group/project/jobs/34,
     * /group/project/builds/34) has its action here: a number must follow, so a group or
     * project named "jobs" isn't taken for one.
     */
    public static boolean isLegacyAction(String action, String next) {
        return ("pipelines".equals(action) || "jobs".equals(action) || "builds".equals(action))
                && number(next) > 0;
    }

    /**
     * The log's line a job link points to, from its fragment as GitLab writes it ("L120", its
     * line numbers' links); 0 for none.
     */
    public static int logLine(String fragment) {
        if (fragment == null || !fragment.matches("L\\d{1,9}")) return 0;
        return Integer.parseInt(fragment.substring(1));
    }

    private static long number(String value) {
        if (value == null || !value.matches("\\d{1,18}")) return -1;
        return Long.parseLong(value);
    }
}
