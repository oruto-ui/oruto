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
@SuppressWarnings("exports")
public final class VulkanGpuHalProvider implements GpuHalProvider {
    /// Service loader entry point.
    public VulkanGpuHalProvider() {}

    /// Stable command-line identifier.
    @Override public String id() { return "vulkan"; }

    /// Backend family.
    @Override public GpuBackendKind kind() { return GpuBackendKind.VULKAN; }

    /// Keeps Direct3D first on Windows.
    @Override public int priority() { return System.getProperty("os.name").startsWith("Windows") ? 80 : 100; }

    /// Probes only on demand.
    @Override public boolean isAvailable() { return Probe.AVAILABLE; }

    /// Creates a lazy adapter selector.
    @Override public GpuHal create() { return new VulkanGpuHal(); }

    /// Returns an immutable snapshot in native enumeration order without opening a swapchain.
    @Override public @Unmodifiable List<GpuAdapterInfo> enumerateAdapters(NativeSurfaceKind surface) {
        return isAvailable(surface) ? VulkanDevice.enumerateAdapters() : List.of();
    }

    /// Binds a physical index from the current enumeration without automatic substitution.
    @Override public GpuHal create(int adapterIndex) { return new VulkanGpuHal(adapterIndex); }

    /// Initialized on the first availability request.
    @NotNullByDefault
    private static final class Probe {
        /// Cached result of instance and queue enumeration.
        static final boolean AVAILABLE = available();

        /// Optional discovery never prevents a different provider from starting.
        private static boolean available() {
            if (ValueLayout.ADDRESS.byteSize() != 8) return false;
            try {
                return VulkanGpuHal.availablePhysicalDeviceCount() > 0;
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
