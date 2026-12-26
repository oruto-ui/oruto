package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowInitialPlacement;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Live Win32 verification of `WindowInitialPlacement` policies.
@NotNullByDefault
class Win32WindowPlacementPolicyTest {
    /// Verifies `CENTER_PRIMARY`, `CENTER_CURSOR_DISPLAY`, `at(120, 90)`, and `SYSTEM_DEFAULT` on Windows.
    @Test void verifiesInitialPlacementPolicies() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) {
            var displays = Objects.requireNonNull(host.queryCapability(DisplayTopologyCapability.class)).displays();
            var primary = displays.stream().filter(DisplayInfo::primary).findFirst().orElseThrow();
            var primaryWork = primary.logicalWorkArea();
            var size = new Size(480, 320);

            try (var centeredPrimary = host.createWindow(new WindowDescriptor("Primary", size, true, true,
                    WindowInitialPlacement.CENTER_PRIMARY))) {
                var bounds = Objects.requireNonNull(centeredPrimary.queryCapability(WindowPlacementCapability.class))
                        .screenBounds();
                assertTrue(bounds.y() >= primaryWork.y() - 2f, "top=" + bounds.y() + " workTop=" + primaryWork.y());
                assertEquals(primaryWork.centerX(), bounds.centerX(), 2f, bounds.toString());
                assertEquals(primaryWork.centerY(), bounds.centerY(), 2f, bounds.toString());
            }

            try (var centeredCursor = host.createWindow(new WindowDescriptor("Cursor", size, true, true,
                    WindowInitialPlacement.CENTER_CURSOR_DISPLAY))) {
                var bounds = Objects.requireNonNull(centeredCursor.queryCapability(WindowPlacementCapability.class))
                        .screenBounds();
                var owner = displays.stream()
                        .filter(d -> d.logicalBounds().contains(bounds.centerX(), bounds.centerY()))
                        .findFirst().orElse(primary);
                var work = owner.logicalWorkArea();
                assertTrue(bounds.y() >= work.y() - 2f, "top=" + bounds.y() + " workTop=" + work.y());
                assertEquals(work.centerX(), bounds.centerX(), 2f, bounds.toString());
                assertEquals(work.centerY(), bounds.centerY(), 2f, bounds.toString());
            }

            try (var explicit = host.createWindow(new WindowDescriptor("Explicit", size, true, true,
                    WindowInitialPlacement.at(120f, 90f)))) {
                var bounds = Objects.requireNonNull(explicit.queryCapability(WindowPlacementCapability.class))
                        .screenBounds();
                assertEquals(120f, bounds.x(), 2f, bounds.toString());
                assertEquals(90f, bounds.y(), 2f, bounds.toString());
            }

            try (var system = host.createWindow(new WindowDescriptor("System", size, true, true,
                    WindowInitialPlacement.SYSTEM_DEFAULT))) {
                assertNotNull(system.queryCapability(WindowPlacementCapability.class));
            }
        }
    }
}
