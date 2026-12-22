package com.gl4a.utils;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.gl4a.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * GitLab's UNVERIFIED_AUTHOR_EMAIL (a valid signature whose committer email isn't verified to
 * the key owner, GitLab web's orange "Verified") is the app's Unverified on every surface
 * that binds the shared badge (#398, the user's decision): the commit page's badge and the
 * release page's commit and tag badges look, say and read out as Unverified; the details
 * dialog still says why, in GitLab's words, with the key as before. The commit rows' badge and
 * ID are VerifiedCommitIdTest's.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class UnverifiedEmailSignatureTest {

    private static Context context() {
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);
    }

    private static CommitSignatures.Details details(String status) {
        CommitSignatures.Details d = new CommitSignatures.Details();
        d.status = status;
        d.type = CommitSignatures.GPG;
        d.gpgKeyId = "00065DEC13E374A9";
        return d;
    }

    /** The badge as a screen binds it, with that screen's spoken text (0 for its own word). */
    private static TextView bound(String status, int description) {
        TextView view = new TextView(context());
        view.setVisibility(View.GONE);
        CommitSignatures.bind(view, details(status), description);
        return view;
    }

    private static int background(TextView view) {
        return ((GradientDrawable) view.getBackground()).getColor().getDefaultColor();
    }

    @Test
    public void everySurfacesBadge_isUnverified() {
        // The commit page (its own word), the release page's commit and tag badges
        int[] surfaces = { 0, R.string.release_commit_signature_description,
                R.string.release_tag_signature_description };
        for (int description : surfaces) {
            TextView badge = bound("UNVERIFIED_AUTHOR_EMAIL", description);
            TextView unverified = bound("UNVERIFIED", description);
            String what = "surface " + description;
            assertEquals(what, View.VISIBLE, badge.getVisibility());
            assertEquals(what, "Unverified", badge.getText().toString());
            assertEquals(what, ContextCompat.getColor(badge.getContext(),
                    R.color.ci_neutral_text), badge.getCurrentTextColor());
            assertEquals(what, ContextCompat.getColor(badge.getContext(),
                    R.color.ci_neutral_bg), background(badge));
            // Exactly as GitLab's Unverified
            assertEquals(what, unverified.getText().toString(), badge.getText().toString());
            assertEquals(what, unverified.getCurrentTextColor(), badge.getCurrentTextColor());
            assertEquals(what, background(unverified), background(badge));
            assertEquals(what, String.valueOf(unverified.getContentDescription()),
                    String.valueOf(badge.getContentDescription()));
            // Still opens the details
            assertTrue(what, badge.hasOnClickListeners());
        }
        assertEquals("Commit signature unverified", String.valueOf(bound(
                "UNVERIFIED_AUTHOR_EMAIL", R.string.release_commit_signature_description)
                .getContentDescription()));
        assertEquals("Tag signature unverified", String.valueOf(bound(
                "UNVERIFIED_AUTHOR_EMAIL", R.string.release_tag_signature_description)
                .getContentDescription()));
    }

    @Test
    public void verifiedStatuses_stayGreen() {
        for (String status : new String[] { "VERIFIED", "VERIFIED_SYSTEM", "VERIFIED_CA" }) {
            TextView badge = bound(status, R.string.release_commit_signature_description);
            assertEquals(status, "Verified", badge.getText().toString());
            assertEquals(status, ContextCompat.getColor(badge.getContext(),
                    R.color.ci_success_text), badge.getCurrentTextColor());
            assertEquals(status, ContextCompat.getColor(badge.getContext(),
                    R.color.ci_success_bg), background(badge));
            assertEquals(status, "Commit signature verified",
                    String.valueOf(badge.getContentDescription()));
        }
    }

    @Test
    public void detailsDialog_saysWhy_keyAsBefore() {
        Context context = context();
        String text = CommitSignatures.detailsText(context, details("UNVERIFIED_AUTHOR_EMAIL"))
                .toString();
        assertEquals("This commit was previously signed with a verified signature and verified"
                + " committer email address. However the committer email address is no longer"
                + " verified to the same user.\n\nGPG Key ID: 00065DEC13E374A9", text);
        // Its title is Unverified's: never "Verified" in it
        String title = context.getString(
                CommitSignatures.titleOf("UNVERIFIED_AUTHOR_EMAIL"));
        assertEquals("Unverified signature", title);
        // Another status's text as before
        assertEquals("This commit was signed with an unverified signature.\n\n"
                + "GPG Key ID: 00065DEC13E374A9",
                CommitSignatures.detailsText(context, details("UNVERIFIED")).toString());
    }
}
