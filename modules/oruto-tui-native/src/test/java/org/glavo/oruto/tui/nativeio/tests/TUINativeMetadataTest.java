package org.glavo.oruto.tui.nativeio.tests;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.tui.nativeio.NativeTerminalTransportProvider;
import org.glavo.oruto.tui.nativeio.internal.TUINativeMetadata;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies exact {@code reachability-metadata.json} parity with {@link TUINativeMetadata}.
@NotNullByDefault
final class TUINativeMetadataTest {
    @Test void reachabilityMetadataMatchesCanonicalGenerator() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-tui-native/reachability-metadata.json";
        try (var stream = NativeTerminalTransportProvider.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String actual = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TUINativeMetadata.metadata(), actual);
        }
    }
}
