package org.glavo.oruto.audio.system.tests;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.audio.system.SystemAudioBackendProvider;
import org.glavo.oruto.audio.system.internal.AudioSystemMetadata;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies exact {@code reachability-metadata.json} parity with {@link AudioSystemMetadata}.
@NotNullByDefault
final class AudioSystemMetadataTest {
    @Test void reachabilityMetadataMatchesCanonicalGenerator() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-audio-system/reachability-metadata.json";
        try (var stream = SystemAudioBackendProvider.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String actual = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(AudioSystemMetadata.metadata(), actual);
        }
    }
}
