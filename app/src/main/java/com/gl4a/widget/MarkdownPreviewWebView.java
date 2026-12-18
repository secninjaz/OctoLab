package com.gl4a.widget;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.Context;

import androidx.core.view.NestedScrollingChild2;
import androidx.core.view.NestedScrollingChildHelper;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.FragmentActivity;

import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;

import com.gl4a.R;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.MarkdownStyle;
import com.gl4a.utils.StringUtils;

public class MarkdownPreviewWebView extends WebView implements NestedScrollingChild2 {
    // The shared sideways-drag handling (#353), kept when another touch listener is set: the
    // comment editor sets its own on the preview, which replaced it
    @androidx.annotation.Nullable
    private OnTouchListener mSidewaysDrags;

    @Override
    public void setOnTouchListener(OnTouchListener listener) {
        final OnTouchListener drags = mSidewaysDrags;
        if (drags == null || listener == null || listener == drags) {
            super.setOnTouchListener(listener != null ? listener : drags);
            return;
        }
        super.setOnTouchListener((v, event) -> {
            drags.onTouch(v, event);
            return listener.onTouch(v, event);
        });
    }

    private final NestedScrollingChildHelper mChildHelper;
    private final int[] mScrollOffset = new int[2];
    private final int[] mScrollConsumed = new int[2];
    private int mNestedOffsetY;
    private int mLastY;

    // The text to preview, and whether the shown preview is older than it (#266)
    private String mText = "";
    private boolean mStale;
    private io.reactivex.disposables.Disposable mRendering;
    // The account of the screen it's on, taken once (#378)
    private String mAccount;
    private boolean mAccountTaken;
    // The project GitLab formats the text against, from its screen (#378)
    @androidx.annotation.Nullable
    private String mProjectPath;

    /**
     * Sets the project of what's being written, so GitLab links #N, !N and commit references
     * against it, as HttpImageGetter does for the posted text (ApiHelpers.markdownProjectPath);
     * null for a group's item. Never another screen's project (#378).
     */
    public void setProjectPath(@androidx.annotation.Nullable String projectPath) {
        mProjectPath = projectPath;
    }

    /**
     * The account of the screen the preview is on, taken the first time it's needed: it's
     * formatted, its links completed and its pictures loaded as that account, on its server,
     * whichever account is active later (#378).
     */
    private String account() {
        if (!mAccountTaken) {
            mAccount = com.gl4a.utils.ScreenAccount.loginOf(getContext());
            mAccountTaken = true;
        }
        return mAccount;
    }

    /** The server of {@link #account()}; the active one's without a screen's account. */
    @androidx.annotation.Nullable
    private String server() {
        // Null for a screen whose account is gone: nothing is shown or asked (#378)
        return com.gl4a.utils.ScreenAccount.serverFor(account());
    }
    private final Runnable mRenderIfShown = this::renderIfShown;
    /** Typing pause after which the preview is rendered again. */
    private static final long RENDER_DELAY_MS = 600;
    /**
     * The preview's own margin around the content (the shared page has none), and its page
     * scrolling up and down (#378): the shared page's body{overflow:hidden}, which keeps a
     * note's web view in a list from panning sideways, is carried over to the whole page by
     * the browser when html doesn't set its own overflow, so the preview, the one web view of
     * that page shorter than its content, couldn't be scrolled (its scroll bar still showed;
     * as in 1.6.6). With html's own overflow the body's stays on the body: the page scrolls
     * vertically, never sideways, and wide code blocks and tables still scroll in their boxes.
     */
    private static final String PREVIEW_CSS =
            "html{overflow-x:hidden;overflow-y:auto}body{padding:16px}";

    public MarkdownPreviewWebView(Context context) {
        this(context, null);
    }

    public MarkdownPreviewWebView(Context context, AttributeSet attrs) {
        this(context, attrs, android.R.attr.webViewStyle);
    }

    public MarkdownPreviewWebView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        mChildHelper = new NestedScrollingChildHelper(this);
        setNestedScrollingEnabled(true);

