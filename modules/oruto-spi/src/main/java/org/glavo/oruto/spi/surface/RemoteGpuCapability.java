package org.glavo.oruto.spi.surface;

import org.glavo.oruto.spi.gpu.GpuHal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional remote presentation queue shared by a surface's viewers.
@NotNullByDefault
public interface RemoteGpuCapability {
    /// True when the connected viewers can execute the same GPU stream.
    boolean isRemoteGpuReady();

    /// Returns a surface-bound factory or null when software presentation is required.
    @Nullable GpuHal createRemoteGpuHal();

    /// Notifies the platform thread on availability changes or recovery from backpressure.
    void setRemoteGpuStateListener(@Nullable Runnable listener);
}
