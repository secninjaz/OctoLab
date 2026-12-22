package com.gl4a.utils;

import android.os.Parcel;

import com.gl4a.gitlab.model.GitLabComment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A comment handed to another screen keeps its thread, e.g. the diff viewer showing a line's
 * comments thread by thread (#392), and every field parcelled before it is read as before.
 */
@RunWith(RobolectricTestRunner.class)
public class CommentParcelThreadTest {
    private static GitLabComment roundTrip(GitLabComment comment) {
        Parcel parcel = Parcel.obtain();
        try {
            comment.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return GitLabComment.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void threadKept_withTheFieldsBeforeIt() {
        GitLabComment c = new GitLabComment();
        c.id = 42;
        c.body = "reply";
        c.userCanAdmin = Boolean.TRUE;
        c.userCanResolve = null;
        c.diffPosition = new GitLabComment.DiffPosition();
        c.diffPosition.newPath = "a.txt";
        c.diffPosition.newLine = 7;
        c.withThread("abc123", true);

        GitLabComment back = roundTrip(c);
        assertEquals("abc123", back.discussionId());
        assertTrue(back.isThreadReply());
        assertEquals(42, back.id());
        assertEquals("reply", back.body());
        assertEquals(Boolean.TRUE, back.userCanAdmin);
        assertNull(back.userCanResolve);
        assertEquals("a.txt", back.path());
        assertEquals(Integer.valueOf(7), back.position());
    }

    @Test
    public void resolvePermission_handedToTheDiffViewer_keptTrueFalseAndUnknown() {
        // As the merge request hands its comments to the file view: the intent's compressed
        // "comments" list, read back as DiffViewerActivity reads it (#386)
        java.util.ArrayList<GitLabComment> comments = new java.util.ArrayList<>();
        Boolean[] values = { Boolean.FALSE, Boolean.TRUE, null };
        for (int i = 0; i < values.length; i++) {
            GitLabComment c = new GitLabComment();
            c.id = 10 + i;
            c.resolvable = true;
            c.userCanResolve = values[i];
            c.withThread("t" + i, false);
            comments.add(c);
        }
        android.content.Intent intent = new android.content.Intent();
        IntentUtils.putCompressedExtra(intent, "comments", comments);
        java.util.List<GitLabComment> back = IntentUtils.getCompressedExtra(intent, "comments");

        assertEquals(3, back.size());
        assertEquals(Boolean.FALSE, back.get(0).userCanResolve);
        assertEquals(Boolean.TRUE, back.get(1).userCanResolve);
        assertNull(back.get(2).userCanResolve);
        assertTrue(back.get(0).resolvable);
        assertEquals("t0", back.get(0).discussionId());
        // A single parcel round trip, the same
        assertEquals(Boolean.FALSE, roundTrip(comments.get(0)).userCanResolve);
    }

    @Test
    public void noThread_staysNone() {
        GitLabComment c = new GitLabComment();
        c.id = 1;
        GitLabComment back = roundTrip(c);
        assertNull(back.discussionId());
        assertFalse(back.isThreadReply());
    }
}
