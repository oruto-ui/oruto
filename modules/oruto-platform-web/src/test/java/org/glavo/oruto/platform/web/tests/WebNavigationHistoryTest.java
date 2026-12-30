package org.glavo.oruto.platform.web.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.spi.host.NavigationHistoryCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link NavigationHistoryCapability} sanitization and availability on {@link WebPlatformHost}.
@NotNullByDefault
final class WebNavigationHistoryTest {
    /// Checks relative location sanitization and capability wiring.
    @Test void sanitizationAndCapability() {
        assertEquals("/", NavigationHistoryCapability.sanitizeRelativeLocation(""));
        assertEquals("/settings/display", NavigationHistoryCapability.sanitizeRelativeLocation("/settings/display"));
        assertEquals("#section-2", NavigationHistoryCapability.sanitizeRelativeLocation("#section-2"));
        assertThrows(IllegalArgumentException.class,
                () -> NavigationHistoryCapability.sanitizeRelativeLocation("https://attacker.example"));
        assertThrows(IllegalArgumentException.class,
                () -> NavigationHistoryCapability.sanitizeRelativeLocation("//attacker.example/path"));
        assertThrows(IllegalArgumentException.class,
                () -> NavigationHistoryCapability.sanitizeRelativeLocation("/foo\\bar"));

        try (var host = new WebPlatformHost()) {
            // Standalone WebPlatformHost with no app handler acts as a mirror host and skips URL mutations.
            assertNull(host.queryCapability(NavigationHistoryCapability.class));
        }
    }
}
