package org.glavo.oruto.platform.sdl3.tests;

import java.util.ServiceLoader;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.platform.sdl3.Sdl3PlatformHostProvider;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Verifies optional provider discovery.
@NotNullByDefault
class Sdl3MetadataAndProviderTest {
    /// Loading and probing require no installed SDL runtime.
    @Test void provider() {
        var provider = ServiceLoader.load(PlatformHostProvider.class).stream()
                .filter(p -> p.type() == Sdl3PlatformHostProvider.class).findFirst().orElseThrow().get();
        assertEquals("sdl3", provider.id());
        assertEquals(PlatformHostKind.NATIVE, provider.kind());
        assertEquals(70, provider.priority());
        assertDoesNotThrow(() -> { provider.isAvailable(); });
    }
}
