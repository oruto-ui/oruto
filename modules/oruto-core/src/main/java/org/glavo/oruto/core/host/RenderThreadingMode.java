package org.glavo.oruto.core.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Selects the owner of rasterization and presentation.
@NotNullByDefault
public enum RenderThreadingMode {
    /// Runs synchronously on the platform thread.
    INLINE,
    /// Coalesces pending frames while the presenter is busy.
    DEDICATED_RENDER_THREAD
}
