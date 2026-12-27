package org.glavo.oruto.gpu.metal;

import org.glavo.oruto.gpu.metal.internal.MetalDevice;
import org.glavo.oruto.spi.gpu.*;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;

/// Opens a macOS GPU without an external shader toolchain.
@SuppressWarnings("exports")
@NotNullByDefault
public final class MetalGpuHal implements GpuHal {
    /// Native enumeration index, or -1 for automatic selection.
    private final int adapterIndex;

    /// Selects the system default device when the device opens.
    public MetalGpuHal() { adapterIndex = -1; }

    /// Pins a nonnegative index from {@link MetalGpuHalProvider#enumerateAdapters}.
    public MetalGpuHal(int adapterIndex) {
        if (adapterIndex < 0) throw new IllegalArgumentException("Negative adapter index");
        this.adapterIndex = adapterIndex;
    }

    /// Opens an independent device and command queue.
    @Override public GpuDevice createDevice() { return new MetalDevice(null, adapterIndex); }

    /// Set oruto.metal.binaryArchive=true to persist pipelines under Library/Caches.
    public static GpuDevice createDefault() {
        return new MetalDevice(null);
    }

    /// Uses a caller-selected file for the optional pipeline archive.
    public static GpuDevice createDefault(Path archiveFile) {
        return new MetalDevice(archiveFile.toAbsolutePath());
    }

    /// Identifies the backend before the first device opens.
    @Override public String backendId() { return "metal"; }
}
