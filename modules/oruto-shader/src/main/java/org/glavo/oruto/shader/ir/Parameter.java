package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable helper parameter.
@NotNullByDefault
public record Parameter(String name, ShaderType type) {}
