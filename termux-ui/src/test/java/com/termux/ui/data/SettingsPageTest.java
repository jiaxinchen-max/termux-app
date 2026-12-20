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
        assertEquals(SettingsPage.ROOT, SettingsPage.KEYBOARD.parent());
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
    public void addingAdvancedPreservesPreviouslySavedPages() {
        assertEquals(SettingsPage.ROOT, SettingsPage.fromOrdinal(0));
        assertEquals(SettingsPage.CORE_COMPONENTS, SettingsPage.fromOrdinal(1));
        assertEquals(SettingsPage.NATIVE, SettingsPage.fromOrdinal(2));
        assertEquals(SettingsPage.PROOT, SettingsPage.fromOrdinal(3));
        assertEquals(SettingsPage.ADVANCED, SettingsPage.fromOrdinal(4));
        assertEquals(SettingsPage.AGENT, SettingsPage.fromOrdinal(5));
        assertEquals(SettingsPage.KEYBOARD, SettingsPage.fromOrdinal(6));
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
