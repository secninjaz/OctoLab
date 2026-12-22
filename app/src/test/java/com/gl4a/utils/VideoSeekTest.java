package com.gl4a.utils;

import android.widget.MediaController;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The video player's seek bar goes to the frame chosen (#395), not the key frame before it;
 * where it can't, the player's own seek, as before, and the rest of the controls unchanged.
 */
public class VideoSeekTest {
    /** The view's controls, recording what they were asked. */
    private static final class FakeView implements MediaController.MediaPlayerControl {
        final List<String> calls = new ArrayList<>();

        @Override public void start() { calls.add("start"); }
        @Override public void pause() { calls.add("pause"); }
        @Override public int getDuration() { return 45_300; }
        @Override public int getCurrentPosition() { return 1_234; }
        @Override public void seekTo(int pos) { calls.add("seekTo " + pos); }
        @Override public boolean isPlaying() { return true; }
        @Override public int getBufferPercentage() { return 42; }
        @Override public boolean canPause() { return true; }
        @Override public boolean canSeekBackward() { return false; }
        @Override public boolean canSeekForward() { return true; }
        @Override public int getAudioSessionId() { return 7; }
    }

    @Test
    public void seekBar_goesToTheExactFrame_whenItCan() {
        FakeView view = new FakeView();
        List<Integer> exact = new ArrayList<>();
        MediaController.MediaPlayerControl control = VideoSeek.exactSeeking(view, msec -> {
            exact.add(msec);
            return true;
        });
        control.seekTo(15_000);
        assertEquals(List.of(15_000), exact);
        // Not also the view's own seek to the key frame before it
        assertTrue(view.calls.isEmpty());
    }

    @Test
    public void seekBar_fallsBackToThePlayersOwnSeek() {
        // Before Android 8, or while the video isn't prepared: as before
        FakeView view = new FakeView();
        MediaController.MediaPlayerControl control = VideoSeek.exactSeeking(view, msec -> false);
        control.seekTo(15_000);
        assertEquals(List.of("seekTo 15000"), view.calls);
    }

    @Test
    public void otherControls_unchanged() {
        FakeView view = new FakeView();
        MediaController.MediaPlayerControl control = VideoSeek.exactSeeking(view, msec -> true);
        control.start();
        control.pause();
        assertEquals(List.of("start", "pause"), view.calls);
        assertEquals(45_300, control.getDuration());
        assertEquals(1_234, control.getCurrentPosition());
        assertTrue(control.isPlaying());
        assertEquals(42, control.getBufferPercentage());
        assertTrue(control.canPause());
        assertFalse(control.canSeekBackward());
        assertTrue(control.canSeekForward());
        assertEquals(7, control.getAudioSessionId());
    }

    @Test
    public void noPlayer_leftToTheView() {
        assertFalse(VideoSeek.seekExactly(null, 15_000));
    }
}
