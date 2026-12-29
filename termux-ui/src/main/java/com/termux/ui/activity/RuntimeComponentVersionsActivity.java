package com.termux.ui.activity;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.termux.ui.R;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeTranslator;

/** Independent component management reuses the editor's version browser. */
public final class RuntimeComponentVersionsActivity extends AppUiActivity {
    public static final String EXTRA_SELECTION_ID = "com.termux.ui.extra.COMPONENT_SELECTION_ID";
    public static final String EXTRA_KIND = "component.kind";
    public static final String EXTRA_BACKEND = "component.backend";
    public static final String EXTRA_DXVK_FAMILY = "component.dxvk_family";
    public static final String EXTRA_GRAPHICS_DRIVER = "component.graphics_driver";
    static final String EXTRA_MODE = "component.mode";
    static final String EXTRA_LOCKED_TRANSLATOR = "component.locked_translator";
    enum Mode { MANAGE, SELECT }
    private RuntimeComponentVersionsView browser;

    public static Intent createManageIntent(Context context, CustomRuntimeComponent.Kind kind,
                                            GameRuntimeBackendType backend) {
        return createIntent(context, kind, backend, Mode.MANAGE);
    }

    public static Intent createSelectIntent(Context context, CustomRuntimeComponent.Kind kind,
                                            GameRuntimeBackendType backend, String current,
                                            @Nullable RuntimeTranslator locked) {
        Intent intent = createIntent(context, kind, backend, Mode.SELECT)
            .putExtra(EXTRA_SELECTION_ID, current);
        if (locked != null) intent.putExtra(EXTRA_LOCKED_TRANSLATOR, locked.getStorageValue());
        return intent;
    }

    private static Intent createIntent(Context context, CustomRuntimeComponent.Kind kind,
                                       GameRuntimeBackendType backend, Mode mode) {
        if (kind == null || backend == null || !RuntimeComponentVersions.supports(kind, backend)) {
            throw new IllegalArgumentException("component_scope_unsupported");
        }
        return new Intent(context, RuntimeComponentVersionsActivity.class)
            .putExtra(EXTRA_KIND, kind.name()).putExtra(EXTRA_BACKEND, backend.getStorageValue())
            .putExtra(EXTRA_MODE, mode.name());
    }

    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        try {
            browser = new RuntimeComponentVersionsView(this, getIntent(),
                state == null ? null : state.getBundle("browser"), new RuntimeComponentVersionsView.Listener() {
                    public void onClosed() { finish(); }
                    public void onSelected(Intent selection) { setResult(Activity.RESULT_OK, selection); finish(); }
                });
            setContentView(browser);
            ViewCompat.setOnApplyWindowInsetsListener(browser, (view, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
            ViewCompat.requestApplyInsets(browser);
        } catch (IllegalArgumentException error) {
            Toast.makeText(this, getString(R.string.component_versions_failed, error.getMessage()), Toast.LENGTH_LONG).show();
            finish();
        }
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        if (browser != null) state.putBundle("browser", browser.saveState());
        super.onSaveInstanceState(state);
    }
    @Override public void onBackPressed() { if (browser != null) browser.navigateBack(); else super.onBackPressed(); }
    @Override protected void onDestroy() { if (browser != null) browser.close(); super.onDestroy(); }
}
