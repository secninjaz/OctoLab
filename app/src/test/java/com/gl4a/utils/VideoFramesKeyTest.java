package com.gl4a.utils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * A video's first frame is read and kept once whichever of its addresses a page links
 * (#395): it was read twice when linked by the project's path and by its id. Only uploads on
 * the account's own server are merged; still per account, and different videos, and any
 * other site's files, stay apart.
 */
@RunWith(RobolectricTestRunner.class)
public class VideoFramesKeyTest {
    private static final String SERVER = "https://gitlab.example.org";
    private static final String SECRET = "93f89519e56c165c63b08d2e6658b9cb";
    private static final String BY_PATH =
            SERVER + "/group/sub/project/uploads/" + SECRET + "/clip.mp4";
    private static final String BY_ID =
            SERVER + "/-/project/5261717/uploads/" + SECRET + "/clip.mp4";
    private static final String API_BY_PATH = SERVER + "/api/v4/projects/"
            + "group%2Fsub%2Fproject/uploads/" + SECRET + "/clip.mp4";
    private static final String API_BY_ID =
            SERVER + "/api/v4/projects/5261717/uploads/" + SECRET + "/clip.mp4";

    @Test
    public void everyAddressOfAnUpload_isOneVideo() {
        String one = PictureAddresses.uploadIdentity(BY_PATH, SERVER);
        assertEquals(one, PictureAddresses.uploadIdentity(BY_ID, SERVER));
        assertEquals(one, PictureAddresses.uploadIdentity(API_BY_PATH, SERVER));
        assertEquals(one, PictureAddresses.uploadIdentity(API_BY_ID, SERVER));
    }

    @Test
    public void serverUnderAPath_too() {
        String server = "https://example.org/gitlab";
        String one = PictureAddresses.uploadIdentity(
                server + "/group/project/uploads/" + SECRET + "/clip.mp4", server);
        assertEquals(one, PictureAddresses.uploadIdentity(
                server + "/-/project/7/uploads/" + SECRET + "/clip.mp4", server));
        assertEquals(one, PictureAddresses.uploadIdentity(
                server + "/api/v4/projects/7/uploads/" + SECRET + "/clip.mp4", server));
    }

    @Test
    public void groupUploads_apartFromProjects() {
        String group = SERVER + "/groups/group/sub/-/uploads/" + SECRET + "/clip.mp4";
        assertEquals(PictureAddresses.uploadIdentity(group, SERVER),
                PictureAddresses.uploadIdentity(
                        SERVER + "/-/group/12/uploads/" + SECRET + "/clip.mp4", SERVER));
        assertNotEquals(PictureAddresses.uploadIdentity(group, SERVER),
                PictureAddresses.uploadIdentity(BY_ID, SERVER));
    }

    @Test
    public void readKey_sameForBothAddresses_sameAccount() {
        OkHttpClient account = new OkHttpClient();
        assertEquals(VideoFrames.readKey(account, SERVER, BY_PATH),
                VideoFrames.readKey(account, SERVER, BY_ID));
        assertEquals(VideoFrames.readKey(account, SERVER, API_BY_PATH),
                VideoFrames.readKey(account, SERVER, API_BY_ID));
    }

    @Test
    public void readKey_stillPerAccount() {
        OkHttpClient one = new OkHttpClient();
        OkHttpClient other = new OkHttpClient();
        assertNotEquals(VideoFrames.readKey(one, SERVER, BY_PATH),
                VideoFrames.readKey(other, SERVER, BY_ID));
    }

    @Test
    public void otherVideos_stayApart() {
        OkHttpClient account = new OkHttpClient();
        String key = VideoFrames.readKey(account, SERVER, BY_ID);
        // Another file name, another upload
        assertNotEquals(key, VideoFrames.readKey(account, SERVER,
                BY_ID.replace("clip.mp4", "b.mp4")));
        assertNotEquals(key, VideoFrames.readKey(account, SERVER,
                BY_ID.replace(SECRET, "0123456789abcdef0123456789abcdef")));
    }

    @Test
    public void otherSites_neverMerged() {
        // Two other sites with GitLab-like addresses: each file its own, by its full address
        String one = "https://videos.example.com/a/uploads/" + SECRET + "/clip.mp4";
        String other = "https://videos.example.com/b/uploads/" + SECRET + "/clip.mp4";
        assertEquals(one, PictureAddresses.uploadIdentity(one, SERVER));
        assertEquals(other, PictureAddresses.uploadIdentity(other, SERVER));
        OkHttpClient account = new OkHttpClient();
        assertNotEquals(VideoFrames.readKey(account, SERVER, one),
                VideoFrames.readKey(account, SERVER, other));
        // Nor on a server that isn't the account's, nor without an account
        assertEquals(BY_ID, PictureAddresses.uploadIdentity(BY_ID, "https://other.example.org"));
        assertEquals(BY_ID, PictureAddresses.uploadIdentity(BY_ID, null));
        assertNotEquals(VideoFrames.readKey(account, null, BY_PATH),
                VideoFrames.readKey(account, null, BY_ID));
    }

    @Test
    public void notAnUpload_keptAsItIs() {
        String raw = SERVER + "/group/project/-/raw/main/docs/clip.mp4";
        assertEquals(raw, PictureAddresses.uploadIdentity(raw, SERVER));
        assertEquals("not an address",
                PictureAddresses.uploadIdentity("not an address", SERVER));
    }
}
