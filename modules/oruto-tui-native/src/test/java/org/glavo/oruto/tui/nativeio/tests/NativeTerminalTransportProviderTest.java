package org.glavo.oruto.tui.nativeio.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.ServiceLoader;
import org.glavo.oruto.tui.spi.TerminalTransportProvider;
import org.glavo.oruto.tui.nativeio.NativeTerminalTransportProvider;

/// Verifies native transport selection with redirected standard streams.
@NotNullByDefault
final class NativeTerminalTransportProviderTest {
    /// Discovery and probing work even when the test worker has no console.
    @Test void discovery() {
        var provider = ServiceLoader.load(TerminalTransportProvider.class).stream()
                .filter(entry -> entry.type() == NativeTerminalTransportProvider.class)
                .findFirst().orElseThrow().get();
        assertEquals("native", provider.id());
        assertEquals(100, provider.priority());
        if (!provider.isSupported() && System.console() == null) {
            assertThrows(IOException.class, provider::open);
        }
    }
}
