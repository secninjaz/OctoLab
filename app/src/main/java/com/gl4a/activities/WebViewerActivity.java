/*
 * Copyright 2011 Azwan Adli Abdullah
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.gl4a.activities;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.graphics.Point;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.annotation.Nullable;

import com.gl4a.BaseActivity;
import com.gl4a.BuildConfig;
import com.gl4a.R;
import com.gl4a.fragment.SettingsFragment;
import com.gl4a.utils.FileUtils;
import com.gl4a.utils.HtmlUtils;
import com.gl4a.utils.IntentUtils;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.UiUtils;
import com.gl4a.widget.FindActionModeCallback;
import com.gl4a.widget.SwipeRefreshLayout;

import java.io.IOException;
import java.util.ArrayList;

@SuppressLint("AddJavascriptInterface")
public abstract class WebViewerActivity extends BaseActivity implements
        SwipeRefreshLayout.ChildScrollDelegate, View.OnTouchListener {

    protected final Point mLastTouchDown = new Point();
    /**
     * When the user last put a finger down on or lifted it from the page (uptime ms), so the
     * page's calls into the app can tell they follow a real touch (#392); 0: never.
     */
    protected volatile long mLastTouchTime;

    private WebView mWebView;
    private WebView mPrintWebView;
    private boolean mStarted;
    private boolean mHasData;
    private boolean mRequiresNativeClient;
    private boolean mPageFinished;
    private boolean mRenderingDone;
    private final Handler mHandler = new Handler();

    public static final String DARK_CSS_THEME = "dark";
    public static final String LIGHT_CSS_THEME = "light";
    public static final String PRINT_CSS_THEME = "print";

    private static final ArrayList<String> sLanguagePlugins = new ArrayList<>();
    private static final int[] ZOOM_SIZES = { 50, 75, 100, 150, 200 };

    private final WebViewClient mWebViewClient = new WebViewClient() {
        @Override
        public void onPageFinished(WebView view, String url) {
            mPageFinished = true;
            showContentIfDone();
        }

        @Override
        @TargetApi(24)
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (mStarted) {
                handleUrlLoad(request.getUrl());
            }
            return true;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (mStarted) {
                handleUrlLoad(Uri.parse(url));
            }
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            // GitLab's text font, GitLab Sans, as on GitLab web (#379)
            WebResourceResponse font = com.gl4a.utils.MarkdownStyle.fontResponse(
                    WebViewerActivity.this, request.getUrl());
            if (font != null) {
                return font;
            }
            // Pictures and files on the GitLab server go as the account, through the image
            // client (WebViewImages, PictureAddresses, #378); the web view sends no sign-in
            // As this screen's account (#378)
            return com.gl4a.utils.WebViewImages.intercept(view, request, screenLogin());
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true); // NOSONAR: debug-only, guarded by BuildConfig.DEBUG
        }

        setContentView(R.layout.web_viewer);

        setContentShown(false);
        setupWebView();
        setChildScrollDelegate(this);
    }

    @Override
    public boolean displayDetachAction() {
        return true;
    }

    @Override
    protected void onStart() {
        super.onStart();
        mStarted = true;
    }

    @Override
    protected void onStop() {
        mStarted = false;
        super.onStop();
    }

    @Override
    public boolean canChildScrollUp() {
        return UiUtils.canViewScrollUp(mWebView);
    }

    private void setupWebView() {
        mWebView = findViewById(R.id.web_view);

        WebSettings s = mWebView.getSettings();
        initWebViewSettings(s);
        addCommonJavascriptInterfaces(mWebView);

        SharedPreferences prefs = getSharedPreferences(SettingsFragment.PREF_NAME, MODE_PRIVATE);
        int initialZoomLevel = prefs.getInt(SettingsFragment.KEY_TEXT_SIZE, 2);
        if (initialZoomLevel >= 0 && initialZoomLevel < ZOOM_SIZES.length) {
            s.setTextZoom(ZOOM_SIZES[initialZoomLevel]);
        }

        mWebView.setBackgroundColor(Color.TRANSPARENT);
        mWebView.setWebViewClient(mWebViewClient);
        mWebView.setOnTouchListener(this);
        // Its pictures waiting for GitLab, for a screen that shows it (#378); the screen held
        // weakly and released in onDestroy, so it's never kept
        com.gl4a.utils.WebViewImages.setWaitListener(mWebView, new PictureWaits(this));
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void initWebViewSettings(WebSettings s) {
        s.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
        s.setAllowFileAccess(false);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadsImagesAutomatically(true);
        s.setSupportZoom(true);
        s.setJavaScriptEnabled(true);
        s.setUseWideViewPort(false);
    }

    private void addCommonJavascriptInterfaces(WebView webView) {
        webView.addJavascriptInterface(new Base64JavascriptInterface(), "Base64");
        webView.addJavascriptInterface(new HtmlUtilsJavascriptInterface(), "HtmlUtils");
    }

    /** Allows external callers (e.g. RepositoryFragment) to add the required JS interfaces. */
    public static void addCommonJsInterfaces(WebView webView, android.content.Context ctx) {
        webView.addJavascriptInterface(new Base64JavascriptInterface(), "Base64");
        // HtmlUtilsJavascriptInterface is an inner class; instantiate via the static helper.
        webView.addJavascriptInterface(new HtmlUtilsJavascriptInterface(), "HtmlUtils");
    }

    /**
     * Generates a showdown.js HTML page for a base64-encoded markdown string.
     * Called statically by RepositoryFragment so the README uses the same renderer as Files.
     */
    public static String generateReadmeHtml(android.content.Context ctx, String base64Data,
            String repoOwner, String repoName, String ref, String folderPath) {
        String cssTheme = ctx.getResources().getBoolean(R.bool.is_dark_theme) ? "dark" : "light";
        StringBuilder content = new StringBuilder();
        content.append("<html><head>");
        HtmlUtils.writeScriptInclude(content, "showdown");
        HtmlUtils.writeCssInclude(content, "markdown", cssTheme);
        // Code blocks in GitLab's colours, as on GitLab web (#365)
        writeCodeColoringIncludes(content, ctx.getAssets(), "dark".equals(cssTheme));
        content.append("</head><body>");
        content.append("<div id='content'></div>");
        content.append("<script>");
        content.append("var text = Base64.decode('");
        content.append(base64Data.replaceAll("\\n", ""));
        content.append("');\n");
        content.append("var converter = new showdown.Converter();\n");
        content.append("converter.setFlavor('github');\n");
        // GitHub's flavor turns every newline into a line break, as in GitHub comments; GitLab
        // joins the lines of a paragraph in files, so hard-wrapped text flows (#224)
        content.append("converter.setOption('simpleLineBreaks', false);\n");
        content.append("var html = converter.makeHtml(text);\n");
        if (repoOwner != null && repoName != null) {
            String actualRef = ref == null ? "main" : ref;
            content.append(String.format(
                    "html = HtmlUtils.rewriteRelativeUrls(html, '%s', '%s', '%s', '%s');\n",
                    repoOwner, repoName, actualRef, folderPath != null ? folderPath : ""));
        }
        content.append("document.getElementById('content').innerHTML = html;");
        content.append(CODE_COLORING_SCRIPT);
        // Images tap open as in comments (#281)
        content.append(com.gl4a.utils.MarkdownImages.LINK_SCRIPT);
        // Headings have GitLab's anchors, and "#x" links go to them, as in Markdown files and
        // every web view (HeadingAnchors, #378)
        content.append(com.gl4a.utils.HeadingAnchors.SCRIPT);
        // Which drags a wide code block or table keeps, where the view asks (#353)
        content.append(com.gl4a.utils.SidewaysDrags.BLOCKS_SCRIPT);
        content.append("</script></body></html>");
        return content.toString();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (mHasData) {
            getMenuInflater().inflate(R.menu.print_menu, menu);
            if (mPrintWebView != null) {
                menu.findItem(R.id.print).setEnabled(false);
            }
        } else {
            menu.removeItem(R.id.browser);
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem wrapItem = menu.findItem(R.id.wrap);
        if (wrapItem != null) {
            wrapItem.setChecked(shouldWrapLines());
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();

        if (itemId == R.id.search) {
            doSearch();
            return true;
        } else if (itemId == R.id.wrap) {
            boolean newState = !shouldWrapLines();
            item.setChecked(newState);
            setLineWrapping(newState);
            applyLineWrapping(newState);
            return true;
        } else if (itemId == R.id.print) {
            doPrint();
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            mLastTouchDown.set((int) event.getX(), (int) event.getY());
        }
        if (event.getAction() == MotionEvent.ACTION_DOWN
                || event.getAction() == MotionEvent.ACTION_UP) {
            mLastTouchTime = android.os.SystemClock.uptimeMillis();
        }
        return false;
    }

    private void doSearch() {
        if (mWebView == null) {
            return;
        }
        FindActionModeCallback findAction = new FindActionModeCallback(mWebView.getContext());
        startSupportActionMode(findAction);
        findAction.setWebView(mWebView);
        findAction.showSoftInput();
    }

    private void doPrint() {
        if (handlePrintRequest()) {
            return;
        }

        mPrintWebView = new WebView(this);
        initWebViewSettings(mPrintWebView.getSettings());
        addCommonJavascriptInterfaces(mPrintWebView);

        final boolean requiresNativeClient = mRequiresNativeClient;
        if (requiresNativeClient) {
            mPrintWebView.addJavascriptInterface(new PrintNativeClientJavascriptInterface(), "NativeClient");
        }
        mPrintWebView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView webView, String url) {
                if (!requiresNativeClient) {
                    doPrintHtml();
                }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view,
                    WebResourceRequest request) {
                // GitLab's text font, GitLab Sans, on paper too (#379)
                WebResourceResponse font = com.gl4a.utils.MarkdownStyle.fontResponse(
                        WebViewerActivity.this, request.getUrl());
                // Its pictures as on screen: signed in on the account's server only, in the
                // shared queue and waits (WebViewImages, #378)
                return font != null ? font
                        : com.gl4a.utils.WebViewImages.intercept(view, request, screenLogin());
            }
        });
        // Printed once loaded: every picture loaded at once, not only near the view (#378)
        final String html = com.gl4a.utils.HtmlAddresses.withPicturesLoadedAtOnce(
                generateHtml(PRINT_CSS_THEME, true));
        mPrintWebView.loadDataWithBaseURL("file:///android_asset/", html, null, "utf-8", null);
        supportInvalidateOptionsMenu();
    }

    private void doPrintHtml() {
        if (!isFinishing()) {
            final String title = getDocumentTitle();
            PrintManager printManager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
            PrintDocumentAdapter printAdapter = mPrintWebView.createPrintDocumentAdapter(title);
            printManager.print(title, printAdapter, new PrintAttributes.Builder().build());
        }
        // Its picture waits go with it (#378)
        if (mPrintWebView != null) com.gl4a.utils.WebViewImages.release(mPrintWebView);
        mPrintWebView = null;
        supportInvalidateOptionsMenu();
    }

    @Override
    protected void setContentShown(boolean shown) {
        super.setContentShown(shown);
        if (!shown) {
            mHasData = false;
            mRenderingDone = false;
            mPageFinished = false;
            supportInvalidateOptionsMenu();
        }
    }

    private void showContentIfDone() {
        if (mPageFinished && (mRenderingDone || !mRequiresNativeClient)) {
            applyLineWrapping(shouldWrapLines());
            setContentShown(true);
        }
    }

    protected boolean shouldWrapLines() {
        return getPrefs().getBoolean("line_wrapping", false);
    }

    private void setLineWrapping(boolean enabled) {
        getPrefs().edit().putBoolean("line_wrapping", enabled).apply();
    }

    private void applyLineWrapping(boolean enabled) {
        mWebView.loadUrl("javascript:applyLineWrapping(" + enabled + ")");
    }

    /**
     * Wrap lines on or off, as the toolbar's Wrap lines does: the setting kept for all pages
     * and the shown page re-wrapped. For a button in the page, e.g. the job log's bar (#171).
     */
    protected void toggleLineWrapping() {
        boolean enabled = !shouldWrapLines();
        setLineWrapping(enabled);
        applyLineWrapping(enabled);
    }

    /**
     * Gives the shown page's scripts an object to call, e.g. the job log bar's buttons (#171).
     * Added from onCreate, before the page loads: WebView offers it only from the next load.
     */
    @SuppressLint("JavascriptInterface")
    protected void addPageInterface(Object object, String name) {
        if (mWebView != null) mWebView.addJavascriptInterface(object, name);
    }

    /** Runs a script in the shown page, e.g. the job log's scroll to top / bottom (#171). */
    protected void runPageScript(String script) {
        if (mWebView != null) mWebView.evaluateJavascript(script, null);
    }

    /** {@link #runPageScript(String)}, with the script's result (as JSON) to {@code result}. */
    protected void runPageScript(String script, android.webkit.ValueCallback<String> result) {
        if (mWebView != null) mWebView.evaluateJavascript(script, result);
    }

    /**
     * GitLab asked the app to wait before its pictures can be asked again; the page shows the
     * loading picture meanwhile and asks again by itself after it (WebViewImages, #378).
     */
    protected void onPicturesWaiting(long waitMs) {
    }

    /** The wait is over: the page asks for its pictures again (WebViewImages, #378). */
    protected void onPicturesAskedAgain() {
    }

    /**
     * A picture was asked again as often as a page asks (WebViewImages.MAX_ASKING_AGAIN) and
     * GitLab still asks to wait: it isn't asked any more (#378).
     */
    protected void onPicturesGaveUp() {
    }

    /** The page's picture waits passed on to the screen, held weakly (#378). */
    private static final class PictureWaits
            implements com.gl4a.utils.WebViewImages.WaitListener {
        private final java.lang.ref.WeakReference<WebViewerActivity> mScreen;

        PictureWaits(WebViewerActivity screen) {
            mScreen = new java.lang.ref.WeakReference<>(screen);
        }

        @Override
        public void onWaiting(long waitMs) {
            WebViewerActivity screen = mScreen.get();
            if (screen != null && !screen.isFinishing()) screen.onPicturesWaiting(waitMs);
        }

        @Override
        public void onAskingAgain() {
            WebViewerActivity screen = mScreen.get();
            if (screen != null && !screen.isFinishing()) screen.onPicturesAskedAgain();
        }

        @Override
        public void onGaveUp() {
            WebViewerActivity screen = mScreen.get();
            if (screen != null && !screen.isFinishing()) screen.onPicturesGaveUp();
        }
    }

    @Override
    protected void onDestroy() {
        // Its picture waits and their pending asking again go with it (#378)
        if (mWebView != null) com.gl4a.utils.WebViewImages.release(mWebView);
        super.onDestroy();
    }

    protected void handleUrlLoad(Uri uri) {
        IntentUtils.openLinkInternallyOrExternally(this, uri);
    }

    protected void onLineTouched(int line, int x, int y) {
    }

    protected void onDataReady() {
        final String cssTheme = getResources().getBoolean(R.bool.is_dark_theme)
                ? DARK_CSS_THEME : LIGHT_CSS_THEME;
        final String html = generateHtml(cssTheme, false);
        if (mRequiresNativeClient) {
            mWebView.addJavascriptInterface(new NativeClientJavascriptInterface(), "NativeClient");
        }
        // A new page (a refresh): its pictures get their own asking again (#378)
        com.gl4a.utils.WebViewImages.loadPage(mWebView, "file:///android_asset/", html, null);
        mHasData = true;
        supportInvalidateOptionsMenu();
    }

    private static void loadLanguagePluginListIfNeeded(AssetManager am) {
        if (!sLanguagePlugins.isEmpty()) {
            return;
        }

        try {
            String[] files = am.list("prettify-plugins");
            for (String filename : files) {
                if (filename.endsWith(".js")) {
                    int dotPosition = filename.lastIndexOf('.');
                    sLanguagePlugins.add("prettify-plugins/" + filename.substring(0, dotPosition));
                }
            }
        } catch (IOException e) {
            // retry next time
            sLanguagePlugins.clear();
        }
    }

    /**
     * Colours the Markdown page's code blocks that name their language with prettify, as GitLab
     * web colours them; blocks without a language, or plain text, stay plain, as on GitLab (#365).
     */
    private static final String CODE_COLORING_SCRIPT = "(function(){"
            + "var codes=document.querySelectorAll('#content pre>code');var found=false;"
            + "for(var i=0;i<codes.length;i++){"
            + "var m=/(?:^|\\s)language-(\\S+)/.exec(codes[i].className||'');"
            + "if(!m||/^(?:text|plaintext|plain|txt)$/i.test(m[1]))continue;"
            + "codes[i].parentNode.className+=' prettyprint lang-'+m[1];found=true;}"
            + "if(found&&window.prettyPrint)prettyPrint();})();\n";

    /**
     * What CODE_COLORING_SCRIPT needs: prettify, its languages and GitLab's colours; and code
     * blocks and inline code as on GitLab web (#365).
     */
    private static void writeCodeColoringIncludes(StringBuilder content, AssetManager am,
            boolean dark) {
        HtmlUtils.writeScriptInclude(content, "prettify");
        loadLanguagePluginListIfNeeded(am);
        for (String plugin : sLanguagePlugins) {
            HtmlUtils.writeScriptInclude(content, plugin);
        }
        content.append("<style>").append(com.gl4a.utils.MarkdownStyle.codeCss(dark))
                .append(com.gl4a.utils.SyntaxColors.prettifyCss(dark)).append("</style>");
    }

    protected String generateMarkdownHtml(String base64Data,
            String repoOwner, String repoName, String ref, String folderPath,
            String cssTheme, boolean addTitleHeader) {
        String title = addTitleHeader ? getDocumentTitle() : null;
        StringBuilder content = new StringBuilder();
        content.append("<html><head><title>");
        if (title != null) {
            content.append(title);
        }
        content.append("</title>");
        HtmlUtils.writeScriptInclude(content, "showdown");
        HtmlUtils.writeCssInclude(content, "markdown", cssTheme);
        // Code blocks in GitLab's colours, as on GitLab web (#365)
        writeCodeColoringIncludes(content, getAssets(), DARK_CSS_THEME.equals(cssTheme));
        content.append("</head>");

        content.append("<body>");
        if (title != null) {
            content.append("<h2>").append(title).append("</h2>");
        }
        content.append("<div id='content'></div>");

        content.append("<script>");
        content.append("var text = Base64.decode('");
        content.append(base64Data.replaceAll("\\n", ""));
        content.append("');\n");
        content.append("var converter = new showdown.Converter();\n");
        content.append("converter.setFlavor('github');\n");
        // GitHub's flavor turns every newline into a line break, as in GitHub comments; GitLab
        // joins the lines of a paragraph in files, so hard-wrapped text flows (#224)
        content.append("converter.setOption('simpleLineBreaks', false);\n");
        content.append("var html = converter.makeHtml(text);\n");
        if (repoOwner != null && repoName != null) {
            String actualRef = ref == null ? "master" : ref;
            content.append(String.format("html = HtmlUtils.rewriteRelativeUrls(html, '%s', '%s', '%s', '%s');\n",
                    repoOwner, repoName, actualRef, folderPath));
        }
        content.append("document.getElementById('content').innerHTML = html;");
        content.append(CODE_COLORING_SCRIPT);
        // Images tap open as in comments (#281)
        content.append(com.gl4a.utils.MarkdownImages.LINK_SCRIPT);
        // Headings have GitLab's anchors, and links to them open there, as on GitLab (#364)
        content.append(com.gl4a.utils.HeadingAnchors.SCRIPT);
        String anchor = getAnchor();
        if (!TextUtils.isEmpty(anchor)) {
            content.append(com.gl4a.utils.HeadingAnchors.scrollScript(anchor));
        }
        content.append("</script>");

        content.append("</body></html>");

        mRequiresNativeClient = false;
        return content.toString();
    }

    protected String generateCodeHtml(String data, String fileName,
                int highlightStart, int highlightEnd,
                String cssTheme, boolean addTitleHeader) {
        String title = addTitleHeader ? getDocumentTitle() : null;
        StringBuilder content = new StringBuilder();
        content.append("<html><head><title>");
        if (title != null) {
            content.append(title);
        }
        content.append("</title>");
        HtmlUtils.writeScriptInclude(content, "codeutils");

        HtmlUtils.writeCssInclude(content, "prettify", cssTheme);
        HtmlUtils.writeScriptInclude(content, "prettify");
        loadLanguagePluginListIfNeeded(getAssets());
        for (String plugin : sLanguagePlugins) {
            HtmlUtils.writeScriptInclude(content, plugin);
        }
        content.append("</head>");
        content.append("<body onload='prettyPrint(function() { highlightLines(");
        content.append(highlightStart).append(",").append(highlightEnd).append("); ");
        content.append("addClickListeners(); NativeClient.onRenderingDone(); })'");
        content.append(" onresize='scrollToHighlight();'>");
        if (title != null) {
            content.append("<h2>").append(title).append("</h2>");
        }
        content.append("<pre id='content' class='prettyprint linenums lang-");
        content.append(prettifyLanguageCodeFor(fileName, data)).append("'>");

        content.append(TextUtils.htmlEncode(data));
        content.append("</pre></body></html>");

        mRequiresNativeClient = true;
        return content.toString();
    }

    private String prettifyLanguageCodeFor(String fileName, String fileContent) {
        if (FileUtils.isMarkdown(fileName)) {
            // Markdown files can have HTML code in them, so this is the best compromise we can do
            // to overcome the absence of Markdown syntax highlighting in Prettify library
            return "html";
        }

        String extension = FileUtils.getFileExtension(fileName);
        if (!StringUtils.isBlank(extension)) {
            return extension;
        }

        boolean hasShebangLine = fileContent.startsWith("#!");
        return hasShebangLine
                ? ""      // default prettify code highlighting
                : "txt";  // plain text, no highlighting
    }

    protected static String wrapWithMarkdownStyling(String html, String cssTheme, String title) {
        StringBuilder content = new StringBuilder();
        HtmlUtils.writeCssInclude(content, "markdown", cssTheme);
        // Code blocks and inline code as on GitLab web, as in Markdown files (#365)
        content.append("<style>")
                .append(com.gl4a.utils.MarkdownStyle.codeCss(DARK_CSS_THEME.equals(cssTheme)))
                .append("</style>");
        content.append("<body>");
        if (title != null) {
            content.append("<h2>").append(title).append("</h2>");
        }
        content.append(html);
        content.append("</body>");
        return content.toString();
    }

    @Override
    protected abstract boolean canSwipeToRefresh();

    protected boolean handlePrintRequest() {
        return false;
    }

    /** The heading a Markdown file opens at, from the link's #fragment (#364). */
    @Nullable
    protected String getAnchor() {
        return null;
    }

    protected abstract String generateHtml(String cssTheme, boolean addTitleHeader);
    protected abstract String getDocumentTitle();

    private static class Base64JavascriptInterface {
        @JavascriptInterface
        public String decode(String base64) {
            return StringUtils.fromBase64(base64);
        }
    }

    private static class HtmlUtilsJavascriptInterface {
        @JavascriptInterface
        public String rewriteRelativeUrls(final String html, final String repoUser,
                final String repoName, final String branch, final String folderPath) {
            return HtmlUtils.rewriteRelativeUrls(html, repoUser, repoName, branch, folderPath);
        }

        @JavascriptInterface
        public String headingAnchor(final String text) {
            return com.gl4a.utils.HeadingAnchors.anchor(text);
        }
    }

    private class NativeClientJavascriptInterface {
        @JavascriptInterface
        public void onLineTouched(final int line) {
            mHandler.post(() -> WebViewerActivity.this.onLineTouched(line, mLastTouchDown.x, mLastTouchDown.y));
        }

        @JavascriptInterface
        public void onRenderingDone() {
            mHandler.post(() -> {
                mRenderingDone = true;
                showContentIfDone();
            });
        }
    }

    private class PrintNativeClientJavascriptInterface {
        @JavascriptInterface
        public void onLineTouched(int line) {
        }

        @JavascriptInterface
        public void onRenderingDone() {
            mHandler.post(() -> {
                mPrintWebView.loadUrl("javascript:applyLineWrapping(true)");
                doPrintHtml();
            });
        }
    }
}
