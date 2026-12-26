package org.glavo.oruto.shader.bundle;

import org.glavo.oruto.shader.ir.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Packed input attribute in declaration order.
@NotNullByDefault
@SuppressWarnings("exports")
public record VertexAttributeReflection(String semanticName,
        int semanticIndex,
        int location,
        ShaderType type,
        int offsetBytes,
        boolean perInstance) {}
