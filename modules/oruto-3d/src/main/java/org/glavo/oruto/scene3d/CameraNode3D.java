package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable scene-attached camera node inheriting parent transforms from the scene graph.
///
/// Follows the right-handed glTF convention where the camera looks along its local {@code -Z} axis with local {@code +Y} up.
@NotNullByDefault
public record CameraNode3D(String id, boolean orthographic, float fovYRadians, float orthoHalfHeight,
                           float near, float far, Transform3D localTransform, boolean visible, boolean pickable,
                           @Nullable Object userData, @Unmodifiable List<Object3D> children) implements Object3D {
    /// Validates clipping bounds and projection parameters and snapshots {@code children} immutably.
    public CameraNode3D {
        Objects.requireNonNull(id);
        Objects.requireNonNull(localTransform);
        if (!(near > 0f && far > near)) {
            throw new IllegalArgumentException("Require 0 < near < far");
        }
        if (orthographic) {
            if (!(orthoHalfHeight > 0f) || !Float.isFinite(orthoHalfHeight)) {
                throw new IllegalArgumentException("orthoHalfHeight must be positive and finite");
            }
        } else {
            if (!(fovYRadians > 0f && fovYRadians < (float) Math.PI)) {
                throw new IllegalArgumentException("fovYRadians must be in (0, PI)");
            }
        }
        children = List.copyOf(children);
    }

    /// Creates a perspective camera node.
    public static CameraNode3D perspective(String id, float fovYRadians, float near, float far, Transform3D transform) {
        return new CameraNode3D(id, false, fovYRadians, 1f, near, far, transform, true, false, null, List.of());
    }

    /// Creates an orthographic camera node.
    public static CameraNode3D orthographic(String id, float halfHeight, float near, float far, Transform3D transform) {
        return new CameraNode3D(id, true, (float) Math.toRadians(45.0), halfHeight, near, far,
                transform, true, false, null, List.of());
    }

    /// Creates a fluent builder for a perspective {@link CameraNode3D}.
    public static Builder builder(String id) {
        return new Builder(Objects.requireNonNull(id));
    }

    /// Materializes a world-space {@link Camera3D} from the node's resolved {@code worldMatrix}.
    public Camera3D toWorldCamera(Mat4 worldMatrix) {
        Objects.requireNonNull(worldMatrix);
        Vec3 eye = worldMatrix.transformPoint(Vec3.ZERO);
        Vec3 forward = worldMatrix.transformDirection(new Vec3(0f, 0f, -1f)).normalized();
        if (forward.lengthSquared() < 0.5f) {
            forward = new Vec3(0f, 0f, -1f);
        }
        Vec3 up = worldMatrix.transformDirection(Vec3.UNIT_Y).normalized();
        if (up.lengthSquared() < 0.5f) {
            up = Vec3.UNIT_Y;
        }
        Vec3 target = eye.add(forward);
        if (orthographic) {
            return new OrthographicCamera(eye, target, up, orthoHalfHeight, near, far);
        }
        return new PerspectiveCamera(eye, target, up, fovYRadians, near, far);
    }

    /// Fluent builder producing immutable {@link CameraNode3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Logical node identifier.
        private final String id;
        /// Orthographic projection toggle.
        private boolean orthographic;
        /// Vertical field of view in radians for perspective cameras.
        private float fovYRadians = (float) Math.toRadians(45.0);
        /// Vertical half-height for orthographic cameras.
        private float orthoHalfHeight = 5f;
        /// Near clip plane distance.
        private float near = 0.1f;
        /// Far clip plane distance.
        private float far = 1000f;
        /// Local TRS transform.
        private Transform3D transform = Transform3D.IDENTITY;
        /// Visibility flag.
        private boolean visible = true;
        /// Pickability flag.
        private boolean pickable;
        /// Optional application payload.
        private @Nullable Object userData;
        /// Accumulated child nodes.
        private final List<Object3D> children = new ArrayList<>();

        /// Starts a builder for {@code id}.
        private Builder(String id) {
            this.id = id;
        }

        /// Selects orthographic or perspective projection.
        public Builder orthographic(boolean value) { this.orthographic = value; return this; }

        /// Sets vertical field of view in radians for perspective cameras.
        public Builder fovYRadians(float value) { this.fovYRadians = value; return this; }

        /// Sets vertical half-height for orthographic cameras.
        public Builder orthoHalfHeight(float value) { this.orthoHalfHeight = value; return this; }

        /// Sets near clip distance.
        public Builder near(float value) { this.near = value; return this; }

        /// Sets far clip distance.
        public Builder far(float value) { this.far = value; return this; }

        /// Sets the local transform.
        public Builder transform(Transform3D value) { this.transform = Objects.requireNonNull(value); return this; }

        /// Sets visibility.
        public Builder visible(boolean value) { this.visible = value; return this; }

        /// Sets pickability.
        public Builder pickable(boolean value) { this.pickable = value; return this; }

        /// Sets optional application payload.
        public Builder userData(@Nullable Object value) { this.userData = value; return this; }

        /// Appends a single child node.
        public Builder child(Object3D node) { this.children.add(Objects.requireNonNull(node)); return this; }

        /// Appends multiple child nodes.
        public Builder children(List<? extends Object3D> nodes) {
            for (Object3D node : Objects.requireNonNull(nodes)) {
                this.children.add(Objects.requireNonNull(node));
            }
            return this;
        }

        /// Builds the immutable {@link CameraNode3D}.
        public CameraNode3D build() {
            return new CameraNode3D(id, orthographic, fovYRadians, orthoHalfHeight, near, far,
                    transform, visible, pickable, userData, children);
        }
    }
}
