package com.gl4a.utils;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.gl4a.R;

import java.util.List;
import java.util.Map;

import static com.gl4a.utils.GraphQLMaps.child;
import static com.gl4a.utils.GraphQLMaps.string;

/**
 * THE reading of a commit's signature as GitLab sends it (#398): GraphQL's
 * CommitSignature.verificationStatus, shown as GitLab web's signature badge
 * (commit/components/signature_badge.vue and commit/constants.js, CE and EE): "Verified" in
 * GitLab's success colours for VERIFIED, VERIFIED_SYSTEM (signed by GitLab) and VERIFIED_CA
 * (EE); "Unverified" in its neutral colours for the rest of GitLab's list. A value GitLab adds
 * later gets no badge, as GitLab web shows none for a value it doesn't know. In the app's GitLab
 * badge (CiStatus.bindBadge).
 * <p>
 * UNVERIFIED_AUTHOR_EMAIL (a valid signature whose committer email isn't verified to the key
 * owner, GitLab web's orange "Verified") is the app's Unverified, everywhere (#398, the user's
 * decision): Verified only ever when the committer's email is verified too. Its details still
 * say why, in GitLab's words ({@link #descriptionOf}).
 */
public final class CommitSignatures {
    private CommitSignatures() {
    }

    /** What the badge says and in which colours. */
    public enum Badge {
        VERIFIED(R.string.commit_signature_verified, CiStatus.Variant.SUCCESS),
        UNVERIFIED(R.string.commit_signature_unverified, CiStatus.Variant.NEUTRAL);

        public final int label;
        public final CiStatus.Variant variant;

        Badge(int label, CiStatus.Variant variant) {
            this.label = label;
            this.variant = variant;
        }
    }

    /** GitLab's badge for its verificationStatus; null for none (unsigned, or unknown). */
    @Nullable
    public static Badge badgeOf(@Nullable String verificationStatus) {
        if (verificationStatus == null) return null;
        switch (verificationStatus) {
            case "VERIFIED":
            case "VERIFIED_SYSTEM":
            case "VERIFIED_CA":
                return Badge.VERIFIED;
            case "UNVERIFIED":
            // A valid signature, but the committer email not verified: never Verified (#398)
            case "UNVERIFIED_AUTHOR_EMAIL":
            case "UNVERIFIED_KEY":
            case "UNKNOWN_KEY":
            case "OTHER_USER":
            case "SAME_USER_DIFFERENT_EMAIL":
            case "MULTIPLE_SIGNATURES":
            case "REVOKED_KEY":
            case "EXPIRED_KEY":
                return Badge.UNVERIFIED;
            default:
                return null;
        }
    }

    /**
     * The badge read out as {@code description} says it ("Commit signature %1$s", with
     * GitLab's word in lower case): "Commit signature verified".
     */
    public static String spoken(android.content.Context context, Badge badge,
            @androidx.annotation.StringRes int description) {
        String label = context.getString(badge.label);
        return context.getString(description, label.toLowerCase(java.util.Locale.getDefault()));
    }

    /** The badge in {@code view}, or the view gone when there's none. */
    public static void bind(TextView view, @Nullable String verificationStatus) {
        bind(view, verificationStatus, 0);
    }

    // ---------------------------------------------------------------------------------------
    // The badge's details, as GitLab web's signature popover (#398)
    // ---------------------------------------------------------------------------------------

    /** GitLab's GraphQL type names for a signature, also used for REST's signature_type. */
    public static final String GPG = "GpgSignature";
    public static final String X509 = "X509Signature";
    public static final String SSH = "SshSignature";

    /**
     * What GitLab says of a signature: its status and type, and the key as GitLab web's
     * popover shows it (the GPG key's ID, the SSH key's fingerprint, the X.509 certificate's
     * and its issuer's subject and subject key identifier). Any part may be missing.
     */
    public static final class Details {
        @Nullable public String status;
        @Nullable public String type;
        @Nullable public String gpgKeyId;
        @Nullable public String sshFingerprint;
        @Nullable public String certificateSubject;
        @Nullable public String certificateKeyIdentifier;
        @Nullable public String issuerSubject;
        @Nullable public String issuerKeyIdentifier;

        /** Written with a flag, for a commit handed to its page. */
        public static void writeTo(android.os.Parcel dest, @Nullable Details d) {
            dest.writeInt(d != null ? 1 : 0);
            if (d == null) return;
            dest.writeString(d.status);
            dest.writeString(d.type);
            dest.writeString(d.gpgKeyId);
            dest.writeString(d.sshFingerprint);
            dest.writeString(d.certificateSubject);
            dest.writeString(d.certificateKeyIdentifier);
            dest.writeString(d.issuerSubject);
            dest.writeString(d.issuerKeyIdentifier);
        }

