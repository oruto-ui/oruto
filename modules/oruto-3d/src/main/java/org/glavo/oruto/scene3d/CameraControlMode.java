package org.glavo.oruto.scene3d;

import org.jetbrains.annotations.NotNullByDefault;

/// Interactive navigation paradigm used by {@link CameraControls3D}.
@NotNullByDefault
public enum CameraControlMode {
    /// Spherical orbit around a movable look-at target.
    ORBIT,
    /// First-person free-fly translation ({@code WASD}/{@code QE}) and look navigation.
    FLY
}
