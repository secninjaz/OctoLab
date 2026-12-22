package com.gl4a.utils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * THE project path read from a web address or GitLab's path (ApiHelpers.projectFromWebUrl,
 * Pipelines.projectOf through it): on a server at its host's root as always, and on a server
 * under a relative URL root (https://host/gitlab/) without the root (#372). Subgroups and a
 * personal namespace alike. Robolectric for Android's Uri.
 */
@RunWith(RobolectricTestRunner.class)
public class ProjectFromWebUrlTest {

    private static final String ROOT = "https://gitlab.example.com";
    private static final String RELATIVE = "https://host.example.com/gitlab";

    private static void assertProject(String owner, String repo, String[] project) {
        assertArrayEquals(new String[] { owner, repo }, project);
    }

    @Test
    public void rootServer_asBefore() {
        assertProject("group", "app", ApiHelpers.projectFromWebUrl(
                ROOT + "/group/app/-/merge_requests/3", ROOT));
        assertProject("group/sub/deeper", "app", ApiHelpers.projectFromWebUrl(
                ROOT + "/group/sub/deeper/app/-/issues/7", ROOT));
        // A personal namespace
        assertProject("jane.doe", "notes", ApiHelpers.projectFromWebUrl(
                ROOT + "/jane.doe/notes/-/merge_requests/1", ROOT));
        // No server known (no app): as before
        assertProject("group", "app", ApiHelpers.projectFromWebUrl(
                ROOT + "/group/app/-/merge_requests/3", null));
        assertNull(ApiHelpers.projectFromWebUrl(ROOT + "/group/app", ROOT));
        assertNull(ApiHelpers.projectFromWebUrl(null, ROOT));
        // A group named like another server's root is still a group here
        assertProject("gitlab/sub", "app", ApiHelpers.projectFromWebUrl(
                ROOT + "/gitlab/sub/app/-/issues/1", ROOT));
    }

    @Test
    public void relativeRootServer_rootLeftOut() {
        assertProject("group", "app", ApiHelpers.projectFromWebUrl(
                RELATIVE + "/group/app/-/merge_requests/3", RELATIVE));
        assertProject("group/sub", "app", ApiHelpers.projectFromWebUrl(
                RELATIVE + "/group/sub/app/-/merge_requests/3", RELATIVE + "/"));
        assertProject("jane.doe", "notes", ApiHelpers.projectFromWebUrl(
                RELATIVE + "/jane.doe/notes/-/issues/2", RELATIVE));
        // Another host's address keeps its whole path
        assertProject("gitlab/group", "app", ApiHelpers.projectFromWebUrl(
                "https://other.example.com/gitlab/group/app/-/issues/2", RELATIVE));
        // The host in another case is the same server
        assertProject("group", "app", ApiHelpers.projectFromWebUrl(
                "https://HOST.example.com/gitlab/group/app/-/issues/2", RELATIVE));
    }

    @Test
    public void pipelinesProjectOf_throughTheSameHelper() {
        // GitLab's paths, without a host
        assertEquals("group/sub/app", Pipelines.projectOf(
                "/group/sub/app/-/pipelines/12", ROOT));
        assertEquals("group/sub/app", Pipelines.projectOf(
                "/gitlab/group/sub/app/-/pipelines/12", RELATIVE));
        assertEquals("jane.doe/notes", Pipelines.projectOf(
                RELATIVE + "/jane.doe/notes/-/merge_requests/4", RELATIVE));
        assertEquals("group/app", Pipelines.projectOf(
                ROOT + "/group/app/-/merge_requests/4", ROOT));
        assertNull(Pipelines.projectOf(null, ROOT));
        assertNull(Pipelines.projectOf("/group/app", ROOT));
    }
}
