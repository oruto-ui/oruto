package org.glavo.oruto.scene3d.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Scene-graph TRS property targeted by an {@link AnimationChannel3D}.
@NotNullByDefault
public enum AnimationProperty {
    /// Local-space translation vector {@code (x, y, z)}.
    TRANSLATION(3),
    /// Local-space unit rotation quaternion {@code (x, y, z, w)}.
    ROTATION(4),
    /// Local-space scale vector {@code (x, y, z)}.
    SCALE(3);

    /// Number of scalar float components per property value.
    private final int componentCount;

    /// Initializes the scalar component count for this property.
    AnimationProperty(int componentCount) {
        this.componentCount = componentCount;
    }

    /// Number of float components stored per sampled value ({@code 3} for translation/scale, {@code 4} for rotation).
    public int componentCount() {
        return componentCount;
    }
}
