package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.internal.MacOSMenuShortcut;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Portable application menu accelerator mapping.
@NotNullByDefault
final class MacOSAppMenuTest {
    /// Maps portable accelerator labels to AppKit equivalents.
    @Test void shortcuts() {
        assertEquals(MacOSMenuShortcut.parse("Cmd+S"), MacOSMenuShortcut.parse("Ctrl+S"));
        assertEquals(1L << 20, MacOSMenuShortcut.parse("Ctrl+S").modifiers());
        assertEquals("s", MacOSMenuShortcut.parse("Cmd+S").key());
    }
}
