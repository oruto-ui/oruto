package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/// Adapter descriptor scoped to a backend enumeration. Unknown numeric properties are zero.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuAdapterInfo(String backendId, GpuBackendKind backendKind, int adapterIndex, String name,
                             int vendorId, int deviceId, GpuAdapterKind kind, long dedicatedVideoMemoryBytes,
                             @Nullable String driverInfo, boolean defaultAdapter) {
    /// Requires a nonnegative adapter index and memory size.
    public GpuAdapterInfo {
        Objects.requireNonNull(backendId);
        Objects.requireNonNull(backendKind);
        Objects.requireNonNull(name);
        Objects.requireNonNull(kind);
        if (adapterIndex < 0) throw new IllegalArgumentException("Negative adapter index");
        if (dedicatedVideoMemoryBytes < 0) throw new IllegalArgumentException("Negative video memory");
    }

    /// Whether this adapter renders in software.
    public boolean isSoftware() { return kind == GpuAdapterKind.SOFTWARE; }

    /// Whether this adapter uses discrete hardware.
    public boolean isDiscrete() { return kind == GpuAdapterKind.DISCRETE; }
}
