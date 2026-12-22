package com.gl4a.fragment;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.utils.CustomHeaders;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * THE editor of custom HTTP headers (#381), one {@code Name: value} per line, checked by
 * {@link CustomHeaders#parse} before it closes. Two uses:
 * <ul>
 * <li>an account's, from the drawer ({@link #forAccount}): saved to the account at once;</li>
 * <li>a sign-in's, from the sign-in dialog ({@link #forSignIn}): handed back to it as the
 * fragment result {@link #RESULT_KEY}, the text under {@link #RESULT_TEXT}.</li>
 * </ul>
 */
public class CustomHeadersDialogFragment extends DialogFragment {
    public static final String RESULT_KEY = "custom_headers_result";
    public static final String RESULT_TEXT = "text";
    private static final String ARG_LOGIN = "login";
    private static final String ARG_TEXT = "text";

    private TextInputEditText mEditor;
    private TextInputLayout mWrapper;

    /** {@code login}'s headers, saved to it. */
    public static CustomHeadersDialogFragment forAccount(String login) {
        CustomHeadersDialogFragment f = new CustomHeadersDialogFragment();
        Bundle args = new Bundle();
        args.putString(ARG_LOGIN, login);
        f.setArguments(args);
        return f;
    }

    /** A sign-in's headers, starting from {@code text}, handed back as a fragment result. */
    public static CustomHeadersDialogFragment forSignIn(@Nullable String text) {
        CustomHeadersDialogFragment f = new CustomHeadersDialogFragment();
        Bundle args = new Bundle();
        args.putString(ARG_TEXT, text);
        f.setArguments(args);
        return f;
    }

    @Nullable
    private String login() {
        return requireArguments().getString(ARG_LOGIN);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.custom_headers_dialog, null);
        mEditor = view.findViewById(R.id.custom_headers);
        mWrapper = view.findViewById(R.id.custom_headers_wrapper);
        if (savedInstanceState == null) {
            String login = login();
            mEditor.setText(login != null
                    ? Gl4Application.get().getCustomHeadersForLogin(login).toText()
                    : requireArguments().getString(ARG_TEXT));
        }
        mEditor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                // An error clears once the text is edited, as on the sign-in dialog
                mWrapper.setErrorEnabled(false);
            }
        });
        return new AlertDialog.Builder(requireContext())
                .setTitle(R.string.custom_headers)
                .setView(view)
                .setPositiveButton(R.string.label_save_changes, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
    }

    @Override
    public void onResume() {
        super.onResume();
        AlertDialog dialog = (AlertDialog) getDialog();
        Button save = dialog != null ? dialog.getButton(DialogInterface.BUTTON_POSITIVE) : null;
        // Stays open while the text can't be used, saying which line and why
        if (save != null) save.setOnClickListener(v -> save());
    }

    private void save() {
        Editable text = mEditor.getText();
        CustomHeaders.Parsed parsed = CustomHeaders.parse(text != null ? text.toString() : null);
        if (!parsed.ok()) {
            mWrapper.setError(describe(parsed));
            return;
        }
        String login = login();
        if (login != null) {
            Gl4Application.get().setCustomHeadersForLogin(login, parsed.headers);
            Toast.makeText(requireContext(), R.string.custom_headers_saved, Toast.LENGTH_SHORT)
                    .show();
        } else {
            Bundle result = new Bundle();
            result.putString(RESULT_TEXT, parsed.headers.toText());
            getParentFragmentManager().setFragmentResult(RESULT_KEY, result);
        }
        dismiss();
    }

    private String describe(CustomHeaders.Parsed parsed) {
        String name = parsed.name != null ? parsed.name : "";
        switch (parsed.problem) {
            case NO_COLON:
                return getString(R.string.custom_headers_error_no_colon, parsed.line);
            case BAD_NAME:
                return getString(R.string.custom_headers_error_bad_name, parsed.line, name);
            case REFUSED_NAME:
                return getString(R.string.custom_headers_error_refused_name, parsed.line, name);
            case DUPLICATE_NAME:
                return getString(R.string.custom_headers_error_duplicate, parsed.line, name);
            case EMPTY_VALUE:
                return getString(R.string.custom_headers_error_empty_value, parsed.line, name);
            case VALUE_TOO_LONG:
                return getString(R.string.custom_headers_error_too_long, parsed.line, name);
            case TOO_MANY:
                return getString(R.string.custom_headers_error_too_many, parsed.line);
            case BAD_VALUE:
            default:
                return getString(R.string.custom_headers_error_bad_value, parsed.line, name);
        }
    }
}
