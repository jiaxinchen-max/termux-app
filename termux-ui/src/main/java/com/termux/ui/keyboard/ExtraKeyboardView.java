package com.termux.ui.keyboard;

import android.content.Context;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.ui.R;
import java.util.List;
import java.util.function.IntConsumer;

/** Swipes between terminal key grids without adding controls to the keyboard. */
public final class ExtraKeyboardView extends ViewPager {
    private final SparseArray<ExtraKeysView> grids = new SparseArray<>();
    private ExtraKeysView.IExtraKeysView client;
    private IntConsumer pageChanged;
    private boolean loading, scrolling;
    private int modifiers;

    public ExtraKeyboardView(Context context) {
        super(context);
        setFocusable(false);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setBackgroundResource(R.color.ide_keys_tray);
        addOnPageChangeListener(new SimpleOnPageChangeListener() {
            @Override public void onPageScrollStateChanged(int state) {
                scrolling = state != SCROLL_STATE_IDLE;
                cancelPresses();
            }

            @Override public void onPageSelected(int position) {
                if (!loading && pageChanged != null) pageChanged.accept(position);
            }
        });
    }

    public ExtraKeysView keys() { return grids.get(getCurrentItem()); }

    @Override protected boolean canScroll(View view, boolean checkView, int dx, int x, int y) {
        // The row container can scroll when keys overflow. Button text must not claim a page swipe.
        ExtraKeysView grid = keys();
        return dx != 0 && grid != null && ((View) grid.getParent()).canScrollHorizontally(-dx);
    }

    public boolean isPaging() { return scrolling; }
    public int modifiers() { return modifiers; }

    public void toggleModifier(int modifier) {
        modifiers ^= modifier;
        updateModifiers();
    }

    public void onPageChanged(IntConsumer listener) { pageChanged = listener; }

    public void setKeyClient(ExtraKeysView.IExtraKeysView client) {
        this.client = client;
        for (int i = 0; i < grids.size(); i++) grids.valueAt(i).setExtraKeysViewClient(client);
    }

    public void cancelInteractions() {
        modifiers = 0;
        cancelPresses();
    }

    private void cancelPresses() {
        for (int i = 0; i < grids.size(); i++) grids.valueAt(i).cancelInteractions();
        updateModifiers();
    }

    private void updateModifiers() {
        for (int i = 0; i < grids.size(); i++) {
            ExtraKeysView grid = grids.valueAt(i);
            for (int k = 0; k < grid.getChildCount(); k++) {
                TextView button = (TextView) grid.getChildAt(k);
                int modifier = ExtraKeyboardLayouts.modifier(String.valueOf(button.getContentDescription()));
                if (modifier == 0) continue;
                boolean selected = (modifiers & modifier) != 0;
                button.setSelected(selected);
                button.setTextColor(selected ? grid.getButtonActiveTextColor() : grid.getButtonTextColor());
                button.setBackgroundColor(selected ? grid.getButtonActiveBackgroundColor() : grid.getButtonBackgroundColor());
            }
        }
    }

    public int load(List<ExtraKeyboardLayouts.Page> pages, int preferredPage) {
        cancelInteractions();
        loading = true;
        try {
            setAdapter(new KeyPages(pages));
            setCurrentItem(Math.max(0, Math.min(pages.size() - 1, preferredPage)), false);
            scrolling = false;
        } finally {
            loading = false;
        }
        int rows = 0;
        for (ExtraKeyboardLayouts.Page page : pages) rows = Math.max(rows, page.keys.getMatrix().length);
        return rows * ExtraKeyboardLayouts.rowHeight(getContext());
    }

    private static final class KeyRowScroller extends HorizontalScrollView {
        private float startX;

        KeyRowScroller(Context context) { super(context); }

        private boolean hasOverflow() {
            return canScrollHorizontally(-1) || canScrollHorizontally(1);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (!hasOverflow()) return false;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) startX = event.getX();
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                // The row scroller has a smaller touch slop than the pager.
                float distance = startX - event.getX();
                if (distance == 0 || !canScrollHorizontally(distance < 0 ? -1 : 1)) return false;
            }
            return super.onInterceptTouchEvent(event);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            return hasOverflow() && super.onTouchEvent(event);
        }
    }

    private final class KeyPages extends PagerAdapter {
        private final List<ExtraKeyboardLayouts.Page> pages;

        KeyPages(List<ExtraKeyboardLayouts.Page> pages) { this.pages = pages; }

        @Override public int getCount() { return pages.size(); }

        @Override public boolean isViewFromObject(@NonNull View view, @NonNull Object item) { return view == item; }

        @Override public CharSequence getPageTitle(int position) {
            String title = pages.get(position).name;
            return title.isEmpty() ? getResources().getString(R.string.ide_keys_page, position + 1, getCount()) : title;
        }

        @NonNull @Override public Object instantiateItem(@NonNull ViewGroup container, int position) {
            HorizontalScrollView frame = new KeyRowScroller(getContext());
            frame.setFocusable(false);
            frame.setHorizontalScrollBarEnabled(false);
            frame.setFillViewport(true);
            ViewCompat.setAccessibilityPaneTitle(frame, getPageTitle(position));
            ExtraKeysView keys = new ExtraKeysView(getContext(), null);
            // Input modifiers are shared across pages and toggled until the user releases them.
            keys.setSpecialButtons(java.util.Collections.emptyMap());
            keys.setExtraKeysViewClient(client);
            int height = ExtraKeyboardLayouts.layoutKeys(keys, pages.get(position).keys);
            frame.addView(keys, new HorizontalScrollView.LayoutParams(-2, height, Gravity.TOP));
            grids.put(position, keys);
            updateModifiers();
            container.addView(frame);
            return frame;
        }

        @Override public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object item) {
            ExtraKeysView keys = grids.get(position);
            keys.cancelInteractions();
            keys.setExtraKeysViewClient(null);
            grids.remove(position);
            container.removeView((View) item);
        }
    }
}
