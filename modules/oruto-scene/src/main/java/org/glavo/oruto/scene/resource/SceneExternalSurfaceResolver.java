package org.glavo.oruto.scene.resource;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves renderer-agnostic external surface frames independently of the static image atlas.
@FunctionalInterface
@NotNullByDefault
public interface SceneExternalSurfaceResolver {
    /// Skips all external draws.
    SceneExternalSurfaceResolver EMPTY = id -> null;

    /// Returns the latest available external surface frame, or null when absent.
    @Nullable SceneExternalSurface resolve(ExternalSurfaceId id);
}
