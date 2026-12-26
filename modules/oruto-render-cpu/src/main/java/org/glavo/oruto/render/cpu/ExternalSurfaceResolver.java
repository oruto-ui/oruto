package org.glavo.oruto.render.cpu;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;

/// Frame lookup independent of the static image atlas.
@FunctionalInterface
@NotNullByDefault
@SuppressWarnings("exports")
public interface ExternalSurfaceResolver {
    /// Skips external draws.
    ExternalSurfaceResolver EMPTY = id -> null;
    /// Latest available content.
    @Nullable ImageView resolve(ExternalSurfaceId id);
}
