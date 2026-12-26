package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.MacosPlatformHost;
import org.glavo.oruto.platform.macos.internal.MacosMenuShortcut;
import org.glavo.oruto.spi.host.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.*;
import static org.junit.jupiter.api.Assertions.*;

/// Native application menu lifecycle and portable accelerator mapping.
@NotNullByDefault
final class MacosAppMenuTest {
    /// Maps portable accelerator labels to AppKit equivalents.
    @Test void shortcuts() {
        assertEquals(MacosMenuShortcut.parse("Cmd+S"), MacosMenuShortcut.parse("Ctrl+S"));
        assertEquals(1L << 20, MacosMenuShortcut.parse("Ctrl+S").modifiers());
        assertEquals("s", MacosMenuShortcut.parse("Cmd+S").key());
    }

    @Test @EnabledOnOs(OS.MAC)
    void lifecycle() {
        try (var host = new MacosPlatformHost()) {
            var bridge = java.util.Objects.requireNonNull(host.queryCapability(AppMenuCapability.class));
            var item = new AppMenuItem("save", "Save", "Ctrl+S", false, true, false, List.of());
            bridge.setApplicationMenu(List.of(new AppMenu("File", List.of(item))), id -> {});
            bridge.clearApplicationMenu();
            bridge.clearApplicationMenu();
        }
    }
}
