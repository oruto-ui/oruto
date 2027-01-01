package org.glavo.oruto.terminal.pty.tests;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.terminal.pty.NativeTerminalPTYProvider;
import org.glavo.oruto.terminal.pty.internal.TerminalPTYMetadata;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies exact {@code reachability-metadata.json} parity with {@link TerminalPTYMetadata}.
@NotNullByDefault
final class TerminalPTYMetadataTest {
    @Test void reachabilityMetadataMatchesCanonicalGenerator() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-terminal-pty/reachability-metadata.json";
        try (var stream = NativeTerminalPTYProvider.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String actual = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TerminalPTYMetadata.metadata(), actual);
        }
    }
}
