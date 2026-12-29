package org.glavo.oruto.core.tests;

import java.nio.file.Path;
import java.util.List;
import org.glavo.oruto.core.host.DirectorySystemFontProvider;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.*;

/// Haiku runs a desktop session without X11 or Wayland.
@NotNullByDefault
final class HaikuEnvironmentTest {
    /// An explicit headless override still wins.
    @Test @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void session() {
        var saved = System.getProperties();
        try {
            System.setProperties((java.util.Properties) saved.clone());
            System.setProperty("os.name", "Haiku");
            System.clearProperty("java.awt.headless");
            assertEquals("haiku", HostEnvironmentInfo.current().sessionType());
            assertFalse(HostEnvironmentInfo.current().headlessSession());
            System.setProperty("java.awt.headless", "true");
            assertTrue(HostEnvironmentInfo.current().headlessSession());
        } finally {
            System.setProperties(saved);
        }
    }

    /// Package-managed fonts and both non-packaged trees are searchable exactly once.
    @Test void roots() {
        assertEquals(List.of(Path.of("/boot/system/data/fonts/ttfonts"), Path.of("/boot/system/data/fonts/otfonts"),
                Path.of("/boot/system/non-packaged/data/fonts"), Path.of("/boot/home/config/non-packaged/data/fonts")),
                DirectorySystemFontProvider.defaultFontRoots("Haiku", "/boot/home"));
        assertEquals(Path.of("/users/test/config/non-packaged/data/fonts"),
                DirectorySystemFontProvider.defaultFontRoots("Haiku", "/users/test").getLast());
        assertEquals(List.of(Path.of("/usr/share/fonts"), Path.of("/usr/local/share/fonts")),
                DirectorySystemFontProvider.defaultFontRoots("Linux", null));
    }
}
