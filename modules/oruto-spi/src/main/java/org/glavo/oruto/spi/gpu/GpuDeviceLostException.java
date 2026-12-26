package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Indicates that all queues of this device generation are unusable.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GpuDeviceLostException extends RuntimeException {
    /// Reports the driver failure.
    public GpuDeviceLostException(String message) {
        super(message);
    }

    /// Preserves the underlying driver error.
    public GpuDeviceLostException(String message, Throwable cause) {
        super(message, cause);
    }
}
