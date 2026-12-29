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
        /**
         * A sign-in was submitted: OAuth is starting, or a token is being checked (#438).
         * Opening the dialog, or closing it without submitting, doesn't count.
         */
        default void onLoginSubmitted() {}
        /**
         * The submitted token's check failed (#438): the dialog stays open and says why, the
         * sign-in is no longer being checked.
         */
        default void onLoginSubmitFailed() {}
        /** @param server the server the token was checked against, the account's (#378) */
        void onLoginFinished(String token, GitLabUser user, String server);
        void onLoginFailed(Throwable error);
        void onLoginCanceled();
    }

    public static LoginModeChooserFragment newInstance() {
        return new LoginModeChooserFragment();
    }

    private RadioGroup mModeGroup;
    private View mOauthContainer;
    private View mTokenContainer;
    private View mProgressContainer;
    private WrappedEditor mToken;
    private WrappedEditor mInstanceUrl;
    private android.widget.TextView mCreateTokenLink;
    private Button mOkButton;
    private ParentCallback mCallback;
    // Custom headers for this sign-in (#381), always bound to the server shown when they
    // were set (filled in from the active account, or saved in the editor): none while the
    // server field shows anything else, back when it shows that exact server again, never
    // carried across servers (SignInHeaders)
    private android.widget.TextView mCustomHeadersLink;
    private com.gl4a.utils.SignInHeaders mHeaders = com.gl4a.utils.SignInHeaders.NONE;
    // An OAuth sign-in went to the browser: its headers stay for the code exchange
    private boolean mOauthStarted;
    private static final String STATE_HEADERS = "custom_headers";
    private static final String STATE_HEADERS_BOUND_TO = "custom_headers_bound_to";

    @Override
    public void onAttach(Context context) {
        super.onAttach(context);
        if (!(context instanceof ParentCallback)) {
            throw new IllegalArgumentException("Activity must implement ParentCallback");
        }
        mCallback = (ParentCallback) context;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            mHeaders = com.gl4a.utils.SignInHeaders.boundTo(
                    savedInstanceState.getString(STATE_HEADERS_BOUND_TO),
                    com.gl4a.utils.CustomHeaders.fromStored(
                            savedInstanceState.getString(STATE_HEADERS)));
        } else {
            // Signing in again on the active account's server (e.g. after its token
            // expired) starts with its headers, for that server only: behind the proxy
            // nothing works without them
            Gl4Application app = Gl4Application.get();
            String login = app.getAuthLogin();
            if (login != null) {
                mHeaders = com.gl4a.utils.SignInHeaders.boundTo(
                        com.gl4a.utils.InstanceUrls.typed(app.getInstanceUrlForLogin(login)),
                        app.getCustomHeadersForLogin(login));
            }
        }
        getChildFragmentManager().setFragmentResultListener(
                CustomHeadersDialogFragment.RESULT_KEY, this, (key, result) -> {
                    // Bound to the server shown now
                    mHeaders = com.gl4a.utils.SignInHeaders.boundTo(enteredInstanceUrl(),
                            com.gl4a.utils.CustomHeaders.fromStored(
                                    result.getString(CustomHeadersDialogFragment.RESULT_TEXT)));
                    updateCustomHeadersLink();
                });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        // As the token field keeps its text when the phone is turned
        outState.putString(STATE_HEADERS, mHeaders.headers().toText());
        outState.putString(STATE_HEADERS_BOUND_TO, mHeaders.server());
    }

    /** The custom headers this sign-in sends (#381): none on gitlab.com or another server. */
    private com.gl4a.utils.CustomHeaders signInHeaders() {
        return mHeaders.forServer(enteredInstanceUrl());
    }

    /**
     * The server field changed (#381): the headers stay bound to their server, shown and sent
     * only while the field shows exactly that server again.
     */
    private void onServerChanged() {
        updateCustomHeadersLink();
    }

    /**
     * The "Custom headers" row: how many are set, for both the token login and the OAuth
     * sign-in; hidden for gitlab.com (#381).
     */
    private void updateCustomHeadersLink() {
        if (mCustomHeadersLink == null) return;
        boolean gitLabCom = com.gl4a.utils.InstanceUrls.isGitLabCom(enteredInstanceUrl());
        mCustomHeadersLink.setVisibility(gitLabCom ? View.GONE : View.VISIBLE);
        int count = signInHeaders().size();
        mCustomHeadersLink.setText(count == 0 ? getString(R.string.custom_headers_none)
                : getResources().getQuantityString(R.plurals.custom_headers_count, count,
                        count));
    }

    /** Keeps this sign-in's headers for its requests, on {@code server} only (#381). */
    private void keepSignInHeaders(String server) {
        Gl4Application.get().setSignInHeaders(server, mHeaders.forServer(server));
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
                onServerChanged();
            }
        };
        mCustomHeadersLink = view.findViewById(R.id.custom_headers_link);
        mCustomHeadersLink.setOnClickListener(v -> {
            if (getChildFragmentManager().findFragmentByTag("custom_headers") == null) {
                CustomHeadersDialogFragment.forSignIn(signInHeaders().toText())
                        .show(getChildFragmentManager(), "custom_headers");
            }
        });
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
        updateCustomHeadersLink();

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
        // No sign-in under way: its custom headers aren't kept (#381)
        Gl4Application.get().setSignInHeaders(null, null);
        mCallback.onLoginCanceled();
    }

    @Override
    public void onDestroy() {
        // The screen closes with the dialog open, no OAuth sign-in in the browser: its
        // custom headers aren't kept (#381)
        if (!mOauthStarted && getActivity() != null && getActivity().isFinishing()) {
            Gl4Application.get().setSignInHeaders(null, null);
        }
        super.onDestroy();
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
            // For the code exchange and the /user check after the browser, on the server it's
            // made with (#381); the browser step itself can't send them
            keepSignInHeaders(com.gl4a.utils.OAuthLogin.instanceFor(enteredInstanceUrl()));
            mOauthStarted = true;
            mCallback.onLoginSubmitted();
            mCallback.onLoginStartOauth(enteredInstanceUrl());
            dismissAllowingStateLoss();
            return;
        }
        // Not with a token that can't be one (the Login button is disabled then): its field
        // says why, also before it was edited (#438)
        if (mToken.isInvalid()) {
            mToken.showValidationError();
            return;
        }
        // Checked against the server typed, kept with the check: no setting shared with the
        // active account or another window, which could change before it ends (#378)
        String server = enteredInstanceUrl();
        // The token check, the first request, already goes with them (#381)
        keepSignInHeaders(server);
        updateContainerVisibility(true);
        mCallback.onLoginSubmitted();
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
            // The check is over: its custom headers aren't kept; trying again keeps them
            // again (#381)
            Gl4Application.get().setSignInHeaders(null, null);
            // Keep the dialog open and say what went wrong, instead of closing it silently.
            updateContainerVisibility(false);
            mToken.showError(describeLoginError(error, server));
            mCallback.onLoginSubmitFailed();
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
        // Refused by a proxy in front of the server, not by GitLab (#381)
        if (error instanceof com.gl4a.utils.ProxyRefusal) {
            return getString(R.string.login_error_proxy_refused, host);
        }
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
            // Also while its error isn't shown yet, before the field was edited (#438)
            enable = mToken == null || (!mToken.hasError() && !mToken.isInvalid());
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
        // The field's error shows once its text was changed, or a submit was tried; not when
        // the dialog opens (#438). Text restored unchanged (turning the phone) doesn't count:
        // the field shows the error it had then, which it keeps itself.
        private boolean mEdited;
        private boolean mSettingUp;
        private String mLastText;
        private boolean mInvalid;

        public WrappedEditor(View parent, @IdRes int editorResId, @IdRes int wrapperResId) {
            mEditor = parent.findViewById(editorResId);
            mWrapper = parent.findViewById(wrapperResId);
            if (mEditor != null) {
                mEditor.addTextChangedListener(this);
                mSettingUp = true;
                afterTextChanged(mEditor.getText());
                mSettingUp = false;
            }
        }

        public String getText() {
            Editable e = mEditor != null ? mEditor.getText() : null;
            return e != null ? e.toString().trim() : null;
        }

        public boolean hasError() {
            return mWrapper != null && mWrapper.isErrorEnabled();
        }

        /** Whether the text isn't valid, its error shown or not yet (#438). */
        public boolean isInvalid() {
            return mInvalid;
        }

        /** A submit was tried: the text's error shows, as once edited (#438). */
        public void showValidationError() {
            mEdited = true;
            Editable text = mEditor != null ? mEditor.getText() : null;
            int errorResId = getTextErrorResId(text);
            mInvalid = errorResId != 0;
            applyTextError(errorResId);
            updateOkButtonState();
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
            mInvalid = errorResId != 0;
            String text = s != null ? s.toString() : "";
            if (!mSettingUp && !text.equals(mLastText)) {
                mEdited = true;
            }
            mLastText = text;
            if (mEdited) {
                applyTextError(errorResId);
            }
            updateOkButtonState();
        }

        private void applyTextError(int errorResId) {
            if (mWrapper != null) {
                if (errorResId != 0) {
                    mWrapper.setError(getString(errorResId));
                } else {
                    mWrapper.setErrorEnabled(false);
                }
            }
        }

        protected int getTextErrorResId(Editable s) {
            if (TextUtils.isEmpty(s)) return R.string.credentials_error_empty;
            return 0;
        }
    }
}
