package org.glavo.oruto.spi.gpu;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Layout of one vertex or instance buffer slot bound to a {@link GPURenderPipeline}.
@NotNullByDefault
public record GPUVertexBufferLayout(
        int strideBytes,
        GPUVertexStepMode stepMode,
        @Unmodifiable List<GPUVertexAttribute> attributes
) {
    /// Validates stride, unique attribute locations, and that every attribute fits within {@code strideBytes}.
    public GPUVertexBufferLayout {
        Objects.requireNonNull(stepMode, "stepMode");
        Objects.requireNonNull(attributes, "attributes");
        if (strideBytes <= 0) {
            throw new IllegalArgumentException("Vertex buffer strideBytes must be positive: " + strideBytes);
        }
        attributes = List.copyOf(attributes);
        if (attributes.isEmpty()) {
            throw new IllegalArgumentException("Vertex buffer layout must declare at least one attribute");
        }
        var seenLocations = new HashSet<Integer>(attributes.size() * 2);
        for (var attr : attributes) {
            if (!seenLocations.add(attr.location())) {
                throw new IllegalArgumentException("Duplicate vertex attribute location: " + attr.location());
            }
            if ((long) attr.offsetBytes() + attr.format().byteSize() > strideBytes) {
                throw new IllegalArgumentException(
                        "Vertex attribute at location " + attr.location()
                                + " exceeds strideBytes " + strideBytes);
            }
        }
    }
}
