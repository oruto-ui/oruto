package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable 3D camera producing right-handed Y-up view matrices and canonical {@code [0, 1]} depth projections.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface Camera3d permits PerspectiveCamera, OrthographicCamera {
    /// World-space eye position.
    Vec3 position();

    /// World-space look target.
    Vec3 target();

    /// World-space up reference vector.
    Vec3 up();

    /// Positive near clipping distance.
    float near();

    /// Far clipping distance strictly greater than {@link #near()}.
    float far();

    /// Right-handed view matrix.
    default Mat4 viewMatrix() {
        return Mat4.lookAt(position(), target(), up());
    }

    /// Projection matrix mapping canonical clip-space depth to {@code [0, 1]}.
    Mat4 projectionMatrix(float aspect);

    /// Combined {@code P * V} matrix.
    default Mat4 viewProjectionMatrix(float aspect) {
        return projectionMatrix(aspect).multiply(viewMatrix());
    }

    /// Unprojects a normalized top-left screen point ({@code x,y in [0,1]}) into a world-space picking ray.
    Ray screenToRay(float normalizedX, float normalizedY, float aspect);
}
