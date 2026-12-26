package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.internal.MacosMenuShortcut;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Portable application menu accelerator mapping.
@NotNullByDefault
final class MacosAppMenuTest {
    /// Maps portable accelerator labels to AppKit equivalents.
    @Test void shortcuts() {
        assertEquals(MacosMenuShortcut.parse("Cmd+S"), MacosMenuShortcut.parse("Ctrl+S"));
        assertEquals(1L << 20, MacosMenuShortcut.parse("Ctrl+S").modifiers());
        assertEquals("s", MacosMenuShortcut.parse("Cmd+S").key());
    }
}
