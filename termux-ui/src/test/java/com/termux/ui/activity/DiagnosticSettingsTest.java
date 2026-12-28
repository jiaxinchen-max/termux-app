package com.termux.ui.activity;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.TextView;

import com.termux.ui.R;
import com.termux.ui.diagnostics.*;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;

import java.io.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipFile;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "zh-rCN-w420dp-h800dp-port-mdpi", shadows = DiagnosticOs.class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DiagnosticSettingsTest {
    @Before public void filesystem() { DiagnosticOs.configure(); }
    private ActivityController<LocalGamesActivity> launch() {
        android.app.Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(app.getPackageName() + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        Intent intent = new Intent().putExtra(UiNavigation.EXTRA_DESTINATION, R.id.local_games_navigation_settings);
        ActivityController<LocalGamesActivity> controller = Robolectric.buildActivity(LocalGamesActivity.class, intent);
        controller.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        controller.setup().visible();
        click(controller.get(), controller.get().getString(R.string.settings_logs));
        return controller;
    }
    private static View find(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView)view).getText())) return view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            View found = find(((ViewGroup)view).getChildAt(i), value); if (found != null) return found;
        }
        return null;
    }
    private static void click(Activity activity, String label) {
        View row = find(activity.findViewById(android.R.id.content), label); assertNotNull(label, row);
        while (!row.isClickable() && row.getParent() instanceof View) row = (View)row.getParent();
        assertTrue(row.performClick());
    }
    private static Intent nextPicker(Activity activity) {
        Intent next, picker = null;
        while ((next = Shadows.shadowOf(activity).getNextStartedActivity()) != null) {
            if (Intent.ACTION_CREATE_DOCUMENT.equals(next.getAction())) {
                assertNull("picker launched twice", picker); picker = next;
            }
        }
        return picker;
    }
    private static DiagnosticExportModel model(Activity activity) {
        return new androidx.lifecycle.ViewModelProvider((LocalGamesActivity)activity).get(DiagnosticExportModel.class);
    }
    private static void waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        long end = System.currentTimeMillis() + 8000;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < end) {
            Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle(); assertTrue("background export timed out", condition.getAsBoolean());
    }
    private void render(Activity activity, String name, int width, int height) throws Exception {
        View root = activity.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888); root.draw(new Canvas(bitmap));
        File directory = new File(System.getProperty("diagnostic.ui.evidence", "build/diagnostic-ui")); directory.mkdirs();
        try (OutputStream out = new FileOutputStream(new File(directory, name))) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); }
        bitmap.recycle();
    }
    @Test public void levelDialogIsSingleChoiceAndPersistsSelectionAcrossRecreation() throws Exception {
        try (ActivityController<LocalGamesActivity> host = launch()) {
            assertEquals(DiagnosticLevel.DEBUG, DiagnosticLevel.load(host.get()));
            click(host.get(), host.get().getString(R.string.diagnostics_level));
            androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertEquals(android.widget.AbsListView.CHOICE_MODE_SINGLE, dialog.getListView().getChoiceMode());
            assertEquals(0, dialog.getListView().getCheckedItemPosition());
            assertEquals(4, dialog.getListView().getCount());
            assertEquals("Error", dialog.getListView().getAdapter().getItem(3));
            dialog.getListView().performItemClick(null, 3, 3);
            assertFalse(dialog.isShowing());
            assertEquals(DiagnosticLevel.ERROR, DiagnosticLevel.load(host.get()));
            host.recreate();
            assertNotNull(find(host.get().findViewById(android.R.id.content), "Error"));
        }
    }

    @Test public void portraitEntryMatchesSettingsAndOpensZipSavePickerOnce() throws Exception {
        try (ActivityController<LocalGamesActivity> host = launch()) {
            LocalGamesActivity activity = host.get();
            assertNotNull(find(activity.findViewById(android.R.id.content), activity.getString(R.string.diagnostics_export)));
            render(activity, "diagnostics-portrait.png", 420, 800);
            while (Shadows.shadowOf(activity).getNextStartedActivity() != null) { }
            click(activity, activity.getString(R.string.diagnostics_export));
            waitFor(() -> model(host.get()).phase.getValue() == DiagnosticExportModel.Phase.CHOOSING);
            Intent picker = Shadows.shadowOf(activity).getNextStartedActivity(); assertNotNull(picker);
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.getAction()); assertEquals("application/zip", picker.getType());
            assertTrue(picker.getStringExtra(Intent.EXTRA_TITLE).endsWith(".zip"));
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            File directory = new File(activity.getCacheDir(), "diagnostic-exports");
            assertTrue("picker must not collect or create a snapshot", !directory.exists() || directory.list().length == 0);
            activity.onActivityResult(8145, Activity.RESULT_CANCELED, null);
            assertEquals(DiagnosticExportModel.Phase.IDLE, model(activity).phase.getValue());
        }
    }
    @Test @Config(qualifiers = "zh-rCN-w900dp-h420dp-land-mdpi")
    public void landscapeEntryUsesExistingSplitSettings() throws Exception {
        try (ActivityController<LocalGamesActivity> host = launch()) {
            assertEquals(View.VISIBLE, host.get().findViewById(R.id.local_games_settings_categories_scroll).getVisibility());
            assertNotNull(find(host.get().findViewById(android.R.id.content), host.get().getString(R.string.diagnostics_export)));
            render(host.get(), "diagnostics-landscape.png", 900, 420);
        }
    }
    @Test public void rotationDoesNotRepeatPickerOrDocumentCopy() throws Exception {
        File output = File.createTempFile("diagnostics-saved", ".zip"); AtomicInteger opens = new AtomicInteger();
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        ContentProvider provider = new ContentProvider() {
            @Override public boolean onCreate() { return true; }
            @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
                opens.incrementAndGet();
                try { release.await(5, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException error) { Thread.currentThread().interrupt(); }
                return ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE | ParcelFileDescriptor.MODE_READ_WRITE);
            }
            @Override public Cursor query(Uri u, String[] p, String s, String[] a, String sort) { return null; }
            @Override public String getType(Uri u) { return "application/zip"; }
            @Override public Uri insert(Uri u, ContentValues v) { return null; }
            @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
            @Override public int delete(Uri u, String s, String[] a) { return 0; }
        };
        android.content.pm.ProviderInfo providerInfo = new android.content.pm.ProviderInfo();
        providerInfo.authority = "diagnostic-test";
        providerInfo.packageName = RuntimeEnvironment.getApplication().getPackageName();
        provider.attachInfo(RuntimeEnvironment.getApplication(), providerInfo);
        ShadowContentResolver.registerProviderInternal("diagnostic-test", provider);
        try (ActivityController<LocalGamesActivity> host = launch()) {
            click(host.get(), host.get().getString(R.string.diagnostics_export));
            waitFor(() -> model(host.get()).phase.getValue() == DiagnosticExportModel.Phase.CHOOSING);
            assertNotNull(nextPicker(host.get()));
            host.recreate();
            assertEquals(DiagnosticExportModel.Phase.CHOOSING, model(host.get()).phase.getValue());
            assertNull(nextPicker(host.get()));
            host.get().onActivityResult(8145, Activity.RESULT_OK, new Intent().setData(Uri.parse("content://diagnostic-test/out")));
            waitFor(() -> model(host.get()).phase.getValue() == DiagnosticExportModel.Phase.SAVING);
            assertTrue(model(host.get()).blocksInteraction());
            android.view.MotionEvent touch = android.view.MotionEvent.obtain(0, 1, android.view.MotionEvent.ACTION_DOWN, 10, 10, 0);
            assertTrue(host.get().dispatchTouchEvent(touch)); touch.recycle();
            assertTrue(host.get().dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER)));
            model(host.get()).request(); model(host.get()).cancel();
            assertEquals(DiagnosticExportModel.Phase.SAVING, model(host.get()).phase.getValue());
            androidx.appcompat.app.AlertDialog progress = org.robolectric.util.ReflectionHelpers.getField(host.get(), "diagnosticProgress");
            assertNotNull(progress); assertTrue(progress.isShowing());
            assertFalse(Shadows.shadowOf(progress).isCancelable());
            host.get().getOnBackPressedDispatcher().onBackPressed();
            assertEquals(com.termux.ui.data.SettingsPage.LOGS, org.robolectric.util.ReflectionHelpers.getField(host.get(), "settingsPage"));
            host.recreate();
            progress = org.robolectric.util.ReflectionHelpers.getField(host.get(), "diagnosticProgress");
            assertNotNull(progress); assertTrue(progress.isShowing());
            release.countDown();
            waitFor(() -> model(host.get()).phase.getValue() == DiagnosticExportModel.Phase.IDLE);
            assertNull(org.robolectric.util.ReflectionHelpers.getField(host.get(), "diagnosticProgress"));
            assertEquals(String.valueOf(ShadowToast.getTextOfLatestToast()), 1, opens.get());
            try (ZipFile zip = new ZipFile(output)) { assertNotNull(zip.getEntry("manifest.json")); assertNotNull(zip.getEntry("summary.txt")); }
        } finally { release.countDown(); output.delete(); }
    }

    @Test public void destinationFailureIsReportedAndSnapshotIsRemovedWithoutRetry() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ContentProvider provider = new ContentProvider() {
            @Override public boolean onCreate() { return true; }
            @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
                opens.incrementAndGet(); throw new FileNotFoundException("destination_read_only");
            }
            @Override public Cursor query(Uri u, String[] p, String s, String[] a, String sort) { return null; }
            @Override public String getType(Uri u) { return "application/zip"; }
            @Override public Uri insert(Uri u, ContentValues v) { return null; }
            @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
            @Override public int delete(Uri u, String s, String[] a) { return 0; }
        };
        android.app.Application app = RuntimeEnvironment.getApplication();
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = "diagnostic-read-only"; info.packageName = app.getPackageName();
        provider.attachInfo(app, info);
        ShadowContentResolver.registerProviderInternal(info.authority, provider);
        androidx.lifecycle.ViewModelStore store = new androidx.lifecycle.ViewModelStore();
        DiagnosticExportModel model = new DiagnosticExportModel(app); store.put("diagnostic", model);
        try {
            model.request(); model.choosing(); model.save(Uri.parse("content://diagnostic-read-only/out"));
            waitFor(() -> model.phase.getValue() == DiagnosticExportModel.Phase.FAILED);
            assertTrue(model.failure(), model.failure().contains("destination_read_only"));
            assertEquals(0, DiagnosticBundle.exportDirectory(app.getCacheDir()).list().length);
            model.save(Uri.parse("content://diagnostic-read-only/out"));
            assertEquals(1, opens.get());
        } finally { store.clear(); }
    }
}
