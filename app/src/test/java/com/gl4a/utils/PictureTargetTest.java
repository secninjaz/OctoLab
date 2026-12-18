package com.gl4a.utils;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import okhttp3.Request;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A profile picture or logo is loaded for the account of the screen its view was bound on,
 * decided then; an account switch before it's sent changes nothing about it (#378). Plain
 * JUnit.
 */
public class PictureTargetTest {
    private static final String SERVER_X = "https://gitlab.example.com";
    private static final String SERVER_Y = "https://git.example.org/gitlab";

    /** The app's accounts: a and b on server X, c on server Y; the active one can change. */
    private static final class App implements PictureTarget.Accounts {
        final Map<String, String> servers = new HashMap<>();
        String active;

        App() {
            servers.put("a", SERVER_X + "/");
            servers.put("b", SERVER_X);
            servers.put("c", SERVER_Y);
        }

        @Override
        public String serverOf(String login) {
            return servers.get(login);
        }

        @Override
        public String folderOf(String server) {
            return server.replaceAll("^https?://", "").replaceAll("[^a-z0-9.-]", "_");
        }

        /** What binding a row does: the shown screen's account, the active one now. */
        PictureTarget bind() {
            return PictureTarget.of(active, this);
        }
    }

    @Test
    public void queuedLogoAfterAnAccountSwitch_keepsAsAccountAndFolder() {
        App app = new App();
        app.active = "a";
        // A project list of account a binds its rows; the logos are queued
        PictureTarget queued = app.bind();
        // The drawer switches to account b on the same server before they're sent
        app.active = "b";
        PictureTarget afterSwitch = app.bind();

        assertEquals("a", queued.account);
        assertEquals("gitlab.example.com/@a", queued.logoScope);
        assertNotEquals(afterSwitch.logoScope, queued.logoScope);
        // Asked for as a, so signed in as a, and kept in a's folder
        Request request = queued.named(new Request.Builder())
                .url(queued.projectUrl(290)).build();
        assertEquals("a", ViewingAccount.of(request));
        assertEquals(SERVER_X + "/api/v4/projects/290", request.url().toString());
        // The account that's active now gets its own, apart
        assertEquals("b", afterSwitch.account);
        assertEquals("gitlab.example.com/@b", afterSwitch.logoScope);
        // Profile pictures stay the server's, shared: ids are per server
        assertEquals(queued.userScope, afterSwitch.userScope);
    }

    @Test
    public void switchToAnotherServer_neverLooksUpXsProjectIdOnY() {
        App app = new App();
        app.active = "a";
        PictureTarget onX = app.bind();
        app.active = "c";
        PictureTarget onY = app.bind();

        // Every lookup of a's queued logo stays on X, as a
        assertTrue(onX.projectUrl(5).startsWith(SERVER_X + "/api/v4/"));
        assertTrue(onX.groupUrl(7).startsWith(SERVER_X + "/api/v4/"));
        assertTrue(onX.groupAvatarUrl(7, "/uploads/-/system/group/avatar/7/g.png?v=12")
                .startsWith(SERVER_X + "/api/v4/groups/7/avatar"));
        assertEquals(SERVER_X + "/uploads/x.png", onX.absolute("/uploads/x.png"));
        assertFalse(onX.projectUrl(5).startsWith(SERVER_Y));
        assertFalse(onX.logoScope.startsWith(onY.userScope));
        // And c's on Y, under its path
        assertEquals(SERVER_Y + "/api/v4/projects/5", onY.projectUrl(5));
        assertEquals("git.example.org_gitlab", onY.userScope);
    }

    @Test
    public void groupLogo_carriesGitLabsVersion() {
        PictureTarget target = PictureTarget.of("a", new App());
        assertEquals(SERVER_X + "/api/v4/groups/5/avatar?v=1781274492", target.groupAvatarUrl(5,
                SERVER_X + "/uploads/-/system/group/avatar/5/signal.png?v=1781274492"));
        assertEquals(SERVER_X + "/api/v4/groups/5/avatar", target.groupAvatarUrl(5, null));
        assertEquals(SERVER_X + "/api/v4/groups/5/avatar",
                target.groupAvatarUrl(5, "/uploads/-/system/group/avatar/5/signal.png"));
    }

    @Test
    public void screenWhoseAccountIsGone_orNone_sendsNothing() {
        PictureTarget gone = PictureTarget.of(AccountScope.NONE, new App());
        assertFalse(gone.sends());
        assertNull(gone.apiBase());
        assertEquals(AccountScope.NONE, ViewingAccount.of(
                gone.named(new Request.Builder()).url(SERVER_X + "/x.png").build()));
        PictureTarget none = PictureTarget.of(null, new App());
        assertFalse(none.sends());
        assertNull(ViewingAccount.of(none.named(new Request.Builder()).url(SERVER_X).build()));
    }

    @Test
    public void accountFolders_neverShared() {
        assertEquals("jay", PictureTarget.accountFolder("jay"));
        assertEquals("Jay", PictureTarget.accountFolder("Jay"));
        assertEquals("jay_0040git.example.org", PictureTarget.accountFolder("jay@git.example.org"));
        assertNotEquals(PictureTarget.accountFolder("a_b"), PictureTarget.accountFolder("a@b"));
        assertEquals("_.x", PictureTarget.accountFolder(".x"));
    }
}
