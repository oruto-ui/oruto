package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Omnidirectional sky-to-ground hemisphere ambient light fill.
@NotNullByDefault
public record HemisphereLight3D(Color skyColor, Color groundColor, float intensity) implements Light3D {
    /// Disabled black hemisphere light with zero intensity.
    public static final HemisphereLight3D NONE = new HemisphereLight3D(Color.BLACK, Color.BLACK, 0f);

    /// Validates non-null colors and {@code intensity >= 0}.
    public HemisphereLight3D {
        Objects.requireNonNull(skyColor, "skyColor");
        Objects.requireNonNull(groundColor, "groundColor");
        intensity = Light3D.requireNonNegativeFinite(intensity, "intensity");
    }
}
