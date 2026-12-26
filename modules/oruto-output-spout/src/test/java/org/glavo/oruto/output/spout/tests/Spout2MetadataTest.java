package org.glavo.oruto.output.spout.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.output.spout.*;
import org.glavo.oruto.output.spout.internal.Kernel32Call;
import org.glavo.oruto.spi.output.*;
import java.util.ServiceLoader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the published named module without loading Windows symbols.
@NotNullByDefault
class Spout2MetadataTest {
    /// Compare the actual ABI and service registration.
    @Test void metadata() throws Exception {
        try (var stream = Spout2Sender.class.getModule().getResourceAsStream(
                "META-INF/native-image/org.glavo.oruto/oruto-output-spout/reachability-metadata.json")) {
            assertNotNull(stream);
            assertEquals(Kernel32Call.metadata(), new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
        var provider = ServiceLoader.load(SharedTextureOutputProvider.class).findFirst().orElseThrow();
        assertEquals("spout2", provider.id());
        assertEquals(SharedTextureHandleKind.DXGI_SHARED_HANDLE, provider.handleKind());
        if (!System.getProperty("os.name").startsWith("Windows")) {
            assertFalse(provider.isAvailable());
            assertThrows(UnsupportedOperationException.class, () -> new Spout2Sender("Test"));
        }
    }
}