        @Nullable
        public static Details readFrom(android.os.Parcel in) {
            if (in.readInt() != 1) return null;
            Details d = new Details();
            d.status = in.readString();
            d.type = in.readString();
            d.gpgKeyId = in.readString();
            d.sshFingerprint = in.readString();
            d.certificateSubject = in.readString();
            d.certificateKeyIdentifier = in.readString();
            d.issuerSubject = in.readString();
            d.issuerKeyIdentifier = in.readString();
            return d;
        }
    }

    /** A signature from GraphQL's CommitSignature with its type's fields; null for none. */
    @Nullable
    public static Details fromGraphQL(@Nullable Map<String, Object> signature) {
        if (signature == null) return null;
        Details d = new Details();
        d.status = string(signature, "verificationStatus");
        d.type = string(signature, "__typename");
        d.gpgKeyId = string(signature, "gpgKeyPrimaryKeyid");
        d.sshFingerprint = string(signature, "keyFingerprintSha256");
        Map<String, Object> certificate = child(signature, "x509Certificate");
        d.certificateSubject = string(certificate, "subject");
        d.certificateKeyIdentifier = string(certificate, "subjectKeyIdentifier");
        Map<String, Object> issuer = child(certificate, "x509Issuer");
        d.issuerSubject = string(issuer, "subject");
        d.issuerKeyIdentifier = string(issuer, "subjectKeyIdentifier");
        return d;
    }

    /**
     * GitLab's popover title for a status (commit/constants.js); 0 for none.
     * UNVERIFIED_AUTHOR_EMAIL takes the Unverified title, as its badge (#398).
     */
    public static int titleOf(@Nullable String status) {
        if (status == null) return 0;
        switch (status) {
            case "VERIFIED":
            case "VERIFIED_SYSTEM":
            case "VERIFIED_CA":
                return R.string.commit_signature_title_verified;
            case "OTHER_USER":
                return R.string.commit_signature_title_other_user;
            case "SAME_USER_DIFFERENT_EMAIL":
                return R.string.commit_signature_title_key_mismatch;
            case "MULTIPLE_SIGNATURES":
                return R.string.commit_signature_title_multiple;
            case "UNVERIFIED":
            case "UNVERIFIED_AUTHOR_EMAIL":
            case "UNVERIFIED_KEY":
            case "UNKNOWN_KEY":
            case "REVOKED_KEY":
            case "EXPIRED_KEY":
                return R.string.commit_signature_title_unverified;
            default:
                return 0;
        }
    }

    /** GitLab's popover description for a status (commit/constants.js, CE and EE); 0. */
    public static int descriptionOf(@Nullable String status) {
        if (status == null) return 0;
        switch (status) {
            case "VERIFIED": return R.string.commit_signature_description_verified;
            case "VERIFIED_SYSTEM": return R.string.commit_signature_description_system;
            case "VERIFIED_CA": return R.string.commit_signature_description_ca;
            case "UNVERIFIED_AUTHOR_EMAIL":
                return R.string.commit_signature_description_unverified_email;
            case "SAME_USER_DIFFERENT_EMAIL":
                return R.string.commit_signature_description_key_mismatch;
            case "MULTIPLE_SIGNATURES": return R.string.commit_signature_description_multiple;
            case "REVOKED_KEY": return R.string.commit_signature_description_revoked;
            case "EXPIRED_KEY": return R.string.commit_signature_description_expired;
            case "UNVERIFIED":
            case "UNVERIFIED_KEY":
            case "UNKNOWN_KEY":
            case "OTHER_USER":
                return R.string.commit_signature_description_unverified;
            default:
                return 0;
        }
    }

    /** GitLab's label before the key for a type ("GPG Key ID:"); 0 for X.509 or none. */
    public static int keyLabelOf(@Nullable String type) {
        if (GPG.equals(type)) return R.string.commit_signature_gpg_key;
        if (SSH.equals(type)) return R.string.commit_signature_ssh_key;
        return 0;
    }

    /** The key GitLab web's popover shows for the type; null without one. */
    @Nullable
    public static String keyOf(Details d) {
        if (GPG.equals(d.type)) return d.gpgKeyId;
        if (SSH.equals(d.type)) return d.sshFingerprint;
        return null;
    }

    /** GitLab's help link's words for the type (GPG's for a type it doesn't name). */
    public static int helpLabelOf(@Nullable String type) {
        if (X509.equals(type)) return R.string.commit_signature_help_x509;
        if (SSH.equals(type)) return R.string.commit_signature_help_ssh;
        return R.string.commit_signature_help_gpg;
    }

    /** GitLab's help page for the type, as its helpPagePath writes it: /help/… on the server. */
    public static String helpPathOf(@Nullable String type) {
        if (X509.equals(type)) return "help/user/project/repository/signed_commits/x509.md";
        if (SSH.equals(type)) return "help/user/project/repository/signed_commits/ssh.md";
        return "help/user/project/repository/signed_commits/_index.md";
    }

