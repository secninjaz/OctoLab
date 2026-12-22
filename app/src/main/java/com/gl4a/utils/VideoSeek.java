package com.gl4a.utils;

import android.media.MediaPlayer;
import android.os.Build;
import android.widget.MediaController;

import androidx.annotation.Nullable;

/**
 * THE way the video player goes to a point in the video (#395): to the very frame asked
 * for. The platform player's own seek (VideoView.seekTo, MediaPlayer.seekTo(int)) goes to
 * the key frame at or before it, and a video with few key frames, as a screen recording
 * often has, went back by many seconds or to its start: a 45-second recording with key
 * frames at 0, 22 and 25 seconds, moved to 15 seconds, played from 0. The exact seek reads
 * the same part of the file from that key frame, decoding up to the frame asked for, so it
 * asks the server nothing more.
 * <p>
 * Needs Android 8 (MediaPlayer.SEEK_CLOSEST); before that, and while the player isn't
 * prepared (opening, or let go when the screen was left), the player's own seek as before,
 * which the view also keeps for when the video is prepared again.
 */
public final class VideoSeek {
    private VideoSeek() {
    }

    /** Goes to a point exactly, if it can: false to leave it to the player's own seek. */
    public interface Exact {
        boolean seekTo(int msec);
    }

    /**
     * {@code player}'s controls, with its seeks going to the exact frame when {@code exact}
     * can, else to {@code player}'s own seek; everything else is {@code player}'s.
     */
    public static MediaController.MediaPlayerControl exactSeeking(
            MediaController.MediaPlayerControl player, Exact exact) {
        return new ExactSeekingControl(player, exact);
    }

    /**
     * Seeks {@code player} to {@code msec} exactly: false (nothing done) before Android 8,
     * without a player, or when the player can't seek now.
     */
    public static boolean seekExactly(@Nullable MediaPlayer player, int msec) {
        // Inline, so lint sees the guard for SEEK_CLOSEST
        if (player == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        try {
            player.seekTo(msec, MediaPlayer.SEEK_CLOSEST);
            return true;
        } catch (IllegalStateException e) {
            // Let go meanwhile: the view's own seek keeps it for when it's prepared again
            return false;
        }
    }

    private static final class ExactSeekingControl implements MediaController.MediaPlayerControl {
        private final MediaController.MediaPlayerControl mPlayer;
        private final Exact mExact;

        ExactSeekingControl(MediaController.MediaPlayerControl player, Exact exact) {
            mPlayer = player;
            mExact = exact;
        }

        @Override
        public void seekTo(int pos) {
            if (!mExact.seekTo(pos)) mPlayer.seekTo(pos);
        }

        @Override
        public void start() {
            mPlayer.start();
        }

        @Override
        public void pause() {
            mPlayer.pause();
        }

        @Override
        public int getDuration() {
            return mPlayer.getDuration();
        }

        @Override
        public int getCurrentPosition() {
            return mPlayer.getCurrentPosition();
        }

        @Override
        public boolean isPlaying() {
            return mPlayer.isPlaying();
        }

        @Override
        public int getBufferPercentage() {
            return mPlayer.getBufferPercentage();
        }

        @Override
        public boolean canPause() {
            return mPlayer.canPause();
        }

        @Override
        public boolean canSeekBackward() {
            return mPlayer.canSeekBackward();
        }

        @Override
        public boolean canSeekForward() {
            return mPlayer.canSeekForward();
        }

        @Override
        public int getAudioSessionId() {
            return mPlayer.getAudioSessionId();
        }
    }
}
