package org.glavo.oruto.gpu.vulkan;

import org.glavo.oruto.gpu.vulkan.internal.VulkanDevice;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import java.lang.foreign.ValueLayout;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Discovers Vulkan independently of the native window system.
@NotNullByDefault
public final class VulkanGPUBackendProvider implements GPUBackendProvider {
    /// Service loader entry point.
    public VulkanGPUBackendProvider() {}

    /// Stable command-line identifier.
    @Override public String id() { return "vulkan"; }

    /// Backend family.
    @Override public GPUBackendKind kind() { return GPUBackendKind.VULKAN; }

    /// Keeps Direct3D first on Windows.
    @Override public int priority() { return System.getProperty("os.name").startsWith("Windows") ? 80 : 100; }

    /// Probes only on demand.
    @Override public boolean isAvailable() { return Probe.AVAILABLE; }

    /// Creates a lazy adapter selector.
    @Override public GPUBackend create() { return new VulkanGPUBackend(); }

    /// Returns an immutable snapshot in native enumeration order without opening a swapchain.
    @Override public @Unmodifiable List<GPUAdapterInfo> enumerateAdapters(NativeSurfaceKind surface) {
        return isAvailable(surface) ? VulkanDevice.enumerateAdapters() : List.of();
    }

    /// Binds a physical index from the current enumeration without automatic substitution.
    @Override public GPUBackend create(int adapterIndex) { return new VulkanGPUBackend(adapterIndex); }

    /// Initialized on the first availability request.
    @NotNullByDefault
    private static final class Probe {
        /// Cached result of instance and queue enumeration.
        static final boolean AVAILABLE = available();

        /// Optional discovery never prevents a different provider from starting.
        private static boolean available() {
            if (ValueLayout.ADDRESS.byteSize() != 8) return false;
            try {
                return VulkanGPUBackend.availablePhysicalDeviceCount() > 0;
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
