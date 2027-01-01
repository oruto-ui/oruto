package org.glavo.oruto.image.system.tests;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.image.system.SystemImageCodecProvider;
import org.glavo.oruto.image.system.internal.ImageSystemMetadata;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies exact {@code reachability-metadata.json} parity with {@link ImageSystemMetadata}.
@NotNullByDefault
final class ImageSystemMetadataTest {
    @Test void reachabilityMetadataMatchesCanonicalGenerator() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-image-system/reachability-metadata.json";
        try (var stream = SystemImageCodecProvider.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String actual = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(ImageSystemMetadata.metadata(), actual);
        }
    }
}
