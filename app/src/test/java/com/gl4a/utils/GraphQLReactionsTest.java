package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabUser;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Reactions added and removed with GraphQL on a group's own work item and its notes (#377). */
public class GraphQLReactionsTest {

    private static GitLabReaction reaction(String name, String username) {
        GitLabReaction r = new GitLabReaction();
        r.name = name;
        r.user = GitLabUser.create(username, 0);
        return r;
    }

    @Test
    public void ownReaction__idByName_backToName() {
        for (String name : new String[] { "thumbsup", "thumbsdown", "laughing", "tada", "heart",
                "confused", "rocket", "eyes" }) {
            long id = GraphQLReactions.idFor(name, GitLabUser.create("Me", 0), "me");
            assertTrue(id < 0);
            assertEquals(name, GraphQLReactions.nameOf(id));
        }
    }

    @Test
    public void oneTable__bothWays() {
        String[] contents = { "+1", "-1", "laugh", "hooray", "heart", "confused", "rocket",
                "eyes" };
        assertEquals(contents.length, GitLabReaction.EMOJI_COUNT);
        for (int i = 0; i < contents.length; i++) {
            String name = GitLabReaction.emojiNameAt(i);
            assertEquals(name, GitLabReaction.emojiNameOf(contents[i]));
            assertEquals(contents[i], reaction(name, "me").content());
        }
        assertEquals("thumbsup", GitLabReaction.emojiNameOf(null));
        assertEquals("custom", GitLabReaction.emojiNameOf("custom"));
        assertEquals("custom", reaction("custom", "me").content());
    }

    @Test
    public void othersAndUnknown__noId() {
        assertEquals(0, GraphQLReactions.idFor("heart", GitLabUser.create("other", 0), "me"));
        assertEquals(0, GraphQLReactions.idFor("custom", GitLabUser.create("me", 0), "me"));
        assertEquals(0, GraphQLReactions.idFor("heart", null, "me"));
        assertNull(GraphQLReactions.nameOf(0));
        assertNull(GraphQLReactions.nameOf(5));
        assertNull(GraphQLReactions.nameOf(-9));
    }

    @Test
    public void withOwnIds__onlyTheViewersEntryRemovable() {
        List<GitLabReaction> known = Arrays.asList(reaction("thumbsup", "other"),
                reaction("thumbsup", "me"), reaction("heart", "me"));
        List<GitLabReaction> copies = GraphQLReactions.withOwnIds(known, "me");
        assertEquals(3, copies.size());
        assertEquals(0, copies.get(0).id());
        assertEquals("thumbsup", GraphQLReactions.nameOf(copies.get(1).id()));
        assertEquals("heart", GraphQLReactions.nameOf(copies.get(2).id()));
        // The loaded notes keep theirs as GitLab gave them
        assertEquals(0, known.get(1).id());
        assertTrue(GraphQLReactions.withOwnIds(null, "me").isEmpty());
    }

    @Test
    public void mutations__addAndRemove_neverToggle() {
        assertTrue(GraphQLReactions.ADD.contains("awardEmojiAdd(input: $input)"));
        assertTrue(GraphQLReactions.REMOVE.contains("awardEmojiRemove(input: $input)"));
        assertFalse(GraphQLReactions.ADD.contains("Toggle"));
        assertFalse(GraphQLReactions.REMOVE.contains("Toggle"));
        assertEquals("gid://gitlab/Note/12", GraphQLReactions.noteId(12));
    }

    @Test
    public void alreadyThereOrGone__done() {
        assertTrue(GraphQLReactions.refusals(null).isEmpty());
        assertTrue(GraphQLReactions.refusals(Arrays.asList("User has already been taken"))
                .isEmpty());
        assertTrue(GraphQLReactions.refusals(Arrays.asList(
                "User has not awarded emoji of type thumbsup on the awardable")).isEmpty());
        assertEquals(Arrays.asList("User cannot award emoji to awardable"),
                GraphQLReactions.refusals(Arrays.asList("User cannot award emoji to awardable")));
    }
}
