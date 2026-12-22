package com.gl4a.gitlab.model;

import com.squareup.moshi.Json;

import java.util.List;

/**
 * Response of the GraphQL query that loads award emoji and edit details for every note of an
 * issue or MR.
 * The issue/mergeRequest root field is aliased to "noteable" so one model covers both.
 */
public class GitLabNoteReactionsResponse {
    @Json(name = "data") public Data data;
    @Json(name = "errors") public List<Object> errors;

    public static class Data {
        @Json(name = "noteable") public Noteable noteable;
    }

    public static class Noteable {
        @Json(name = "notes") public Notes notes;
        // A merge request's threads with the code lines above each (#355); asked for on
        // GitLab 19.1 and later only
        @Json(name = "discussions") public Discussions discussions;
    }

    public static class Discussions {
        @Json(name = "pageInfo") public PageInfo pageInfo;
        @Json(name = "nodes") public List<Discussion> nodes;
    }

    public static class Discussion {
        // Global ID, gid://gitlab/Discussion/<the REST discussion id>
        @Json(name = "id") public String id;
        // Up to 16 lines up to the commented one, as GitLab web shows them; null on a thread
        // not on the changes' lines
        @Json(name = "truncatedDiffLines") public List<DiffLine> truncatedDiffLines;
    }

    public static class DiffLine {
        @Json(name = "oldLine") public Integer oldLine;
        @Json(name = "newLine") public Integer newLine;
        // "new", "old", or null for an unchanged line
        @Json(name = "type") public String type;
        // The line with its leading +, - or space
        @Json(name = "text") public String text;
        // The same as GitLab's syntax coloured HTML
        @Json(name = "richText") public String richText;
    }

    public static class Notes {
        @Json(name = "pageInfo") public PageInfo pageInfo;
        @Json(name = "nodes") public List<Note> nodes;
    }

    public static class PageInfo {
        @Json(name = "hasNextPage") public boolean hasNextPage;
        @Json(name = "endCursor") public String endCursor;
    }

    public static class Note {
        // Global ID, e.g. gid://gitlab/Note/123, gid://gitlab/DiffNote/123
        @Json(name = "id") public String id;
        @Json(name = "awardEmoji") public AwardEmojiConnection awardEmoji;
        // Equal to the creation time until edited; lastEditedBy is null if never edited (#151)
        @Json(name = "lastEditedAt") public String lastEditedAt;
        // GitLab's stored rendering of the note (#199)
        @Json(name = "bodyHtml") public String bodyHtml;
        @Json(name = "lastEditedBy") public User lastEditedBy;
        // What GitLab lets the user do with the note, where asked (an issue's or merge
        // request's notes, a group's own work item's); null where not asked (#386)
        @Json(name = "userPermissions") public NotePermissions userPermissions;
    }

    public static class NotePermissions {
        // Whether the user may resolve the note's thread, as GitLab says (its resolve_note
        // permission; GitLab checks it on the thread's first note); null: not said
        @Json(name = "resolveNote") public Boolean resolveNote;
    }

    public static class AwardEmojiConnection {
        @Json(name = "nodes") public List<AwardEmoji> nodes;
    }

    public static class AwardEmoji {
        @Json(name = "name") public String name;
        @Json(name = "user") public User user;
    }

    public static class User {
        @Json(name = "username") public String username;
        @Json(name = "name") public String name;
    }
}
