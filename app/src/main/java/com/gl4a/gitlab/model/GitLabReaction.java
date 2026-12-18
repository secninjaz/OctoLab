package com.gl4a.gitlab.model;

import com.squareup.moshi.Json;

import java.util.Date;

/**
 * Represents an emoji reaction/award on a GitLab resource (issue, MR, note).
 * Maps to GitHub's Reaction concept.
 */
public class GitLabReaction {
    // GitLab uses "award emoji" instead of reactions
    // The API endpoint is /award_emoji

    public static final String CONTENT_PLUS_ONE = "+1";
    public static final String CONTENT_MINUS_ONE = "-1";
    public static final String CONTENT_LAUGH = "laugh";
    // Contents are the app-side names; mapEmojiNameToContent() maps GitLab's "tada" to this.
    // It was "tada" itself, so loaded hooray reactions never matched and never showed (#167).
    public static final String CONTENT_HOORAY = "hooray";
    public static final String CONTENT_HEART = "heart";
    public static final String CONTENT_CONFUSED = "confused";
    public static final String CONTENT_ROCKET = "rocket";
    public static final String CONTENT_EYES = "eyes";

    @Json(name = "id") public long id;
    @Json(name = "name") public String name; // emoji name, e.g. "thumbsup"
    @Json(name = "user") public GitLabUser user;
    @Json(name = "created_at") public String createdAt;

    public long id() { return id; }
    public String content() { return name != null ? mapEmojiNameToContent(name) : ""; }
    public GitLabUser user() { return user; }
    public Date createdAt() { return null; } // stub

    /**
     * THE table of the reactions the app shows and adds (ReactionBar's eight, in its order):
     * each one's content here and GitLab's emoji name. Every mapping between the two reads it.
     */
    private static final String[][] EMOJI = {
            { CONTENT_PLUS_ONE, "thumbsup" },
            { CONTENT_MINUS_ONE, "thumbsdown" },
            { CONTENT_LAUGH, "laughing" },
            { CONTENT_HOORAY, "tada" },
            { CONTENT_HEART, "heart" },
            { CONTENT_CONFUSED, "confused" },
            { CONTENT_ROCKET, "rocket" },
            { CONTENT_EYES, "eyes" },
    };

    /** How many reactions the app shows and adds. */
    public static final int EMOJI_COUNT = EMOJI.length;

    /** GitLab's emoji name of the {@code index}th reaction of the table. */
    public static String emojiNameAt(int index) {
        return EMOJI[index][1];
    }

    /** The place of GitLab's emoji {@code name} in the table, or -1. */
    public static int indexOfEmojiName(String name) {
        for (int i = 0; i < EMOJI.length; i++) {
            if (EMOJI[i][1].equals(name)) return i;
        }
        return -1;
    }

    /** GitLab's emoji name for a reaction's content: thumbsup for none, else as it is. */
    public static String emojiNameOf(String content) {
        if (content == null) return EMOJI[0][1];
        for (String[] emoji : EMOJI) {
            if (emoji[0].equals(content)) return emoji[1];
        }
        return content;
    }

    private static String mapEmojiNameToContent(String name) {
        int index = indexOfEmojiName(name);
        return index >= 0 ? EMOJI[index][0] : name;
    }
}
