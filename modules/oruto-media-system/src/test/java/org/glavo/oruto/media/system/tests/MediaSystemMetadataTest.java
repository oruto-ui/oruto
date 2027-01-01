package org.glavo.oruto.media.system.tests;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.media.system.SystemMediaBackendProvider;
import org.glavo.oruto.media.system.internal.MediaSystemMetadata;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies exact {@code reachability-metadata.json} parity with {@link MediaSystemMetadata}.
@NotNullByDefault
final class MediaSystemMetadataTest {
    @Test void reachabilityMetadataMatchesCanonicalGenerator() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-media-system/reachability-metadata.json";
        try (var stream = SystemMediaBackendProvider.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String actual = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(MediaSystemMetadata.metadata(), actual);
        }
    }
}
