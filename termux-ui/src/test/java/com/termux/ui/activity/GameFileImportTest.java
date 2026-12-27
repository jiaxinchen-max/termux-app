package com.termux.ui.activity;

import android.app.Application;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Environment;
import android.os.Looper;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;

import com.termux.ui.R;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.activity.GameDetailActivity;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.importer.GameImportDrafts;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "zh-rCN")
@LooperMode(LooperMode.Mode.PAUSED)
public class GameFileImportTest {
    private ActivityController<GameFileManagerActivity> host;
    private GameFileManagerActivity activity;

    @Before public void prepare() {
        Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(app.getPackageName() + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
    }

    @After public void close() { if (host != null) host.close(); }

    @Test public void privateExeImportsWithoutAnyConfirmation() throws Exception {
        launch(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        inspect(program(new GameStoragePaths(activity.getFilesDir()).getImportedGamesDirectory(), "game.exe"));
        assertImported(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        assertNull(dialog());
    }

    @Test public void privateProotExeAlsoImportsWithoutConfirmation() throws Exception {
        launch(GameRuntimeBackendType.ROOTFS_PROOT);
        inspect(program(new GameStoragePaths(activity.getFilesDir()).getImportedGamesDirectory(), "proot.exe"));
        assertImported(GameRuntimeBackendType.ROOTFS_PROOT);
        assertNull(dialog());
    }

    @Test public void externalExeShowsShortAdviceAndCancelCreatesNoDraft() throws Exception {
        launch(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        inspect(program(Environment.getExternalStorageDirectory(), "outside.exe"));
        AlertDialog dialog = dialog();
        assertNotNull(dialog);
        assertEquals("建议将游戏解压到 App 内部存储，运行更快。",
            ((android.widget.TextView) dialog.findViewById(android.R.id.message)).getText().toString());
        assertNull(dialog.getButton(DialogInterface.BUTTON_POSITIVE).getTooltipText());
        assertEquals(0, drafts().games().list().size());
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        drain();
        assertEquals(0, drafts().games().list().size());
        assertFalse(activity.isFinishing());
    }

    @Test public void confirmingExternalExeImportsItInPlace() throws Exception {
        launch(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        File file = program(Environment.getExternalStorageDirectory(), "outside.exe");
        inspect(file);
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        drain();
        Intent permission = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(permission);
        assertEquals(com.termux.ui.platform.ExternalStoragePermissionActivity.class.getName(),
            permission.getComponent().getClassName());
        assertEquals(0, drafts().games().list().size());
        ReflectionHelpers.callStaticMethod(com.termux.ui.platform.ExternalStorageAccess.class, "complete",
            ReflectionHelpers.ClassParameter.from(boolean.class, true));
        drain();
        assertImported(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        assertEquals(file.getParentFile().toURI().toASCIIString(), drafts().games().list().get(0).getRootUri());
        assertTrue(file.isFile());
    }

    @Test public void menuImportUsesTheSameExternalConfirmation() throws Exception {
        launch(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        File file = program(Environment.getExternalStorageDirectory(), "menu.exe");
        showMenu(file);
        PopupMenu menu = ReflectionHelpers.getField(activity, "activeFileMenu");
        int importId = ReflectionHelpers.getStaticField(GameFileManagerActivity.class, "IMPORT");
        assertTrue(menu.getMenu().performIdentifierAction(importId, 0));
        assertNotNull(dialog());
        assertEquals(0, drafts().games().list().size());
    }

    @Test public void menuImportOfPrivateExeSkipsConfirmation() throws Exception {
        launch(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        File file = program(new GameStoragePaths(activity.getFilesDir()).getImportedGamesDirectory(), "menu.exe");
        showMenu(file);
        PopupMenu menu = ReflectionHelpers.getField(activity, "activeFileMenu");
        int importId = ReflectionHelpers.getStaticField(GameFileManagerActivity.class, "IMPORT");
        assertTrue(menu.getMenu().performIdentifierAction(importId, 0));
        drain();
        assertImported(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        assertNull(dialog());
    }

    @Test public void privateSymlinkToSharedStorageStillRequiresConfirmation() throws Exception {
        launch(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        File outside = program(Environment.getExternalStorageDirectory(), "linked.exe");
        File link = new File(activity.getFilesDir(), "linked.exe");
        Files.createSymbolicLink(link.toPath(), outside.toPath());
        inspect(link);
        assertNotNull(dialog());
        assertEquals(0, drafts().games().list().size());
    }

    @Test public void fakeExeKeepsReadOnlyDetails() throws Exception {
        launch(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        File file = new File(activity.getFilesDir(), "fake.exe");
        Files.write(file.toPath(), new byte[]{'n', 'o'});
        inspect(file);
        assertNotNull(dialog());
        assertEquals(View.GONE, dialog().getButton(DialogInterface.BUTTON_POSITIVE).getVisibility());
        assertEquals(0, drafts().games().list().size());
    }

    @Test public void supersededInspectionCannotImportAnEarlierExe() throws Exception {
        launch(GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        File file = program(new GameStoragePaths(activity.getFilesDir()).getImportedGamesDirectory(), "old.exe");
        File text = new File(activity.getFilesDir(), "new.txt");
        Files.write(text.toPath(), new byte[]{'n', 'o'});
        open(file);
        open(text);
        drain();
        assertEquals(0, drafts().games().list().size());
        assertNotNull(dialog());
        assertFalse(activity.isFinishing());
    }

    private void launch(GameRuntimeBackendType backend) {
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), GameFileManagerActivity.class)
            .putExtra(GameFileManagerActivity.EXTRA_IMPORT_BACKEND, backend.getStorageValue());
        host = Robolectric.buildActivity(GameFileManagerActivity.class, intent);
        host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        activity = host.setup().visible().get();
    }

    private File program(File directory, String name) throws Exception {
        assertTrue(directory.isDirectory() || directory.mkdirs());
        byte[] bytes = new byte[512];
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort(0, (short) 0x5a4d).putInt(0x3c, 128).putInt(128, 0x4550);
        b.putShort(132, (short) 0x8664).putShort(134, (short) 1);
        b.putShort(148, (short) 240).putShort(150, (short) 2);
        b.putShort(152, (short) 0x20b).putShort(152 + 68, (short) 2);
        File file = new File(directory, name);
        Files.write(file.toPath(), bytes);
        return file;
    }

    private void open(File file) {
        ReflectionHelpers.callInstanceMethod(activity, "showFileDetails",
            ReflectionHelpers.ClassParameter.from(File.class, file));
    }

    private void inspect(File file) throws Exception { open(file); drain(); }

    private void showMenu(File file) throws Exception {
        ReflectionHelpers.callInstanceMethod(activity, "showFileMenu",
            ReflectionHelpers.ClassParameter.from(View.class, activity.findViewById(R.id.local_game_file_manager_toolbar)),
            ReflectionHelpers.ClassParameter.from(File.class, file));
        drain();
    }

    private void drain() throws Exception {
        ExecutorService io = ReflectionHelpers.getField(activity, "ioExecutor");
        for (int i = 0; i < 3; i++) {
            io.submit(() -> {}).get(5, TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private AlertDialog dialog() { return ReflectionHelpers.getField(activity, "activeFileDetails"); }
    private GameImportDrafts drafts() { return new GameImportDrafts(activity.getFilesDir()); }

    private void assertImported(GameRuntimeBackendType backend) throws Exception {
        assertEquals(1, drafts().games().list().size());
        String id = drafts().games().list().get(0).getId();
        assertEquals(backend, drafts().profiles().find(id).get().getRuntimeBackendType());
        Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(next);
        assertEquals(id, next.getStringExtra(GameDetailActivity.EXTRA_GAME_ID));
    }
}
