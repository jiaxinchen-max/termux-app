package com.termux.ui.wine.activity;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;

import com.termux.ui.R;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.api.LocalGamesHostFactory;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.api.ResolvedGameDirectory;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@LooperMode(LooperMode.Mode.PAUSED)
public class GameDirectoryEditorTest {
    private ActivityController<Activity> host;
    private Activity activity;
    private GameRuntimeOptionsView editor;
    private File root;
    private File bin;
    private FileGameRepository games;
    private Game original;
    private boolean closed;
    private LocalGamesHostFactory previousFactory;

    @Before public void setup() throws Exception {
        previousFactory = org.robolectric.util.ReflectionHelpers.getStaticField(LocalGames.class, "hostFactory");
        host = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        root = new File(activity.getFilesDir(), "games/古剑 二");
        bin = new File(root, "Bin");
        assertTrue(bin.mkdirs());
        assertTrue(new File(bin, "古剑奇谭二.exe").createNewFile());
        original = new Game("directory-test", "Game", Uri.fromFile(bin).toString(),
            "古剑奇谭二.exe", ".", Collections.emptyList(), "", 42, 10);
        GameStoragePaths paths = new GameStoragePaths(activity.getFilesDir());
        games = new FileGameRepository(paths.getLibraryDirectory());
        games.save(original);
        new FileRuntimeProfileRepository(paths.getProfilesDirectory()).save(
            RuntimeProfilePresets.create(original.getId(), RuntimeProfilePreset.RECOMMENDED));
        LocalGames.install(context -> new LocalGamesHost() {
            @Override public boolean isRuntimeAvailable() { return true; }
            @Override public void forceStopRuntimeProcesses(List<String> scopes) { }
            @Override public ResolvedGameDirectory resolveGameDirectory(String uri) {
                File candidate = new File(Uri.parse(uri).getPath());
                return candidate.getPath().startsWith(root.getPath()) && candidate.isDirectory()
                    ? ResolvedGameDirectory.resolved(candidate.getPath())
                    : ResolvedGameDirectory.blocked("not-authorized");
            }
        });
        openEditor(null);
    }

    @After public void close() {
        if (editor != null) editor.release();
        host.close();
        org.robolectric.util.ReflectionHelpers.setStaticField(LocalGames.class, "hostFactory", previousFactory);
    }

    private void openEditor(Bundle restored) throws Exception {
        editor = new GameRuntimeOptionsView(activity, original.getId(), new GameRuntimeOptionsView.Listener() {
            @Override public void onRuntimeOptionsClosed() { closed = true; }
            @Override public void onRuntimeOptionsSaved(String task, boolean rootfs) { }
            @Override public void onSelectRuntimeComponent(android.content.Intent intent,
                    java.util.function.Consumer<String> selected) { }
        });
        editor.restoreDraftState(restored);
        activity.setContentView(editor);
        awaitIo();
        assertNotNull(editor.getGameForSave());
    }

    @Test public void invalidWorkingDirectoryRemainsEditableAndCanBeCorrected() throws Exception {
        AlertDialog dialog = edit(false);
        EditText input = input(dialog.getWindow().getDecorView());
        input.setText("does-not-exist");
        apply(dialog);
        assertTrue(dialog.isShowing());
        assertEquals("does-not-exist", input.getText().toString());
        assertEquals(activity.getString(R.string.local_game_directory_missing), input.getError().toString());
        assertEquals(".", editor.getGameForSave().getWorkingDirectory());
        input.setText(root.getPath());
        apply(dialog);
        assertEquals(activity.getString(R.string.local_game_directory_outside_root), input.getError().toString());
        input.setText(bin.getPath());
        apply(dialog);
        assertFalse(dialog.isShowing());
        assertFalse(editor.hasUnsavedChanges());
    }

    @Test public void rebasedDraftSurvivesRecreationAndDiscardDoesNotPublish() throws Exception {
        AlertDialog dialog = edit(true);
        input(dialog.getWindow().getDecorView()).setText(root.getPath());
        apply(dialog);
        assertFalse(dialog.isShowing());
        assertEquals("Bin/古剑奇谭二.exe", editor.getGameForSave().getExecutable());
        assertEquals("Bin", editor.getGameForSave().getWorkingDirectory());
        assertTrue(editor.hasUnsavedChanges());
        Bundle state = editor.saveDraftState();
        editor.release();
        openEditor(state);
        assertEquals(root.getCanonicalPath(), Uri.parse(editor.getGameForSave().getRootUri()).getPath().replaceAll("/$", ""));
        assertEquals("Bin/古剑奇谭二.exe", editor.getGameForSave().getExecutable());
        assertEquals("Bin", editor.getGameForSave().getWorkingDirectory());
        assertTrue(editor.hasUnsavedChanges());
        editor.navigateBack();
        AlertDialog confirm = (AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertTrue(confirm.isShowing());
        confirm.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(closed);
        assertEquals(original.getRootUri(), games.find(original.getId()).get().getRootUri());
        assertEquals(original.getExecutable(), games.find(original.getId()).get().getExecutable());
    }

    @Test public void unauthorizedOrRelativeRootIsRejectedWithoutChangingDraft() throws Exception {
        AlertDialog dialog = edit(true);
        EditText input = input(dialog.getWindow().getDecorView());
        input.setText("..");
        apply(dialog);
        assertTrue(dialog.isShowing());
        assertEquals(activity.getString(R.string.local_game_root_requires_absolute_path), input.getError().toString());
        input.setText(activity.getFilesDir().getPath());
        apply(dialog);
        assertEquals(activity.getString(R.string.local_game_directory_unavailable), input.getError().toString());
        assertEquals(original.getRootUri(), editor.getGameForSave().getRootUri());
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertFalse(editor.hasUnsavedChanges());
    }

    private AlertDialog edit(boolean rootDirectory) throws Exception {
        Method open = GameRuntimeOptionsView.class.getDeclaredMethod("editDirectory", boolean.class);
        open.setAccessible(true);
        open.invoke(editor, rootDirectory);
        return (AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
    }

    private void apply(AlertDialog dialog) throws Exception {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertTrue(editor.isBusy());
        assertFalse(dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        awaitIo();
        assertFalse(editor.isBusy());
    }

    private void awaitIo() throws Exception {
        Field field = GameRuntimeOptionsView.class.getDeclaredField("ioExecutor");
        field.setAccessible(true);
        ((ExecutorService) field.get(editor)).submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static EditText input(View view) {
        if (view instanceof EditText) return (EditText) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            EditText found = input(((ViewGroup) view).getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }
}
