package org.glavo.oruto.platform.xdg.tests;

import java.lang.foreign.Arena;
import org.glavo.oruto.platform.xdg.internal.wayland.WaylandPrimarySelection;
import org.glavo.oruto.platform.xdg.internal.wayland.WaylandProtocolDefs;
import org.glavo.oruto.platform.xdg.internal.xcb.XCBPrimarySelection;
import org.glavo.oruto.spi.clipboard.PrimarySelectionCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies X11 `XA_PRIMARY` and Wayland `zwp_primary_selection_device_manager_v1` wire tables and contract wiring.
@NotNullByDefault
final class XDGPrimarySelectionTest {
    /// Checks protocol atom ID, Wayland global/interface tables, and SPI capability interface conformance.
    @Test void protocolIdentifiersAndWaylandTables() {
        assertEquals(1, XCBPrimarySelection.ATOM_PRIMARY);
        assertEquals("zwp_primary_selection_device_manager_v1", WaylandPrimarySelection.GLOBAL_NAME);
        assertTrue(PrimarySelectionCapability.class.isAssignableFrom(XCBPrimarySelection.class));
        assertTrue(PrimarySelectionCapability.class.isAssignableFrom(WaylandPrimarySelection.class));
        try (var arena = Arena.ofConfined()) {
            var defs = new WaylandProtocolDefs(arena);
            assertNotEquals(0L, defs.address("zwp_primary_selection_device_manager_v1").address());
            assertNotEquals(0L, defs.address("zwp_primary_selection_device_v1").address());
            assertNotEquals(0L, defs.address("zwp_primary_selection_source_v1").address());
            assertNotEquals(0L, defs.address("zwp_primary_selection_offer_v1").address());
        }
    }
}