        if (!isInEditMode()) {
            initWebViewSettings(getSettings());
            // A wide code block or table keeps a sideways swipe at any speed; elsewhere
            // swipes behave as before (#353)
            mSidewaysDrags = com.gl4a.utils.SidewaysDrags.keepOnScrollingBlocks(this);
            setWebViewClient(getUrlHandlingClient());
            setBackgroundColor(android.graphics.Color.TRANSPARENT);
            showPage("");
            // Switching to the Preview tab scrolls it into sight: render then if needed
            getViewTreeObserver().addOnScrollChangedListener(() -> {
                if (mStale) {
                    renderIfShown();
                }
            });
        }
    }

    private WebViewClient getUrlHandlingClient() {
        final String login = account();
        return new WebViewClient() {
            @Override
            @TargetApi(24)
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                IntentUtils.openLinkInternallyOrExternally((FragmentActivity) getContext(), request.getUrl());
                return true;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                IntentUtils.openLinkInternallyOrExternally((FragmentActivity) getContext(), Uri.parse(url));
                return true;
            }

            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view,
                    WebResourceRequest request) {
                // GitLab's code font for code, as on GitLab web (#365), and its text font,
                // GitLab Sans (#379)
                android.webkit.WebResourceResponse font =
                        MarkdownStyle.fontResponse(getContext(), request.getUrl());
                // Pictures on the GitLab server go as the account, like all others (#378)
                return font != null
                        ? font : com.gl4a.utils.WebViewImages.intercept(view, request, login);
            }
        };
    }

    public void setEditText(EditText editor) {
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                setContent(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        boolean result;

        MotionEvent event = MotionEvent.obtain(ev);
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mNestedOffsetY = 0;
        }

        int eventY = (int) event.getY();
        event.offsetLocation(0, mNestedOffsetY);

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                mLastY = eventY;
                startNestedScroll(ViewCompat.SCROLL_AXIS_VERTICAL, ViewCompat.TYPE_TOUCH);
                result = super.onTouchEvent(event);
                break;
            case MotionEvent.ACTION_MOVE:
                int deltaY = mLastY - eventY;
                if (dispatchNestedPreScroll(0, deltaY, mScrollConsumed,
                        mScrollOffset, ViewCompat.TYPE_TOUCH)) {
                    deltaY -= mScrollConsumed[1];
                    mLastY = eventY - mScrollOffset[1];
                    event.offsetLocation(0, -mScrollOffset[1]);
                    mNestedOffsetY += mScrollOffset[1];
                }

                result = super.onTouchEvent(event);

                if (dispatchNestedScroll(0, mScrollOffset[1], 0, deltaY,
                        mScrollOffset, ViewCompat.TYPE_TOUCH)) {
                    event.offsetLocation(0, mScrollOffset[1]);
                    mNestedOffsetY += mScrollOffset[1];
                    mLastY -= mScrollOffset[1];
                }
                break;
            default:
                stopNestedScroll(ViewCompat.TYPE_TOUCH);
                result = super.onTouchEvent(event);
                break;
        }

        return result;
    }

    @Override
    public void setNestedScrollingEnabled(boolean enabled) {
        mChildHelper.setNestedScrollingEnabled(enabled);
    }

    @Override
    public boolean isNestedScrollingEnabled() {
        return mChildHelper.isNestedScrollingEnabled();
    }

    @Override
    public boolean startNestedScroll(int axes, int type) {
        return mChildHelper.startNestedScroll(axes, type);
    }

    @Override
    public void stopNestedScroll(int type) {
        mChildHelper.stopNestedScroll(type);
    }

    @Override
    public boolean hasNestedScrollingParent(int type) {
        return mChildHelper.hasNestedScrollingParent(type);
    }

    @Override
    public boolean dispatchNestedScroll(int dxConsumed, int dyConsumed,
            int dxUnconsumed, int dyUnconsumed,  int[] offsetInWindow, int type) {
        return mChildHelper.dispatchNestedScroll(dxConsumed, dyConsumed,
                dxUnconsumed, dyUnconsumed, offsetInWindow, type);
    }

    @Override
    public boolean dispatchNestedPreScroll(int dx, int dy, int[] consumed,
            int[] offsetInWindow, int type) {
        return mChildHelper.dispatchNestedPreScroll(dx, dy, consumed, offsetInWindow, type);
    }

    @Override
    public boolean dispatchNestedFling(float velocityX, float velocityY, boolean consumed) {
        return mChildHelper.dispatchNestedFling(velocityX, velocityY, consumed);
    }

    @Override
    public boolean dispatchNestedPreFling(float velocityX, float velocityY) {
        return mChildHelper.dispatchNestedPreFling(velocityX, velocityY);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void initWebViewSettings(WebSettings s) {
        s.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
        s.setLoadsImagesAutomatically(true);
        s.setJavaScriptEnabled(true);
        s.setUseWideViewPort(false);
        s.setAllowFileAccess(false);
    }

    /**
     * The preview is GitLab's own rendering of the text, as GitLab web's preview, in the shared
     * page and style (MarkdownStyle), so it looks as the posted comment will (#266). It's
     * rendered once typing pauses and only while the preview is on screen.
     */
    private void setContent(String content) {
        mText = content;
        mStale = true;
        removeCallbacks(mRenderIfShown);
        postDelayed(mRenderIfShown, RENDER_DELAY_MS);
    }

    private void renderIfShown() {
        if (!mStale || !isAttachedToWindow() || !getGlobalVisibleRect(new android.graphics.Rect())) {
            return;
        }
        mStale = false;
        final String text = mText;
        if (text.trim().isEmpty()) {
            showPage("");
            return;
        }
        if (mRendering != null) {
            mRendering.dispose();
        }
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("text", text);
        body.put("gfm", true);
        // The project of what's being written, from its screen; none for a group's item (#378)
        if (mProjectPath != null) {
            body.put("project", mProjectPath);
        }
        mRendering = com.gl4a.ServiceFactory.getAs(
                com.gl4a.gitlab.service.GitLabMarkdownService.class, false, account())
                .render(body)
                .map(response -> {
                    com.gl4a.gitlab.model.GitLabMarkdownResult result = response.body();
                    if (!response.isSuccessful() || result == null || result.html == null) {
                        throw new java.io.IOException("Markdown API " + response.code());
                    }
                    return result.html;
                })
                .subscribeOn(io.reactivex.schedulers.Schedulers.io())
                .observeOn(io.reactivex.android.schedulers.AndroidSchedulers.mainThread())
                .subscribe(html -> {
                    if (text.equals(mText)) {
                        showPage(html);
                    }
                }, error -> {
                    // Offline or refused: the in-app rendering, in the same page and style
                    if (text.equals(mText)) {
                        showLocalRendering(text);
                    }
                });
    }

    /** Shows GitLab's HTML in the shared page. */
    private void showPage(String html) {
        // Links and pictures completed with the preview's account's server (#378)
        String server = server();
        if (server == null) return;
        String base = server + "/";
        // Its pictures at their own addresses, as a posted comment's (#378): GitLab sends
        // them on a blank placeholder. Those on the server go through WebViewImages, signed
        // in; others the web view loads itself, without sign-in
        // Relative addresses made absolute in the shared step, so its videos show as tiles
        // too (HtmlAddresses, #378)
        // Both lazy, loaded as they come near the view: the preview scrolls itself
        // A new rendering: its pictures get their own asking again (#378)
        com.gl4a.utils.WebViewImages.loadPage(this, base, MarkdownStyle.webViewPage(getContext(),
                        com.gl4a.utils.HtmlAddresses.absolute(
                                com.gl4a.utils.HtmlAddresses.withImageSources(html, true), base),
                        PREVIEW_CSS, server),
                "text/html");
    }

    /** The text rendered in the app (showdown.js), when GitLab's rendering isn't available. */
    private void showLocalRendering(String text) {
        addJavascriptInterface(new Base64JavascriptInterface(), "Base64");
        String page = MarkdownStyle.webViewPage(getContext(),
                "<div id='content'></div>"
                        + "<script src='file:///android_asset/showdown.js'></script>"
                        + "<script>var text = Base64.decode('" + StringUtils.toBase64(text)
                        + "');var converter = new showdown.Converter();"
                        + "converter.setFlavor('github');"
                        + "document.getElementById('content').innerHTML ="
                        + " converter.makeHtml(text);</script>",
                PREVIEW_CSS);
        com.gl4a.utils.WebViewImages.loadPage(this, "file:///android_asset/", page, "text/html");
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(mRenderIfShown);
        // Its pictures' pending asking again after a wait goes with it (#378)
        com.gl4a.utils.WebViewImages.release(this);
        if (mRendering != null) {
            mRendering.dispose();
        }
        super.onDetachedFromWindow();
    }

    private static class Base64JavascriptInterface {
        @JavascriptInterface
        public String decode(String base64) {
            return StringUtils.fromBase64(base64);
        }
    }
}
