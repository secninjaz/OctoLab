package com.gl4a;

import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import com.google.android.material.tabs.TabLayout;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import androidx.appcompat.widget.Toolbar;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EdgeEffect;
import android.widget.LinearLayout;

import com.gl4a.utils.UiUtils;

import java.lang.reflect.Field;

public abstract class BasePagerActivity extends BaseActivity implements
        ViewPager.OnPageChangeListener {
    private PagerAdapter mAdapter;
    private TabLayout mTabs;
    private ViewPager mPager;
    private int[][] mTabHeaderColors;
    private boolean mScrolling;
    private boolean mErrorViewVisible;
    private int mCurrentHeaderColor;
    private int mLastTabCount;
    /** The pager has its saved state (its tabs and page) back: onPostCreate has run (#366). */
    private boolean mPagerStateRestored;
    private static final String STATE_KEY_PAGE = "pager_page";
    /**
     * The page that was open before the phone was turned, for tabs that are only made when
     * their data arrives, after the pager's own state was restored without them (#366); -1
     * once it's shown or the pager restored it itself.
     */
    private int mRestoredPage = -1;
    /** The screen came back with a page that was open: it's kept, not the initial page. */
    private boolean mPageWasRestored;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            mRestoredPage = savedInstanceState.getInt(STATE_KEY_PAGE, -1);
        }
        mPageWasRestored = mRestoredPage >= 0;

        setContentView(R.layout.view_pager);
        mPager = setupPager();

        mCurrentHeaderColor = UiUtils.resolveColor(this, androidx.appcompat.R.attr.colorPrimary);
        updateTabHeaderColors();
        updateTabVisibility();
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        // The pager has its tabs and page back now: it may build its pages (#366)
        mPagerStateRestored = true;
        if (mAdapter.getCount() > 0) {
            // The tabs were there when the pager was restored: it has the page back itself
            mRestoredPage = -1;
        }
        updateTabVisibility();
        onPageMoved(0, 0);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        // The page that's open, or the one still to be shown again (no tabs yet)
        outState.putInt(STATE_KEY_PAGE, mAdapter.getCount() > 0
                ? mPager.getCurrentItem() : mRestoredPage);
    }

    /**
     * THE way a screen opens on a page it was asked for (e.g. by a link or a notification):
     * not when it's being restored after turning the phone, where the page that was open
     * stays (#366).
     */
    protected void selectInitialPage(int position) {
        if (!mPageWasRestored) {
            mPager.setCurrentItem(position);
        }
    }

    protected void adjustTabsForHeaderAlignedFab(boolean fabPresent) {
        int margin = fabPresent
                ? getResources().getDimensionPixelSize(R.dimen.mini_fab_size_with_margin) : 0;

        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) mTabs.getLayoutParams();
        lp.rightMargin = margin;
        mTabs.setLayoutParams(lp);
    }

    protected void invalidatePages() {
        mAdapter.notifyDataSetChanged();
        updateTabVisibility();
        // Tabs made only now, after turning the phone: on the page that was open (#366)
        if (mRestoredPage >= 0 && mPagerStateRestored && mAdapter.getCount() > 0) {
            mPager.setCurrentItem(Math.min(mRestoredPage, mAdapter.getCount() - 1), false);
            mRestoredPage = -1;
        }
    }

    protected void invalidateTabs() {
        invalidatePages();
        updateTabHeaderColors();
        if (mTabHeaderColors != null) {
            onPageMoved(0, 0);
        } else {
            int[] colorAttrs = getHeaderColorAttrs();
            if (colorAttrs != null) {
                transitionHeaderToColor(colorAttrs[0], colorAttrs[1]);
            } else {
                transitionHeaderToColor(androidx.appcompat.R.attr.colorPrimary, androidx.appcompat.R.attr.colorPrimaryDark);
            }
        }
        tryUpdatePagerColor();
    }

    /** A tab's count, shown as a badge by its title (e.g. unread, #280); 0 for none. */
    protected int getTabBadgeCount(int position) {
        return 0;
    }

    /**
     * Shows the tabs' counts, only the number highlighted, without rebuilding the pages (which
     * would reload them). Also run whenever the tabs are rebuilt, which drops their badges.
     */
    protected void updateTabBadges() {
        if (mTabs == null || mAdapter == null) return;
        for (int i = 0; i < mTabs.getTabCount() && i < mAdapter.getCount(); i++) {
            TabLayout.Tab tab = mTabs.getTabAt(i);
            if (tab == null) continue;
            int count = getTabBadgeCount(i);
            if (count > 0) {
                com.google.android.material.badge.BadgeDrawable badge = tab.getOrCreateBadge();
                badge.setBackgroundColor(androidx.core.content.ContextCompat.getColor(this,
                        R.color.count_badge_active));
                badge.setBadgeTextColor(0xFFFFFFFF);
                badge.setMaxCharacterCount(4);
                badge.setNumber(count);
                badge.setVisible(true);
            } else {
                tab.removeBadge();
            }
        }
    }

    /**
     * THE width of every screen's tabs: they share the width equally. Applied whenever the tabs
     * are laid out, since rebuilding them (e.g. on switching account, #280) gives each tab its
     * own text's width again, so they huddled at the left.
     */
    private boolean applyTabWidths() {
        LinearLayout tabStrip = (LinearLayout) mTabs.getChildAt(0);
        boolean changed = false;
        for (int i = 0; i < tabStrip.getChildCount(); i++) {
            View tab = tabStrip.getChildAt(i);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) tab.getLayoutParams();
            if (lp.width != LinearLayout.LayoutParams.WRAP_CONTENT || lp.weight != 1) {
                lp.width = LinearLayout.LayoutParams.WRAP_CONTENT;
                lp.weight = 1;
                tab.setLayoutParams(lp);
                changed = true;
            }
        }
        return changed;
    }

    protected ViewPager getPager() {
        return mPager;
    }

    protected boolean hasTabsInToolbar() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    @Override
    protected void setErrorViewVisibility(boolean visible, Throwable e) {
        mErrorViewVisible = visible;
        updateTabVisibility();
        super.setErrorViewVisibility(visible, e);
    }

    private void updateTabHeaderColors() {
        int[][] colorAttrs = getTabHeaderColorAttrs();
        if (colorAttrs == null) {
            mTabHeaderColors = null;
            return;
        }

        mTabHeaderColors = new int[colorAttrs.length][2];
        for (int i = 0; i < mTabHeaderColors.length; i++) {
            mTabHeaderColors[i][0] = UiUtils.resolveColor(this, colorAttrs[i][0]);
            mTabHeaderColors[i][1] = UiUtils.resolveColor(this, colorAttrs[i][1]);
        }
    }

    private ViewPager setupPager() {
        ViewPager pager = findViewById(R.id.pager);
        mAdapter = createAdapter(pager);
        pager.setAdapter(mAdapter);
        pager.addOnPageChangeListener(this);

        mTabs = (TabLayout) getLayoutInflater().inflate(R.layout.tab_bar, null);
        mTabs.setupWithViewPager(pager);
        // Rebuilt tabs (new tab views) get the shared width and their counts again (#280)
        ((ViewGroup) mTabs.getChildAt(0)).setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(View parent, View child) {
                        parent.post(() -> {
                            applyTabWidths();
                            updateTabBadges();
                        });
                    }

                    @Override
                    public void onChildViewRemoved(View parent, View child) {
                    }
                });
        mTabs.getChildAt(0).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (applyTabWidths()) v.post(v::requestLayout);
        });

        if (hasTabsInToolbar()) {
            Toolbar toolbar = findViewById(R.id.toolbar);
            toolbar.addView(mTabs, new Toolbar.LayoutParams(
                    Toolbar.LayoutParams.WRAP_CONTENT,
                    Toolbar.LayoutParams.MATCH_PARENT));
        } else {
            addHeaderView(mTabs, false);
        }

        return pager;
    }

    private void updateToolbarScrollableState() {
        setToolbarScrollable(mAdapter.getCount() > 1 && !hasTabsInToolbar());
    }

    private void updateTabVisibility() {
        int count = mAdapter.getCount();

        if (count != mLastTabCount) {
            mAdapter.notifyDataSetChanged();
            mLastTabCount = count;
        }

        // We never have many pages, make sure to keep them all alive.
        // Not before the pager has its saved state back (onPostCreate): changing the limit
        // makes it build its pages at once, and after turning the phone (the window is kept,
        // so the pager is already attached) that's before the restored tabs are handed back,
        // so they were replaced by new, empty tabs that loaded everything again, on every
        // tabbed screen that has more than two tabs (#366)
        if (mPagerStateRestored) {
            mPager.setOffscreenPageLimit(Math.max(1, count - 1));
        }

        mTabs.setVisibility(count > 1 && !mErrorViewVisible ? View.VISIBLE : View.GONE);
        updateToolbarScrollableState();

        applyTabWidths();
        updateTabBadges();
    }

    @Override
    protected void setHeaderColor(int color, int statusBarColor) {
        super.setHeaderColor(color, statusBarColor);
        mCurrentHeaderColor = color;
    }

    @Override
    protected void transitionHeaderToColor(int colorAttrId, int statusBarColorAttrId) {
        // Toolbar background stays at theme primary — only update tab indicator.
        // When colorAttrId is colorPrimary (default/fallback), keep the dark default indicator
        // so it stays visible on the light grey toolbar.
        boolean isPrimaryFallback = colorAttrId == androidx.appcompat.R.attr.colorPrimary
                || colorAttrId == androidx.appcompat.R.attr.colorPrimaryDark;
        if (isPrimaryFallback) {
            mTabs.setSelectedTabIndicatorColor(
                    androidx.core.content.ContextCompat.getColor(this, R.color.tab_indicator_color));
        } else {
            final int indicatorColor = UiUtils.resolveColor(this, colorAttrId);
            // post() ensures this fires after layout — same as onPageMoved fix.
            mTabs.post(() -> mTabs.setSelectedTabIndicatorColor(indicatorColor));
            mCurrentHeaderColor = indicatorColor;
        }
    }

    protected abstract PagerAdapter createAdapter(ViewGroup root);

    /* expected format: int[tabCount][2] - 0 is header, 1 is status bar */
    protected int[][] getTabHeaderColorAttrs() {
        return null;
    }

    /* expected format: int[2] - 0 is header, 1 is status bar */
    protected int[] getHeaderColorAttrs() {
        return null;
    }

    @Override
    public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
        onPageMoved(position, positionOffset);
    }

    @Override
    public void onPageSelected(int position) {
        if (!mScrolling) {
            onPageMoved(position, 0);
        }
    }

    @Override
    public void onPageScrollStateChanged(int state) {
        mScrolling = state != ViewPager.SCROLL_STATE_IDLE;
        if (!mScrolling) {
            tryUpdatePagerColor();
        }
    }

    protected void onPageMoved(int position, float fraction) {
        if (mTabHeaderColors != null) {
            int nextIndex = Math.max(0, Math.min(position + 1, mTabHeaderColors.length - 1));
            // Only update the tab indicator colour — toolbar background stays as theme primary.
            // Previously this called setHeaderColor() which changed the entire toolbar background
            // to the issue/MR state colour (green/red), which is not the desired behaviour.
            final int indicatorColor = UiUtils.mixColors(mTabHeaderColors[position][0],
                    mTabHeaderColors[nextIndex][0], fraction);
            // Post so setSelectedTabIndicatorColor fires after the initial layout pass.
            mTabs.post(() -> mTabs.setSelectedTabIndicatorColor(indicatorColor));
        }
    }

    private void tryUpdatePagerColor() {
        ViewPagerEdgeColorHelper helper =
                (ViewPagerEdgeColorHelper) mPager.getTag(R.id.EdgeColorHelper);
        if (helper == null) {
            helper = new ViewPagerEdgeColorHelper(mPager);
            mPager.setTag(R.id.EdgeColorHelper, helper);
        }
        helper.setColor(mCurrentHeaderColor);
    }

    private static class ViewPagerEdgeColorHelper {
        private final ViewPager mPager;
        private int mColor;
        private EdgeEffect mLeftEffect, mRightEffect;

        private static Field sLeftEffectField, sRightEffectField;

        public ViewPagerEdgeColorHelper(ViewPager pager) {
            mPager = pager;
            mColor = 0;
        }
        public void setColor(int color) {
            mColor = color;
            applyIfPossible();
        }

        private void applyIfPossible() {
            if (!ensureStaticFields()) {
                return;
            }
            if (mLeftEffect == null || mRightEffect == null) {
                try {
                    mLeftEffect = (EdgeEffect) sLeftEffectField.get(mPager);
                    mRightEffect = (EdgeEffect) sRightEffectField.get(mPager);
                } catch (IllegalAccessException e) {
                    mLeftEffect = mRightEffect = null;
                }
            }
            applyColor(mLeftEffect);
            applyColor(mRightEffect);
        }

        private void applyColor(EdgeEffect effect) {
            if (effect != null) {
                final int alpha = Color.alpha(effect.getColor());
                effect.setColor(Color.argb(alpha, Color.red(mColor),
                        Color.green(mColor), Color.blue(mColor)));
            }
        }

        private boolean ensureStaticFields() {
            if (sLeftEffectField != null && sRightEffectField != null) {
                return true;
            }
            try {
                sLeftEffectField = ViewPager.class.getDeclaredField("mLeftEdge");
                sLeftEffectField.setAccessible(true);
                sRightEffectField = ViewPager.class.getDeclaredField("mRightEdge");
                sRightEffectField.setAccessible(true);
                return true;
            } catch (NoSuchFieldException e) {
                // ignored
            }
            return false;
        }
    }
}
