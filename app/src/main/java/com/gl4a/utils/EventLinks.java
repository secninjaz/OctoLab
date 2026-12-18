package com.gl4a.utils;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;

import androidx.annotation.Nullable;

import com.gl4a.gitlab.model.GitLabEvent;
import com.gl4a.widget.LinkSpan;

/**
 * Links in activity feed items, as GitLab web has them (#140): the project, a pushed branch or
 * tag, commits, issues, merge requests and comments. Built from the project's path as GitLab
 * gives it and opened through the app's one link handler (LinkSpan / IntentUtils), so they
 * open as links in comments do. Only the activity screens use this; the event data and the
 * participating code (Participation) are untouched.
 */
public final class EventLinks {
    private EventLinks() {
    }

    @Nullable
    private static String projectUrl(@Nullable String projectPath) {
        if (projectPath == null || projectPath.isEmpty()) return null;
        return com.gl4a.Gl4Application.get().getInstanceUrl() + "/" + projectPath;
    }

    /**
     * What tapping the item opens: its comment, issue, merge request, commit(s), branch, wiki
     * page or project.
     */
    @Nullable
    public static String mainUrl(GitLabEvent event, @Nullable String projectPath) {
        String project = projectUrl(projectPath);
        if (project == null) return null;
        if (event.pushData != null) {
            GitLabEvent.PushData push = event.pushData;
            if (push.commitCount > 1 && push.commitFrom != null && push.commitTo != null) {
                return project + "/-/compare/" + push.commitFrom + "..." + push.commitTo;
            }
            if (push.commitTo != null) {
                return project + "/-/commit/" + push.commitTo;
            }
            // A deleted branch or tag is gone: its project (#377)
            return EventActions.isRefRemoved(push.action) ? project : refUrl(project, push.ref);
        }
        if (event.note != null && event.note.noteableType != null
                && event.note.noteableIid > 0) {
            String target = targetUrl(project, event.note.noteableType, event.note.noteableIid);
            return target != null ? target + "#note_" + event.note.id : project;
        }
        String milestone = milestoneUrl(event, projectPath);
        if (milestone != null) return milestone;
        String wiki = wikiUrl(event, project);
        if (wiki != null) return wiki;
        if (event.targetType != null && event.targetIid != null) {
            String target = targetUrl(project, event.targetType, event.targetIid);
            if (target != null) return target;
        }
        return project;
    }

    /**
     * A project milestone's page, for an item about the milestone (#370), from the shared
     * milestone address (Milestones.webUrlOf); null for other items and a deleted milestone.
     */
    @Nullable
    private static String milestoneUrl(GitLabEvent event, @Nullable String projectPath) {
        if (!TargetTypes.isMilestone(event.targetType) || event.targetIid == null
                || EventActions.isDestroyed(event.actionName)
                || event.projectId <= 0) {
            return null;
        }
        com.gl4a.gitlab.model.GitLabMilestone milestone =
                new com.gl4a.gitlab.model.GitLabMilestone();
        milestone.iid = event.targetIid.intValue();
        milestone.projectId = event.projectId;
        milestone.title = event.targetTitle;
        return Milestones.webUrlOf(milestone, new Milestones.Ref(false, projectPath));
    }

    /**
     * A wiki page event's page, as GitLab web links it (#377): by the slug GitLab sends with it,
     * else the wiki's home page (as GitLab web does without one, and for a deleted page);
     * null for other items.
     */
    @Nullable
    private static String wikiUrl(GitLabEvent event, String project) {
        if (!TargetTypes.isWikiPage(event.targetType)) return null;
        boolean deleted = EventActions.isDestroyed(event.actionName);
        String slug = !deleted && event.wikiPage != null && event.wikiPage.slug != null
                && !event.wikiPage.slug.isEmpty() ? event.wikiPage.slug : "home";
        return project + "/-/wikis/" + slug;
    }

    /** The issue, merge request or snippet an item refers to, without a comment's anchor. */
    @Nullable
    private static String referenceUrl(GitLabEvent event, String project) {
        if (event.note != null && event.note.noteableType != null
                && event.note.noteableIid > 0) {
            return targetUrl(project, event.note.noteableType, event.note.noteableIid);
        }
        if (event.targetType != null && event.targetIid != null) {
            return targetUrl(project, event.targetType, event.targetIid);
        }
        return null;
    }

    @Nullable
    private static String targetUrl(String project, String type, long iid) {
        // An issue sent as a work item opens as one too (#376)
        String path = TargetTypes.projectPath(type, iid);
        return path != null ? project + path : null;
    }

    @Nullable
    private static String refUrl(String project, @Nullable String ref) {
        return ref != null && !ref.isEmpty() ? project + "/-/tree/" + ref : project;
    }

    /**
     * Turns the bold parts of an item's title into links: the project, a branch or tag, and
     * "#N", "!N", an epic's "&N" or "issue #N"-style references, each to what GitLab web links
     * it to.
     */
    public static void linkify(SpannableStringBuilder title, GitLabEvent event,
            @Nullable String projectPath) {
        String project = projectUrl(projectPath);
        if (project == null) return;
        for (StyleSpan span : title.getSpans(0, title.length(), StyleSpan.class)) {
            int start = title.getSpanStart(span), end = title.getSpanEnd(span);
            if (start < 0 || end <= start) continue;
            String text = title.subSequence(start, end).toString();
            String url = null;
            if (text.equals(projectPath)) {
                url = project;
            } else if (event.pushData != null && text.equals(event.pushData.ref)) {
                url = EventActions.isRefRemoved(event.pushData.action) ? project
                        : refUrl(project, event.pushData.ref);
            } else if (TargetTypes.isMilestone(event.targetType)
                    && text.equals(event.targetTitle)) {
                // The milestone's title opens its page (#370)
                url = milestoneUrl(event, projectPath);
            } else if (TargetTypes.isWikiPage(event.targetType)
                    && (text.equals(event.targetTitle)
                    || event.wikiPage != null && text.equals(event.wikiPage.title))) {
                // The wiki page's title opens it (#377)
                url = wikiUrl(event, project);
            } else if (isReference(text)) {
                // The issue or merge request itself; only tapping the item opens a comment
                url = referenceUrl(event, project);
            }
            if (url != null) {
                title.setSpan(new LinkSpan(url), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    /** "#12", "!39", an epic's "&5", or "issue #33" / "merge request !39" / "epic &5". */
    private static boolean isReference(String text) {
        return text.startsWith("#") || text.startsWith("!") || text.startsWith("&")
                || text.contains(" #") || text.contains(" !") || text.contains(" &");
    }
}
