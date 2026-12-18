package com.gl4a.activities;

import android.content.Intent;
import android.os.Bundle;
import androidx.annotation.AttrRes;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.fragment.app.FragmentActivity;
import androidx.appcompat.app.AppCompatActivity;
import android.widget.ImageView;

import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.widget.EditorBottomSheet;

import io.reactivex.Single;

public abstract class EditCommentActivity extends AppCompatActivity implements
        EditorBottomSheet.Callback, com.gl4a.utils.ScreenAccount.Holder {

    protected static Intent fillInIntent(Intent baseIntent, String repoOwner, String repoName,
            long id, long replyToId, String body, @AttrRes int highlightColorAttr) {
        return baseIntent.putExtra("owner", repoOwner)
                .putExtra("repo", repoName)
                .putExtra("id", id)
                .putExtra("reply_to", replyToId)
                .putExtra("body", body)
                .putExtra("highlight_color_attr", highlightColorAttr);
    }

    /**
     * The project the preview is formatted against, from the screen it's opened on, which
     * knows it from the item's web address (ApiHelpers.markdownProjectPath); without it,
     * owner/repo, and none for a group's item (#378).
     */
    public static final String EXTRA_MARKDOWN_PROJECT = "markdown_project";

    private CoordinatorLayout mRootLayout;
    protected EditorBottomSheet mEditorSheet;
    // The account the comment is written as, as for every screen (#378)
    private com.gl4a.utils.ScreenAccount mScreenAccount;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        setTheme(R.style.BottomSheetTheme);
        mScreenAccount = com.gl4a.utils.ScreenAccount.of(savedInstanceState);
        boolean keepsAccount = mScreenAccount.hold();
        super.onCreate(savedInstanceState);
        // Before anything of it or a subclass sends
        if (!keepsAccount) {
            accountGone();
        }

        setContentView(R.layout.comment_editor);

        mRootLayout = findViewById(R.id.coordinator_layout);
        mEditorSheet = findViewById(R.id.bottom_sheet);

        if (getIntent().getLongExtra("id", 0L) != 0L) {
            ImageView saveButton = mEditorSheet.findViewById(R.id.send_button);
            saveButton.setImageResource(R.drawable.save);
        }

        mEditorSheet.setCallback(this);
        if (getIntent().hasExtra("body")) {
            mEditorSheet.setCommentText(getIntent().getStringExtra("body"), false);
            getIntent().removeExtra("body");
        }

        // Use theme primary (nav colour) — state-based green/red is not desired.
        mEditorSheet.setHighlightColor(androidx.appcompat.R.attr.colorPrimary);

        setResult(RESULT_CANCELED);
    }

    @Override
    protected void onResume() {
        super.onResume();
        holdAccount();
    }

    /** In split screen, as every screen: the window turned to makes its account active (#378). */
    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
        super.onTopResumedActivityChanged(isTopResumedActivity);
        if (isTopResumedActivity) {
            holdAccount();
        }
    }

    /** Never sent as another account that became active meanwhile (#378). */
    private void holdAccount() {
        if (!mAccountGone && !mScreenAccount.hold()) {
            accountGone();
        }
    }

    // Its account is gone: it closes, and sends nothing (#378)
    private boolean mAccountGone;

    private void accountGone() {
        mAccountGone = true;
        com.gl4a.utils.ScreenAccount.sendNothingForThisStep();
        finish();
    }

    /** The account the comment is sent as, and its pictures shown as (#378). */
    @Override
    public String screenLogin() {
        return mAccountGone ? com.gl4a.utils.AccountScope.NONE : mScreenAccount.login();
    }

    @Override
    protected void onDestroy() {
        // Its pictures aren't asked for any more, as for every screen (#378)
        com.gl4a.utils.AvatarHandler.forgetScreen(this);
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        mScreenAccount.save(outState);
    }

    @Override
    public int getCommentEditorHintResId() {
        return 0;
    }

    @Override
    public Single<?> onEditorDoSend(String body) {
        Bundle extras = getIntent().getExtras();
        String repoOwner = extras.getString("owner");
        String repoName = extras.getString("repo");
        long id = extras.getLong("id", 0L);

        // Made and sent as the editor's account, whichever is active (#378)
        String login = screenLogin();
        Object[] send = new Object[1];
        com.gl4a.utils.AccountScope.run(login, () -> send[0] = id == 0L
                ? createComment(repoOwner, repoName, body, extras.getLong("reply_to"))
                : editComment(repoOwner, repoName, id, body));
        return com.gl4a.utils.AccountScope.as(login, (Single<?>) send[0]);
    }

    @Override
    public void onEditorTextSent() {
        setResult(RESULT_OK);
        finish();
    }

    @Override
    public int getEditorErrorMessageResId() {
        return R.string.issue_error_comment;
    }

    @Override
    public FragmentActivity getActivity() {
        return this;
    }

    @androidx.annotation.Nullable
    @Override
    public String getMarkdownProjectPath() {
        Intent intent = getIntent();
        if (intent.hasExtra(EXTRA_MARKDOWN_PROJECT)) {
            return intent.getStringExtra(EXTRA_MARKDOWN_PROJECT);
        }
        return com.gl4a.utils.ApiHelpers.markdownProjectPath(null,
                intent.getStringExtra("owner"), intent.getStringExtra("repo"));
    }

    @Override
    public CoordinatorLayout getRootLayout() {
        return mRootLayout;
    }

    protected abstract Single<GitLabComment> createComment(
            String repoOwner, String repoName, String body, long replyToCommentId);
    protected abstract Single<GitLabComment> editComment(
            String repoOwner, String repoName, long commentId, String body);
}