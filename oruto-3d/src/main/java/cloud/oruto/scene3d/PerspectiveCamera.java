package cloud.oruto.scene3d;

import cloud.oruto.scene3d.math.Mat4;
import cloud.oruto.scene3d.math.Ray;
import cloud.oruto.scene3d.math.Vec3;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable perspective camera mapping canonical clip-space depth to {@code [0, 1]}.
@SuppressWarnings("exports")
@NotNullByDefault
public record PerspectiveCamera(Vec3 position, Vec3 target, Vec3 up,
                                float fovYRadians, float near, float far) implements Camera3d {
    /// Validates non-null vectors and positive depth bounds.
    public PerspectiveCamera {
        Objects.requireNonNull(position);
        Objects.requireNonNull(target);
        Objects.requireNonNull(up);
        if (!(fovYRadians > 0f && fovYRadians < (float) Math.PI)) {
            throw new IllegalArgumentException("fovYRadians must be in (0, PI)");
        }
        if (!(near > 0f && far > near)) {
            throw new IllegalArgumentException("Require 0 < near < far");
        }
    }

    /// Returns the perspective projection matrix for the given viewport aspect ratio ({@code width / height}).
    @Override
    public Mat4 projectionMatrix(float aspect) {
        return Mat4.perspective(fovYRadians, Math.max(1e-4f, aspect), near, far);
    }

    /// Casts a ray from the eye through the normalized top-left screen coordinate {@code (normalizedX, normalizedY)}.
    @Override
    public Ray screenToRay(float normalizedX, float normalizedY, float aspect) {
        float safeAspect = Math.max(1e-4f, aspect);
        float ndcX = normalizedX * 2f - 1f;
        float ndcY = 1f - normalizedY * 2f;
        float tanHalf = (float) Math.tan(fovYRadians * 0.5);
        Vec3 forward = target.sub(position).normalized();
        Vec3 right = forward.cross(up).normalized();
        if (right.lengthSquared() < 0.5f) right = Vec3.UNIT_X;
        Vec3 camUp = right.cross(forward).normalized();
        Vec3 dir = forward
                .add(right.scale(ndcX * safeAspect * tanHalf))
                .add(camUp.scale(ndcY * tanHalf))
                .normalized();
        return new Ray(position, dir);
    }
}
