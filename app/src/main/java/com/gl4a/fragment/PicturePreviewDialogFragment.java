package com.gl4a.fragment;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.gl4a.utils.AvatarHandler;

import io.reactivex.Single;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;

/**
 * THE way to show a picture large: a user's profile picture, and later a group's or project's
 * logo (#358). It opens centred over the screen, which stays visible but dimmed; the picture
 * already shown appears at once, and GitLab's larger version replaces it when loaded (one
 * request, not kept in the avatar caches). Tapping around the picture, or Back, closes it.
 * A DialogFragment, so it stays open on rotation.
 */
public class PicturePreviewDialogFragment extends DialogFragment {
    private static final String TAG = "picture_preview";
    private static final String ARG_URL = "url";
    private static final String ARG_DESCRIPTION = "description";

    // How far the screen behind is dimmed
    private static final float DIM_AMOUNT = 0.8f;
    // Space kept around the picture, so there's room to tap to close
    private static final int MARGIN_DP = 24;
    // The picture's corners are rounded a little, by this share of its size; not a circle,
    // the picture is shown as it is
    private static final float CORNER_FRACTION = 0.03f;

    // The picture on show, kept across rotation (a Bitmap is too large for the saved state):
    // first the one already on screen, then the large one once loaded
    private static String sUrl;
    private static Bitmap sBitmap;
    private static boolean sIsLarge;

    private ImageView mImageView;
    private Disposable mLoad;

    /**
     * Opens the picture {@code shown} shows, large; {@code url} is its URL as GitLab gave it.
     * Does nothing when there's no URL or {@code shown} shows initials.
     */
    public static void show(Fragment parent, ImageView shown, @Nullable String url,
            @Nullable String description) {
        Bitmap bitmap = AvatarHandler.shownBitmap(shown);
        if (url == null || bitmap == null) {
            return;
        }
        FragmentManager fm = parent.getChildFragmentManager();
        if (fm.isStateSaved() || fm.findFragmentByTag(TAG) != null) {
            return;
        }
        sUrl = url;
        sBitmap = bitmap;
        sIsLarge = false;

        PicturePreviewDialogFragment f = new PicturePreviewDialogFragment();
        Bundle args = new Bundle();
        args.putString(ARG_URL, url);
        args.putString(ARG_DESCRIPTION, description);
        f.setArguments(args);
        f.show(fm, TAG);
    }

    @SuppressLint("ClickableViewAccessibility")
    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Context context = requireContext();
        Bundle args = requireArguments();
        String url = args.getString(ARG_URL);

        int margin = Math.round(MARGIN_DP * getResources().getDisplayMetrics().density);
        FrameLayout root = new FrameLayout(context);
        root.setPadding(margin, margin, margin, margin);
        root.setOnClickListener(v -> dismiss());

        mImageView = new ImageView(context);
        mImageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mImageView.setContentDescription(args.getString(ARG_DESCRIPTION));
        // A tap on the picture keeps it open; a tap beside it reaches root and closes it
        mImageView.setOnTouchListener((v, event) -> isOnPicture(event));
        root.addView(mImageView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(DIM_AMOUNT);
            window.setWindowAnimations(android.R.style.Animation_Dialog);
        }

        boolean same = url != null && url.equals(sUrl);
        if (same && sBitmap != null) {
            setPicture(sBitmap);
        }
        if (url != null && !(same && sIsLarge)) {
            load(url);
        }
        return dialog;
    }

    @Override
    public void onDestroy() {
        if (mLoad != null) {
            mLoad.dispose();
            mLoad = null;
        }
        // Kept only while the screen turns
        if (getActivity() == null || !getActivity().isChangingConfigurations()) {
            sUrl = null;
            sBitmap = null;
            sIsLarge = false;
        }
        super.onDestroy();
    }

    private void load(String url) {
        // The screen's longer side, so turning it doesn't need a larger one
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int sizePx = Math.max(metrics.widthPixels, metrics.heightPixels);
        // As the account of the screen it's opened on, taken now (#378)
        String login = com.gl4a.utils.ScreenAccount.loginOf(requireContext());
        mLoad = Single.fromCallable(() -> AvatarHandler.fetchLargePicture(url, sizePx, login))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(bitmap -> {
                    sUrl = url;
                    sBitmap = bitmap;
                    sIsLarge = true;
                    if (mImageView != null) {
                        setPicture(bitmap);
                    }
                }, error -> {
                    // The picture already shown stays
                });
    }

    private void setPicture(Bitmap bitmap) {
        RoundedBitmapDrawable d = RoundedBitmapDrawableFactory.create(getResources(), bitmap);
        d.setCornerRadius(CORNER_FRACTION
                * Math.max(d.getIntrinsicWidth(), d.getIntrinsicHeight()));
        d.setAntiAlias(true);
        mImageView.setImageDrawable(d);
    }

    /** Whether {@code event} is on the picture itself, not the space beside it. */
    private boolean isOnPicture(MotionEvent event) {
        Drawable d = mImageView.getDrawable();
        if (d == null) {
            return false;
        }
        RectF rect = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        mImageView.getImageMatrix().mapRect(rect);
        rect.offset(mImageView.getPaddingLeft(), mImageView.getPaddingTop());
        return rect.contains(event.getX(), event.getY());
    }
}
