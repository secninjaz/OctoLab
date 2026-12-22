package com.gl4a.utils;

import androidx.annotation.Nullable;

import com.gl4a.gitlab.model.GitLabRelease;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * THE release values GitLab sends, read as GitLab web's release page reads them (#386): the
 * kinds of asset link and their sections, in GitLab's order, with their headings and icons;
 * an upcoming or historical release; an evidence's name. Plain Java apart from the resource
 * IDs it returns ({@link #titleOf}, {@link #iconOf}, {@link #typeOf}).
 */
public final class ReleaseDetails {
    private ReleaseDetails() {
    }

    // GitLab's link_type values (releases/constants.js ASSET_LINK_TYPE)
    public static final String LINK_IMAGE = "image";
    public static final String LINK_PACKAGE = "package";
    public static final String LINK_RUNBOOK = "runbook";
    public static final String LINK_OTHER = "other";

    /**
     * GitLab web's sections of links, in its order: Images, Packages, Runbooks, then Other,
     * which has every other link, of a kind GitLab adds later too.
     */
    public static final String[] LINK_SECTIONS = { LINK_IMAGE, LINK_PACKAGE, LINK_RUNBOOK,
            LINK_OTHER };

    /** The section a link is listed in: its kind, or Other for none or one not known. */
    public static String sectionOf(@Nullable String linkType) {
        if (LINK_IMAGE.equals(linkType) || LINK_PACKAGE.equals(linkType)
                || LINK_RUNBOOK.equals(linkType)) {
            return linkType;
        }
        return LINK_OTHER;
    }

    /** The links of one section, in GitLab's order. */
    public static List<GitLabRelease.Asset> linksIn(@Nullable List<GitLabRelease.Asset> links,
            String section) {
        List<GitLabRelease.Asset> result = new ArrayList<>();
        if (links == null) return result;
        for (GitLabRelease.Asset link : links) {
            if (section.equals(sectionOf(link.linkType))) result.add(link);
        }
        return result;
    }

    /** A section's heading, GitLab web's: Images, Packages, Runbooks, Other. */
    @androidx.annotation.StringRes
    public static int titleOf(String section) {
        switch (section) {
            case LINK_IMAGE: return com.gl4a.R.string.release_links_images;
            case LINK_PACKAGE: return com.gl4a.R.string.release_links_packages;
            case LINK_RUNBOOK: return com.gl4a.R.string.release_links_runbooks;
            default: return com.gl4a.R.string.release_links_other;
        }
    }

    /** An asset's icon, GitLab web's: its source code's, or its section's kind of link. */
    @androidx.annotation.DrawableRes
    public static int iconOf(GitLabRelease.Asset asset) {
        if (asset.source) return com.gl4a.R.drawable.release_source_small;
        switch (sectionOf(asset.linkType)) {
            case LINK_IMAGE: return com.gl4a.R.drawable.release_image_small;
            case LINK_PACKAGE: return com.gl4a.R.drawable.release_package_small;
            case LINK_RUNBOOK: return com.gl4a.R.drawable.release_runbook_small;
            default: return com.gl4a.R.drawable.release_link_small;
        }
    }

    /**
     * Released in the past, as GitLab's historicalRelease: its release date before the date
     * it was created, in whole seconds as GitLab compares them (release.rb,
     * {@code released_at.to_i < created_at.to_i}), so a release dated a few milliseconds
     * before its creation isn't one. REST doesn't send it; GitLab's own definition, from the
     * dates it sends.
     */
    public static boolean isHistorical(@Nullable String releasedAt, @Nullable String createdAt) {
        Date released = StringUtils.parseIsoDate(releasedAt);
        Date created = StringUtils.parseIsoDate(createdAt);
        return released != null && created != null
                && Math.floorDiv(released.getTime(), 1000L)
                        < Math.floorDiv(created.getTime(), 1000L);
    }

    /**
     * An evidence's name as GitLab web writes it, "v1.2.0-evidences-27526843.json", from the
     * last three parts of its address; the address's last part without them.
     */
    @Nullable
    public static String evidenceTitle(@Nullable String filepath) {
        if (filepath == null) return null;
        String[] parts = filepath.split("/");
        if (parts.length < 3) return parts[parts.length - 1];
        return parts[parts.length - 3] + "-" + parts[parts.length - 2] + "-"
                + parts[parts.length - 1];
    }

    /**
     * The release's kind, in GitLab's words: "Upcoming Release" or "Historical release", as
     * GitLab web's badges (upcoming first, as there); 0 for any other release, which GitLab
     * gives no label, so none is shown (#386). The release list and page alike.
     */
    @androidx.annotation.StringRes
    public static int typeOf(GitLabRelease release) {
        if (release.isDraft()) return com.gl4a.R.string.release_type_draft;
        if (release.upcomingRelease) return com.gl4a.R.string.release_type_upcoming;
        if (isHistorical(release.releasedAt, release.createdAt)) {
            return com.gl4a.R.string.release_type_historical;
        }
        return 0;
    }

    /**
     * The number of the release's assets, as the release page counts them (#386): GitLab's
     * assets.count, counted from its links and source code archives when it isn't sent; 0
     * when it has neither, as the page then shows no assets. For the release list's rows
     * (#393), from the list's own answer.
     */
    public static int assetCount(GitLabRelease release) {
        List<GitLabRelease.Asset> links = release.assets();
        List<GitLabRelease.Source> sources = release.sourceAssets();
        int listed = (links != null ? links.size() : 0) + (sources != null ? sources.size() : 0);
        if (listed == 0) return 0;
        return release.assets.count > 0 ? release.assets.count : listed;
    }

    /**
     * The release's milestones' titles, in GitLab's order, joined by ", "; null when it has
     * none (GitLab leaves milestones out of the answer then). For the release list's rows
     * (#393).
     */
    @Nullable
    public static String milestoneTitles(GitLabRelease release) {
        if (release.milestones == null) return null;
        StringBuilder titles = new StringBuilder();
        for (com.gl4a.gitlab.model.GitLabMilestone milestone : release.milestones) {
            if (milestone == null || milestone.title == null || milestone.title.isEmpty()) {
                continue;
            }
            if (titles.length() > 0) titles.append(", ");
            titles.append(milestone.title);
        }
        return titles.length() > 0 ? titles.toString() : null;
    }

    /**
     * An evidence's SHA, short as GitLab web shows it (its first 8), through the app's one
     * short-ID helper (CommitIds.shortId, #398).
     */
    @Nullable
    public static String shortSha(@Nullable String sha) {
        return CommitIds.shortId(sha);
    }
}
