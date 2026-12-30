package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Opt-in renderer hint controlling offscreen bitmap caching of isolated {@link LayerSpec} subtrees.
@NotNullByDefault
public enum RasterCachePolicy {
    /// Default policy; always rasterize child primitives directly.
    NONE,
    /// Hints that complex, rarely changing child content may be cached as a bounded offscreen bitmap
    /// by software renderers when stability, transform, color-precision, and dynamic-content guardrails pass.
    STATIC_SUBTREE
}
