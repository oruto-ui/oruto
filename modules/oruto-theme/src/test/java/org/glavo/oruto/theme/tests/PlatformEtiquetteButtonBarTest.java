package org.glavo.oruto.theme.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies multi-role button bar partitioning and backward-compatible ordering.
@NotNullByDefault
final class PlatformEtiquetteButtonBarTest {
    private record Item(String label, ActionRole role) {}

    @Test
    void partitionsAllRolesForWindowsLinuxAndMacOS() {
        var all = List.of(
                new Item("Help", ActionRole.HELP),
                new Item("Discard", ActionRole.SECONDARY),
                new Item("Details", ActionRole.DEFAULT),
                new Item("Apply", ActionRole.APPLY),
                new Item("Cancel", ActionRole.CANCEL),
                new Item("Save", ActionRole.PRIMARY)
        );

        var win = PlatformEtiquette.WINDOWS_LINUX.partitionActions(all, Item::role);
        assertEquals(List.of("Help"), win.leading().stream().map(Item::label).toList());
        assertEquals(List.of("Save", "Discard", "Details", "Cancel", "Apply"),
                win.trailing().stream().map(Item::label).toList());

        var mac = PlatformEtiquette.MACOS.partitionActions(all, Item::role);
        assertEquals(List.of("Help", "Discard"), mac.leading().stream().map(Item::label).toList());
        assertEquals(List.of("Details", "Apply", "Cancel", "Save"),
                mac.trailing().stream().map(Item::label).toList());
    }

    @Test
    void partitionsDestructiveAndCancelPairs() {
        var pair = List.of(
                new Item("Cancel", ActionRole.CANCEL),
                new Item("Delete", ActionRole.DESTRUCTIVE)
        );

        var win = PlatformEtiquette.WINDOWS_LINUX.partitionActions(pair, Item::role);
        assertTrue(win.leading().isEmpty());
        assertEquals(List.of("Delete", "Cancel"), win.trailing().stream().map(Item::label).toList());

        var mac = PlatformEtiquette.MACOS.partitionActions(pair, Item::role);
        assertTrue(mac.leading().isEmpty());
        assertEquals(List.of("Cancel", "Delete"), mac.trailing().stream().map(Item::label).toList());
    }

    @Test
    void orderActionsRemainsBackwardCompatible() {
        var items = List.of(
                new Item("More", ActionRole.DEFAULT),
                new Item("Cancel", ActionRole.CANCEL),
                new Item("Delete", ActionRole.DESTRUCTIVE)
        );

        assertEquals(List.of("More", "Delete", "Cancel"),
                PlatformEtiquette.WINDOWS_LINUX.orderActions(items, Item::role).stream().map(Item::label).toList());
        assertEquals(List.of("More", "Cancel", "Delete"),
                PlatformEtiquette.MACOS.orderActions(items, Item::role).stream().map(Item::label).toList());
    }
}
