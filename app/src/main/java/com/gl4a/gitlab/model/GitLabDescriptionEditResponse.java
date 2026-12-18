package com.gl4a.gitlab.model;

import com.gl4a.utils.WorkItemFeatures;
import com.squareup.moshi.Json;

import java.util.List;

/**
 * Response of the GraphQL query for who last edited an issue's description and when (#151):
 * the work item's description widget; and, from its notifications widget, whether the user is
 * subscribed (#290). Other widgets come back as empty objects. Asked for with features or
 * widgets, as the server takes them (#377).
 */
public class GitLabDescriptionEditResponse {
    @Json(name = "data") public Data data;
    @Json(name = "errors") public List<Object> errors;

    public static class Data {
        @Json(name = "project") public Project project;
    }

    public static class Project {
        @Json(name = "workItems") public WorkItems workItems;
    }

    public static class WorkItems {
        @Json(name = "nodes") public List<WorkItem> nodes;
    }

    public static class WorkItem {
        /** Older servers' widgets (removed in GitLab 20.0). */
        @Json(name = "widgets") public List<Widget> widgets;
        /** Newer servers' features (GitLab 18.9 and later), instead of widgets (#377). */
        @Json(name = "features") public Features features;

        /** Its widgets, either way GitLab was asked (WorkItemFeatures); null with neither. */
        public List<Widget> widgets() {
            if (widgets != null || features == null) return widgets;
            return WorkItemFeatures.widgetList(null, features.description,
                    features.notifications);
        }
    }

    /** The widgets asked for under features; null for one the item's type doesn't have. */
    public static class Features {
        @Json(name = "description") public Widget description;
        @Json(name = "notifications") public Widget notifications;
    }

    public static class Widget {
        @Json(name = "lastEditedAt") public String lastEditedAt;
        @Json(name = "lastEditedBy") public GitLabNoteReactionsResponse.User lastEditedBy;
        /** The notifications widget: whether the user is subscribed (#290). */
        @Json(name = "subscribed") public Boolean subscribed;
        /**
         * The description widget: GitLab's stored rendering of the description (#366); only
         * when asked for, with a description to show.
         */
        @Json(name = "descriptionHtml") public String descriptionHtml;
    }
}
