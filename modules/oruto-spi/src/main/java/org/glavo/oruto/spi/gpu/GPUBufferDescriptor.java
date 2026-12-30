package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Buffer storage, permitted bindings and upload policy.
@NotNullByDefault
public record GPUBufferDescriptor(long byteSize, int usageMask, boolean hostWritable, String label) {
    /// Rejects malformed descriptors before driver allocation.
    public GPUBufferDescriptor {
        Objects.requireNonNull(label);
        GPUBufferUsage.validate(usageMask);
        if (byteSize <= 0) throw new IllegalArgumentException("Empty buffer");
    }
}
