package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Indicates that all queues of this device generation are unusable.
@NotNullByDefault
public final class GPUDeviceLostException extends RuntimeException {
    /// Reports the driver failure.
    public GPUDeviceLostException(String message) {
        super(message);
    }

    /// Preserves the underlying driver error.
    public GPUDeviceLostException(String message, Throwable cause) {
        super(message, cause);
    }
}
