package com.gl4a.utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Profile pictures and logos are kept on the phone, apart from pictures in items, and asked
 * for again only when not fresh (#378). Plain JUnit.
 */
public class PictureStoreTest {
    private static final String LOGO = "https://gitlab.example.com/api/v4/projects/290/avatar"
            + "?v=1797020303&s=180";
    private static final String GRAVATAR = "https://www.gravatar.com/avatar/abc?s=180&d=404";
    private static final long DAY = 24L * 60 * 60 * 1000;
    private static final long NOW = 100 * DAY;

    private File mRoot;

    @Before
    public void setUp() throws IOException {
        mRoot = Files.createTempDirectory("pictures").toFile();
    }

    @After
    public void tearDown() {
        new PictureStore(mRoot, 1).deleteScope("");
        //noinspection ResultOfMethodCallIgnored
        mRoot.delete();
    }

    @Test
    public void isVersioned__gitLabsVersionOnly() {
        assertTrue(PictureStore.isVersioned(LOGO));
        assertTrue(PictureStore.isVersioned(
                "https://gitlab.example.com/api/v4/groups/5/avatar?v=1781274492&s=180"));
        assertFalse(PictureStore.isVersioned(GRAVATAR));
        assertFalse(PictureStore.isVersioned(
                "https://gitlab.example.com/uploads/-/system/user/avatar/7/avatar.png?s=180"));
        assertFalse(PictureStore.isVersioned("https://gitlab.example.com/x.png?v="));
        assertFalse(PictureStore.isVersioned(null));
    }

    @Test
    public void versioned__sameVersion_usedWithoutAsking() {
        PictureStore.Meta meta = new PictureStore.Meta(LOGO, NOW - 400 * DAY, "\"e1\"", null);
        assertTrue(PictureStore.isFresh(meta, LOGO, NOW));
    }

    @Test
    public void versioned__newVersion_askedOnceConditionally_notModifiedRecordsIt() {
        // GitLab's v follows the record's update time, not only the picture's
        String newer = LOGO.replace("1797020303", "1797142044");
        PictureStore.Meta meta = new PictureStore.Meta(LOGO, NOW - DAY, "\"e1\"",
                "Tue, 01 Dec 2026 10:00:00 GMT");
        assertFalse(PictureStore.isFresh(meta, newer, NOW));
        // The same picture's address: asked with its ETag and date, not downloaded in full
        assertTrue(PictureStore.canRevalidate(meta, newer));
        // "Not modified": kept, the new version recorded, not asked again
        PictureStore.Meta confirmed = meta.confirmedAt(newer, NOW);
        assertEquals(newer, confirmed.url);
        assertEquals("\"e1\"", confirmed.etag);
        assertTrue(PictureStore.isFresh(confirmed, newer, NOW + 400 * DAY));
        // Another picture's address (another user, a renamed upload) is asked in full
        String other = "https://gitlab.example.com/api/v4/projects/291/avatar?v=1797020303&s=180";
        assertFalse(PictureStore.isFresh(meta, other, NOW));
        assertFalse(PictureStore.canRevalidate(meta, other));
    }

    @Test
    public void withoutVersion__onlyGitLabsVDropped() {
        assertEquals("https://gitlab.example.com/api/v4/projects/290/avatar?s=180",
                PictureStore.withoutVersion(LOGO));
        assertEquals(GRAVATAR, PictureStore.withoutVersion(GRAVATAR));
        assertEquals("https://gitlab.example.com/uploads/-/system/user/avatar/7/avatar.png",
                PictureStore.withoutVersion(
                        "https://gitlab.example.com/uploads/-/system/user/avatar/7/avatar.png"
                                + "?v=1797142044"));
    }

    @Test
    public void unversioned__aWeek_thenAskedAgainConditionally() {
        PictureStore.Meta meta = new PictureStore.Meta(GRAVATAR, NOW - 6 * DAY, "\"e1\"", null);
        assertTrue(PictureStore.isFresh(meta, GRAVATAR, NOW));
        PictureStore.Meta old = new PictureStore.Meta(GRAVATAR, NOW - 8 * DAY, "\"e1\"", null);
        assertFalse(PictureStore.isFresh(old, GRAVATAR, NOW));
        assertTrue(PictureStore.canRevalidate(old, GRAVATAR));
        // Confirmed unchanged (304): another week
        assertTrue(PictureStore.isFresh(old.confirmedAt(NOW), GRAVATAR, NOW + 6 * DAY));
        // Without a validator, or at another address: asked plainly
        assertFalse(PictureStore.canRevalidate(
                new PictureStore.Meta(GRAVATAR, 0, null, null), GRAVATAR));
        assertFalse(PictureStore.canRevalidate(old, GRAVATAR + "&x=1"));
    }

    @Test
    public void fallbackForAVersionedAddress__agesOutAfterAWeek() {
        // The versioned address failed; Gravatar answered: kept under the address, a week
        PictureStore.Meta meta = new PictureStore.Meta(LOGO, NOW - 2 * DAY, null, null, true);
        assertTrue(PictureStore.isFresh(meta, LOGO, NOW));
        assertFalse(PictureStore.isFresh(
                new PictureStore.Meta(LOGO, NOW - 8 * DAY, null, null, true), LOGO, NOW));
        // Also after a restart
        PictureStore store = new PictureStore(mRoot, PictureStore.MAX_BYTES);
        store.put("s", 1, new byte[] { 1 }, meta);
        PictureStore.Meta read = new PictureStore(mRoot, PictureStore.MAX_BYTES).use("s", 1);
        assertNotNull(read);
        assertTrue(read.agesOut);
        assertTrue(read.confirmedAt(NOW).agesOut);
    }

    @Test
    public void validators__onlyWhatAHeaderMayCarry() {
        PictureStore.Meta meta = new PictureStore.Meta(GRAVATAR, NOW, "\"é1\"", "Tue\n01");
        assertNull(meta.etag);
        assertNull(meta.lastModified);
        assertFalse(PictureStore.canRevalidate(meta, GRAVATAR));
        assertEquals("W/\"x 1\"", new PictureStore.Meta(GRAVATAR, NOW, "W/\"x 1\"", null).etag);
    }

    @Test
    public void deletedScope__aDownloadStillRunningPutsNothingBack() {
        PictureStore store = new PictureStore(mRoot, PictureStore.MAX_BYTES);
        PictureStore.Meta meta = new PictureStore.Meta(LOGO, NOW, null, null);
        store.put("s/@a", 5, new byte[] { 1 }, meta);
        store.deleteScope("s/@a");
        store.put("s/@a", 6, new byte[] { 1 }, meta);
        assertNull(store.use("s/@a", 6));
        // Other accounts unaffected; the account added again keeps them again
        store.put("s/@ab", 6, new byte[] { 1 }, meta);
        assertNotNull(store.use("s/@ab", 6));
        store.allowScope("s/@a");
        store.put("s/@a", 6, new byte[] { 1 }, meta);
        assertNotNull(store.use("s/@a", 6));
        assertFalse(new File(mRoot, "s/@a/6.png.tmp").exists());
    }

    @Test
    public void savedByAnOlderVersion__aWeekWithoutAsking_thenAskedPlainly() {
        PictureStore.Meta taken = PictureStore.keptBefore(NOW);
        // Whatever its address now, versioned or not: no burst of downloads after an update
        assertTrue(PictureStore.isFresh(taken, LOGO, NOW + 6 * DAY));
        assertTrue(PictureStore.isFresh(taken, GRAVATAR, NOW + 6 * DAY));
        assertTrue(PictureStore.isFresh(taken, null, NOW + 6 * DAY));
        assertFalse(PictureStore.isFresh(taken, LOGO, NOW + 8 * DAY));
        assertFalse(PictureStore.canRevalidate(taken, LOGO));
        // Given once, kept across a restart
        PictureStore store = new PictureStore(mRoot, PictureStore.MAX_BYTES);
        new File(mRoot, "gitlab.example.com/@a").mkdirs();
        store.put("gitlab.example.com/@a", 5, new byte[] { 1 }, taken);
        assertTrue(store.hasMeta("gitlab.example.com/@a", 5));
        assertTrue(PictureStore.isFresh(new PictureStore(mRoot, PictureStore.MAX_BYTES)
                .use("gitlab.example.com/@a", 5), LOGO, NOW + DAY));
    }

    @Test
    public void foundByLookup__byAgeAlone() {
        PictureStore.Meta meta = new PictureStore.Meta(LOGO, NOW - 2 * DAY, null, null);
        assertTrue(PictureStore.isFresh(meta, null, NOW));
        assertFalse(PictureStore.isFresh(
                new PictureStore.Meta(LOGO, NOW - 8 * DAY, null, null), null, NOW));
    }

    @Test
    public void keptBeforeThisStore__notFresh() {
        assertFalse(PictureStore.isFresh(null, LOGO, NOW));
        assertFalse(PictureStore.isFresh(null, null, NOW));
    }

    @Test
    public void put_use__survivesANewStore() {
        new PictureStore(mRoot, PictureStore.MAX_BYTES).put("gitlab.example.com", 7,
                new byte[] { 1, 2, 3 },
                new PictureStore.Meta(GRAVATAR, NOW, "\"e1\"", "Tue, 01 Dec 2026 10:00:00 GMT"));
        // As after a restart
        PictureStore store = new PictureStore(mRoot, PictureStore.MAX_BYTES);
        PictureStore.Meta meta = store.use("gitlab.example.com", 7);
        assertNotNull(meta);
        assertEquals(GRAVATAR, meta.url);
        assertEquals(NOW, meta.savedAt);
        assertEquals("\"e1\"", meta.etag);
        assertEquals("Tue, 01 Dec 2026 10:00:00 GMT", meta.lastModified);
        assertEquals(3, store.pictureFile("gitlab.example.com", 7).length());
        assertNull(store.use("gitlab.example.com", 8));
    }

    @Test
    public void logosPerAccount__keptApart_andRemovedWithTheAccount() {
        PictureStore store = new PictureStore(mRoot, PictureStore.MAX_BYTES);
        store.put("gitlab.example.com/@a", 5, new byte[] { 1 },
                new PictureStore.Meta(LOGO, NOW, null, null));
        assertNull(store.use("gitlab.example.com/@b", 5));
        assertNull(store.use("gitlab.example.com", 5));
        store.deleteScope("gitlab.example.com/@a");
        assertNull(store.use("gitlab.example.com/@a", 5));
    }

    @Test
    public void overTheLimit__leastRecentlyUsedRemoved() {
        PictureStore store = new PictureStore(mRoot, 3000);
        byte[] picture = new byte[1000];
        PictureStore.Meta meta = new PictureStore.Meta(GRAVATAR, NOW, null, null);
        store.put("s", 1, picture, meta);
        store.put("s", 2, picture, meta);
        // Used long ago
        assertTrue(store.pictureFile("s", 1).setLastModified(1000));
        assertTrue(store.pictureFile("s", 2).setLastModified(2000));
        store.put("s", 3, picture, meta);
        assertFalse(store.pictureFile("s", 1).exists());
        assertTrue(store.pictureFile("s", 2).exists() || store.pictureFile("s", 3).exists());
        assertTrue(store.pictureFile("s", 3).exists());
    }
}
