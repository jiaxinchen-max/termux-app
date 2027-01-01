package com.termux.ui.wine.activity;

import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;

import com.termux.ui.activity.AppUiActivity;
import com.termux.ui.api.LocalGames;


/** Full-screen fallback for the per-game runtime menu on narrow displays. */
public final class GameRuntimeOptionsActivity extends AppUiActivity {

    public static final String EXTRA_GAME_ID = "com.termux.ui.extra.RUNTIME_OPTIONS_GAME_ID";
    public static final String EXTRA_VIRTUAL_DESKTOP = "com.termux.ui.extra.WINE_VIRTUAL_DESKTOP";

    private GameRuntimeOptionsView optionsView;
    private final ActivityResultLauncher<String[]> wallpaperPicker = registerForActivityResult(
        new ActivityResultContracts.OpenDocument(), image -> {
            if (optionsView != null) optionsView.selectWallpaper(image);
        });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        optionsView = new GameRuntimeOptionsView(this,
            getIntent().getStringExtra(EXTRA_GAME_ID), new GameRuntimeOptionsView.Listener() {
                @Override public void onRuntimeOptionsClosed() { finish(); }
                @Override public void onPickWallpaper() { wallpaperPicker.launch(new String[]{"image/*"}); }

                @Override public void onRuntimeOptionsSaved(@Nullable String warmupTaskId,
                                                             boolean rootfs) {
                    startActivity(LocalGames.createLibraryIntentShowingSetupConsole(
                        GameRuntimeOptionsActivity.this, warmupTaskId, rootfs));
                    finish();
                }

            });
        setContentView(optionsView);
        if (savedInstanceState == null && getIntent().hasExtra(EXTRA_VIRTUAL_DESKTOP)) {
            optionsView.setVirtualDesktopEnabled(getIntent().getBooleanExtra(EXTRA_VIRTUAL_DESKTOP, true));
        }
        if (savedInstanceState != null) optionsView.restoreDraftState(
            savedInstanceState.getBundle("runtime_options.draft"));
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putBundle("runtime_options.draft", optionsView.saveDraftState());
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onBackPressed() {
        optionsView.navigateBack();
    }

    @Override
    protected void onDestroy() {
        optionsView.release();
        super.onDestroy();
    }
}
