package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Buffer storage, permitted bindings and upload policy.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuBufferDescriptor(long byteSize, int usageMask, boolean hostWritable, String label) {
    /// Rejects malformed descriptors before driver allocation.
    public GpuBufferDescriptor {
        Objects.requireNonNull(label);
        GpuBufferUsage.validate(usageMask);
        if (byteSize <= 0) throw new IllegalArgumentException("Empty buffer");
    }
}
