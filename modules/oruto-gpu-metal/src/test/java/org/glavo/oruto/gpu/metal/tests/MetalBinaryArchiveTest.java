package org.glavo.oruto.gpu.metal.tests;

import org.glavo.oruto.gpu.metal.MetalGPUBackend;
import org.glavo.oruto.gpu.metal.MetalGPUBackendProvider;
import org.glavo.oruto.gpu.metal.internal.MetalDevice;
import org.glavo.oruto.parity.GlyphParity;
import java.io.IOException;
import java.nio.file.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the platform binary archive with real render descriptors.
@NotNullByDefault
class MetalBinaryArchiveTest {
    /// Reopens a persisted pipeline and recovers from a truncated archive on macOS 11+.
    @Test void roundTrip(@TempDir Path directory) throws IOException {
        Assumptions.assumeTrue(new MetalGPUBackendProvider().isAvailable());
        Assumptions.assumeTrue(Integer.parseInt(System.getProperty("os.version").split("\\.")[0]) >= 11);
        var file = directory.resolve("test.metallib");
        render(file, false);
        assertTrue(Files.size(file) > 32);
        render(file, true);
        Files.write(file, new byte[]{1, 2, 3});
        render(file, false);
        assertTrue(Files.size(file) > 32);
    }

    /// Closing the owning device serializes the archive.
    private static void render(Path file, boolean loaded) {
        try (var device = (MetalDevice) MetalGPUBackend.createDefault(file)) {
            assertEquals(loaded, device.loadedBinaryArchive());
            GlyphParity.compare(device);
        }
    }
}
