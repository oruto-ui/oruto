package org.glavo.oruto.gpu.metal;

import org.glavo.oruto.gpu.metal.internal.MetalDevice;
import org.glavo.oruto.spi.gpu.*;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;

/// Opens the macOS system default GPU without an external shader toolchain.
@SuppressWarnings("exports")
@NotNullByDefault
public final class MetalGpuHal implements GpuHal {
    /// Does not initialize Objective-C.
    public MetalGpuHal() {}

    /// Opens an independent device and command queue.
    @Override public GpuDevice createDevice() { return createDefault(); }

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
