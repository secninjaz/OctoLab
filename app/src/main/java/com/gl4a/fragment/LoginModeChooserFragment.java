package com.gl4a.fragment;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Pair;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.RadioGroup;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.ServiceFactory;
import com.gl4a.activities.GitLabLoginActivity;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.gitlab.service.GitLabUserService;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.RxUtils;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.regex.Pattern;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import io.reactivex.Single;

public class LoginModeChooserFragment extends DialogFragment implements
        RadioGroup.OnCheckedChangeListener, View.OnClickListener {

    public interface ParentCallback {
        /** Signing in with OAuth on {@code instanceUrl}, one OctoLab is registered on (#70). */
        void onLoginStartOauth(String instanceUrl);
        /** @param server the server the token was checked against, the account's (#378) */
        void onLoginFinished(String token, GitLabUser user, String server);
        void onLoginFailed(Throwable error);
        void onLoginCanceled();
    }

    public static LoginModeChooserFragment newInstance() {
        return new LoginModeChooserFragment();
    }

    // GitLab OAuth scopes
    public static final String SCOPES = "api read_user read_repository write_repository openid";

    private RadioGroup mModeGroup;
    private View mOauthContainer;
    private View mTokenContainer;
    private View mProgressContainer;
    private WrappedEditor mToken;
    private WrappedEditor mInstanceUrl;
    private android.widget.TextView mCreateTokenLink;
    private Button mOkButton;
    private ParentCallback mCallback;

    @Override
    public void onAttach(Context context) {
        super.onAttach(context);
        if (!(context instanceof ParentCallback)) {
            throw new IllegalArgumentException("Activity must implement ParentCallback");
        }
        mCallback = (ParentCallback) context;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        LayoutInflater inflater = LayoutInflater.from(getActivity());
        View view = inflater.inflate(R.layout.login_dialog, null);

        mModeGroup = view.findViewById(R.id.login_mode);
        mModeGroup.setOnCheckedChangeListener(this);

        mOauthContainer = view.findViewById(R.id.oauth_container);
        mTokenContainer = view.findViewById(R.id.token_container);
        mProgressContainer = view.findViewById(R.id.progress_container);

        mToken = new WrappedEditor(view, R.id.token, R.id.token_wrapper) {
            // GitLab tokens: glpat-XXXX (PAT), glgat-XXXX (group), gldt-XXXX (deploy),
            // glsoat-XXXX (service account), or legacy 20-char alphanumeric. All use only
            // letters, digits, '_', '-' and '.', and are at least 20 characters (#168).
            private final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_.\\-]{20,}");
            @Override
            protected int getTextErrorResId(Editable s) {
                int resId = super.getTextErrorResId(s);
                if (resId == 0 && !TOKEN_PATTERN.matcher(s.toString().trim()).matches()) {
                    resId = R.string.credentials_error_invalid_token;
                }
                return resId;
            }
        };

        // Instance URL field for self-hosted GitLab
        mInstanceUrl = new WrappedEditor(view, R.id.instance_url, R.id.instance_url_wrapper) {
            @Override
            protected int getTextErrorResId(Editable s) {
                // Empty is OK — defaults to gitlab.com
                return 0;
            }

            @Override
            public void afterTextChanged(Editable s) {
                super.afterTextChanged(s);
                updateCreateTokenLink();
                updateOauthAvailability();
            }
        };
        mCreateTokenLink = view.findViewById(R.id.create_token_link);
        mCreateTokenLink.setOnClickListener(v -> IntentUtils.openInCustomTabOrBrowser(
                requireActivity(), Uri.parse(enteredInstanceUrl()
                        + "/-/user_settings/personal_access_tokens")
                        .buildUpon()
                        .appendQueryParameter("name", "OctoLab")
                        .appendQueryParameter("scopes", "api,read_user")
                        .build()));
        // Pre-fill with current instance URL
        android.widget.EditText urlEdit = view.findViewById(R.id.instance_url);
        // The active account's server, or where the app starts without one (#378)
        if (urlEdit != null) urlEdit.setText(Gl4Application.get().getInstanceUrl());
        updateCreateTokenLink();

        mModeGroup.check(R.id.token_button);
        updateOauthAvailability();

        return new AlertDialog.Builder(getActivity())
                .setView(view)
                .setPositiveButton(R.string.login, null)
                .setNegativeButton(R.string.cancel, (dialog, which) -> dialog.cancel())
                .create();
    }

    @Override
    public void onResume() {
        super.onResume();
        final AlertDialog d = (AlertDialog) getDialog();
        mOkButton = d != null ? d.getButton(DialogInterface.BUTTON_POSITIVE) : null;
        if (mOkButton != null) {
            mOkButton.setOnClickListener(this);
            updateOkButtonState();
        }
    }

    @Override
    public void onCheckedChanged(RadioGroup group, @IdRes int checkedButtonId) {
        updateContainerVisibility(false);
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        mCallback.onLoginCanceled();
    }

    /**
     * Signing in with OAuth is offered where OctoLab is registered: gitlab.com, and in
     * internal builds the internal instance (#70); other servers keep token login.
     */
    private void updateOauthAvailability() {
        if (mModeGroup == null) return;
        android.widget.RadioButton oauth = mModeGroup.findViewById(R.id.oauth_button);
        String typed = mInstanceUrl != null ? mInstanceUrl.getText() : null;
        boolean available = com.gl4a.utils.OAuthLogin.isAvailableFor(typed);
        oauth.setEnabled(available);
        String host = com.gl4a.utils.OAuthLogin.hostOf(typed);
        oauth.setText(available ? getString(R.string.login_oauth, host)
                : getString(R.string.login_oauth_unavailable));
        if (!available && oauth.isChecked()) {
            mModeGroup.check(R.id.token_button);
        }
    }

    @Override
    public void onClick(View v) {
        if (mModeGroup.getCheckedRadioButtonId() == R.id.oauth_button) {
            // gitlab.com is named at sign-in; the server setting isn't changed meanwhile (#70)
            updateContainerVisibility(true);
            mCallback.onLoginStartOauth(enteredInstanceUrl());
            dismissAllowingStateLoss();
            return;
        }
        // Checked against the server typed, kept with the check: no setting shared with the
        // active account or another window, which could change before it ends (#378)
        String server = enteredInstanceUrl();
        updateContainerVisibility(true);
        // Deferred so a malformed instance URL (Retrofit rejects the base URL) is reported
        // like any other login error instead of crashing (#168).
        handleTokenCheck(server,
                Single.defer(() -> makeTokenCheckSingle(server, mToken.getText())));
    }

    private void handleTokenCheck(String server, Single<Pair<String, GitLabUser>> checkSingle) {
        checkSingle.subscribe(pair -> {
            mCallback.onLoginFinished(pair.first, pair.second, server);
            dismissAllowingStateLoss();
        }, error -> {
            // Keep the dialog open and say what went wrong, instead of closing it silently.
            updateContainerVisibility(false);
            mToken.showError(describeLoginError(error, server));
        });
    }

    /** Instance URL as currently typed (gitlab.com if empty), without trailing slashes. */
    private String enteredInstanceUrl() {
        return com.gl4a.utils.InstanceUrls.typed(
                mInstanceUrl != null ? mInstanceUrl.getText() : null);
    }

    /** Keeps the "Create a token on <host>" link in step with the instance URL field (#169). */
    private void updateCreateTokenLink() {
        if (mCreateTokenLink == null) return;
        String host = Uri.parse(enteredInstanceUrl()).getHost();
        mCreateTokenLink.setText(getString(R.string.login_create_token,
                host != null ? host : enteredInstanceUrl()));
    }

    private String describeLoginError(Throwable error, String instance) {
        String host = Uri.parse(instance).getHost();
        if (host == null) host = instance;
        if (error instanceof com.gl4a.ApiRequestException) {
            int status = ((com.gl4a.ApiRequestException) error).getStatus();
            if (status == 401) return getString(R.string.login_error_token_rejected, host);
            if (status == 403) return getString(R.string.login_error_token_scope);
            return getString(R.string.login_error_http, host, status);
        }
        if (error instanceof java.io.IOException) {
            return getString(R.string.login_error_unreachable, host);
        }
        String message = error.getMessage();
        return getString(R.string.login_error_generic,
                message != null ? message : error.getClass().getSimpleName());
    }

    private void updateContainerVisibility(boolean busy) {
        @IdRes int checked = mModeGroup.getCheckedRadioButtonId();
        if (mOauthContainer != null)
            mOauthContainer.setVisibility(checked == R.id.oauth_button && !busy ? View.VISIBLE : View.GONE);
        if (mTokenContainer != null)
            mTokenContainer.setVisibility(checked == R.id.token_button && !busy ? View.VISIBLE : View.GONE);
        if (mProgressContainer != null)
            mProgressContainer.setVisibility(busy ? View.VISIBLE : View.GONE);
        updateOkButtonState();
    }

    private void updateOkButtonState() {
        boolean enable;
        if (mProgressContainer != null && mProgressContainer.getVisibility() == View.VISIBLE) {
            enable = false;
        } else if (mModeGroup.getCheckedRadioButtonId() == R.id.token_button) {
            enable = mToken == null || !mToken.hasError();
        } else {
            enable = true;
        }
        if (mOkButton != null) mOkButton.setEnabled(enable);
    }

    private Single<Pair<String, GitLabUser>> makeTokenCheckSingle(String server, String token) {
        GitLabUserService userService = ServiceFactory.getForTokenCheck(
                GitLabUserService.class, server, token);
        Single<GitLabUser> userSingle = userService.getCurrentUser()
                .map(ApiHelpers::throwOnFailure)
                .compose(RxUtils::doInBackground);
        return Single.zip(Single.just(token), userSingle, Pair::create);
    }

    private class WrappedEditor implements TextWatcher {
        private final TextInputEditText mEditor;
        private final TextInputLayout mWrapper;

        public WrappedEditor(View parent, @IdRes int editorResId, @IdRes int wrapperResId) {
            mEditor = parent.findViewById(editorResId);
            mWrapper = parent.findViewById(wrapperResId);
            if (mEditor != null) {
                mEditor.addTextChangedListener(this);
                afterTextChanged(mEditor.getText());
            }
        }

        public String getText() {
            Editable e = mEditor != null ? mEditor.getText() : null;
            return e != null ? e.toString().trim() : null;
        }

        public boolean hasError() {
            return mWrapper != null && mWrapper.isErrorEnabled();
        }

        /** Shows an error that clears once the text is edited. */
        public void showError(CharSequence error) {
            if (mWrapper != null) {
                mWrapper.setError(error);
            }
            updateOkButtonState();
        }

        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

        @Override
        public void afterTextChanged(Editable s) {
            int errorResId = getTextErrorResId(s);
            if (mWrapper != null) {
                if (errorResId != 0) {
                    mWrapper.setError(getString(errorResId));
                } else {
                    mWrapper.setErrorEnabled(false);
                }
            }
            updateOkButtonState();
        }

        protected int getTextErrorResId(Editable s) {
            if (TextUtils.isEmpty(s)) return R.string.credentials_error_empty;
            return 0;
        }
    }
}
