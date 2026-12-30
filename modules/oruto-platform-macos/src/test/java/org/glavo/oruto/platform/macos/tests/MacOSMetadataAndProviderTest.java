package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.util.*;

import org.glavo.oruto.platform.macos.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Cross-platform discovery and native signature coverage.
@NotNullByDefault
class MacOSMetadataAndProviderTest {
    /// Unsupported systems never initialize the native bridge.
    @Test void discovery() {
        var provider = ServiceLoader.load(PlatformHostProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("macos")).findFirst().orElseThrow();
        assertEquals(100,provider.priority());
        assertEquals(PlatformHostKind.NATIVE,provider.kind());
        assertTrue(MacOSPlatformHostProvider.isAvailable("Mac OS X",8));
        assertFalse(MacOSPlatformHostProvider.isAvailable("Mac OS X",4));
        assertFalse(MacOSPlatformHostProvider.isAvailable("Windows",8));
        assertFalse(MacOSPlatformHostProvider.isAvailable("Linux",8));
        if (!provider.isAvailable()) assertThrows(UnsupportedOperationException.class,MacOSPlatformHost::new);
    }
    /// Metadata is deterministic even without AppKit.
    @Test void metadata() throws Exception {
        try (var stream=Objects.requireNonNull(MacOSPlatformHost.class.getResourceAsStream(
                "/META-INF/native-image/org.glavo.oruto/oruto-platform-macos/reachability-metadata.json"))) {
            String json=new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(MacOSObjc.metadata(),json);
            assertFalse(json.contains("reflection"));
        }
    }
}
