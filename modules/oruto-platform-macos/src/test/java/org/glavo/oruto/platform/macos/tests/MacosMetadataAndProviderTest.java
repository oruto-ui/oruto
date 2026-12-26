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
class MacosMetadataAndProviderTest {
    /// Unsupported systems never initialize the native bridge.
    @Test void discovery() {
        var provider = ServiceLoader.load(PlatformHostProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("macos")).findFirst().orElseThrow();
        assertEquals(100,provider.priority());
        assertEquals(PlatformHostKind.NATIVE,provider.kind());
        assertTrue(MacosPlatformHostProvider.isAvailable("Mac OS X",8));
        assertFalse(MacosPlatformHostProvider.isAvailable("Mac OS X",4));
        assertFalse(MacosPlatformHostProvider.isAvailable("Windows",8));
        assertFalse(MacosPlatformHostProvider.isAvailable("Linux",8));
        if (!provider.isAvailable()) assertThrows(UnsupportedOperationException.class,MacosPlatformHost::new);
    }
    /// Metadata is deterministic even without AppKit.
    @Test void metadata() throws Exception {
        try (var stream=Objects.requireNonNull(MacosPlatformHost.class.getResourceAsStream(
                "/META-INF/native-image/org.glavo.oruto/oruto-platform-macos/reachability-metadata.json"))) {
            String json=new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(MacosObjc.metadata(),json);
            assertFalse(json.contains("reflection"));
        }
    }
}
