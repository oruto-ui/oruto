package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Named member in declaration order.
@NotNullByDefault
public record UniformField(String name, ShaderType type) {}
