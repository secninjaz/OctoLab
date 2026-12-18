package com.gl4a.gitlab.model;

import com.gl4a.utils.WorkItemFeatures;
import com.squareup.moshi.Json;

import java.util.List;

/**
 * Response of the GraphQL query for what REST leaves out of an epic (#312), from its work item's
 * widgets: its labels with their colours, its assignees, its parent, its child counts (as
 * GitLab web shows them, children's children included) and its children's labels, whose
 * colours REST leaves out too. Other widgets come back empty. Asked for with features or
 * widgets, as the server takes them (#377).
 */
public class GitLabEpicDetailsResponse {
    @Json(name = "data") public Data data;
    @Json(name = "errors") public List<Object> errors;

    public static class Data {
        @Json(name = "group") public Group group;
    }

    public static class Group {
        @Json(name = "workItem") public WorkItem workItem;
    }

    public static class WorkItem {
        /** What the user may do with it; createNote false: no comments, nor reactions (#378). */
        @Json(name = "userPermissions") public Permissions userPermissions;
        /** Older servers' widgets (removed in GitLab 20.0). */
        @Json(name = "widgets") public List<Widget> widgets;
        /** Newer servers' features (GitLab 18.9 and later), instead of widgets (#377). */
        @Json(name = "features") public Features features;

        /** Its widgets, either way GitLab was asked (WorkItemFeatures); null with neither. */
        public List<Widget> widgets() {
            if (widgets != null || features == null) return widgets;
            return WorkItemFeatures.widgetList(null, features.labels, features.assignees,
                    features.hierarchy, features.notes);
        }
    }

    /** GitLab's word on what the user may do with the work item (#378). */
    public static class Permissions {
        @Json(name = "createNote") public Boolean createNote;
    }

    /** The widgets asked for under features; null for one the item's type doesn't have. */
    public static class Features {
        @Json(name = "labels") public Widget labels;
        @Json(name = "assignees") public Widget assignees;
        @Json(name = "hierarchy") public Widget hierarchy;
        /** Its discussion's lock (#378). */
        @Json(name = "notes") public Widget notes;
    }

    public static class Widget {
        @Json(name = "labels") public Nodes<Label> labels;
        @Json(name = "assignees") public Nodes<GitLabGraphQLUser> assignees;
        @Json(name = "parent") public Parent parent;
        @Json(name = "rolledUpCountsByType") public List<TypeCount> rolledUpCountsByType;
        /** The direct children, with only their labels asked for. */
        @Json(name = "children") public Nodes<WorkItem> children;
        /** The notes widget's: whether the discussion is locked (#378). */
        @Json(name = "discussionLocked") public Boolean discussionLocked;
    }

    public static class Nodes<T> {
        @Json(name = "nodes") public List<T> nodes;
    }

    public static class Label {
        @Json(name = "title") public String title;
        @Json(name = "color") public String color;
        @Json(name = "textColor") public String textColor;
        @Json(name = "description") public String description;

        public GitLabLabel toGitLabLabel() {
            GitLabLabel label = new GitLabLabel();
            label.name = title;
            label.color = color;
            label.textColor = textColor;
            label.description = description;
            return label;
        }
    }

    public static class Parent {
        @Json(name = "iid") public String iid;
        @Json(name = "title") public String title;
        @Json(name = "webUrl") public String webUrl;
        @Json(name = "reference") public String reference;
    }

    public static class TypeCount {
        @Json(name = "workItemType") public TypeName workItemType;
        @Json(name = "countsByState") public Counts countsByState;
    }

    public static class TypeName {
        @Json(name = "name") public String name;
        /** GitLab's icon for the type, e.g. "work-item-epic", whatever its name (#377). */
        @Json(name = "iconName") public String iconName;
    }

    public static class Counts {
        @Json(name = "opened") public int opened;
        @Json(name = "closed") public int closed;
        @Json(name = "all") public int all;
    }
}
