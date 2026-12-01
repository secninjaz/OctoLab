package com.gl4a.gitlab.model;

import com.squareup.moshi.Json;

/**
 * A suggested change in a comment on a merge request's changes (#368), as GitLab's notes and
 * discussions API return it with the note: the lines it replaces (from_line to to_line of the
 * file, from_content) and the lines suggested instead (to_content).
 */
public class GitLabSuggestion {
    @Json(name = "id") public long id;
    @Json(name = "from_line") public int fromLine;
    @Json(name = "to_line") public int toLine;
    @Json(name = "appliable") public boolean appliable;
    @Json(name = "applied") public boolean applied;
    @Json(name = "from_content") public String fromContent;
    @Json(name = "to_content") public String toContent;
}
