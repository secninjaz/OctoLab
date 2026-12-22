package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabRelease;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A release's values read as GitLab web's release page (#386). Plain JUnit. */
public class ReleaseDetailsTest {

    private static GitLabRelease.Asset link(String name, String type, String url) {
        GitLabRelease.Asset a = new GitLabRelease.Asset();
        a.name = name;
        a.linkType = type;
        a.url = url;
        return a;
    }

    @Test
    public void sections_inGitLabsOrder_unknownKindsInOther() {
        assertEquals(Arrays.asList("image", "package", "runbook", "other"),
                Arrays.asList(ReleaseDetails.LINK_SECTIONS));
        List<GitLabRelease.Asset> links = Arrays.asList(link("a", "other", "u"),
                link("b", "package", "u"), link("c", null, "u"), link("d", "chart", "u"),
                link("e", "image", "u"));
        assertEquals(1, ReleaseDetails.linksIn(links, "package").size());
        assertEquals("e", ReleaseDetails.linksIn(links, "image").get(0).name);
        List<GitLabRelease.Asset> other = ReleaseDetails.linksIn(links, "other");
        assertEquals(3, other.size());
        assertEquals("a", other.get(0).name);
        assertEquals("d", other.get(2).name);
        assertTrue(ReleaseDetails.linksIn(null, "other").isEmpty());
    }

    @Test
    public void historical_releasedBeforeCreated() {
        assertTrue(ReleaseDetails.isHistorical("2020-01-01T00:00:00Z",
                "2026-12-09T20:32:55.222Z"));
        assertFalse(ReleaseDetails.isHistorical("2026-12-09T20:32:55.222Z",
                "2026-12-09T20:32:55.222Z"));
        assertFalse(ReleaseDetails.isHistorical("2027-01-01T00:00:00Z",
                "2026-12-09T20:32:55.222Z"));
        assertFalse(ReleaseDetails.isHistorical(null, "2026-12-09T20:32:55.222Z"));
        // GitLab compares whole seconds: a few milliseconds before its creation isn't
        // historical (gitlab-org/cli v1.98.1, gitlab-org/release-cli v0.12.0)
        assertFalse(ReleaseDetails.isHistorical("2026-12-09T20:32:55.218Z",
                "2026-12-09T20:32:55.222Z"));
        assertTrue(ReleaseDetails.isHistorical("2026-12-09T20:32:54.999Z",
                "2026-12-09T20:32:55.000Z"));
    }

    private static GitLabRelease release(boolean upcoming, String releasedAt, String createdAt) {
        GitLabRelease r = new GitLabRelease();
        r.upcomingRelease = upcoming;
        r.releasedAt = releasedAt;
        r.createdAt = createdAt;
        return r;
    }

    @Test
    public void type_gitLabsLabelsOnly_noneForAnyOtherRelease() {
        assertEquals(com.gl4a.R.string.release_type_upcoming, ReleaseDetails.typeOf(
                release(true, "2027-01-01T00:00:00Z", "2026-12-09T20:32:55.222Z")));
        assertEquals(com.gl4a.R.string.release_type_historical, ReleaseDetails.typeOf(
                release(false, "2020-01-01T00:00:00Z", "2026-12-09T20:32:55.222Z")));
        // GitLab has no "Final release": a normal release has no label (#386)
        assertEquals(0, ReleaseDetails.typeOf(
                release(false, "2026-12-09T20:32:55.222Z", "2026-12-09T20:32:55.222Z")));
        assertEquals(0, ReleaseDetails.typeOf(release(false, null, null)));
    }

    @Test
    public void evidence_asGitLabWebNamesIt() {
        assertEquals("v1.138.0-evidences-27526843.json", ReleaseDetails.evidenceTitle(
                "https://gitlab.com/gitlab-org/cli/-/releases/v1.138.0/evidences/27526843.json"));
        assertEquals("a.json", ReleaseDetails.evidenceTitle("a.json"));
        assertNull(ReleaseDetails.evidenceTitle(null));
        assertEquals("4a766953", ReleaseDetails.shortSha("4a76695316e132443def8d82f0291332"));
        assertEquals("abc", ReleaseDetails.shortSha("abc"));
    }

    private static GitLabRelease withAssets(int count, int links, int sources) {
        GitLabRelease r = new GitLabRelease();
        r.assets = new GitLabRelease.Assets();
        r.assets.count = count;
        r.assets.links = new java.util.ArrayList<>();
        for (int i = 0; i < links; i++) r.assets.links.add(link("l" + i, "other", "u"));
        r.assets.sources = new java.util.ArrayList<>();
        for (int i = 0; i < sources; i++) r.assets.sources.add(new GitLabRelease.Source());
        return r;
    }

    @Test
    public void assetCount_gitLabsCount_countedWhenNotSent_noneWithoutAssets() {
        // GitLab's count: the four source archives and a link (#393)
        assertEquals(5, ReleaseDetails.assetCount(withAssets(5, 1, 4)));
        // Counted, as the release page does, when GitLab sends no count
        assertEquals(6, ReleaseDetails.assetCount(withAssets(0, 2, 4)));
        // No links and no sources: none, as the page then shows no assets
        assertEquals(0, ReleaseDetails.assetCount(withAssets(3, 0, 0)));
        assertEquals(0, ReleaseDetails.assetCount(new GitLabRelease()));
    }

    @Test
    public void milestoneTitles_inGitLabsOrder_nullWithoutMilestones() {
        GitLabRelease r = new GitLabRelease();
        // GitLab leaves milestones out of a release that has none (#393)
        assertNull(ReleaseDetails.milestoneTitles(r));
        r.milestones = new java.util.ArrayList<>();
        assertNull(ReleaseDetails.milestoneTitles(r));
        com.gl4a.gitlab.model.GitLabMilestone a = new com.gl4a.gitlab.model.GitLabMilestone();
        a.title = "1.6.7";
        com.gl4a.gitlab.model.GitLabMilestone b = new com.gl4a.gitlab.model.GitLabMilestone();
        b.title = "Q4";
        r.milestones.add(a);
        assertEquals("1.6.7", ReleaseDetails.milestoneTitles(r));
        r.milestones.add(new com.gl4a.gitlab.model.GitLabMilestone());
        r.milestones.add(b);
        assertEquals("1.6.7, Q4", ReleaseDetails.milestoneTitles(r));
    }
}
