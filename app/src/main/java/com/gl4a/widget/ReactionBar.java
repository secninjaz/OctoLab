package com.gl4a.widget;
import com.gl4a.gitlab.model.GitLabReaction;
import com.gl4a.gitlab.model.GitLabReactions;
import com.gl4a.gitlab.model.GitLabUser;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Parcelable;
import androidx.annotation.ColorInt;
import androidx.annotation.IdRes;
import androidx.annotation.LayoutRes;
import androidx.annotation.MenuRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.appcompat.view.menu.MenuPopupHelper;
import androidx.appcompat.widget.ListPopupWindow;
import androidx.appcompat.widget.PopupMenu;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.Gl4Application;
import com.gl4a.R;
import com.gl4a.activities.UserActivity;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.RxUtils;
import com.gl4a.utils.UiUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.reactivex.Single;

public class ReactionBar extends HorizontalScrollView implements View.OnClickListener {
    public interface Item {
        Object getCacheKey();
    }
    public interface Callback {
        boolean canAddReaction();
        Single<List<GitLabReaction>> loadReactionDetails(Item item, boolean bypassCache);
        Single<GitLabReaction> addReaction(Item item, String content);
        Single<Boolean> deleteReaction(Item item, long reactionId);
    }

    private static final @IdRes int[] REACTION_VIEW_IDS = {
        R.id.plus_one, R.id.minus_one, R.id.laugh,
        R.id.hooray, R.id.heart, R.id.confused,
        R.id.rocket, R.id.eyes
    };
    private static final String[] REACTION_CONTENTS = {
        GitLabReaction.CONTENT_PLUS_ONE, GitLabReaction.CONTENT_MINUS_ONE,
        GitLabReaction.CONTENT_LAUGH, GitLabReaction.CONTENT_HOORAY,
        GitLabReaction.CONTENT_HEART, GitLabReaction.CONTENT_CONFUSED,
        GitLabReaction.CONTENT_ROCKET, GitLabReaction.CONTENT_EYES
    };

    private final TextView mPlusOneView;
    private final TextView mMinusOneView;
    private final TextView mLaughView;
    private final TextView mHoorayView;
    private final TextView mConfusedView;
    private final TextView mHeartView;
    private final TextView mRocketView;
    private final TextView mEyesView;
    private final View mReactButton;

    private Callback mCallback;
    private Item mReferenceItem;
    private ReactionUserPopup mPopup;

    private ReactionDetailsCache mDetailsCache;
    private MenuPopupHelper mAddReactionPopup;
    private @MenuRes int mAddReactionMenuResId = R.menu.reaction_menu;
    private AddReactionMenuHelper mAddReactionMenuHelper;
    private java.util.Set<String> mViewerReactedContents;

    public ReactionBar(Context context) {
        this(context, null);
    }