    /** An X.509 subject as GitLab web lists it: one line per comma-separated part. */
    public static List<String> subjectLines(@Nullable String subject) {
        List<String> lines = new java.util.ArrayList<>();
        if (subject == null) return lines;
        for (String part : subject.split(",")) lines.add(part);
        return lines;
    }

    /** A subject key identifier as GitLab web shows it: colons as spaces. */
    @Nullable
    public static String keyIdentifier(@Nullable String identifier) {
        return identifier != null ? identifier.replace(':', ' ') : null;
    }

    /**
     * The badge, as {@link #bind(TextView, String, int)}, that opens GitLab's details when
     * tapped ({@link #showDetails}).
     */
    public static void bind(TextView view, @Nullable Details details,
            @androidx.annotation.StringRes int description) {
        bind(view, details != null ? details.status : null, description);
        if (details == null || badgeOf(details.status) == null) {
            view.setOnClickListener(null);
            view.setClickable(false);
            return;
        }
        view.setOnClickListener(v -> showDetails(v.getContext(), details));
    }

    /**
     * GitLab web's signature popover, in the app's dialog: GitLab's title and description for
     * the status, the key (GPG key ID, SSH key fingerprint, or the X.509 certificate's and its
     * issuer's subject and key identifier) and GitLab's help link for the type, opened from
     * the server's help pages.
     */
    public static void showDetails(android.content.Context context, Details d) {
        int title = titleOf(d.status);
        CharSequence text = detailsText(context, d);
        String help = Pipelines.webUrl("/" + helpPathOf(d.type));
        androidx.appcompat.app.AlertDialog.Builder builder =
                new androidx.appcompat.app.AlertDialog.Builder(context)
                        .setMessage(text)
                        .setPositiveButton(R.string.close, null);
        if (title != 0) builder.setTitle(title);
        TextView link = null;
        if (help != null) {
            // GitLab's help link under the text, in the app's link style, as the sign-in
            // screen's "Create a token on …" (TextLink)
            View linkRow = android.view.LayoutInflater.from(builder.getContext())
                    .inflate(R.layout.dialog_text_link, null);
            link = linkRow.findViewById(R.id.text_link);
            link.setText(helpLabelOf(d.type));
            builder.setView(linkRow);
        }
        androidx.appcompat.app.AlertDialog dialog = builder.show();
        if (link != null) {
            link.setOnClickListener(v -> {
                dialog.dismiss();
                IntentUtils.launchBrowser(context, android.net.Uri.parse(help));
            });
        }
    }

    /**
     * The details dialog's text ({@link #showDetails}): GitLab's description for the status,
     * then the key (GPG key ID or SSH key fingerprint, fixed-width) or the X.509 certificate's
     * and its issuer's subject and key identifier.
     */
    static CharSequence detailsText(android.content.Context context, Details d) {
        int description = descriptionOf(d.status);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
        if (description != 0) text.append(context.getString(description));
        int keyLabel = keyLabelOf(d.type);
        if (keyLabel != 0) {
            String key = keyOf(d);
            text.append("\n\n").append(context.getString(keyLabel)).append(' ');
            int start = text.length();
            text.append(key != null ? key : context.getString(R.string.commit_signature_unknown));
            text.setSpan(AppFonts.monospaceSpan(), start,
                    text.length(), 0);
        }
        if (X509.equals(d.type)) {
            appendCertificate(context, text, R.string.commit_signature_certificate_subject,
                    d.certificateSubject, d.certificateKeyIdentifier);
            appendCertificate(context, text, R.string.commit_signature_certificate_issuer,
                    d.issuerSubject, d.issuerKeyIdentifier);
        }
        return text;
    }

    private static void appendCertificate(android.content.Context context,
            android.text.SpannableStringBuilder text, int title, @Nullable String subject,
            @Nullable String keyIdentifier) {
        if (subject == null) return;
        text.append("\n\n");
        int start = text.length();
        text.append(context.getString(title));
        text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start,
                text.length(), 0);
        for (String line : subjectLines(subject)) {
            text.append("\n\u2022 ").append(line);
        }
        if (keyIdentifier != null) {
            text.append("\n\u2022 ").append(context.getString(
                    R.string.commit_signature_key_identifier)).append(' ')
                    .append(keyIdentifier(keyIdentifier));
        }
    }

    /**
     * {@link #bind(TextView, String)}, read out as {@code description} says it ("Tag
     * signature %1$s", with GitLab's word in lower case), where the badge alone wouldn't say
     * what it's about; 0 for the badge's own word.
     */
    public static void bind(TextView view, @Nullable String verificationStatus,
            @androidx.annotation.StringRes int description) {
        Badge badge = badgeOf(verificationStatus);
        if (badge == null) {
            view.setVisibility(View.GONE);
            return;
        }
        String label = view.getContext().getString(badge.label);
        CiStatus.bindBadge(view, label, badge.variant);
        if (description != 0) {
            view.setContentDescription(spoken(view.getContext(), badge, description));
        }
        view.setVisibility(View.VISIBLE);
    }
}
