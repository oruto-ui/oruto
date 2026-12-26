package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.platform.win32.demo.Win32SmokeDemo;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Checks the packaged signatures independently of native platform availability.
@NotNullByDefault
class NativeImageMetadataTest {
    /// Only the canonical foreign-call registrations generated from actual layouts are allowed.
    @Test
    void descriptorsMatch() throws IOException {
        var loader = Win32PlatformHost.class.getClassLoader();
        var path = "META-INF/native-image/org.glavo.oruto/oruto-platform-win32/reachability-metadata.json";
        try (var stream = Objects.requireNonNull(loader.getResourceAsStream(path))) {
            var json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(Win32PlatformHost.foreignMetadata(), json);
            assertTrue(json.contains("\"downcalls\""));
            assertTrue(json.contains("\"upcalls\""));
            assertFalse(json.contains("\"reflection\""));
        }
    }

    /// Runs the same hidden application used by the standalone executable.
    @Test
    void smoke() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        Win32SmokeDemo.main(new String[] {"--smoke"});
    }
}
