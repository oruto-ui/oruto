package org.glavo.oruto.platform.sdl3.tests;

import java.util.ServiceLoader;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.platform.sdl3.SDL3PlatformHostProvider;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Verifies optional provider discovery.
@NotNullByDefault
class SDL3MetadataAndProviderTest {
    /// Loading and probing require no installed SDL runtime.
    @Test void provider() {
        var provider = ServiceLoader.load(PlatformHostProvider.class).stream()
                .filter(p -> p.type() == SDL3PlatformHostProvider.class).findFirst().orElseThrow().get();
        assertEquals("sdl3", provider.id());
        assertEquals(PlatformHostKind.NATIVE, provider.kind());
        assertEquals(70, provider.priority());
        assertDoesNotThrow(() -> { provider.isAvailable(); });
    }

    /// Packaged reachability metadata must match {@link SDL3Metadata#metadata()} byte-for-byte.
    @Test void reachabilityMetadataMatchesCanonicalGenerator() throws java.io.IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-platform-sdl3/reachability-metadata.json";
        try (var stream = SDL3PlatformHostProvider.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String actual = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(SDL3Metadata.metadata(), actual);
        }
    }
}
