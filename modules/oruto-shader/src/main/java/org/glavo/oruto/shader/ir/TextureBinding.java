package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Separate sampled two-dimensional image.
@NotNullByDefault
@SuppressWarnings("exports")
public record TextureBinding(String name, int set, int binding, int hlslRegister, ShaderType componentType) {}
