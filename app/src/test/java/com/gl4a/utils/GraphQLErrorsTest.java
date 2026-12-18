package com.gl4a.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** GitLab's GraphQL errors in the debug log, without the request's own values (#378). */
public class GraphQLErrorsTest {
    private static final String ADD = "{\"query\":\"mutation($input: AwardEmojiAddInput!) {"
            + " awardEmojiAdd(input: $input) { errors awardEmoji { name } } }\","
            + "\"variables\":{\"input\":{\"awardableId\":\"gid://gitlab/WorkItem/145814635\","
            + "\"name\":\"thumbsup\"}}}";

    @Test
    public void refusedAsAWhole__messageAndOperation() {
        String answer = "{\"errors\":[{\"message\":\"The resource that you are attempting to"
                + " access does not exist or you don't have permission to perform this"
                + " action\",\"path\":[\"awardEmojiAdd\"]}],\"data\":{\"awardEmojiAdd\":null}}";
        String line = GraphQLErrors.summary(ADD, answer);
        assertTrue(line, line.startsWith("mutation awardEmojiAdd: The resource that you are"));
        // Never the request's values
        assertFalse(line.contains("145814635"));
        assertFalse(line.contains("thumbsup"));
    }

    @Test
    public void refusedInThePayload__itsErrors() {
        String answer = "{\"data\":{\"awardEmojiAdd\":{\"errors\":[\"Name is not a valid emoji"
                + " name\"],\"awardEmoji\":null}}}";
        assertEquals("mutation awardEmojiAdd: Name is not a valid emoji name",
                GraphQLErrors.summary(ADD, answer));
    }

    @Test
    public void noErrors__nothingLogged() {
        assertNull(GraphQLErrors.summary(ADD,
                "{\"data\":{\"awardEmojiAdd\":{\"errors\":[],\"awardEmoji\":{\"name\":\"x\"}}}}"));
        assertNull(GraphQLErrors.summary(ADD, "{\"data\":{\"group\":{\"id\":\"1\"}}}"));
        assertNull(GraphQLErrors.summary(ADD, "not json, error"));
    }

    @Test
    public void operation__aliasesAndQueries() {
        assertEquals("query milestone", GraphQLErrors.operation(
                "{\"query\":\"query($id: MilestoneID!) { m: milestone(id: $id) { id } }\"}"));
        assertEquals("query group", GraphQLErrors.operation(
                "{\"query\":\"query { group(fullPath: \\\"x\\\") { id } }\"}"));
        assertEquals("graphql", GraphQLErrors.operation(null));
    }

    @Test
    public void pathsInMessages__masked() {
        String answer = "{\"errors\":[{\"message\":\"Group canary-group/secret-project"
                + " not found\"}]}";
        String line = GraphQLErrors.summary(ADD, answer);
        assertEquals("mutation awardEmojiAdd: Group <path> not found", line);
    }

    @Test
    public void quotedValues__masked_apostrophesKept() {
        assertEquals("Title \u2026 has already been taken; you don't have permission",
                GraphQLErrors.loggable("Title \"My secret plan\" has already been taken;"
                        + " you don't have permission"));
        assertEquals("Field \u2026 doesn't exist on type \u2026",
                GraphQLErrors.loggable("Field 'report' doesn't exist on type 'Milestone'"));
        assertEquals("No group <path>", GraphQLErrors.loggable("No group a/b"));
    }
}
