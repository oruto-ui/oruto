package org.glavo.oruto.gpu.metal.tests;

import org.glavo.oruto.gpu.metal.*;
import org.glavo.oruto.gpu.metal.internal.*;
import org.glavo.oruto.parity.AdapterChecks;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.gpu.metal.internal.MetalStructs.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the portable ABI contracts without linking a single system symbol.
@NotNullByDefault
class MetalMetadataAndMappingTest {
    /// Apple Silicon may expose unified memory without reporting low power.
    @Test void adapterClassification() {
        assertEquals(GPUAdapterKind.INTEGRATED, MetalDevice.adapterKind(true, false, false));
        assertEquals(GPUAdapterKind.INTEGRATED, MetalDevice.adapterKind(false, true, false));
        assertEquals(GPUAdapterKind.DISCRETE, MetalDevice.adapterKind(false, true, true));
        assertEquals(GPUAdapterKind.DISCRETE, MetalDevice.adapterKind(false, false, false));
    }

    /// A retained device survives release of the copied array and matches the system default marker.
    @Test void adapters() {
        var adapters = AdapterChecks.verify(new MetalGPUBackendProvider(), NativeSurfaceKind.MACOS_METAL_LAYER);
        if (adapters.isEmpty()) return;
        try (var device = MetalGPUBackend.createDefault()) {
            var preferred = adapters.stream().filter(GPUAdapterInfo::defaultAdapter).findFirst().orElseThrow();
            assertEquals(preferred.name(), device.capabilities().adapterName());
        }
    }


    /// Every downcall must match the checked-in AOT manifest.
    @Test void metadata() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-gpu-metal/reachability-metadata.json";
        try (@Nullable InputStream stream = MetalGPUBackend.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            var json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(MetalObjc.metadata(), json);
            assertFalse(json.contains("reflection"));
        }
    }

    /// Discovery and HAL construction are safe even on hosts with no Metal framework.
    @Test void provider() {
        var provider = ServiceLoader.load(GPUBackendProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("metal")).findFirst().orElseThrow();
        assertEquals(GPUBackendKind.METAL, provider.kind());
        assertEquals(100, provider.priority());
        assertInstanceOf(MetalGPUBackend.class, provider.create());
        assertTrue(MetalGPUBackendProvider.isAvailable("Mac OS X", 8));
        assertTrue(MetalGPUBackendProvider.isAvailable("macOS", 8));
        assertFalse(MetalGPUBackendProvider.isAvailable("Mac OS X", 4));
        assertFalse(MetalGPUBackendProvider.isAvailable("Linux", 8));
        assertFalse(MetalGPUBackendProvider.isAvailable("Windows 11", 8));
        if (!MetalGPUBackendProvider.isAvailable(System.getProperty("os.name"), ADDRESS.byteSize()))
            assertFalse(provider.isAvailable());
        assertEquals(MetalObjc.isAvailable(), provider.isAvailable());
        if (!provider.isAvailable()) assertThrows(UnsupportedOperationException.class, MetalGPUBackend::createDefault);
    }

    /// Verifies native argument packing for Metal structs across 64-bit ABIs.
    @Test void layouts() {
        try (var arena = Arena.ofConfined()) {
            assertArrayEquals(new long[]{0, 0, 0}, origin(arena).toArray(JAVA_LONG));
            assertArrayEquals(new long[]{5, 9, 1}, size(arena, 5, 9).toArray(JAVA_LONG));
            assertArrayEquals(new long[]{1, 2, 0, 3, 4, 1}, region(arena, 1, 2, 3, 4).toArray(JAVA_LONG));
            assertArrayEquals(new long[]{5, 6, 7, 8}, scissor(arena, 5, 6, 7, 8).toArray(JAVA_LONG));
            assertArrayEquals(new double[]{1, 2, 3, 4, 0, 1},
                    viewport(arena, new GPUViewport(1, 2, 3, 4)).toArray(JAVA_DOUBLE));
            assertArrayEquals(new double[]{.1, .2, .3, .4}, clearColor(arena, .1, .2, .3, .4).toArray(JAVA_DOUBLE));
            assertArrayEquals(new double[]{125, 240}, drawableSize(arena, 125, 240).toArray(JAVA_DOUBLE));
        }
    }
}