    public ReactionBar(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ReactionBar(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        inflate(context, R.layout.reaction_bar, this);

        mPlusOneView = findViewById(R.id.plus_one);
        mMinusOneView = findViewById(R.id.minus_one);
        mLaughView = findViewById(R.id.laugh);
        mHoorayView = findViewById(R.id.hooray);
        mConfusedView = findViewById(R.id.confused);
        mHeartView = findViewById(R.id.heart);
        mRocketView = findViewById(R.id.rocket);
        mEyesView = findViewById(R.id.eyes);
        mReactButton = findViewById(R.id.react);

        setReactions(null);
    }

    /**
     * A reaction the bar shows: its content (GitLabReaction.CONTENT_*), its icon and count.
     * For a comment card in a web view (WebCommentCards, #392), so it shows the same chips,
     * in the same order, with the same icons, as this bar.
     */
    public static final class Chip {
        public final String content;
        public final @androidx.annotation.DrawableRes int icon;
        public final int count;

        Chip(String content, @androidx.annotation.DrawableRes int icon, int count) {
            this.content = content;
            this.icon = icon;
            this.count = count;
        }
    }

    /**
     * The chips the bar shows for {@code reactions} (only those above 0), in the bar's order
     * (reaction_bar.xml); none for null.
     */
    public static List<Chip> shownChips(@Nullable GitLabReactions reactions) {
        List<Chip> chips = new ArrayList<>();
        if (reactions == null || reactions.totalCount() <= 0) return chips;
        addChip(chips, GitLabReaction.CONTENT_PLUS_ONE, R.drawable.reaction_plus_one,
                reactions.plusOne());
        addChip(chips, GitLabReaction.CONTENT_MINUS_ONE, R.drawable.reaction_minus_one,
                reactions.minusOne());
        addChip(chips, GitLabReaction.CONTENT_LAUGH, R.drawable.reaction_laugh,
                reactions.laugh());
        addChip(chips, GitLabReaction.CONTENT_HOORAY, R.drawable.reaction_hooray,
                reactions.hooray());
        addChip(chips, GitLabReaction.CONTENT_CONFUSED, R.drawable.reaction_confused,
                reactions.confused());
        addChip(chips, GitLabReaction.CONTENT_HEART, R.drawable.reaction_heart,
                reactions.heart());
        addChip(chips, GitLabReaction.CONTENT_ROCKET, R.drawable.reaction_rocket,
                reactions.rocket());
        addChip(chips, GitLabReaction.CONTENT_EYES, R.drawable.reaction_eyes,
                reactions.eyes());
        return chips;
    }

    private static void addChip(List<Chip> chips, String content, int icon, int count) {
        if (count > 0) chips.add(new Chip(content, icon, count));
    }

    // Under a description: 👍 and 👎 always, at 0 too, as GitLab web (#346)
    private boolean mAlwaysShowThumbs;
    @Nullable
    private GitLabReactions mReactions;

    /** 👍 and 👎 shown even at 0, and the bar even without reactions (#346). */
    public void setAlwaysShowThumbs(boolean always) {
        mAlwaysShowThumbs = always;
        setReactions(mReactions);
    }

    public void setReactions(GitLabReactions reactions) {
        mReactions = reactions;
        if (mPopup != null) {
            mPopup.update();
        }
        if (mAddReactionMenuHelper != null) {
            mAddReactionMenuHelper.updateMenuItems();
        }
        if (mAlwaysShowThumbs) {
            showCount(mPlusOneView, reactions != null ? reactions.plusOne() : 0);
            showCount(mMinusOneView, reactions != null ? reactions.minusOne() : 0);
            updateView(mLaughView, reactions != null ? reactions.laugh() : 0);
            updateView(mHoorayView, reactions != null ? reactions.hooray() : 0);
            updateView(mConfusedView, reactions != null ? reactions.confused() : 0);
            updateView(mHeartView, reactions != null ? reactions.heart() : 0);
            updateView(mRocketView, reactions != null ? reactions.rocket() : 0);
            updateView(mEyesView, reactions != null ? reactions.eyes() : 0);
            setVisibility(View.VISIBLE);
        } else if (reactions != null && reactions.totalCount() > 0) {
            updateView(mPlusOneView, reactions.plusOne());
            updateView(mMinusOneView, reactions.minusOne());
            updateView(mLaughView, reactions.laugh());
            updateView(mHoorayView, reactions.hooray());
            updateView(mConfusedView, reactions.confused());
            updateView(mHeartView, reactions.heart());
            updateView(mRocketView, reactions.rocket());
            updateView(mEyesView, reactions.eyes());
            setVisibility(View.VISIBLE);
        } else {
            setVisibility(View.GONE);
        }
        applyChipActiveStates();
    }

    /** Sets which emoji contents the current viewer has reacted with and updates chip tinting. */
    public void setViewerReactedContents(@Nullable java.util.Set<String> contents) {
        mViewerReactedContents = contents;
        applyChipActiveStates();
    }

    private void applyChipActiveStates() {
        // Synchronous when already laid out (normal scroll/rebind path) to avoid async
        // races during fast RecyclerView recycling. Deferred only before first layout.
        if (isLaidOut()) {
            refreshChipActiveStates();
        } else {
            post(this::refreshChipActiveStates);
        }
    }

    /**
     * Re-reads the viewer's reacted emoji from the details cache and refreshes chip tinting.
     * Call this after a reaction add/remove to keep chip colours in sync without a full reload.
     */
    public void refreshViewerStateFromCache() {
        if (mDetailsCache == null || mReferenceItem == null) return;
        java.util.List<GitLabReaction> details = mDetailsCache.getReactions(mReferenceItem);
        if (details == null) return;
        setViewerReactedContents(viewerReacted(details));
    }

    /** The contents the user reacted with among {@code details} (who reacted with what). */
    public static java.util.Set<String> viewerReacted(List<GitLabReaction> details) {
        String ownLogin = com.gl4a.utils.Accounts.myUsername();
        java.util.Set<String> viewerReacted = new java.util.HashSet<>();
        for (GitLabReaction r : details) {
            if (ApiHelpers.loginEquals(r.user(), ownLogin)) viewerReacted.add(r.content());
        }
        return viewerReacted;
    }

    private void refreshChipActiveStates() {
        if (getVisibility() != View.VISIBLE) return;
        @ColorInt int accentColor =
                UiUtils.resolveColor(getContext(), androidx.appcompat.R.attr.colorAccent);
        @ColorInt int defaultColor =
                UiUtils.resolveColor(getContext(), android.R.attr.textColorSecondary);
        for (int i = 0; i < REACTION_VIEW_IDS.length; i++) {
            TextView chip = (TextView) findViewById(REACTION_VIEW_IDS[i]);
            if (chip.getVisibility() != View.VISIBLE) continue;
            boolean active = mViewerReactedContents != null
                    && mViewerReactedContents.contains(REACTION_CONTENTS[i]);
            @ColorInt int tint = active ? accentColor : defaultColor;
            chip.setTextColor(tint);
            // Tint the drawableLeft icon directly; mutate() isolates shared drawable state.
            for (Drawable d : chip.getCompoundDrawables()) {
                if (d != null) d.mutate().setTint(tint);
            }
        }
    }

    public void setDetailsCache(ReactionDetailsCache cache) {
        mDetailsCache = cache;
    }

    public void setCallback(Callback callback, Item item) {
        mCallback = callback;
        mReferenceItem = item;

        for (int id : REACTION_VIEW_IDS) {
            findViewById(id).setOnClickListener(callback != null ? this : null);
        }
        boolean isUserLoggedIn = Gl4Application.get().isAuthorized();
        mReactButton.setVisibility(isUserLoggedIn && callback != null && callback.canAddReaction()
                ? View.VISIBLE : View.GONE);
        mReactButton.setOnClickListener(callback != null ? this : null);
    }

    /** Shows or hides the add-reaction button as the callback now allows (#378). */
    public void refreshReactButton() {
        mReactButton.setVisibility(Gl4Application.get().isAuthorized() && mCallback != null
                && mCallback.canAddReaction() ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mPopup != null) {
            mPopup.dismiss();
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected Parcelable onSaveInstanceState() {
        if (mPopup != null) {
            mPopup.dismiss();
        }
        return super.onSaveInstanceState();
    }

    @Override
    public void onClick(View view) {
        if (mPopup != null && mPopup.isShowing()) {
            mPopup.dismiss();
            return;
        }
        if (view == mReactButton) {
            if (mAddReactionPopup == null) {
                AddReactionPopup popup = addReactionPopup(getContext(), mReactButton,
                        mAddReactionMenuResId, mCallback, mReferenceItem, mDetailsCache);
                mAddReactionMenuHelper = popup.helper;
                mAddReactionPopup = popup.popup;
            }
            mAddReactionMenuHelper.startLoadingIfNeeded();
            mAddReactionPopup.show();
            return;
        }
        // 👍 or 👎 at 0: one tap adds yours, as on GitLab web (#346)
        if (mAlwaysShowThumbs && (view == mPlusOneView || view == mMinusOneView)
                && "0".contentEquals(((TextView) view).getText())
                && Gl4Application.get().isAuthorized() && mCallback != null
                && mCallback.canAddReaction() && mDetailsCache != null
                && mReferenceItem != null) {
            List<GitLabReaction> details = mDetailsCache.getReactions(mReferenceItem);
            if (details == null) {
                details = new ArrayList<>();
                // Kept first, so the bar hears of the change
                mDetailsCache.putReactions(mReferenceItem, details);
            }
            toggleReaction(view == mPlusOneView ? GitLabReaction.CONTENT_PLUS_ONE
                            : GitLabReaction.CONTENT_MINUS_ONE, null,
                    new ArrayList<>(details), mCallback, mReferenceItem, mDetailsCache)
                    .subscribe(result -> { }, error -> showFailure(error, true));
            return;
        }
        for (int i = 0; i < REACTION_VIEW_IDS.length; i++) {
            if (view.getId() == REACTION_VIEW_IDS[i]) {
                if (mPopup == null) {
                    mPopup = new ReactionUserPopup(getContext(),
                            mCallback, mReferenceItem, mDetailsCache);
                }
                mPopup.setAnchorView(view);
                mPopup.show(REACTION_CONTENTS[i]);
            }
        }
    }

    /** The React button's menu of reactions to add or remove, and its helper. */
    public static final class AddReactionPopup {
        final MenuPopupHelper popup;
        final AddReactionMenuHelper helper;

        AddReactionPopup(MenuPopupHelper popup, AddReactionMenuHelper helper) {
            this.popup = popup;
            this.helper = helper;
        }

        /** Shown, the item's reactions asked for first where they aren't known yet. */
        public void show() {
            helper.startLoadingIfNeeded();
            popup.show();
        }

        public AddReactionMenuHelper helper() {
            return helper;
        }
    }

    /**
     * THE React button's menu at {@code anchor}: the bar's own, and a comment card's
     * elsewhere, e.g. the diff viewer's (#392), through the same shared reaction code.
     */
    public static AddReactionPopup addReactionPopup(Context context, View anchor,
            @MenuRes int menuResId, Callback callback, Item item, ReactionDetailsCache cache) {
        PopupMenu popup = new PopupMenu(context, anchor);
        popup.inflate(menuResId);
        AddReactionMenuHelper helper = new AddReactionMenuHelper(context, popup.getMenu(),
                callback, item, cache);
        popup.setOnMenuItemClickListener(helper::onItemClick);
        MenuPopupHelper menuPopup = new MenuPopupHelper(context, (MenuBuilder) popup.getMenu(),
                anchor);
        menuPopup.setForceShowIcon(true);
        return new AddReactionPopup(menuPopup, helper);
    }

    /**
     * THE list of who reacted with {@code content}, the user's own entry adding or removing
     * theirs, at {@code anchor}: what tapping a reaction does, on the bar and on a comment card
     * elsewhere, e.g. the diff viewer's (#392).
     */
    public static ListPopupWindow showReactionUsers(Context context, View anchor,
            String content, Callback callback, Item item, ReactionDetailsCache cache) {
        ReactionUserPopup popup = new ReactionUserPopup(context, callback, item, cache);
        popup.setAnchorView(anchor);
        popup.show(content);
        return popup;
    }

    private void showCount(TextView view, int count) {
        view.setText(String.valueOf(count));
        view.setVisibility(View.VISIBLE);
    }

    private void updateView(TextView view, int count) {
        if (count > 0) {
            view.setText(String.valueOf(count));
            view.setVisibility(View.VISIBLE);
        } else {
            view.setVisibility(View.GONE);
        }
    }

    private static String getReactionContentByViewId(@IdRes int reactionViewId) {
        for (int i = 0; i < REACTION_VIEW_IDS.length; i++) {
            if (REACTION_VIEW_IDS[i] == reactionViewId) {
                return REACTION_CONTENTS[i];
            }
        }
        return null;
    }

    private static class ReactionUserPopup extends ListPopupWindow {
        private final Callback mCallback;
        private final Item mItem;
        private List<GitLabReaction> mLastKnownDetails;
        private final ReactionDetailsCache mDetailsCache;
        private final ReactionUserAdapter mAdapter;
        private String mContent;

        public ReactionUserPopup(@NonNull Context context, Callback callback,
                Item item, ReactionDetailsCache detailsCache) {
            super(context);

            mCallback = callback;
            mItem = item;
            mDetailsCache = detailsCache;
            mAdapter = new ReactionUserAdapter(context, this);
            setContentWidth(
                    context.getResources()
                            .getDimensionPixelSize(R.dimen.reaction_details_popup_width));
            setAdapter(mAdapter);
        }

        public void update() {
            List<GitLabReaction> details = mDetailsCache.getReactions(mItem);
            if (details != null) {
                populateAdapter(details);
            }
        }

        public void show(String content) {
            if (!TextUtils.equals(content, mContent)) {
                mAdapter.setReactions(null);
                mContent = content;
            }
            show();

            List<GitLabReaction> details = mDetailsCache.getReactions(mItem);
            if (details != null) {
                populateAdapter(details);
            } else {
                fetchReactions(mCallback, mItem, mDetailsCache)
                        .subscribe(this::populateAdapter, error -> {
                            Log.d(Gl4Application.LOG_TAG, "Fetching reactions failed", error);
                            dismiss();
                        });
            }
        }

        public void toggleOwnReaction(GitLabReaction currentReaction) {
            Long id = currentReaction != null ? currentReaction.id() : null;
            toggleReaction(mContent, id, mLastKnownDetails, mCallback, mItem, mDetailsCache)
                    .subscribe(result -> dismiss(), error -> {
                        showFailure(error, id == null);
                        dismiss();
                    });
        }

        public boolean canAddReaction() {
            return mCallback.canAddReaction();
        }

        private void populateAdapter(List<GitLabReaction> details) {
            List<GitLabReaction> reactions = new ArrayList<>();
            for (GitLabReaction reaction : details) {
                if (TextUtils.equals(mContent, reaction.content())) {
                    reactions.add(reaction);
                }
            }
            mLastKnownDetails = details;
            mAdapter.setReactions(reactions);
        }
    }

    private static class ReactionUserAdapter extends BaseAdapter implements View.OnClickListener {
        private final Context mContext;
        private final ReactionUserPopup mParent;
        private final LayoutInflater mInflater;
        private List<GitLabUser> mUsers;
        private GitLabReaction mOwnReaction;

        public ReactionUserAdapter(Context context, ReactionUserPopup popup) {
            mContext = context;
            mParent = popup;
            mInflater = LayoutInflater.from(context);
        }

        public void setReactions(List<GitLabReaction> reactions) {
            mOwnReaction = null;
            if (reactions != null) {
                GitLabUser ownUser = Gl4Application.get().getCurrentAccountInfoForAvatar();
                String ownLogin = ownUser != null ? ownUser.login() : null;

                mUsers = new ArrayList<>();
                for (GitLabReaction reaction : reactions) {
                    if (ApiHelpers.loginEquals(reaction.user(), ownLogin)) {
                        mOwnReaction = reaction;
                    } else {
                        mUsers.add(reaction.user());
                    }
                }
                if (ownUser != null) {
                    if (mParent.canAddReaction()) {
                        if (!mUsers.isEmpty()) {
                            mUsers.add(null);
                        }
                        mUsers.add(ownUser);
                    } else if (mOwnReaction != null) {
                        mUsers.add(0, ownUser);
                    }
                }
            } else {
                mUsers = null;
            }

            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return mUsers != null ? mUsers.size() : 1;
        }

        @Override
        public int getItemViewType(int position) {
            if (mUsers == null) {
                return 1;
            }
            return getItem(position) == null ? 2 : 0;
        }

        @Override
        public int getViewTypeCount() {
            return 3;
        }

        @Override
        public Object getItem(int position) {
            return mUsers != null ? mUsers.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return 0;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            int viewType = getItemViewType(position);
            @LayoutRes int layoutResId =
                    viewType == 0 ? R.layout.row_reaction_details :
                    viewType == 1 ? R.layout.reaction_details_progress :
                    R.layout.reaction_details_divider;

            if (convertView == null) {
                convertView = mInflater.inflate(layoutResId, parent, false);
            }

            if (viewType == 0) {
                ImageView avatar = convertView.findViewById(R.id.avatar);
                TextView name = convertView.findViewById(R.id.name);
                String ownLogin = com.gl4a.utils.Accounts.myUsername();
                GitLabUser user = mUsers.get(position);

                AvatarHandler.assignAvatar(avatar, user);
                convertView.setOnClickListener(this);

                if (ApiHelpers.loginEquals(user, ownLogin) && mParent.canAddReaction()) {
                    avatar.setAlpha(mOwnReaction != null ? 1.0f : 0.4f);
                    name.setText(mOwnReaction != null
                            ? R.string.remove_reaction : R.string.add_reaction);
                    convertView.setTag(mOwnReaction);
                } else {
                    avatar.setAlpha(1.0f);
                    name.setText(ApiHelpers.getUserNameWithType(mContext, user));
                    convertView.setTag(user);
                }
            }

            return convertView;
        }

        @Override
        public void onClick(View view) {
            if (view.getTag() instanceof GitLabUser) {
                GitLabUser user = (GitLabUser) view.getTag();
                mParent.dismiss();
                mContext.startActivity(UserActivity.makeIntent(mContext, user));
            } else {
                // own entry
                mParent.toggleOwnReaction(mOwnReaction);
            }
        }
    }

    private static Single<List<GitLabReaction>> fetchReactions(Callback callback, Item item,
            ReactionDetailsCache cache) {
        // Capture the key now: a recycled row's item may be bound to another comment by the
        // time the request finishes, and keying by it then mixes up reactions (#162).
        final Object key = item.getCacheKey();
        return callback.loadReactionDetails(item, false)
                .compose(RxUtils::doInBackground)
                .compose(RxUtils.sortList(DETAILS_ORDER))
                .doOnSuccess(reactions -> cache.putReactions(key, item, reactions));
    }

    /** The order the cache keeps who reacted in: by reaction, newest first. */
    private static final java.util.Comparator<GitLabReaction> DETAILS_ORDER = (lhs, rhs) -> {
        int result = lhs.content().compareTo(rhs.content());
        if (result == 0) {
            // createdAt() is nullable — guard before comparing
            java.util.Date l = lhs.createdAt(), r = rhs.createdAt();
            if (l != null && r != null) result = r.compareTo(l);
        }
        return result;
    };

    /**
     * Keeps {@code reactions} loaded elsewhere (a comment row's own request) for {@code key},
     * in the cache's order, unless the cache has an entry already, which is as new or newer,
     * e.g. after a reaction was added meanwhile, or when the cache was cleared since it was
     * asked ({@code askedInGeneration}, {@link ReactionDetailsCache#generation}) (#378).
     */
    public static void keepIfAbsent(ReactionDetailsCache cache, int askedInGeneration,
            Object key, Item item, List<GitLabReaction> reactions) {
        // Asked before the cache was cleared (a reload): older than what comes now (#378)
        if (askedInGeneration != cache.generation() || cache.hasEntryFor(key)) return;
        List<GitLabReaction> sorted = new ArrayList<>(reactions);
        java.util.Collections.sort(sorted, DETAILS_ORDER);
        cache.putReactions(key, item, sorted);
    }

    private static Single<Optional<GitLabReaction>> toggleReaction(String content, Long id,
            List<GitLabReaction> existingDetails, Callback callback, Item item,
            ReactionDetailsCache cache) {
        final Object key = item.getCacheKey();
        final Single<Optional<GitLabReaction>> resultSingle;

        if (id == null) {
            resultSingle = callback.addReaction(item, content)
                    .map(Optional::of);
        } else {
            resultSingle = callback.deleteReaction(item, id)
                    .map(response -> Optional.empty());
        }

        return resultSingle
                .compose(RxUtils::doInBackground)
                .doOnSuccess(reactionOpt -> {
                    if (reactionOpt.isPresent()) {
                        existingDetails.add(reactionOpt.get());
                    } else {
                        for (int i = 0; i < existingDetails.size(); i++) {
                            GitLabReaction reaction = existingDetails.get(i);
                            if (Long.valueOf(reaction.id()).equals(id)) {
                                existingDetails.remove(i);
                                break;
                            }
                        }
                    }
                    cache.putReactions(key, item, existingDetails);
                });
    }

    public static class AddReactionMenuHelper {
        private final Context mContext;
        private MenuItem mLoadingItem;
        private final List<MenuItem> mReactionMenuItems = new ArrayList<>();
        private final ReactionDetailsCache mDetailsCache;
        private final Map<String, Long> mUserOwnReactions = new HashMap<>();
        private final Callback mCallback;
        private final Item mItem;
        private boolean mLoading;

        public AddReactionMenuHelper(@NonNull Context context, Menu menu,
                Callback callback, Item item, ReactionDetailsCache detailsCache) {
            mContext = context;
            mCallback = callback;
            mItem = item;
            mDetailsCache = detailsCache;

            initializeMenuItems(menu);
        }

        private void initializeMenuItems(Menu menu) {
            mLoadingItem = menu.findItem(R.id.loading);

            for (int reactionViewId : REACTION_VIEW_IDS) {
                var reactionMenuItem = menu.findItem(reactionViewId);
                if (reactionMenuItem != null) {
                    mReactionMenuItems.add(reactionMenuItem);
                    Drawable icon = DrawableCompat.wrap(reactionMenuItem.getIcon().mutate());
                    DrawableCompat.setTintMode(icon, PorterDuff.Mode.SRC_ATOP);
                    reactionMenuItem.setIcon(icon);
                }
            }
        }

        public boolean onItemClick(MenuItem clickedItem) {
            for (MenuItem item : mReactionMenuItems) {
                if (clickedItem == item) {
                    String reactionContent = getReactionContentByViewId(item.getItemId());
                    Long userReactionId = mUserOwnReactions.get(reactionContent);
                    addOrRemoveReaction(reactionContent, userReactionId);
                    return true;
                }
            }
            return false;
        }

        public void updateMenuItems() {
            mUserOwnReactions.clear();
            List<GitLabReaction> reactions = mDetailsCache.getReactions(mItem);
            if (reactions == null) {
                setReactionMenuItemsVisible(false);
                return;
            }

            String ownLogin = com.gl4a.utils.Accounts.myUsername();
            reactions.stream()
                    .filter(reaction -> ApiHelpers.loginEquals(reaction.user(), ownLogin))
                    .forEach(reaction -> mUserOwnReactions.put(reaction.content(), reaction.id()));
            setReactionMenuItemsVisible(true);
        }

        public void startLoadingIfNeeded() {
            if (mDetailsCache.hasEntryFor(mItem)) {
                updateMenuItems();
            } else if (!mLoading) {
                fetchReactions(mCallback, mItem, mDetailsCache)
                        .doOnSubscribe(disposable -> mLoading = true)
                        .doOnSuccess(result -> mLoading = false)
                        .doOnError(error -> mLoading = false)
                        .subscribe(reactions -> updateMenuItems(), error -> {
                            Log.d(Gl4Application.LOG_TAG, "Fetching reactions failed", error);
                            updateMenuItems();
                        });
            }
        }

        private void setReactionMenuItemsVisible(boolean visible) {
            mLoadingItem.setVisible(!visible);
            // Apply icon tints BEFORE making items visible so the ListView never
            // renders a frame with items shown but icons uninitialized.
            if (visible) updateCheckedStates();
            for (MenuItem item : mReactionMenuItems) {
                item.setVisible(visible);
            }
            if (!visible) updateCheckedStates();
        }

        private void updateCheckedStates() {
            for (MenuItem item : mReactionMenuItems) {
                var reactionContent = getReactionContentByViewId(item.getItemId());
                item.setChecked(mUserOwnReactions.containsKey(reactionContent));
            }
            updateDrawableColors();
        }

        private void updateDrawableColors() {
            @ColorInt int accentColor = UiUtils.resolveColor(mContext, androidx.appcompat.R.attr.colorAccent);
            @ColorInt int secondaryColor = UiUtils.resolveColor(mContext,
                    android.R.attr.textColorSecondary);
            for (MenuItem item : mReactionMenuItems) {
                DrawableCompat.setTint(item.getIcon(),
                        item.isChecked() ? accentColor : secondaryColor);
            }
        }

        private void addOrRemoveReaction(final String content, final Long id) {
            var currentReactions = new ArrayList<>(mDetailsCache.getReactions(mItem));
            toggleReaction(content, id, currentReactions, mCallback, mItem, mDetailsCache)
                    .subscribe(addedReaction -> {
                        if (addedReaction.isPresent()) {
                            mUserOwnReactions.put(content, addedReaction.get().id());
                        } else {
                            mUserOwnReactions.remove(content);
                        }
                    }, error -> showFailure(error, id == null));
        }
    }

    /**
     * A reaction GitLab didn't add or remove: said so, with GitLab's reason where it gave one,
     * instead of nothing happening (#378). A second tap on one under way isn't a failure.
     */
    static void showFailure(Throwable error, boolean adding) {
        Log.d(Gl4Application.LOG_TAG, "Changing reaction failed", error);
        if (error instanceof com.gl4a.utils.GraphQLReactions.AlreadySent) return;
        Context context = Gl4Application.get();
        String what = context.getString(adding ? R.string.add_reaction_error
                : R.string.remove_reaction_error);
        String reason = error instanceof com.gl4a.ApiRequestException
                ? ((com.gl4a.ApiRequestException) error).getGitLabReason() : null;
        android.widget.Toast.makeText(context, reason != null ? what + ": " + reason : what,
                android.widget.Toast.LENGTH_LONG).show();
    }

    public static class ReactionDetailsCache {
        public interface Listener {
            void onReactionsUpdated(Item item, GitLabReactions reactions);
        }

        private final Listener mListener;
        private boolean mDestroyed;
        private final HashMap<Object, List<GitLabReaction>> mMap = new HashMap<>();

        public ReactionDetailsCache(Listener listener) {
            super();
            mListener = listener;
        }

        public void destroy() {
            mDestroyed = true;
        }

        public void clear() {
            mMap.clear();
            mGeneration++;
        }

        // Bumped by each clear (a reload), so an answer asked before it isn't kept after it
        private int mGeneration;

        /** Which clearing of the cache an answer was asked in (#378). */
        public int generation() {
            return mGeneration;
        }

        public boolean hasEntryFor(Item item) {
            return mMap.containsKey(item.getCacheKey());
        }

        public boolean hasEntryFor(Object key) {
            return mMap.containsKey(key);
        }

        public List<GitLabReaction> getReactions(Object key) {
            return mMap.get(key);
        }

        public List<GitLabReaction> getReactions(Item item) {
            return mMap.get(item.getCacheKey());
        }

        public void putReactions(Item item, List<GitLabReaction> value) {
            putReactions(item.getCacheKey(), item, value);
        }

        /**
         * Stores reactions under {@code key}, the key {@code item} had when the request started.
         * The listener is only notified while {@code item} still represents that key.
         */
        public void putReactions(Object key, Item item, List<GitLabReaction> value) {
            List<GitLabReaction> result = mMap.put(key, new ArrayList<>(value));
            if (result != null && !mDestroyed && key.equals(item.getCacheKey())) {
                mListener.onReactionsUpdated(item, buildReactions(value));
            }
        }

        private GitLabReactions buildReactions(List<GitLabReaction> reactions) {
            int plusOne = 0, minusOne = 0, confused = 0, heart = 0;
            int hooray = 0, laugh = 0, rocket = 0, eyes = 0;
            for (GitLabReaction reaction : reactions) {
                switch (reaction.content()) {
                    case GitLabReaction.CONTENT_PLUS_ONE: ++plusOne; break;
                    case GitLabReaction.CONTENT_MINUS_ONE: ++minusOne; break;
                    case GitLabReaction.CONTENT_CONFUSED: ++confused; break;
                    case GitLabReaction.CONTENT_HEART: ++heart; break;
                    case GitLabReaction.CONTENT_HOORAY: ++hooray; break;
                    case GitLabReaction.CONTENT_LAUGH: ++laugh; break;
                    case GitLabReaction.CONTENT_ROCKET: ++rocket; break;
                    case GitLabReaction.CONTENT_EYES: ++eyes; break;
                }
            }
            return GitLabReactions.builder()
                    .plusOne(plusOne)
                    .minusOne(minusOne)
                    .confused(confused)
                    .heart(heart)
                    .hooray(hooray)
                    .laugh(laugh)
                    .rocket(rocket)
                    .eyes(eyes)
                    .build();
        }
    }
}
