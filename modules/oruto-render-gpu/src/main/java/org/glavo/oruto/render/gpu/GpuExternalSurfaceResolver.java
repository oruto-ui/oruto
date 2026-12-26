package org.glavo.oruto.render.gpu;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;

/// Frame lookup independent of the static image atlas.
@FunctionalInterface
@NotNullByDefault
@SuppressWarnings("exports")
public interface GpuExternalSurfaceResolver {
    /// Skips external draws.
    GpuExternalSurfaceResolver EMPTY = id -> null;
    /// Latest available content.
    @Nullable GpuExternalSurface resolve(ExternalSurfaceId id);
}
