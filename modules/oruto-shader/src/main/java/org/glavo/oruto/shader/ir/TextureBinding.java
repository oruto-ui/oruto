package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Separate sampled two-dimensional image.
@NotNullByDefault
public record TextureBinding(String name, int set, int binding, int hlslRegister,
                             ShaderType componentType, boolean depth) {
    /// Backward-compatible constructor for non-depth sampled two-dimensional images.
    public TextureBinding(String name, int set, int binding, int hlslRegister, ShaderType componentType) {
        this(name, set, binding, hlslRegister, componentType, false);
    }
}
