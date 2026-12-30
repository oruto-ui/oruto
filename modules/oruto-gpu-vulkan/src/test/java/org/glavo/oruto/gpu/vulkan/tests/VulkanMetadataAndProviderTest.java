package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.gpu.vulkan.VulkanGPUBackendProvider;
import org.glavo.oruto.gpu.vulkan.internal.VKCall;
import org.glavo.oruto.gpu.vulkan.internal.VulkanDevice;
import org.glavo.oruto.parity.AdapterChecks;
import org.glavo.oruto.parity.GlyphParity;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the published driver module, discovery and per-driver cache.
@NotNullByDefault
class VulkanMetadataAndProviderTest {
    /// Decodes UTF-8 properties and sums only device-local heaps, including heaps with additional flags.
    @Test void adapterProperties() {
        try (var arena = Arena.ofConfined()) {
            var properties = arena.allocate(1024, 8);
            properties.set(JAVA_INT, 0, (1 << 22) | (3 << 12) | 275);
            properties.set(JAVA_INT, 4, 0xfbcdef12);
            properties.set(JAVA_INT, 8, 0x1002);
            properties.set(JAVA_INT, 12, 0x73bf);
            properties.setString(20, "GPU Ω");
            var memory = arena.allocate(520, 8);
            memory.set(JAVA_INT, 260, 3);
            memory.set(JAVA_LONG, 264, 4L << 30);
            memory.set(JAVA_INT, 272, 1);
            memory.set(JAVA_LONG, 280, 8L << 30);
            memory.set(JAVA_INT, 288, 2);
            memory.set(JAVA_LONG, 296, 2L << 30);
            memory.set(JAVA_INT, 304, 3);
            var kinds = java.util.List.of(GPUAdapterKind.UNKNOWN, GPUAdapterKind.INTEGRATED,
                    GPUAdapterKind.DISCRETE, GPUAdapterKind.VIRTUAL, GPUAdapterKind.SOFTWARE);
            for (int type = 0; type < kinds.size(); type++) {
                properties.set(JAVA_INT, 16, type);
                assertEquals(new GPUAdapterInfo("vulkan", GPUBackendKind.VULKAN, type, "GPU Ω", 0x1002, 0x73bf,
                        kinds.get(type), 6L << 30, "api 1.3.275 / driver 0xfbcdef12", type == 2),
                        VulkanDevice.describe(type, properties, memory, type == 2));
            }
        }
    }

    /// The default marker agrees with automatic selection independently of physical order.
    @Test void adapters() {
        var surface = System.getProperty("os.name").startsWith("Windows") ? NativeSurfaceKind.WIN32_HWND
                : System.getProperty("os.name").startsWith("Mac") ? NativeSurfaceKind.MACOS_METAL_LAYER
                : System.getenv("WAYLAND_DISPLAY") != null ? NativeSurfaceKind.WAYLAND_SURFACE : NativeSurfaceKind.XCB_WINDOW;
        var adapters = AdapterChecks.verify(new VulkanGPUBackendProvider(), surface);
        if (adapters.isEmpty()) return;
        try (var device = VulkanGPUBackend.createDefault()) {
            var preferred = adapters.stream().filter(GPUAdapterInfo::defaultAdapter).findFirst().orElseThrow();
            assertEquals(preferred.name(), device.capabilities().adapterName());
        }
    }


    /// All native downcalls must be listed exactly once per distinct signature.
    @Test void metadata() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-gpu-vulkan/reachability-metadata.json";
        try (@Nullable InputStream stream = VulkanGPUBackend.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(VKCall.metadata(), json);
            // Android shares the existing four-pointer WSI downcall.
            assertTrue(json.contains(
                    "\"returnType\": \"int\", \"parameterTypes\": [\"void*\", \"void*\", \"void*\", \"void*\"]"));
            assertFalse(json.contains("reflection"));
        }
    }

    /// Tests direct enumeration independently from the provider's cached availability probe.
    @Test void provider() {
        var provider = ServiceLoader.load(GPUBackendProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("vulkan")).findFirst().orElseThrow();
        assertEquals(GPUBackendKind.VULKAN, provider.kind());
        assertEquals(System.getProperty("os.name").startsWith("Windows") ? 80 : 100, provider.priority());
        assertInstanceOf(VulkanGPUBackend.class, provider.create());
        int count = VulkanGPUBackend.availablePhysicalDeviceCount();
        System.out.println("Vulkan graphics adapters: " + count);
        if (Boolean.getBoolean("oruto.vulkan.requireDevice")) assertTrue(count > 0);
        assertEquals(count > 0, provider.isAvailable());
        assertThrows(IllegalArgumentException.class, () -> VulkanGPUBackend.createForPhysicalDevice(-1));
    }

    /// Rejects incomplete driver headers and checks corruption recovery for complete caches.
    @Test void cache(@TempDir Path dir) throws IOException {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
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
        var device = (VulkanDevice) VulkanGPUBackend.createDefault();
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
