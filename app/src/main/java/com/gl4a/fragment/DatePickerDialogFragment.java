package com.gl4a.fragment;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.widget.DatePicker;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;

import com.gl4a.R;

import java.util.Calendar;
import java.util.Locale;

/**
 * THE way to pick a date (#348): a milestone's due date, an issue's start and due dates. The
 * date picker with an Unset button; the date given, or today, to start from. Results go to the
 * host activity's {@link Callback}, keyed by the tag, as GitLab's "2026-11-30".
 */
public class DatePickerDialogFragment extends DialogFragment
        implements DatePickerDialog.OnDateSetListener, DialogInterface.OnClickListener {
    private static final String KEY_DATE = "date";

    public interface Callback {
        /** A date was picked, as "yyyy-MM-dd", or Unset was tapped ({@code date} null). */
        void onDatePicked(String tag, @Nullable String date);
    }

    private boolean mStopping;

    /** Shows the picker at {@code date} ("yyyy-MM-dd"), or today when null. */
    public static <C extends FragmentActivity & Callback> void show(C host, String tag,
            @Nullable String date) {
        Bundle args = new Bundle();
        args.putString(KEY_DATE, date);
        DatePickerDialogFragment f = new DatePickerDialogFragment();
        f.setArguments(args);
        f.show(host.getSupportFragmentManager(), tag);
    }

    /** A date as "yyyy-MM-dd", as GitLab takes and gives it. */
    public static String format(int year, int month, int day) {
        return String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        final Calendar c = Calendar.getInstance();
        int year = c.get(Calendar.YEAR);
        int month = c.get(Calendar.MONTH);
        int day = c.get(Calendar.DAY_OF_MONTH);

        String date = requireArguments().getString(KEY_DATE);
        if (date != null && date.length() >= 10) {
            try {
                year = Integer.parseInt(date.substring(0, 4));
                month = Integer.parseInt(date.substring(5, 7)) - 1;
                day = Integer.parseInt(date.substring(8, 10));
            } catch (NumberFormatException ignored) {
                // not a date: today
            }
        }
        DatePickerDialog dialog = new DatePickerDialog(requireActivity(), this, year, month, day) {
            @Override
            protected void onStop() {
                // Some Android versions call onDateSet when the dialog is merely closed
                mStopping = true;
                super.onStop();
                mStopping = false;
            }
        };
        dialog.setButton(DialogInterface.BUTTON_NEUTRAL, getString(R.string.unset), this);
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        // The platform's date picker doesn't take the app's dialog button style: its OK,
        // Cancel and Unset were near-white on the light theme. In the app's accent, as the
        // app's text buttons (OctoLab.TextButton) (#360), and in their medium font (#379)
        if (getDialog() instanceof android.app.AlertDialog) {
            android.app.AlertDialog dialog = (android.app.AlertDialog) getDialog();
            int accent = androidx.core.content.ContextCompat.getColor(requireContext(),
                    R.color.accent);
            android.graphics.Typeface medium = com.gl4a.utils.AppFonts.medium(requireContext());
            for (int which : new int[] { DialogInterface.BUTTON_POSITIVE,
                    DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_NEUTRAL }) {
                android.widget.Button button = dialog.getButton(which);
                if (button != null) {
                    button.setTextColor(accent);
                    button.setTypeface(medium);
                }
            }
        }
    }

    @Override
    public void onClick(DialogInterface dialog, int which) {
        if (which == DialogInterface.BUTTON_NEUTRAL && getActivity() instanceof Callback) {
            ((Callback) getActivity()).onDatePicked(getTag(), null);
        }
    }

    @Override
    public void onDateSet(DatePicker view, int year, int month, int day) {
        if (!mStopping && getActivity() instanceof Callback) {
            ((Callback) getActivity()).onDatePicked(getTag(), format(year, month, day));
        }
    }
}
