package cloud.oruto.scene3d;

import cloud.oruto.scene3d.math.Mat4;
import cloud.oruto.scene3d.math.Ray;
import cloud.oruto.scene3d.math.Vec3;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable orthographic camera mapping canonical clip-space depth to {@code [0, 1]}.
@SuppressWarnings("exports")
@NotNullByDefault
public record OrthographicCamera(Vec3 position, Vec3 target, Vec3 up,
                                 float halfHeight, float near, float far) implements Camera3d {
    /// Validates non-null vectors and positive frustum parameters.
    public OrthographicCamera {
        Objects.requireNonNull(position);
        Objects.requireNonNull(target);
        Objects.requireNonNull(up);
        if (!(halfHeight > 0f) || !Float.isFinite(halfHeight)) {
            throw new IllegalArgumentException("halfHeight must be positive and finite");
        }
        if (!(near > 0f && far > near)) {
            throw new IllegalArgumentException("Require 0 < near < far");
        }
    }

    /// Returns the orthographic projection matrix scaled horizontally by {@code aspect}.
    @Override
    public Mat4 projectionMatrix(float aspect) {
        float hh = halfHeight;
        float hw = hh * Math.max(1e-4f, aspect);
        return Mat4.orthographic(-hw, hw, -hh, hh, near, far);
    }

    /// Casts a parallel ray from the camera plane through the normalized top-left screen coordinate.
    @Override
    public Ray screenToRay(float normalizedX, float normalizedY, float aspect) {
        float safeAspect = Math.max(1e-4f, aspect);
        float ndcX = normalizedX * 2f - 1f;
        float ndcY = 1f - normalizedY * 2f;
        Vec3 forward = target.sub(position).normalized();
        Vec3 right = forward.cross(up).normalized();
        if (right.lengthSquared() < 0.5f) right = Vec3.UNIT_X;
        Vec3 camUp = right.cross(forward).normalized();
        Vec3 origin = position
                .add(right.scale(ndcX * halfHeight * safeAspect))
                .add(camUp.scale(ndcY * halfHeight));
        return new Ray(origin, forward);
    }
}
