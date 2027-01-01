package org.glavo.oruto.spi.surface;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Optional surface capability exposing hardware scanout or OS compositor sublayer plane assignment.
@NotNullByDefault
public interface PlaneCompositionCapability {
    /// Advertised hardware plane limits and format support for this surface.
    PlaneCapabilities capabilities();

    /// Dry-run validation testing whether the driver or compositor accepts the given plane assignment atomically.
    /// For example, DRM backends issue {@code DRM_MODE_ATOMIC_TEST_ONLY}.
    boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes);

    /// Atomically commits the assigned planes alongside the primary UI scanout.
    /// Returns {@code false} if the assignment was rejected so the caller can fall back to standard composition.
    boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes);

    /// Detaches all previously committed auxiliary underlay/overlay planes.
    void clearAuxPlanes();
}
