package org.glavo.oruto.render.gpu;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;

/// Frame lookup independent of the static image atlas.
@FunctionalInterface
@NotNullByDefault
public interface GPUExternalSurfaceResolver {
    /// Skips external draws.
    GPUExternalSurfaceResolver EMPTY = id -> null;
    /// Latest available content.
    @Nullable GPUExternalSurface resolve(ExternalSurfaceId id);
}
