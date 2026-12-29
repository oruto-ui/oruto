package org.glavo.oruto.scene.resource;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Frame lookup for external pixel surfaces independent of the static image atlas.
@FunctionalInterface
@NotNullByDefault
public interface ExternalSurfaceResolver {
    /// Skips external draws.
    ExternalSurfaceResolver EMPTY = id -> null;

    /// Returns the latest available content, or null when absent.
    @Nullable SceneImageView resolve(ExternalSurfaceId id);
}
