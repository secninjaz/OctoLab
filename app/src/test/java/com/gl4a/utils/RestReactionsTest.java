package com.gl4a.utils;

import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabUser;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.reactivex.Single;
import retrofit2.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** REST reactions keep GitLab's own award IDs, never removing one by another (#378). */
public class RestReactionsTest {

    private static GitLabReaction reaction(long id, String name, String username) {
        GitLabReaction r = new GitLabReaction();
        r.id = id;
        r.name = name;
        r.user = GitLabUser.create(username, 0);
        return r;
    }

    @Test
    public void ownId__theViewersOfThatEmoji() {
        List<GitLabReaction> reactions = Arrays.asList(reaction(5, "thumbsup", "other"),
                reaction(7, "heart", "me"), reaction(9, "thumbsup", "me"));
        assertEquals(9, RestReactions.ownId(reactions, "thumbsup", "me"));
        assertEquals(7, RestReactions.ownId(reactions, "heart", "me"));
        assertEquals(0, RestReactions.ownId(reactions, "rocket", "me"));
        assertEquals(0, RestReactions.ownId(null, "heart", "me"));
    }

    @Test
    public void realId__deletedByIt_noLookup() {
        List<Long> deleted = new ArrayList<>();
        boolean done = RestReactions.removed(42,
                id -> {
                    deleted.add(id);
                    return Single.just(Response.<Void>success(null));
                },
                Single.error(new AssertionError("not looked up"))).blockingGet();
        assertTrue(done);
        assertEquals(Arrays.asList(42L), deleted);
    }

    @Test
    public void noIdNorEmoji__nothingSent() {
        List<Long> deleted = new ArrayList<>();
        Throwable error = null;
        try {
            RestReactions.removed(0,
                    id -> {
                        deleted.add(id);
                        return Single.just(Response.<Void>success(null));
                    },
                    Single.just(new ArrayList<GitLabReaction>())).blockingGet();
        } catch (RuntimeException e) {
            error = e;
        }
        assertTrue(error != null);
        // No DELETE …/0
        assertTrue(deleted.isEmpty());
    }
}
