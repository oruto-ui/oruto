package org.glavo.oruto.platform.macos.tests;

import java.util.List;
import org.glavo.oruto.platform.macos.internal.MacOSMenuRelocator;
import org.glavo.oruto.spi.host.AppMenu;
import org.glavo.oruto.spi.host.AppMenuItem;
import org.glavo.oruto.spi.host.AppMenuRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests pure-Java macOS Application Menu relocation planning.
@NotNullByDefault
final class MacOSMenuRelocatorTest {
    /// Helper for creating a leaf item with an optional role.
    private static AppMenuItem item(String id, String label, String shortcut, AppMenuRole role) {
        return new AppMenuItem(id, label, shortcut, false, false, false, List.of(), role);
    }

    /// Helper for creating a separator.
    private static AppMenuItem sep() {
        return new AppMenuItem("", "", "", true, false, true, List.of());
    }

    /// Relocates ABOUT, PREFERENCES, APPLICATION_SPECIFIC, and QUIT in canonical macOS order and prunes emptied menus.
    @Test void relocatesSystemRolesAndPrunesEmptyMenus() {
        var declared = List.of(
                new AppMenu("File", List.of(
                        item("new", "New", "Cmd+N", AppMenuRole.NONE),
                        sep(),
                        item("quit", "Quit", "Cmd+Q", AppMenuRole.QUIT))),
                new AppMenu("Edit", List.of(
                        item("copy", "Copy", "Cmd+C", AppMenuRole.NONE),
                        sep(),
                        item("prefs", "Settings...", "Cmd+,", AppMenuRole.PREFERENCES),
                        sep(),
                        item("check", "Check for Updates...", "", AppMenuRole.APPLICATION_SPECIFIC))),
                new AppMenu("Help", List.of(
                        item("about", "About Oruto", "", AppMenuRole.ABOUT))));

        var plan = MacOSMenuRelocator.plan(declared);

        // System Application Menu order: ABOUT, sep, PREFERENCES, APPLICATION_SPECIFIC, sep, QUIT
        assertEquals(6, plan.appMenuItems().size());
        assertEquals("about", plan.appMenuItems().get(0).id());
        assertTrue(plan.appMenuItems().get(1).separator());
        assertEquals("prefs", plan.appMenuItems().get(2).id());
        assertEquals("check", plan.appMenuItems().get(3).id());
        assertTrue(plan.appMenuItems().get(4).separator());
        assertEquals("quit", plan.appMenuItems().get(5).id());

        // Help menu became empty and must be dropped; File and Edit collapse trailing separators.
        assertEquals(2, plan.remainingMenus().size());
        assertEquals("File", plan.remainingMenus().get(0).title());
        assertEquals(1, plan.remainingMenus().get(0).items().size());
        assertEquals("new", plan.remainingMenus().get(0).items().get(0).id());

        assertEquals("Edit", plan.remainingMenus().get(1).title());
        assertEquals(1, plan.remainingMenus().get(1).items().size());
        assertEquals("copy", plan.remainingMenus().get(1).items().get(0).id());
    }
}
