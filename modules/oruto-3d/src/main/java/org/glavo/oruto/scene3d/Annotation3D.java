package org.glavo.oruto.scene3d;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable descriptor binding a native 2D Oruto {@link WidgetSpec} overlay to a 3D world point or scene node.
///
/// When {@link #anchorNodeId()} is non-null, {@link #worldPosition()} is interpreted as a local-space offset
/// transformed by that node's resolved world matrix inside the active {@link Scene3D}.
@NotNullByDefault
public record Annotation3D(
        String id,
        Vec3 worldPosition,
        @Nullable String anchorNodeId,
        WidgetSpec content,
        AnchorGravity gravity,
        boolean occludeByDepth,
        float maxVisibleDistance
) {
    /// Distance tolerance avoiding self-occlusion against geometry right at the anchor point.
    private static final float OCCLUSION_EPSILON = 1e-3f;

    /// Validates required non-null components and non-negative finite distance bounds.
    public Annotation3D {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(worldPosition, "worldPosition");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(gravity, "gravity");
        if (!Float.isFinite(maxVisibleDistance) || maxVisibleDistance < 0f) {
            throw new IllegalArgumentException(
                    "maxVisibleDistance must be finite and non-negative: " + maxVisibleDistance);
        }
    }

    /// Creates a world-anchored annotation with {@link AnchorGravity#BOTTOM_CENTER}, no depth occlusion,
    /// and unlimited visibility distance.
    public static Annotation3D of(String id, Vec3 worldPosition, WidgetSpec content) {
        return new Annotation3D(id, worldPosition, null, content, AnchorGravity.BOTTOM_CENTER, false, 0f);
    }

    /// Creates a node-anchored annotation transforming {@code localOffset} through the named node's world matrix.
    public static Annotation3D anchoredToNode(String id, String anchorNodeId, Vec3 localOffset, WidgetSpec content) {
        Objects.requireNonNull(anchorNodeId, "anchorNodeId");
        return new Annotation3D(id, localOffset, anchorNodeId, content, AnchorGravity.BOTTOM_CENTER, false, 0f);
    }

    /// Creates a fluent builder for configuring an {@link Annotation3D}.
    public static Builder builder(String id, WidgetSpec content) {
        return new Builder(Objects.requireNonNull(id, "id"), Objects.requireNonNull(content, "content"));
    }

    /// Resolves the effective world-space anchor coordinate for {@code annotation} inside {@code scene}.
    ///
    /// Searches {@link Scene3D#nodes()} first, then traverses {@link Scene3D#root()} iteratively.
    /// Falls back to {@link #worldPosition()} when unanchored or when the named node is absent.
    public static Vec3 resolveWorldPosition(Annotation3D annotation, Scene3D scene) {
        Objects.requireNonNull(annotation, "annotation");
        Objects.requireNonNull(scene, "scene");
        @Nullable String nodeId = annotation.anchorNodeId();
        if (nodeId == null) {
            return annotation.worldPosition();
        }
        List<Node3D> nodes = scene.nodes();
        for (int i = 0; i < nodes.size(); i++) {
            Node3D node = nodes.get(i);
            if (nodeId.equals(node.id())) {
                return node.transform().transformPoint(annotation.worldPosition());
            }
        }
        @Nullable Group3D root = scene.root();
        if (root != null) {
            @Nullable Mat4 world = findNodeWorldMatrix(root, Mat4.IDENTITY, nodeId);
            if (world != null) {
                return world.transformPoint(annotation.worldPosition());
            }
        }
        return annotation.worldPosition();
    }

    /// Depth-first search returning the composed world matrix for the first node matching {@code targetId}.
    private static @Nullable Mat4 findNodeWorldMatrix(Object3D node, Mat4 parentWorld, String targetId) {
        Mat4 world = parentWorld.multiply(node.localTransform().toMatrix());
        if (targetId.equals(node.id())) {
            return world;
        }
        List<Object3D> children = node.children();
        for (int i = 0; i < children.size(); i++) {
            @Nullable Mat4 found = findNodeWorldMatrix(children.get(i), world, targetId);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /// Projects {@code annotation} into top-left logical viewport coordinates for {@code scene}.
    ///
    /// Marks the projection hidden when behind the camera, outside canonical {@code [-1, 1] x [-1, 1] x [0, 1]}
    /// clip bounds, beyond {@link #maxVisibleDistance()}, or occluded by closer solid geometry when
    /// {@link #occludeByDepth()} is enabled.
    public static ProjectedAnnotation project(
            Annotation3D annotation,
            Scene3D scene,
            float viewportWidth,
            float viewportHeight
    ) {
        Objects.requireNonNull(annotation, "annotation");
        Objects.requireNonNull(scene, "scene");
        Vec3 worldPos = resolveWorldPosition(annotation, scene);
        Camera3D camera = scene.camera();
        float distance = camera.position().distanceTo(worldPos);
        float safeW = Math.max(1f, viewportWidth);
        float safeH = Math.max(1f, viewportHeight);
        float aspect = safeW / safeH;

        Vec4 clip = camera.viewProjectionMatrix(aspect)
                .transformVec4(new Vec4(worldPos.x(), worldPos.y(), worldPos.z(), 1f));
        float clipW = clip.w();
        if (clipW <= 1e-6f || !Float.isFinite(clipW)) {
            return new ProjectedAnnotation(Float.NaN, Float.NaN, Float.NaN, distance, false, false);
        }

        float xNdc = clip.x() / clipW;
        float yNdc = clip.y() / clipW;
        float zNdc = clip.z() / clipW;
        float x = (xNdc * 0.5f + 0.5f) * viewportWidth;
        float y = (0.5f - yNdc * 0.5f) * viewportHeight;

        boolean inBounds = Float.isFinite(xNdc) && Float.isFinite(yNdc) && Float.isFinite(zNdc)
                && zNdc >= 0f && zNdc <= 1f
                && xNdc >= -1f && xNdc <= 1f
                && yNdc >= -1f && yNdc <= 1f;
        boolean inRange = !(annotation.maxVisibleDistance() > 0f && distance > annotation.maxVisibleDistance());
        if (!inBounds || !inRange) {
            return new ProjectedAnnotation(x, y, zNdc, distance, false, false);
        }

        boolean occluded = false;
        if (annotation.occludeByDepth()) {
            occluded = isOccluded(annotation.anchorNodeId(), worldPos, camera, scene, distance);
        }
        return new ProjectedAnnotation(x, y, zNdc, distance, !occluded, occluded);
    }

    /// Casts a BVH-accelerated picking ray toward {@code worldPos} and checks for closer solid geometry.
    private static boolean isOccluded(
            @Nullable String anchorNodeId,
            Vec3 worldPos,
            Camera3D camera,
            Scene3D scene,
            float cameraDistance
    ) {
        Ray ray;
        float targetDistance;
        if (camera instanceof OrthographicCamera) {
            Mat4.CameraBasis basis = Mat4.cameraBasis(camera.position(), camera.target(), camera.up());
            Vec3 forward = basis.back().negate();
            float alongView = worldPos.sub(camera.position()).dot(forward);
            if (!(alongView > OCCLUSION_EPSILON) || !Float.isFinite(alongView)) {
                return false;
            }
            Vec3 origin = worldPos.sub(forward.scale(alongView));
            ray = new Ray(origin, forward);
            targetDistance = alongView;
        } else {
            Vec3 toTarget = worldPos.sub(camera.position());
            if (!(cameraDistance > OCCLUSION_EPSILON) || !Float.isFinite(cameraDistance)) {
                return false;
            }
            ray = new Ray(camera.position(), toTarget);
            targetDistance = cameraDistance;
        }
        @Nullable PickHit3D hit = scene.pick(ray);
        if (hit == null) {
            return false;
        }
        if (anchorNodeId != null && anchorNodeId.equals(hit.node().id())) {
            return false;
        }
        return hit.distance() < targetDistance - OCCLUSION_EPSILON;
    }

    /// Result of projecting an {@link Annotation3D} into logical 2D viewport coordinates.
    @NotNullByDefault
    public record ProjectedAnnotation(
            float x,
            float y,
            float zNdc,
            float distance,
            boolean visible,
            boolean occluded
    ) {}

    /// Fluent builder producing immutable {@link Annotation3D} descriptors.
    @NotNullByDefault
    public static final class Builder {
        /// Annotation identifier.
        private final String id;
        /// Embedded 2D overlay widget description.
        private final WidgetSpec content;
        /// World position or node-local offset.
        private Vec3 worldPosition = Vec3.ZERO;
        /// Optional scene node identifier.
        private @Nullable String anchorNodeId;
        /// Alignment gravity relative to the projected point.
        private AnchorGravity gravity = AnchorGravity.BOTTOM_CENTER;
        /// Whether closer solid geometry hides this annotation.
        private boolean occludeByDepth;
        /// Maximum visible camera distance ({@code 0f} = unlimited).
        private float maxVisibleDistance;

        /// Starts a builder for {@code id} and {@code content}.
        private Builder(String id, WidgetSpec content) {
            this.id = id;
            this.content = content;
        }

        /// Sets the world-space anchor coordinate (clears {@link #anchorNodeId}).
        public Builder worldPosition(Vec3 position) {
            this.worldPosition = Objects.requireNonNull(position, "position");
            this.anchorNodeId = null;
            return this;
        }

        /// Anchors this annotation to {@code nodeId} using {@code localOffset} as a local-space offset.
        public Builder anchoredToNode(String nodeId, Vec3 localOffset) {
            this.anchorNodeId = Objects.requireNonNull(nodeId, "nodeId");
            this.worldPosition = Objects.requireNonNull(localOffset, "localOffset");
            return this;
        }

        /// Sets the 2D alignment gravity relative to the projected anchor point.
        public Builder gravity(AnchorGravity value) {
            this.gravity = Objects.requireNonNull(value, "value");
            return this;
        }

        /// Enables or disables BVH ray depth occlusion testing.
        public Builder occludeByDepth(boolean value) {
            this.occludeByDepth = value;
            return this;
        }

        /// Sets the maximum visible camera distance ({@code 0f} means unlimited).
        public Builder maxVisibleDistance(float value) {
            this.maxVisibleDistance = value;
            return this;
        }

        /// Builds the immutable {@link Annotation3D}.
        public Annotation3D build() {
            return new Annotation3D(id, worldPosition, anchorNodeId, content, gravity,
                    occludeByDepth, maxVisibleDistance);
        }
    }
}
