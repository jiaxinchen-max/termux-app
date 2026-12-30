package com.termux.ui.wine.service;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.text.TextUtils;

import com.termux.ui.R;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.activity.GameLaunchActivity;
import com.termux.ui.wine.api.LaunchTasks;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.LaunchStage;
import com.termux.ui.wine.domain.LaunchTask;
import com.termux.ui.wine.domain.LaunchTaskState;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LocalGameLaunchNotificationTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();

    @Test
    public void firstFrameReplacesProgressWithNamedRunningNotification() throws Exception {
        Context application = RuntimeEnvironment.getApplication();
        Configuration configuration = new Configuration(application.getResources().getConfiguration());
        configuration.setLocale(Locale.SIMPLIFIED_CHINESE);
        Context chinese = application.createConfigurationContext(configuration);
        FileGameRepository games = new FileGameRepository(files.newFolder());
        games.save(game());
        LaunchTask waiting = waitingForFirstFrame();

        Notification starting = LocalGameOrchestratorService.buildNotification(chinese, games, waiting);
        assertEquals(Notification.CATEGORY_PROGRESS, starting.category);
        assertEquals(90, starting.extras.getInt(Notification.EXTRA_PROGRESS));
        assertEquals(100, starting.extras.getInt(Notification.EXTRA_PROGRESS_MAX));

        Notification running = LocalGameOrchestratorService.buildNotification(chinese, games,
            waiting.withFirstFrame(110));
        assertEquals("古剑奇谭二运行中", running.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertEquals(Notification.CATEGORY_STATUS, running.category);
        assertEquals(0, running.extras.getInt(Notification.EXTRA_PROGRESS_MAX));
        assertFalse(running.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE));
        assertTrue((running.flags & Notification.FLAG_ONGOING_EVENT) != 0);
        Intent target = shadowOf(running.contentIntent).getSavedIntent();
        assertEquals(waiting.getGameId(), target.getStringExtra(GameLaunchActivity.EXTRA_GAME_ID));
        assertEquals(waiting.getTaskId(), target.getStringExtra(LaunchTasks.EXTRA_TASK_ID));
    }

    @Test
    public void missingProgramNameKeepsRunningStatusAndExitKeepsExistingNotification() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File library = files.newFolder();
        FileGameRepository games = new FileGameRepository(library);
        LaunchTask running = waitingForFirstFrame().withFirstFrame(110);

        Notification unnamed = LocalGameOrchestratorService.buildNotification(context, games, running);
        assertEquals(context.getString(R.string.local_game_session_running),
            unnamed.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertEquals(0, unnamed.extras.getInt(Notification.EXTRA_PROGRESS_MAX));

        Files.write(new File(library, "game-1.properties").toPath(),
            "name=\\uZZZZ".getBytes(StandardCharsets.US_ASCII));
        Notification unreadable = LocalGameOrchestratorService.buildNotification(context, games, running);
        assertEquals(Notification.CATEGORY_STATUS, unreadable.category);
        assertEquals(context.getString(R.string.local_game_session_running),
            unreadable.extras.getCharSequence(Notification.EXTRA_TITLE).toString());

        LaunchTask complete = running.transition(LaunchTaskState.SUCCEEDED, LaunchStage.COMPLETE,
            100, 123, 0, "", false, "launch.log");
        Notification finished = LocalGameOrchestratorService.buildNotification(context, games, complete);
        assertEquals(100, finished.extras.getInt(Notification.EXTRA_PROGRESS));
        assertFalse((finished.flags & Notification.FLAG_ONGOING_EVENT) != 0);
    }

    @Test
    public void stickyRestartRestoresNamedRunningNotification() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        LocalGames.install(ignored -> new LocalGamesHost() {
            @Override public boolean isRuntimeAvailable() { return true; }
            @Override public boolean isProcessAlive(long pid) { return true; }
        });
        GameStoragePaths paths = new GameStoragePaths(context.getFilesDir());
        new FileGameRepository(paths.getLibraryDirectory()).save(game());
        new FileLaunchTaskRepository(paths.getLaunchTasksDirectory())
            .save(waitingForFirstFrame().withFirstFrame(110));

        ServiceController<LocalGameOrchestratorService> controller =
            Robolectric.buildService(LocalGameOrchestratorService.class).create();
        try {
            controller.get().onStartCommand(null, 0, 1);
            NotificationManager manager = (NotificationManager) context
                .getSystemService(Context.NOTIFICATION_SERVICE);
            String expected = context.getString(R.string.local_game_launch_notification_running,
                game().getName());
            long deadline = System.nanoTime() + 3_000_000_000L;
            while (System.nanoTime() < deadline) {
                for (Notification notification : shadowOf(manager).getAllNotifications()) {
                    if (TextUtils.equals(expected, notification.extras.getCharSequence(Notification.EXTRA_TITLE))) {
                        assertEquals(Notification.CATEGORY_STATUS, notification.category);
                        return;
                    }
                }
                Thread.sleep(10);
            }
            fail("Running program notification was not restored");
        } finally {
            controller.destroy();
        }
    }

    private static Game game() {
        return new Game("game-1", "古剑奇谭二", "file:///games/gujian", "Gujian2.exe", ".",
            Collections.emptyList(), "", 0);
    }

    private static LaunchTask waitingForFirstFrame() {
        return LaunchTask.queued("launch-1", "game-1", 100)
            .transition(LaunchTaskState.RUNNING, LaunchStage.WAITING_FIRST_FRAME, 90,
                123, null, "", false, "launch.log");
    }
}
