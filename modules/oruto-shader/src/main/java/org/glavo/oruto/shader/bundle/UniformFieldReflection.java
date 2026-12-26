package org.glavo.oruto.shader.bundle;

import org.glavo.oruto.shader.ir.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Byte range within the concatenated standard uniform blocks.
@NotNullByDefault
@SuppressWarnings("exports")
public record UniformFieldReflection(String name, ShaderType type, int offsetBytes, int sizeBytes) {}
