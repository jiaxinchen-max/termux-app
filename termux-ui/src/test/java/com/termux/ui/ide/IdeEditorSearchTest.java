package com.termux.ui.ide;

import android.os.Looper;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import io.github.rosemoe.sora.util.IntPair;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeEditorSearchTest {
    private static IdeEditorSearch openSearch(IdeCodeEditor editor, LinearLayout panel, IdeSearchState state) {
        editor.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY));
        editor.layout(0, 0, 400, 600);
        return new IdeEditorSearch(editor, panel, new View(panel.getContext()), state);
    }
    private static void await(java.util.function.BooleanSupplier done) throws Exception {
        for (int i = 0; i < 300; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50));
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Search did not publish expected results");
    }
    @Test public void originalMatcherSearchesDraftAndReplaceAllIsLiteralAndOneUndoStep() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        LinearLayout panel = new LinearLayout(editor.getContext());
        IdeSearchState state = new IdeSearchState(); state.visible = true; state.query = "foo"; state.replacement = "$1\\😀";
        editor.setText("foo Food FOO\n😀foo");
        try (IdeEditorSearch search = openSearch(editor, panel, state)) {
            Button replace = panel.findViewById(R.id.ide_search_replace_all);
            await(replace::isEnabled);
            assertEquals("0 / 4", ((TextView) panel.findViewById(R.id.ide_search_count)).getText().toString());
            replace.performClick();
            assertEquals("$1\\😀 $1\\😀d $1\\😀\n😀$1\\😀", editor.getText().toString());
            editor.undo(); await(() -> editor.getText().toString().equals("foo Food FOO\n😀foo"));
            assertEquals("foo Food FOO\n😀foo", editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void changedQueryCannotApplyOldMatchesAndCaseWordOptionsUseSora() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        LinearLayout panel = new LinearLayout(editor.getContext());
        IdeSearchState state = new IdeSearchState(); state.visible = true; state.query = "foo"; state.replacement = "X";
        editor.setText("foo Food FOO\nfood");
        try (IdeEditorSearch search = openSearch(editor, panel, state)) {
            Button all = panel.findViewById(R.id.ide_search_replace_all);
            await(all::isEnabled);
            ((EditText) panel.findViewById(R.id.ide_search_query)).setText("missing");
            assertFalse(all.isEnabled()); all.performClick();
            assertEquals("foo Food FOO\nfood", editor.getText().toString());
            ((EditText) panel.findViewById(R.id.ide_search_query)).setText("foo");
            ((CheckBox) panel.findViewById(R.id.ide_search_case)).setChecked(true);
            ((CheckBox) panel.findViewById(R.id.ide_search_word)).setChecked(true);
            await(() -> ((TextView) panel.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 1"));
            panel.findViewById(R.id.ide_search_next).performClick();
            assertEquals(0, editor.getSelectionStart()); assertEquals(3, editor.getCursor().getRight());
            panel.findViewById(R.id.ide_search_replace).performClick();
            assertEquals("X Food FOO\nfood", editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void replacementRejectsOverflowBeforeChangingBuffer() {
        try {
            IdeEditorSearch.replacement("aa", new long[] {IntPair.pack(0, 1), IntPair.pack(1, 2)},
                new String(new char[IdeEditorBuffer.MAX_LENGTH]).replace('\0', 'x'));
            fail();
        } catch (IllegalArgumentException expected) { }
        assertEquals("😀", IdeEditorSearch.replacement("a", new long[] {IntPair.pack(0, 1)}, "😀"));
    }
    @Test public void closingStopsSearchAndRetainedStateHasNoOldEditor() throws Exception {
        IdeSearchState state = new IdeSearchState(); state.visible = true; state.query = "one";
        IdeCodeEditor first = new IdeCodeEditor(RuntimeEnvironment.getApplication()); first.setText("one two");
        LinearLayout panel = new LinearLayout(first.getContext());
        IdeEditorSearch search = openSearch(first, panel, state);
        await(() -> panel.findViewById(R.id.ide_search_next).isEnabled());
        search.close(); assertFalse(first.getSearcher().hasQuery()); first.release();
        IdeCodeEditor second = new IdeCodeEditor(RuntimeEnvironment.getApplication()); second.setText("one one");
        try (IdeEditorSearch reopened = openSearch(second, panel, state)) {
            await(() -> ((TextView) panel.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 2"));
        } finally { second.release(); }
    }
    @Test public void regexUsesOriginalMultilineMatcherAndRetainsOptionsWithLiteralReplacementUndo() throws Exception {
        IdeSearchState state = new IdeSearchState(); state.visible = true; state.regex = true; state.wholeWord = true;
        state.query = "^f.o[0-9]+$"; state.replacement = "$1\\😀";
        String draft = "foo12\nFOO3\nfood\n😀foo4";
        IdeCodeEditor first = new IdeCodeEditor(RuntimeEnvironment.getApplication()); first.setText(draft);
        LinearLayout panel = new LinearLayout(first.getContext());
        try (IdeEditorSearch search = openSearch(first, panel, state)) {
            await(() -> ((TextView) panel.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 2"));
            assertFalse(panel.findViewById(R.id.ide_search_word).isEnabled());
            ((CheckBox) panel.findViewById(R.id.ide_search_case)).setChecked(true);
            await(() -> ((TextView) panel.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 1"));
            panel.findViewById(R.id.ide_search_replace_all).performClick();
            assertEquals("$1\\😀\nFOO3\nfood\n😀foo4", first.getText().toString());
            first.undo(); assertEquals(draft, first.getText().toString());
        } finally { first.release(); }
        IdeCodeEditor second = new IdeCodeEditor(RuntimeEnvironment.getApplication()); second.setText(draft);
        try (IdeEditorSearch reopened = openSearch(second, panel, state)) {
            await(() -> panel.findViewById(R.id.ide_search_next).isEnabled());
            assertTrue(((CheckBox) panel.findViewById(R.id.ide_search_regex)).isChecked());
            assertTrue(((CheckBox) panel.findViewById(R.id.ide_search_word)).isChecked());
            assertFalse(panel.findViewById(R.id.ide_search_word).isEnabled());
            ((CheckBox) panel.findViewById(R.id.ide_search_regex)).setChecked(false);
            assertTrue(panel.findViewById(R.id.ide_search_word).isEnabled());
        } finally { second.release(); }
    }
    @Test public void malformedRegexStopsOldSearchAndDisablesEditsUntilQueryIsFixed() throws Exception {
        IdeSearchState state = new IdeSearchState(); state.visible = true; state.regex = true;
        state.query = "foo"; state.replacement = "X";
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication()); editor.setText("foo food");
        LinearLayout panel = new LinearLayout(editor.getContext());
        try (IdeEditorSearch search = openSearch(editor, panel, state)) {
            await(() -> panel.findViewById(R.id.ide_search_replace_all).isEnabled());
            ((EditText) panel.findViewById(R.id.ide_search_query)).setText("[");
            assertFalse(panel.findViewById(R.id.ide_search_replace_all).isEnabled());
            await(() -> ((TextView) panel.findViewById(R.id.ide_search_count)).getText().toString().startsWith("Invalid regex:"));
            assertFalse(editor.getSearcher().hasQuery());
            panel.findViewById(R.id.ide_search_replace_all).performClick();
            assertEquals("foo food", editor.getText().toString());
            ((EditText) panel.findViewById(R.id.ide_search_query)).setText("food$");
            await(() -> panel.findViewById(R.id.ide_search_next).isEnabled());
            panel.findViewById(R.id.ide_search_next).performClick();
            assertEquals(4, editor.getSelectionStart());
            assertEquals(8, editor.getCursor().getRight());
        } finally { editor.release(); }
    }
    @Test public void zeroLengthRegexDoesNotEditAndLookbehindKeepsUtf16Offsets() throws Exception {
        IdeSearchState state = new IdeSearchState(); state.visible = true; state.regex = true;
        state.query = "^|$"; state.replacement = "X";
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication()); editor.setText("😀foo\nbar");
        LinearLayout panel = new LinearLayout(editor.getContext());
        try (IdeEditorSearch search = openSearch(editor, panel, state)) {
            await(() -> ((TextView) panel.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 0"));
            assertFalse(panel.findViewById(R.id.ide_search_replace_all).isEnabled());
            ((EditText) panel.findViewById(R.id.ide_search_query)).setText("(?<=😀)foo");
            await(() -> panel.findViewById(R.id.ide_search_next).isEnabled());
            panel.findViewById(R.id.ide_search_next).performClick();
            assertEquals(2, editor.getSelectionStart()); assertEquals(5, editor.getCursor().getRight());
            panel.findViewById(R.id.ide_search_replace).performClick();
            assertEquals("😀X\nbar", editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void captureReplacementRetainsOriginalUndoAndUsesExpandedSingleMatchCursor() throws Exception {
        IdeSearchState state = new IdeSearchState(); state.visible = true; state.regex = true; state.expandGroups = true;
        state.query = "(?<word>foo)([0-9]+)"; state.replacement = "${word}-$2";
        String draft = "😀FOO12 foo3";
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication()); editor.setText(draft);
        LinearLayout panel = new LinearLayout(editor.getContext());
        try (IdeEditorSearch search = openSearch(editor, panel, state)) {
            await(() -> panel.findViewById(R.id.ide_search_replace).isEnabled());
            assertTrue(((CheckBox) panel.findViewById(R.id.ide_search_groups)).isChecked());
            panel.findViewById(R.id.ide_search_next).performClick(); panel.findViewById(R.id.ide_search_replace).performClick();
            await(() -> editor.getText().toString().equals("😀FOO-12 foo3")); assertEquals(8, editor.getSelectionStart());
            editor.undo(); await(() -> editor.getText().toString().equals(draft) && panel.findViewById(R.id.ide_search_replace_all).isEnabled());
            panel.findViewById(R.id.ide_search_replace_all).performClick();
            await(() -> editor.getText().toString().equals("😀FOO-12 foo-3"));
            editor.undo(); assertEquals(draft, editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void invalidCaptureTemplateAndCancelledOrClosedRequestsCannotChangeDraft() throws Exception {
        IdeSearchState state = new IdeSearchState(); state.visible = true; state.regex = true; state.expandGroups = true;
        state.query = "(foo)"; state.replacement = "$9";
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication()); editor.setText("foo foo");
        LinearLayout panel = new LinearLayout(editor.getContext());
        try (IdeEditorSearch search = openSearch(editor, panel, state)) {
            await(() -> panel.findViewById(R.id.ide_search_replace_all).isEnabled());
            panel.findViewById(R.id.ide_search_replace_all).performClick();
            await(() -> ((TextView) panel.findViewById(R.id.ide_search_count)).getText().toString().startsWith("Invalid replacement:"));
            assertEquals("foo foo", editor.getText().toString());
            ((EditText) panel.findViewById(R.id.ide_search_replacement)).setText("$1!");
            panel.findViewById(R.id.ide_search_replace_all).performClick();
            editor.getText().insert(0, 0, "changed ");
            await(() -> panel.findViewById(R.id.ide_search_replace_all).isEnabled());
            assertEquals("changed foo foo", editor.getText().toString());
            panel.findViewById(R.id.ide_search_replace_all).performClick(); search.close();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
            assertEquals("changed foo foo", editor.getText().toString());
        } finally { editor.release(); }
    }
}
