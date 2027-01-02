package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Description of one programmable vertex input attribute within a {@link GPUVertexBufferLayout}.
@NotNullByDefault
public record GPUVertexAttribute(
        int location,
        int offsetBytes,
        GPUVertexFormat format,
        String semanticName,
        int semanticIndex
) {
    /// Rejects negative indices/offsets, null format, or blank semantic names.
    public GPUVertexAttribute {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(semanticName, "semanticName");
        if (location < 0) {
            throw new IllegalArgumentException("Vertex attribute location must be non-negative: " + location);
        }
        if (offsetBytes < 0) {
            throw new IllegalArgumentException("Vertex attribute offsetBytes must be non-negative: " + offsetBytes);
        }
        if (semanticName.isBlank()) {
            throw new IllegalArgumentException("Vertex attribute semanticName must not be blank");
        }
        if (semanticIndex < 0) {
            throw new IllegalArgumentException(
                    "Vertex attribute semanticIndex must be non-negative: " + semanticIndex);
        }
    }
}
