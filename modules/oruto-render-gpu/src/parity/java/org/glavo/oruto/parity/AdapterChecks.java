package org.glavo.oruto.parity;

import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Shared native enumeration and binding checks for desktop GPU providers.
@NotNullByDefault
public final class AdapterChecks {
    /// Static assertions only.
    private AdapterChecks() {}

    /// Repeats discovery before and after opening every adapter to exercise independent resource lifetimes.
    public static @Unmodifiable List<GPUAdapterInfo> verify(GPUBackendProvider provider, NativeSurfaceKind surface) {
        assertThrows(IllegalArgumentException.class, () -> provider.create(-1));
        assertTrue(provider.enumerateAdapters(NativeSurfaceKind.GBM_SURFACE).isEmpty());
        var adapters = provider.enumerateAdapters(surface);
        if (!provider.isAvailable()) {
            assertTrue(adapters.isEmpty());
            return adapters;
        }
        assertFalse(adapters.isEmpty());
        assertThrows(UnsupportedOperationException.class, adapters::clear);
        assertEquals(1, adapters.stream().filter(GPUAdapterInfo::defaultAdapter).count());
        for (int pass = 0; pass < 3; pass++) assertEquals(adapters, provider.enumerateAdapters(surface));
        for (int index = 0; index < adapters.size(); index++) {
            var adapter = adapters.get(index);
            assertEquals(index, adapter.adapterIndex());
            assertEquals(provider.id(), adapter.backendId());
            assertEquals(provider.kind(), adapter.backendKind());
            assertFalse(adapter.name().isBlank());
            assertTrue(adapter.dedicatedVideoMemoryBytes() >= 0);
            var hal = provider.create(index);
            assertEquals(provider.id(), hal.backendId());
            try (var device = hal.createDevice()) {
                assertFalse(device.isLost());
                assertEquals(adapter.name(), device.capabilities().adapterName());
                assertEquals(adapter.backendKind(), device.capabilities().backendKind());
            }
        }
        assertThrows(IllegalStateException.class, () -> {
            try (var unexpected = provider.create(adapters.size()).createDevice()) {
                fail("Out-of-range index opened " + unexpected.capabilities().adapterName());
            }
        });
        assertEquals(adapters, provider.enumerateAdapters(surface));
        return adapters;
    }
}
