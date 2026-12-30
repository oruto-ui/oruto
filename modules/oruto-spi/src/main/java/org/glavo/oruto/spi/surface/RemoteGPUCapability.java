package org.glavo.oruto.spi.surface;

import org.glavo.oruto.spi.gpu.GPUBackend;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional remote presentation queue shared by a surface's viewers.
@NotNullByDefault
public interface RemoteGPUCapability {
    /// True when the connected viewers can execute the same GPU stream.
    boolean isRemoteGPUReady();

    /// Returns a surface-bound factory or null when software presentation is required.
    @Nullable GPUBackend createRemoteGPUBackend();

    /// Notifies the platform thread on availability changes or recovery from backpressure.
    void setRemoteGPUStateListener(@Nullable Runnable listener);
}
