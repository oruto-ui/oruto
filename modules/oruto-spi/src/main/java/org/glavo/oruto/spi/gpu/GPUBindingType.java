package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Resource binding category declared inside a {@link GPUBindGroupLayoutEntry}.
@NotNullByDefault
public enum GPUBindingType {
    /// Constant/uniform buffer bound at a fixed offset.
    UNIFORM_BUFFER,
    /// Constant/uniform buffer whose offset is supplied dynamically during command encoding.
    DYNAMIC_UNIFORM_BUFFER,
    /// Read-only storage buffer.
    READ_ONLY_STORAGE_BUFFER,
    /// Read-write storage buffer.
    STORAGE_BUFFER,
    /// Sampled color or data texture.
    SAMPLED_TEXTURE,
    /// Sampled depth texture ({@link GPUTextureFormat#DEPTH32_FLOAT}).
    DEPTH_TEXTURE,
    /// Regular filtering texture sampler without depth comparison.
    SAMPLER,
    /// Depth-comparison sampler for hardware PCF shadow lookups.
    COMPARISON_SAMPLER,
    /// Shader-writable storage texture.
    STORAGE_TEXTURE
}
