package org.glavo.oruto.render.cpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Alpha storage convention.
@NotNullByDefault
public enum CpuAlphaMode {
    /// Ignore stored alpha and write full opacity.
    OPAQUE,
    /// Encoded channels are multiplied by alpha.
    PREMULTIPLIED,
    /// Encoded channels are independent of alpha.
    STRAIGHT
}
