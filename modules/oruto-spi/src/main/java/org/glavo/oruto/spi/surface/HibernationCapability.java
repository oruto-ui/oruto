package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Explicit platform-thread control of retained presentation resources.
@NotNullByDefault
public interface HibernationCapability {
    /// Releases presentation storage while preserving logical window state.
    void hibernate();

    /// Reactivates the surface and requests fresh pixels.
    void resume();
}
