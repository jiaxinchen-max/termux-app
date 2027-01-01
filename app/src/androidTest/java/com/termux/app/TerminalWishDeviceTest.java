package com.termux.app;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import androidx.test.espresso.action.GeneralClickAction;
import androidx.test.espresso.action.Press;
import androidx.test.espresso.action.Tap;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.termux.R;
import com.termux.app.terminal.TerminalWishSession;
import com.termux.app.terminal.TerminalWishSession.Action;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.WcWidth;
import com.termux.terminal.TerminalSession;
import com.termux.ui.activity.LocalGamesActivity;
import com.termux.ui.activity.UiNavigation;
import com.termux.ui.ide.agent.IdeAgentConnections;
import com.termux.ui.ide.agent.IdeAgentSettings;
import com.termux.view.TerminalView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.hamcrest.Matcher;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TerminalWishDeviceTest {
    private static final String QUESTION = "du 和 df 有什么区别？";
    private static final String COMMAND_REQUEST = "请给出打印第一个测试标记的命令";
    private static final String FOLLOW_UP = "请换成第二个测试标记";
    private static final String ANSWER = "du 统计文件占用，df 显示文件系统容量。";
    private static final String RUN_COMMAND = "printf '%s%s\\n' TERMINAL_WISH_ RUN_OK";
    private static final String FILL_COMMAND = "printf '%s%s\\n' TERMINAL_WISH_ FILL_OK";
    private static final String GUARD_COMMAND = "printf '%s%s\\n' TERMINAL_WISH_ GUARD_RAN";
    private boolean originalEnabled;

    @Before
    public void enableNaturalLanguageForFixture() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        originalEnabled = TerminalWishSession.isEnabled(instrumentation.getTargetContext());
        setNaturalLanguageEnabled(instrumentation, true);
    }

    @After
    public void restoreNaturalLanguageSetting() {
        setNaturalLanguageEnabled(InstrumentationRegistry.getInstrumentation(), originalEnabled);
    }

    private static void setNaturalLanguageEnabled(Instrumentation instrumentation, boolean enabled) {
        Context context = instrumentation.getTargetContext();
        instrumentation.runOnMainSync(() -> {
            if (TerminalWishSession.isEnabled(context) == enabled) return;
            try {
                TerminalWishSession.setEnabled(context, enabled);
            } catch (java.io.IOException error) {
                throw new AssertionError("Could not set natural language commands for the fixture", error);
            }
        });
    }

    @Test(timeout = 100000)
    public void naturalLanguageSwitchControlsTheExistingShell() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            model.reply = request -> reply("返回测试命令。", GUARD_COMMAND);
            withWishTerminal(model, (scenario, previous) -> {
                AtomicReference<TerminalSession> owner = new AtomicReference<>();
                scenario.onActivity(a -> owner.set(a.getCurrentSession()));
                type(scenario, "command_not_found_handle() { printf 'PASSED_TO_BASH:%s\\n' \"$*\"; }");
                type(scenario, COMMAND_REQUEST);
                await(scenario, a -> hasAction(a, Action.RUN), "A suggestion is active before switching off");

                setNaturalLanguageEnabled(instrumentation, false);
                scenario.onActivity(a -> {
                    assertSame(owner.get(), a.getCurrentSession());
                    assertFalse(hasAction(a, Action.RUN));
                });
                String disabledInput = "请显示开关测试提示";
                type(scenario, disabledInput);
                await(scenario, a -> transcript(a).contains("PASSED_TO_BASH:" + disabledInput), "Disabled input reached Bash unchanged");
                assertEquals(1, model.requests.get());

                setNaturalLanguageEnabled(instrumentation, true);
                type(scenario, QUESTION);
                await(scenario, a -> hasAction(a, Action.RUN), "Re-enabled input reached the model in the same shell");
                scenario.onActivity(a -> assertSame(owner.get(), a.getCurrentSession()));
                assertEquals(2, model.requests.get());
            });
        }
    }

    @Test(timeout = 90000)
    public void advancedTerminalSettingsPersistsTheSwitch() {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTerminalSettingsSwitch(app, true);
        assertFalse(TerminalWishSession.isEnabled(app));
        assertTerminalSettingsSwitch(app, false);
        assertTrue(TerminalWishSession.isEnabled(app));
    }

    private static void assertTerminalSettingsSwitch(Context app, boolean checked) {
        Intent intent = new Intent(app, LocalGamesActivity.class)
            .putExtra(UiNavigation.EXTRA_DESTINATION, com.termux.ui.R.id.local_games_navigation_settings);
        try (ActivityScenario<LocalGamesActivity> settings = ActivityScenario.launch(intent)) {
            settings.onActivity(activity -> {
                ViewGroup menu = activity.findViewById(com.termux.ui.R.id.local_games_settings_menu);
                ViewGroup categories = activity.findViewById(com.termux.ui.R.id.local_games_settings_categories);
                boolean landscape = activity.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
                assertTrue(settingsRow(landscape ? categories : menu, activity.getString(com.termux.ui.R.string.settings_advanced)).performClick());
                settingsRow(menu, activity.getString(com.termux.ui.R.string.ui_keep_screen_on));
                ViewGroup tabs = settingsRow(menu, activity.getString(com.termux.ui.R.string.settings_tabs));
                ViewGroup terminal = settingsRow(menu, activity.getString(com.termux.ui.R.string.local_games_terminal));
                assertSame("Tabs is directly above Terminal", menu.getChildAt(menu.getChildCount() - 2), tabs);
                assertSame("Terminal is the last Advanced menu row", menu.getChildAt(menu.getChildCount() - 1), terminal);
                assertTrue(terminal.performClick());
                ViewGroup row = settingsRow(menu, activity.getString(com.termux.ui.R.string.settings_terminal_natural_language_commands));
                CompoundButton toggle = (CompoundButton) row.getChildAt(1);
                assertEquals(checked, toggle.isChecked());
                assertTrue(row.performClick());
                assertEquals(!checked, toggle.isChecked());
            });
        }
    }

    private static ViewGroup settingsRow(ViewGroup menu, String title) {
        for (int i = 0; i < menu.getChildCount(); i++) {
            if (!(menu.getChildAt(i) instanceof ViewGroup)) continue;
            ViewGroup row = (ViewGroup) menu.getChildAt(i);
            if (!(row.getChildAt(0) instanceof ViewGroup)) continue;
            View label = ((ViewGroup) row.getChildAt(0)).getChildAt(0);
            if (label instanceof TextView && title.contentEquals(((TextView) label).getText())) return row;
        }
        throw new AssertionError("Settings row is missing: " + title);
    }

    @Test(timeout = 90000)
    public void defaultTerminalTabRecognizesTheReportedInput() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String question = "刷新一下软件源索引";
        String note = "刷新软件源索引。";
        String originalId = IdeAgentConnections.load(app).activeId;
        String temporaryId = null;
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            model.reply = request -> {
                assertEquals(question, IdeAgentMemoryDeviceTest.lastUser(request));
                return reply(note, "pkg update");
            };
            temporaryId = IdeAgentConnections.put(app, null, "Terminal wish emulator fixture",
                new IdeAgentSettings(model.url(), "fixture-model", "terminal-wish-fixture", 0).withTimeouts(35, 15));
            IdeAgentConnections.select(app, temporaryId);
            Intent intent = new Intent(app, TermuxUiTerminalActivity.class).putExtra(TermuxActivity.EXTRA_SESSION_ONLY, true);
            try (ActivityScenario<TermuxUiTerminalActivity> scenario = ActivityScenario.launch(intent)) {
                try {
                    await(scenario, a -> a.getCurrentSession() != null && a.getCurrentSession().getEmulator() != null
                        && a.getCurrentSession().isShellForeground(), "Default Terminal tab is ready");
                    scenario.onActivity(a -> assertNotNull("The normal tab must install the Bash prompt hook",
                        TerminalWishSession.get(a.getCurrentSession())));
                    type(scenario, " printf '%s%s\\n' TERMUX_DEFAULT_ SHELL_OK");
                    await(scenario, a -> transcript(a).contains("TERMUX_DEFAULT_SHELL_OK"), "Normal command uses the Shell");
                    assertEquals(0, model.requests.get());
                    type(scenario, question);
                    await(scenario, a -> transcript(a).contains(note) && hasAction(a, Action.RUN),
                        "The reported line must reach the model from the default prompt");
                    scenario.onActivity(a -> {
                        String screen = transcript(a);
                        assertTrue(screen.contains(question));
                        assertTrue(screen.contains("pkg update"));
                        assertFalse(screen.contains(question + ": command not found"));
                    });
                    assertEquals(1, model.requests.get());
                    model.check();
                    Bitmap screenshot = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                    assertNotNull(screenshot);
                    try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "terminal-wish-default.png"))) {
                        assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, out));
                    } finally {
                        screenshot.recycle();
                    }
                    tapAction(Action.REJECT);
                } finally {
                    scenario.onActivity(a -> a.setIntent(new Intent(intent)));
                }
            }
        } finally {
            if (temporaryId != null) {
                if (!originalId.isEmpty()) IdeAgentConnections.select(app, originalId);
                IdeAgentConnections.remove(app, temporaryId);
                assertEquals(originalId, IdeAgentConnections.load(app).activeId);
            }
        }
    }

    @Test(timeout = 100000)
    public void thinkingDotsAnimateInTheTerminalUntilTheModelReplies() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            CountDownLatch mayRespond = new CountDownLatch(1);
            model.reply = request -> {
                assertEquals(QUESTION, IdeAgentMemoryDeviceTest.lastUser(request));
                assertTrue("Timed out waiting for animation samples", mayRespond.await(12, TimeUnit.SECONDS));
                return reply(ANSWER, "");
            };
            try {
                withWishTerminal(model, (scenario, previous) -> {
                    type(scenario, QUESTION);
                    AtomicReference<Rect> dotBounds = new AtomicReference<>();
                    await(scenario, a -> {
                        if (a.getTermuxTerminalViewClient().getAnimatedDots(a.getCurrentSession()) == null) return false;
                        dotBounds.set(thinkingDotBounds(a));
                        return dotBounds.get() != null;
                    }, "Thinking dots are visible while the model is waiting");

                    Rect bounds = dotBounds.get();
                    Set<Integer> frames = new HashSet<>();
                    long deadline = SystemClock.uptimeMillis() + 5000;
                    while (frames.size() < 3 && SystemClock.uptimeMillis() < deadline) {
                        Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
                        assertNotNull(screenshot);
                        try {
                            int frame = 1;
                            for (int y = bounds.top; y < bounds.bottom; y++) {
                                for (int x = bounds.left; x < bounds.right; x++) {
                                    frame = 31 * frame + screenshot.getPixel(x, y);
                                }
                            }
                            frames.add(frame);
                        } finally {
                            screenshot.recycle();
                        }
                        SystemClock.sleep(100);
                    }
                    assertEquals("Three distinct frames were rendered to the terminal window", 3, frames.size());
                    scenario.onActivity(a -> {
                        String thinking = a.getString(R.string.terminal_wish_reply, a.getString(R.string.terminal_wish_thinking));
                        String screen = transcript(a);
                        assertTrue(screen.contains(thinking));
                        assertEquals("Only one thinking line is written to the terminal", screen.indexOf(thinking), screen.lastIndexOf(thinking));
                    });

                    mayRespond.countDown();
                    await(scenario, a -> transcript(a).contains(a.getString(R.string.terminal_wish_reply, ANSWER)),
                        "Answer displayed after the wait");
                    scenario.onActivity(a -> assertNull(a.getTermuxTerminalViewClient().getAnimatedDots(a.getCurrentSession())));
                    assertEquals(1, model.requests.get());
                });
            } finally {
                mayRespond.countDown();
            }
        }
    }

    private static Rect thinkingDotBounds(TermuxUiTerminalActivity activity) {
        TerminalView terminal = activity.getTerminalView();
        TerminalEmulator emulator = terminal.mEmulator;
        Rect cursor = terminal.getTextCursorRect();
        if (cursor == null) return null;
        for (int row = emulator.getCursorRow() - 1; row >= terminal.getTopRow(); row--) {
            String text = emulator.getScreen().getSelectedText(0, row, emulator.mColumns - 1, row);
            if (!text.endsWith("...")) continue;
            int column = text.substring(0, text.length() - 3).codePoints().map(WcWidth::width).sum();
            int top = cursor.top + (row - emulator.getCursorRow()) * cursor.height();
            Rect bounds = new Rect(terminal.getPointX(column), top, terminal.getPointX(column + 3), top + cursor.height());
            int[] location = new int[2];
            terminal.getLocationOnScreen(location);
            bounds.offset(location[0], location[1]);
            return bounds;
        }
        return null;
    }

    @Test(timeout = 100000)
    public void naturalLanguageSharesPromptAndButtonsDriveTheRealShell() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context app = instrumentation.getTargetContext();
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            model.reply = request -> {
                JSONArray tools = request.optJSONArray("tools");
                assertTrue(tools == null || tools.length() == 0);
                String prompt = IdeAgentMemoryDeviceTest.lastUser(request);
                switch (prompt) {
                    case QUESTION:
                        return reply(ANSWER, "");
                    case COMMAND_REQUEST:
                        return reply("打印第一个测试标记。", RUN_COMMAND);
                    case FOLLOW_UP:
                        assertTrue(request.getJSONArray("messages").toString().contains(COMMAND_REQUEST));
                        return reply("打印第二个测试标记。", FILL_COMMAND);
                    default:
                        throw new AssertionError("Unexpected fixture prompt");
                }
            };
            withWishTerminal(model, (scenario, previous) -> {
                assertEquals(0, model.requests.get());
                type(scenario, QUESTION);
                await(scenario, a -> transcript(a).contains(a.getString(R.string.terminal_wish_reply, ANSWER)), "Answer in the terminal");
                scenario.onActivity(a -> {
                    assertTrue("Submitted question should remain in the terminal", transcript(a).contains(QUESTION));
                    assertFalse(hasAction(a, Action.RUN));
                });

                type(scenario, COMMAND_REQUEST);
                await(scenario, a -> transcript(a).contains(RUN_COMMAND) && hasAction(a, Action.RUN),
                    "Suggested command and native buttons");
                scenario.onActivity(a -> {
                    assertTrue(transcript(a).contains(COMMAND_REQUEST));
                    assertFalse(transcript(a).contains("TERMINAL_WISH_RUN_OK"));
                    String[] rows = suggestionRows(a);
                    assertTrue(rows[1].contains(RUN_COMMAND));
                    assertTrue(rows[rows.length - 2].contains("[" + a.getString(R.string.terminal_wish_execute) + "]"));
                });
                // Keep the standard session-switch toast out of the terminal evidence.
                SystemClock.sleep(2300);
                Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
                assertNotNull(screenshot);
                try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "terminal-wish-emulator.png"))) {
                    assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, out));
                } finally {
                    screenshot.recycle();
                }
                tapAction(Action.RUN);
                await(scenario, a -> transcript(a).contains("TERMINAL_WISH_RUN_OK"), "Run button Shell output");

                type(scenario, FOLLOW_UP);
                await(scenario, a -> transcript(a).contains(FILL_COMMAND) && hasAction(a, Action.EDIT),
                    "Follow-up suggestion with shell input button");
                tapAction(Action.EDIT);
                await(scenario, a -> !hasAction(a, Action.EDIT)
                    && currentLine(a).contains(FILL_COMMAND), "Suggested text filled into readline");
                scenario.onActivity(a -> {
                    assertFalse(transcript(a).contains("TERMINAL_WISH_FILL_OK"));
                    TerminalView terminal = a.getTerminalView();
                    for (int i = 0; i < "FILL_OK".length(); i++) {
                        terminal.onKeyDown(KeyEvent.KEYCODE_DEL, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
                    }
                    terminal.createTerminalInputConnection(new EditorInfo()).commitText("EDIT_OK", 1);
                    enter(terminal);
                });
                await(scenario, a -> transcript(a).contains("TERMINAL_WISH_EDIT_OK"), "Edited command after Enter");
                scenario.onActivity(a -> assertFalse(transcript(a).contains("TERMINAL_WISH_FILL_OK")));
                assertEquals(3, model.requests.get());
            });
        }
    }

    @Test(timeout = 100000)
    public void longWideCommandWrapsInsideTheFrameAndRunsIntact() throws Exception {
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            withWishTerminal(model, (scenario, previous) -> {
                StringBuilder value = new StringBuilder();
                scenario.onActivity(a -> {
                    int columns = a.getCurrentSession().getEmulator().mColumns;
                    for (int i = 0; i < columns; i++) value.append('界');
                });
                String command = "value='" + value + "'; printf '%s%s_%s\\n' TERMINAL_WISH_ FRAME \"${#value}\"";
                model.reply = request -> reply("打印长参数的字符数。", command);
                type(scenario, "请给出打印长参数字符数的命令");
                await(scenario, a -> hasAction(a, Action.RUN) && transcript(a).contains("┘"), "Framed command and buttons");
                scenario.onActivity(a -> {
                    String[] rows = suggestionRows(a);
                    assertTrue("The long command occupies more than one framed row", rows.length > 5);
                    assertTrue(rows[1].contains("value='界"));
                });
                tapAction(Action.RUN);
                await(scenario, a -> transcript(a).contains("TERMINAL_WISH_FRAME_" + value.length()), "The full command ran after tapping its button");
            });
        }
    }

    private static String[] suggestionRows(TermuxUiTerminalActivity activity) {
        String screen = transcript(activity);
        int begin = screen.lastIndexOf("\n┌");
        int end = screen.indexOf('┘', begin);
        assertTrue("Both corners of the suggestion frame are in the transcript", begin >= 0 && end > begin);
        String[] rows = screen.substring(begin + 1, end + 1).split("\n");
        int width = rows[0].codePoints().map(WcWidth::width).sum();
        assertTrue(width < activity.getCurrentSession().getEmulator().mColumns);
        for (String row : rows) assertEquals("Suggestion frame edges align", width, row.codePoints().map(WcWidth::width).sum());
        return rows;
    }

    @Test(timeout = 100000)
    public void runPreservesAnExistingDraftAndExpiresAfterANewPrompt() throws Exception {
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            model.reply = request -> reply("打印保护测试标记。", GUARD_COMMAND);
            withWishTerminal(model, (scenario, previous) -> {
                type(scenario, "请准备打印保护测试标记的命令");
                await(scenario, a -> hasAction(a, Action.RUN), "Command suggestion before draft");
                scenario.onActivity(a -> a.getTerminalView().createTerminalInputConnection(new EditorInfo())
                    .commitText("printf '%s%s\\n' TERMINAL_WISH_ DRAFT_OK", 1));
                tapAction(Action.RUN);
                await(scenario, a -> transcript(a).contains(a.getString(R.string.terminal_wish_reply,
                    a.getString(R.string.terminal_wish_prompt_changed))), "Existing draft protected");
                scenario.onActivity(a -> {
                    assertFalse(transcript(a).contains("TERMINAL_WISH_GUARD_RAN"));
                    assertFalse(transcript(a).contains("TERMINAL_WISH_DRAFT_OK"));
                    enter(a.getTerminalView());
                });
                await(scenario, a -> transcript(a).contains("TERMINAL_WISH_DRAFT_OK"), "Original draft ran after Enter");
                type(scenario, "请重新建议打印保护测试标记");
                await(scenario, a -> hasAction(a, Action.RUN), "Fresh suggestion before changing directory");
                type(scenario, "if [[ $PWD == \"$TMPDIR\" ]]; then cd /; else cd -- \"$TMPDIR\"; fi"
                    + " && printf '%s%s\\n' TERMINAL_WISH_ DIRECTORY_CHANGED");
                await(scenario, a -> transcript(a).contains("TERMINAL_WISH_DIRECTORY_CHANGED")
                    && !hasAction(a, Action.RUN), "Stale suggestion removed at the new prompt");
                scenario.onActivity(a -> assertFalse(transcript(a).contains("TERMINAL_WISH_GUARD_RAN")));
                type(scenario, "请再建议一次打印保护测试标记");
                await(scenario, a -> hasAction(a, Action.REJECT), "Reject terminal cells");
                tapAction(Action.REJECT);
                await(scenario, a -> transcript(a).contains(a.getString(R.string.terminal_wish_declined))
                    && !hasAction(a, Action.RUN), "Rejection recorded in terminal history");
                scenario.onActivity(a -> assertFalse(transcript(a).contains("TERMINAL_WISH_GUARD_RAN")));
                assertEquals(3, model.requests.get());
            });
        }
    }

    @Test(timeout = 100000)
    public void pendingResponseStaysWithItsSessionAndForegroundInputStaysLocal() throws Exception {
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            CountDownLatch requested = new CountDownLatch(1);
            CountDownLatch mayRespond = new CountDownLatch(1);
            model.reply = request -> {
                requested.countDown();
                assertTrue("Timed out waiting to switch sessions", mayRespond.await(12, TimeUnit.SECONDS));
                return reply("打印原会话测试标记。", GUARD_COMMAND);
            };
            try {
                withWishTerminal(model, (scenario, previous) -> {
                    AtomicReference<TerminalSession> owner = new AtomicReference<>();
                    scenario.onActivity(a -> owner.set(a.getCurrentSession()));
                    type(scenario, "请给出原会话打印标记的命令");
                    assertTrue("Model request started", requested.await(12, TimeUnit.SECONDS));
                    scenario.onActivity(a -> a.getTermuxTerminalSessionClient().setCurrentSession(previous));
                    mayRespond.countDown();
                    scenario.onActivity(a -> {
                        assertSame(previous, a.getCurrentSession());
                        assertFalse(hasAction(a, Action.RUN));
                        assertFalse(transcript(a).contains("TERMINAL_WISH_GUARD_RAN"));
                        a.getTermuxTerminalSessionClient().setCurrentSession(owner.get());
                    });
                    await(scenario, a -> hasAction(a, Action.RUN), "Suggestion returned to its own session");
                    tapAction(Action.RUN);
                    await(scenario, a -> transcript(a).contains("TERMINAL_WISH_GUARD_RAN"), "Run output stayed in its own session");
                    type(scenario, "bash -c 'printf \"\\033[?1049h\"; IFS= read -r line; "
                        + "printf \"\\033[?1049lWISH_FOREGROUND_%s\\n\" \"$line\"'");
                    await(scenario, a -> !a.getCurrentSession().isShellForeground()
                        && a.getCurrentSession().getEmulator().isAlternateBufferActive(), "Foreground program owns the alternate screen");
                    String foreground = "这句只给前台程序";
                    type(scenario, foreground);
                    await(scenario, a -> !a.getCurrentSession().getEmulator().isAlternateBufferActive()
                        && transcript(a).contains("WISH_FOREGROUND_" + foreground), "Foreground program received Chinese input");
                    assertEquals(1, model.requests.get());
                });
            } finally {
                mayRespond.countDown();
            }
        }
    }

    @Test(timeout = 100000)
    public void incompleteAndMultilineRepliesCannotRunAndAValidRetryCanRun() throws Exception {
        String multilineNote = "已收到包含多行命令的建议。";
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            model.reply = request -> {
                int attempt = model.requests.get();
                model.finishReason = attempt == 1 ? "length" : "stop";
                String command = attempt == 3 ? GUARD_COMMAND + "\n" + GUARD_COMMAND : GUARD_COMMAND;
                return reply(attempt == 3 ? multilineNote : "检查模型返回的命令。", command);
            };
            withWishTerminal(model, (scenario, previous) -> {
                type(scenario, "请给出打印错误恢复标记的命令");
                await(scenario, a -> transcript(a).contains(a.getString(R.string.terminal_wish_reply,
                    a.getString(R.string.terminal_wish_failed))), "Truncated model response reported");
                scenario.onActivity(a -> {
                    assertFalse(hasAction(a, Action.RUN));
                    assertFalse(transcript(a).contains("TERMINAL_WISH_GUARD_RAN"));
                    assertNull(a.getTermuxTerminalViewClient().getAnimatedDots(a.getCurrentSession()));
                });
                type(scenario, "请重试打印错误恢复标记");
                await(scenario, a -> hasAction(a, Action.RUN), "Complete retry offered its command");
                tapAction(Action.RUN);
                await(scenario, a -> transcript(a).contains("TERMINAL_WISH_GUARD_RAN"), "Retried command executed after a click");
                type(scenario, "请再准备一次打印测试标记的命令");
                await(scenario, a -> transcript(a).contains(a.getString(R.string.terminal_wish_reply, multilineNote)),
                    "Explanation from a multiline command reply");
                scenario.onActivity(a -> {
                    assertFalse(hasAction(a, Action.RUN));
                    assertFalse(hasAction(a, Action.EDIT));
                });
                assertEquals(3, model.requests.get());
            });
        }
    }

    private interface TerminalCheck {
        void run(ActivityScenario<TermuxUiTerminalActivity> scenario, TerminalSession previous) throws Exception;
    }

    private static void withWishTerminal(IdeAgentMemoryDeviceTest.Model model, TerminalCheck check) throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String originalId = IdeAgentConnections.load(app).activeId;
        IdeAgentSettings settings = new IdeAgentSettings(model.url(), "fixture-model", "terminal-wish-fixture", 0)
            .withTimeouts(35, 15);
        String temporaryId = IdeAgentConnections.put(app, null, "Terminal wish emulator fixture", settings);
        Intent intent = new Intent(app, TermuxUiTerminalActivity.class).putExtra(TermuxActivity.EXTRA_SESSION_ONLY, true);
        AtomicReference<TerminalSession> previous = new AtomicReference<>();
        AtomicReference<TerminalSession> owner = new AtomicReference<>();
        try {
            IdeAgentConnections.select(app, temporaryId);
            try (ActivityScenario<TermuxUiTerminalActivity> scenario = ActivityScenario.launch(intent)) {
                try {
                    await(scenario, a -> a.getCurrentSession() != null && a.getCurrentSession().getEmulator() != null,
                        "Initial terminal prompt");
                    scenario.onActivity(a -> {
                        previous.set(a.getCurrentSession());
                        a.openContextMenu(a.getTerminalView());
                    });
                    onView(withText(R.string.terminal_wish_new)).perform(activateMenuItem());
                    try {
                        await(scenario, a -> {
                            TerminalSession session = a.getCurrentSession();
                            if (session == null || session == previous.get() || TerminalWishSession.get(session) == null) return false;
                            owner.set(session);
                            return session.getEmulator() != null && session.isShellForeground();
                        }, "Managed Bash session");
                    } catch (AssertionError noShell) {
                        AtomicReference<String> details = new AtomicReference<>();
                        scenario.onActivity(a -> details.set("sessions=" + a.getTermuxService().getTermuxSessionsSize()
                            + ", previousStillSelected=" + (a.getCurrentSession() == previous.get())
                            + ", fixtureSelected=" + modelSelected(a, temporaryId)));
                        throw new AssertionError("Managed Bash session did not start. " + details.get(), noShell);
                    }
                    type(scenario, "unset HISTFILE; printf '%s%s\\n' TERMINAL_WISH_ READY");
                    await(scenario, a -> transcript(a).contains("TERMINAL_WISH_READY"), "Terminal ready");
                    check.run(scenario, previous.get());
                    model.check();
                } finally {
                    closeWishSession(scenario, intent, previous.get(), owner.get());
                }
            }
        } finally {
            if (!originalId.isEmpty()) IdeAgentConnections.select(app, originalId);
            IdeAgentConnections.remove(app, temporaryId);
            assertEquals(originalId, IdeAgentConnections.load(app).activeId);
        }
    }

    private static boolean modelSelected(Context context, String expected) {
        try {
            return expected.equals(IdeAgentConnections.load(context).activeId);
        } catch (Exception error) {
            throw new AssertionError("Could not read the active connection", error);
        }
    }

    private static void closeWishSession(ActivityScenario<TermuxUiTerminalActivity> scenario, Intent intent,
                                         TerminalSession previous, TerminalSession owner) {
        scenario.onActivity(a -> {
            a.setIntent(new Intent(intent));
            if (previous != null && previous.isRunning()) a.getTermuxTerminalSessionClient().setCurrentSession(previous);
            if (owner != null && owner.isRunning()) owner.finishIfRunning();
        });
        if (owner == null) return;
        await(scenario, a -> !owner.isRunning(), "Test shell exited");
        scenario.onActivity(a -> {
            if (a.getTermuxService().getIndexOfSession(owner) >= 0) a.getTermuxService().removeTermuxSession(owner);
            assertEquals("Test shell removed from the service", -1, a.getTermuxService().getIndexOfSession(owner));
        });
    }

    private static void tapAction(Action action) {
        onView(withId(R.id.terminal_view)).perform(new GeneralClickAction(Tap.SINGLE, view -> {
            TerminalView terminal = (TerminalView) view;
            int[] position = actionPosition(terminal, action);
            assertNotNull("Active terminal cells for " + action, position);
            Rect cursor = terminal.getTextCursorRect();
            assertNotNull(cursor);
            int[] location = new int[2];
            terminal.getLocationOnScreen(location);
            float x = terminal.getPointX(position[0]) + cursor.width() / 2f;
            float y = cursor.centerY() + (position[1] - terminal.mEmulator.getCursorRow()) * cursor.height();
            return new float[]{location[0] + x, location[1] + y};
        }, Press.FINGER));
    }

    private static boolean hasAction(TermuxUiTerminalActivity activity, Action action) {
        return actionPosition(activity.getTerminalView(), action) != null;
    }

    private static int[] actionPosition(TerminalView terminal, Action action) {
        TerminalWishSession wish = TerminalWishSession.get(terminal.getCurrentSession());
        TerminalEmulator emulator = terminal.mEmulator;
        if (wish == null || emulator == null || emulator.isAlternateBufferActive()) return null;
        int resource = action == Action.RUN ? R.string.terminal_wish_execute
            : action == Action.EDIT ? R.string.terminal_wish_edit : R.string.terminal_wish_reject;
        String label = "[" + terminal.getContext().getString(resource) + "]";
        for (int row = emulator.getCursorRow(); row >= terminal.getTopRow(); row--) {
            String text = emulator.getScreen().getSelectedText(0, row, emulator.mColumns - 1, row);
            int index = text.indexOf(label);
            if (index < 0) continue;
            int column = text.substring(0, index).codePoints().map(WcWidth::width).sum();
            if (wish.actionAt(column, row) == action) return new int[]{column, row};
        }
        return null;
    }

    private static String currentLine(TermuxUiTerminalActivity activity) {
        TerminalEmulator emulator = activity.getTerminalView().mEmulator;
        int row = emulator.getCursorRow();
        return emulator.getScreen().getSelectedText(0, row, emulator.mColumns - 1, row);
    }

    private static ViewAction activateMenuItem() {
        return new ViewAction() {
            @Override public Matcher<View> getConstraints() { return isDisplayed(); }
            @Override public String getDescription() { return "activate the native context menu item"; }
            @Override public void perform(UiController controller, View label) {
                View row = label;
                while (row.getParent() instanceof View) {
                    if (row.getParent() instanceof AdapterView<?>) {
                        AdapterView<?> menu = (AdapterView<?>) row.getParent();
                        int position = menu.getPositionForView(row);
                        assertTrue("Context menu row dispatched its item action", position >= 0
                            && menu.performItemClick(row, position, menu.getItemIdAtPosition(position)));
                        controller.loopMainThreadUntilIdle();
                        return;
                    }
                    if (row.isClickable() && row.performClick()) {
                        controller.loopMainThreadUntilIdle();
                        return;
                    }
                    row = (View) row.getParent();
                }
                throw new AssertionError("The context menu item has no click action");
            }
        };
    }

    private static JSONObject reply(String text, String command) throws Exception {
        return IdeAgentMemoryDeviceTest.answer(new JSONObject().put("answer", text).put("command", command).toString());
    }

    private static void type(ActivityScenario<TermuxUiTerminalActivity> scenario, String line) {
        scenario.onActivity(a -> {
            TerminalView terminal = a.getTerminalView();
            terminal.createTerminalInputConnection(new EditorInfo()).commitText(line, 1);
            enter(terminal);
        });
    }

    private static void enter(TerminalView terminal) {
        terminal.onKeyDown(KeyEvent.KEYCODE_ENTER, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
        terminal.onKeyUp(KeyEvent.KEYCODE_ENTER, new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
    }

    private static String transcript(TermuxUiTerminalActivity activity) {
        TerminalSession session = activity.getCurrentSession();
        return session.getEmulator().getScreen().getTranscriptTextWithFullLinesJoined();
    }

    private static void await(ActivityScenario<TermuxUiTerminalActivity> scenario,
                              Predicate<TermuxUiTerminalActivity> predicate, String condition) {
        long deadline = SystemClock.uptimeMillis() + 22_000;
        AtomicReference<Boolean> satisfied = new AtomicReference<>(false);
        while (SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity(a -> satisfied.set(predicate.test(a)));
            if (satisfied.get()) return;
            SystemClock.sleep(85);
        }
        fail(condition);
    }
}
