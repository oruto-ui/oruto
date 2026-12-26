package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.gpu.vulkan.VulkanGpuHal;
import org.glavo.oruto.gpu.vulkan.internal.VkCall;
import org.glavo.oruto.gpu.vulkan.internal.VulkanDevice;
import org.glavo.oruto.parity.GlyphParity;
import org.glavo.oruto.spi.gpu.*;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies the published driver module, discovery and per-driver cache.
@NotNullByDefault
class VulkanMetadataAndProviderTest {
    /// All native downcalls must be listed exactly once per distinct signature.
    @Test void metadata() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-gpu-vulkan/reachability-metadata.json";
        try (@Nullable InputStream stream = VulkanGpuHal.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(VkCall.metadata(), json);
            assertFalse(json.contains("reflection"));
        }
    }

    /// Tests direct enumeration independently from the provider's cached availability probe.
    @Test void provider() {
        var provider = ServiceLoader.load(GpuHalProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("vulkan")).findFirst().orElseThrow();
        assertEquals(GpuBackendKind.VULKAN, provider.kind());
        assertEquals(System.getProperty("os.name").startsWith("Windows") ? 80 : 100, provider.priority());
        assertInstanceOf(VulkanGpuHal.class, provider.create());
        int count = VulkanGpuHal.availablePhysicalDeviceCount();
        System.out.println("Vulkan graphics adapters: " + count);
        if (Boolean.getBoolean("oruto.vulkan.requireDevice")) assertTrue(count > 0);
        assertEquals(count > 0, provider.isAvailable());
        assertThrows(IllegalArgumentException.class, () -> VulkanGpuHal.createForPhysicalDevice(-1));
    }

    /// Rejects incomplete driver headers and checks corruption recovery for complete caches.
    @Test void cache(@TempDir Path dir) throws IOException {
        Assumptions.assumeTrue(VulkanGpuHal.availablePhysicalDeviceCount() > 0);
        @Nullable String oldPath = System.setProperty("oruto.vulkan.pipelineCacheDir", dir.toString());
        @Nullable String oldEnabled = System.setProperty("oruto.vulkan.pipelineCache", "true");
        try {
            long exported = render();
            assertTrue(exported >= 0, "Driver cache export failed");
            Path file;
            try (var files = Files.list(dir)) {
                var paths = files.toList();
                if (exported < 32) {
                    assertTrue(paths.isEmpty(), "A truncated Vulkan header must not be persisted");
                    return;
                }
                assertEquals(1, paths.size());
                file = paths.getFirst();
            }
            assertEquals(exported + Integer.BYTES, Files.size(file));
            render();
            var raw = Files.readAllBytes(file);
            raw[raw.length - 1] ^= 1;
            Files.write(file, raw);
            render();
            assertTrue(Files.size(file) > 32);
            assertFalse(java.util.Arrays.equals(raw, Files.readAllBytes(file)));
        } finally {
            restore("oruto.vulkan.pipelineCacheDir", oldPath);
            restore("oruto.vulkan.pipelineCache", oldEnabled);
        }
    }

    /// Returns the driver's cache byte count after the device flushes on close.
    private static long render() {
        var device = (VulkanDevice) VulkanGpuHal.createDefault();
        try (device) {
            GlyphParity.compare(device);
        }
        return device.exportedCacheBytes();
    }

    /// Restores caller configuration between tests.
    private static void restore(String key, @Nullable String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }
}
