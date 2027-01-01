package com.termux.ui.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class SettingsPageTest {

    @Test
    public void runtimePagesReturnThroughCoreComponents() {
        assertEquals(SettingsPage.CORE_COMPONENTS, SettingsPage.NATIVE.parent());
        assertEquals(SettingsPage.CORE_COMPONENTS, SettingsPage.PROOT.parent());
        assertEquals(SettingsPage.ROOT, SettingsPage.CORE_COMPONENTS.parent());
        assertEquals(SettingsPage.ROOT, SettingsPage.ADVANCED.parent());
        assertEquals(SettingsPage.ROOT, SettingsPage.AGENT.parent());
        assertEquals(SettingsPage.INPUT_OUTPUT, SettingsPage.KEYBOARD.parent());
        assertEquals(SettingsPage.ROOT, SettingsPage.INPUT_OUTPUT.parent());
        assertEquals(SettingsPage.ROOT, SettingsPage.LOGS.parent());
        assertEquals(SettingsPage.ADVANCED, SettingsPage.TABS.parent());
        assertEquals(SettingsPage.ADVANCED, SettingsPage.TERMINAL.parent());
        assertEquals(SettingsPage.KEYBOARD, SettingsPage.BUILTIN_KEYBOARD.parent());
    }

    @Test
    public void firstLevelHasNowhereToGoBack() {
        assertNull(SettingsPage.ROOT.parent());
        assertTrue(SettingsPage.ROOT.isRoot());
        assertFalse(SettingsPage.CORE_COMPONENTS.isRoot());
        assertFalse(SettingsPage.NATIVE.isRoot());
        assertFalse(SettingsPage.PROOT.isRoot());
    }

    @Test
    public void savedOrdinalRoundTrips() {
        for (SettingsPage page : SettingsPage.values()) {
            assertEquals(page, SettingsPage.fromOrdinal(page.ordinal()));
        }
    }

    @Test
    public void unknownSavedOrdinalFallsBackToTheFirstLevel() {
        assertEquals(SettingsPage.ROOT, SettingsPage.fromOrdinal(-1));
        assertEquals(SettingsPage.ROOT, SettingsPage.fromOrdinal(99));
    }
}
