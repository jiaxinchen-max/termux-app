package com.termux.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.termux.ui.R;
import com.termux.ui.platform.IdePreference;
import com.termux.ui.platform.RootTabPreference;
import com.termux.ui.api.LocalGames;
import com.termux.ui.databinding.ViewUiNavigationBinding;

/** Shared navigation chrome for every root UI destination, including the host terminal. */
public final class UiNavigation {
    public static final String EXTRA_DESTINATION = "com.termux.ui.extra.ROOT_DESTINATION";
    private static final String EXTRA_CONTENT_TRANSITION = "com.termux.ui.extra.ROOT_CONTENT_TRANSITION";

    public interface DestinationListener {
        boolean select(int destination);
    }

    private final Activity activity;
    private final ViewUiNavigationBinding binding;
    private boolean updating;
    private boolean visible = true;
    private boolean landscape;
    private int selected;
    @Nullable private Toolbar landscapeToolbar;
    @Nullable private HorizontalScrollView toolbarTabs;
    private boolean pendingContentAnimation;
    @Nullable private ViewTreeObserver.OnPreDrawListener firstFrame;

    public static UiNavigation install(Activity activity, int selected,
                                        @Nullable DestinationListener listener) {
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content.getChildCount() != 1) throw new IllegalStateException("ui_root_content_required");
        View page = content.getChildAt(0);
        content.removeView(page);
        UiNavigation navigation = new UiNavigation(activity, selected, listener);
        navigation.binding.uiNavigationContent.addView(page,
            new FrameLayout.LayoutParams(-1, -1));
        activity.setContentView(navigation.binding.getRoot());
        navigation.synchronizeFirstFrame();
        ((LifecycleOwner) activity).getLifecycle().addObserver((androidx.lifecycle.LifecycleEventObserver)
            (owner, event) -> {
                // Termux consumes its launch Intent when connecting to the session service.
                Intent intent = activity.getIntent();
                if (event == Lifecycle.Event.ON_RESUME) {
                    navigation.updateConfiguration();
                    navigation.synchronizeFirstFrame();
                    navigation.applySystemBars();
                    navigation.binding.getRoot().post(navigation::applySystemBars);
                }
                if (event == Lifecycle.Event.ON_RESUME && intent != null
                    && intent.getBooleanExtra(EXTRA_CONTENT_TRANSITION, false)) {
                    intent.removeExtra(EXTRA_CONTENT_TRANSITION);
                    activity.overridePendingTransition(0, 0);
                    navigation.animateContentChange();
                }
                if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_DESTROY) {
                    navigation.clearFirstFrameListener();
                    navigation.pendingContentAnimation = false;
                    navigation.binding.uiNavigationContent.animate().cancel();
                    navigation.binding.uiNavigationContent.setAlpha(1f);
                }
            });
        return navigation;
    }

    private UiNavigation(Activity activity, int selected, @Nullable DestinationListener listener) {
        this.activity = activity;
        ContextThemeWrapper context = new ContextThemeWrapper(activity,
            R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        com.termux.ui.platform.UiThemePreference.applyPalette(context);
        binding = ViewUiNavigationBinding.inflate(LayoutInflater.from(context));
        applySystemBars();
        this.selected = selected;
        refreshOptionalDestinations();
        setSelected(selected);
        binding.localGamesNavigation.setOnItemSelectedListener(item -> {
            if (updating) return true;
            int destination = item.getItemId();
            if (listener != null) return listener.select(destination);
            if (destination == this.selected) return true;
            openDestination(activity, destination);
            return false;
        });
        int[] ids = destinations();
        View[] tabs = topTabs();
        for (int index = 0; index < ids.length; index++) {
            final int destination = ids[index];
            tabs[index].setOnClickListener(view -> {
                if (listener != null) listener.select(destination);
                else if (destination != this.selected) openDestination(activity, destination);
            });
        }
        WindowInsetsPadding.apply(binding.getRoot(), true, true, true, true);
        // The shell already reserves system bars; Material must not pad the menu a second time.
        ViewCompat.setOnApplyWindowInsetsListener(binding.localGamesNavigation,
            (view, insets) -> insets);
        updateConfiguration();
    }

    private void synchronizeFirstFrame() {
        clearFirstFrameListener();
        firstFrame = () -> {
            // Android can finish fixed rotation only after the first draw. Root Activities
            // inherit their launch direction in the manifest; never await a target here.
            if (landscape != isLandscape()) {
                updateConfiguration();
                return false; // Re-measure the new toolbar host before exposing its first frame.
            }
            clearFirstFrameListener();
            if (pendingContentAnimation) {
                pendingContentAnimation = false;
                animateContentChange();
            }
            return true;
        };
        binding.getRoot().getViewTreeObserver().addOnPreDrawListener(firstFrame);
    }

    private void clearFirstFrameListener() {
        if (firstFrame != null && binding.getRoot().getViewTreeObserver().isAlive()) {
            binding.getRoot().getViewTreeObserver().removeOnPreDrawListener(firstFrame);
        }
        firstFrame = null;
    }

    private void applySystemBars() {
        // Reapply after attachment/resume: night-mode recreation can otherwise retain
        // the previous window's icon appearance despite resolving the new background.
        android.content.Context context = binding.getRoot().getContext();
        activity.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
            | android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        activity.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        int barColor = ContextCompat.getColor(context, android.os.Build.VERSION.SDK_INT >= 27
            ? R.color.local_games_background : R.color.local_games_system_bar_legacy);
        activity.getWindow().setStatusBarColor(barColor);
        activity.getWindow().setNavigationBarColor(barColor);
        boolean lightBars = android.os.Build.VERSION.SDK_INT >= 27
            && context.getResources().getBoolean(R.bool.local_games_light_system_bars);
        WindowInsetsControllerCompat bars = new WindowInsetsControllerCompat(
            activity.getWindow(), activity.getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(lightBars);
        bars.setAppearanceLightNavigationBars(lightBars);
    }

    /** Reorders existing root pages instead of stacking another copy of each destination. */
    public static void openDestination(Activity activity, int destination) {
        Intent intent;
        if (destination == R.id.local_games_navigation_library ||
            destination == R.id.local_games_navigation_settings) {
            intent = LocalGames.createLaunchIntent(activity).putExtra(EXTRA_DESTINATION, destination);
        } else if (destination == R.id.local_games_navigation_desktop) {
            intent = LocalGames.createDesktopIntent(activity);
        } else if (destination == R.id.local_games_navigation_file_manager) {
            intent = LocalGames.createFileManagerIntent(activity);
        } else if (destination == R.id.local_games_navigation_ide) {
            if (!IdePreference.isEnabled(activity)) return;
            intent = new Intent(activity, IdeActivity.class);
        } else if (destination == R.id.local_games_navigation_terminal) {
            LocalGames.requireHost(activity).openTerminal();
            activity.overridePendingTransition(0, 0);
            return;
        } else {
            throw new IllegalArgumentException("ui_destination_unknown");
        }
        activity.startActivity(tabIntent(intent).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT |
            Intent.FLAG_ACTIVITY_SINGLE_TOP));
        activity.overridePendingTransition(0, 0);
    }

    /** Root tab changes never translate the Activity window containing the navigation chrome. */
    public static Intent tabIntent(Intent intent) {
        return intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(EXTRA_CONTENT_TRANSITION, true);
    }

    public void animateContentChange() {
        if (firstFrame != null) {
            pendingContentAnimation = true;
            return;
        }
        binding.uiNavigationContent.animate().cancel();
        binding.uiNavigationContent.setAlpha(0f);
        binding.uiNavigationContent.animate().alpha(1f).setDuration(140).start();
    }

    public void setSelected(int destination) {
        selected = destination;
        updating = true;
        try {
            if (!isLandscape()) binding.localGamesNavigation.setSelectedItemId(destination);
            int[] ids = destinations();
            View[] tabs = topTabs();
            for (int index = 0; index < ids.length; index++) tabs[index].setSelected(ids[index] == destination);
        } finally {
            updating = false;
        }
        revealSelectedToolbarTab();
    }

    /** Merge root tabs into page actions; pages without actions use the shared toolbar. */
    public void setLandscapeToolbar(@Nullable Toolbar toolbar) {
        if (landscapeToolbar == toolbar) return;
        landscapeToolbar = toolbar;
        updateConfiguration();
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
        updateConfiguration();
    }

    public void refreshOptionalDestinations() {
        updating = true;
        try {
            // Landscape uses the top tabs. Do not inflate/update an invisible Material menu.
            if (!isLandscape()) binding.localGamesNavigation.prepareMenu(
                destination -> RootTabPreference.isVisible(activity, destination), selected);
            int[] ids = destinations();
            View[] tabs = topTabs();
            for (int index = 0; index < ids.length; index++) {
                tabs[index].setVisibility(RootTabPreference.isVisible(activity, ids[index]) ? View.VISIBLE : View.GONE);
            }
        } finally {
            updating = false;
        }
    }

    public void updateConfiguration() {
        refreshOptionalDestinations();
        landscape = isLandscape();
        updateToolbarTabs();
        binding.uiNavigationToolbar.setVisibility(visible && landscape && landscapeToolbar == null
            ? View.VISIBLE : View.GONE);
        binding.localGamesTopTabs.setVisibility(visible && landscape ? View.VISIBLE : View.GONE);
        binding.localGamesNavigation.setVisibility(visible && !landscape ? View.VISIBLE : View.GONE);
        binding.localGamesNavigationDivider.setVisibility(visible && !landscape ? View.VISIBLE : View.GONE);
    }

    private boolean isLandscape() {
        return activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private boolean isToolbarTabsAttached() {
        return toolbarTabs != null && toolbarTabs.getParent() instanceof Toolbar;
    }

    private void updateToolbarTabs() {
        boolean embed = visible && landscape;
        Toolbar target = embed && landscapeToolbar != null ? landscapeToolbar : binding.uiNavigationToolbar;
        if (toolbarTabs == null) {
            toolbarTabs = new ToolbarTabs(binding.getRoot().getContext());
            toolbarTabs.setHorizontalScrollBarEnabled(false);
            toolbarTabs.setOverScrollMode(View.OVER_SCROLL_NEVER);
            toolbarTabs.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            toolbarTabs.setSmoothScrollingEnabled(false);
            toolbarTabs.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol) revealSelectedToolbarTab();
            });
        }
        if (binding.localGamesTopTabs.getParent() != toolbarTabs) {
            ((ViewGroup) binding.localGamesTopTabs.getParent()).removeView(binding.localGamesTopTabs);
            toolbarTabs.addView(binding.localGamesTopTabs, new FrameLayout.LayoutParams(-2, -1));
            int width = activity.getResources().getDimensionPixelSize(R.dimen.local_games_menu_row_min_height);
            int pad = Math.round(12 * activity.getResources().getDisplayMetrics().density);
            for (View tab : topTabs()) {
                ViewGroup.LayoutParams params = tab.getLayoutParams();
                params.width = width;
                tab.setLayoutParams(params);
                tab.setPadding(pad, pad, pad, pad);
            }
        }
        if (toolbarTabs.getParent() != target) {
            if (toolbarTabs.getParent() instanceof ViewGroup) {
                ((ViewGroup) toolbarTabs.getParent()).removeView(toolbarTabs);
            }
            // Toolbar measures its action menu first, leaving the remainder for root tabs.
            target.addView(toolbarTabs, new Toolbar.LayoutParams(-1,
                activity.getResources().getDimensionPixelSize(R.dimen.local_games_toolbar_height),
                Gravity.LEFT | Gravity.CENTER_VERTICAL));
        }
        if (embed) revealSelectedToolbarTab();
    }

    private void revealSelectedToolbarTab() {
        if (!visible || !landscape || !isToolbarTabsAttached()) return;
        binding.localGamesTopTabs.post(() -> {
            if (!visible || !landscape || !isToolbarTabsAttached()) return;
            for (View tab : topTabs()) if (tab.isSelected() && tab.getVisibility() == View.VISIBLE) {
                tab.requestRectangleOnScreen(new Rect(0, 0, tab.getWidth(), tab.getHeight()), true);
                break;
            }
        });
    }

    /** Toolbar measures custom views before its title; reserve room for selection counts. */
    private static final class ToolbarTabs extends HorizontalScrollView {
        ToolbarTabs(android.content.Context context) { super(context); }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            if (getParent() instanceof Toolbar && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                Toolbar toolbar = (Toolbar) getParent();
                CharSequence title = toolbar.getTitle();
                if (title != null && title.length() > 0) {
                    for (int i = 0; i < toolbar.getChildCount(); i++) {
                        View child = toolbar.getChildAt(i);
                        if (!(child instanceof TextView) || child.getVisibility() == View.GONE
                                || !title.equals(((TextView) child).getText())) continue;
                        TextView text = (TextView) child;
                        int titleWidth = (int) Math.ceil(android.text.Layout.getDesiredWidth(title, text.getPaint()))
                            + text.getPaddingLeft() + text.getPaddingRight()
                            + toolbar.getTitleMarginStart() + toolbar.getTitleMarginEnd();
                        int available = MeasureSpec.getSize(widthMeasureSpec);
                        int target = getResources().getDimensionPixelSize(R.dimen.local_games_menu_row_min_height);
                        int reserve = Math.min(titleWidth, Math.max(0, available - target));
                        widthMeasureSpec = MeasureSpec.makeMeasureSpec(available - reserve, MeasureSpec.getMode(widthMeasureSpec));
                        break;
                    }
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    private static int[] destinations() {
        return new int[] {R.id.local_games_navigation_library, R.id.local_games_navigation_desktop,
            R.id.local_games_navigation_ide,
            R.id.local_games_navigation_terminal, R.id.local_games_navigation_file_manager,
            R.id.local_games_navigation_settings};
    }

    private View[] topTabs() {
        return new View[] {binding.localGamesTopTabLibrary, binding.localGamesTopTabDesktop,
            binding.localGamesTopTabIde,
            binding.localGamesTopTabTerminal, binding.localGamesTopTabFileManager,
            binding.localGamesTopTabSettings};
    }
}
