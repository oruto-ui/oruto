package org.glavo.oruto.scene3d;

import org.jetbrains.annotations.NotNullByDefault;

/// Background rendering mode paired with an {@link Environment3D}.
@NotNullByDefault
public enum EnvironmentBackdrop {
    /// Clears the viewport with {@link Scene3D#backgroundColor()}.
    SOLID_COLOR,
    /// Fills the background with a smooth sky-to-horizon-to-ground gradient derived from the environment.
    GRADIENT_SKY,
    /// Projects the camera view ray into {@link Environment3D#sampleEnvironment(org.glavo.oruto.scene3d.math.Vec3)}.
    ENVIRONMENT_MAP
}
