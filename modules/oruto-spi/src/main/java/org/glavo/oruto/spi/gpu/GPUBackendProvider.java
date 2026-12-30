package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import java.util.List;

/// Discovery metadata. Selection and fallback policy belong to the application.
@NotNullByDefault
public interface GPUBackendProvider {
    /// Stable lowercase backend identifier.
    String id();

    /// Presentation technology.
    GPUBackendKind kind();

    /// Higher values indicate a stronger preference among compatible providers.
    int priority();

    /// Cheap availability probe safe on unsupported operating systems.
    boolean isAvailable();

    /// Checks compatibility before probing the installed driver.
    default boolean isAvailable(NativeSurfaceKind surface) {
        if (surface == NativeSurfaceKind.ANDROID_NATIVE_WINDOW) {
            return (kind() == GPUBackendKind.VULKAN || kind() == GPUBackendKind.GLES3) && isAvailable();
        }
        return (surface != NativeSurfaceKind.GBM_SURFACE || kind() == GPUBackendKind.OPENGL
                || kind() == GPUBackendKind.GLES3) && isAvailable();
    }

    /// Lists compatible adapters without opening a swapchain. Legacy providers expose one default adapter.
    default @Unmodifiable List<GPUAdapterInfo> enumerateAdapters(NativeSurfaceKind surface) {
        if (!isAvailable(surface)) return List.of();
        return List.of(new GPUAdapterInfo(id(), kind(), 0, id(), 0, 0, GPUAdapterKind.UNKNOWN, 0L, null, true));
    }

    /// Targets an index from {@link #enumerateAdapters}. Legacy providers use the default adapter.
    default GPUBackend create(int adapterIndex) {
        if (adapterIndex < 0) throw new IllegalArgumentException("Negative adapter index");
        return create();
    }

    /// Creates a device factory for the chosen backend.
    GPUBackend create();
}
