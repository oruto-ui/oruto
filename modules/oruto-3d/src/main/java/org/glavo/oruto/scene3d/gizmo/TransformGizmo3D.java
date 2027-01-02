package org.glavo.oruto.scene3d.gizmo;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.undo.UndoCommand;
import org.glavo.oruto.core.undo.UndoStack;
import org.glavo.oruto.scene3d.Camera3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.OrthographicCamera;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive 3D transform gizmo supporting {@link GizmoMode#TRANSLATE}, {@link GizmoMode#ROTATE},
/// and {@link GizmoMode#SCALE} with screen-size-invariant handle geometry, exact ray-handle hit-testing,
/// snapping, fine precision, cancel rollback, and atomic {@link UndoStack} commits.
@NotNullByDefault
public final class TransformGizmo3D {
    /// Default target handle span in logical screen pixels.
    public static final float DEFAULT_SCREEN_SPAN_DP = 108f;
    /// Default translation snap increment in world units.
    public static final float DEFAULT_TRANSLATE_SNAP = 0.5f;
    /// Default rotation snap increment in radians (15 degrees).
    public static final float DEFAULT_ROTATE_SNAP_RADIANS = (float) Math.toRadians(15.0);
    /// Default scale snap increment.
    public static final float DEFAULT_SCALE_SNAP = 0.1f;
    /// Default fine-precision multiplier when {@code Shift} is held.
    public static final float DEFAULT_FINE_PRECISION_FACTOR = 0.1f;
    /// Minimum allowed scale component magnitude.
    private static final float MIN_SCALE = 0.01f;

    /// Canonical gizmo X axis color (red).
    private static final Color COLOR_X = Color.srgb(0.92f, 0.25f, 0.25f);
    /// Canonical gizmo Y axis color (green).
    private static final Color COLOR_Y = Color.srgb(0.25f, 0.85f, 0.35f);
    /// Canonical gizmo Z axis color (blue).
    private static final Color COLOR_Z = Color.srgb(0.25f, 0.50f, 0.95f);
    /// Hover and active drag highlight color (yellow).
    private static final Color COLOR_HIGHLIGHT = Color.srgb(1.0f, 0.88f, 0.15f);
    /// Center free-handle color (light neutral).
    private static final Color COLOR_CENTER = Color.srgb(0.95f, 0.95f, 0.98f);
    /// Semi-transparent active rotation arc fill color.
    private static final Color COLOR_ARC = Color.srgb(1.0f, 0.88f, 0.15f, 0.35f);

    /// Normalized handle stem start distance.
    private static final float STEM_START = 0.16f;
    /// Normalized handle stem end distance.
    private static final float STEM_END = 1.0f;
    /// Normalized axis pick distance threshold.
    private static final float AXIS_PICK_RADIUS = 0.12f;
    /// Normalized center free-handle sphere radius.
    private static final float CENTER_RADIUS = 0.14f;
    /// Normalized plane quad inner coordinate.
    private static final float PLANE_MIN = 0.25f;
    /// Normalized plane quad outer coordinate.
    private static final float PLANE_MAX = 0.55f;
    /// Normalized rotation ring radius.
    private static final float RING_RADIUS = 0.90f;
    /// Normalized rotation ring pick band half-width.
    private static final float RING_PICK_BAND = 0.12f;
    /// Segment count for generated rotation rings.
    private static final int RING_SEGMENTS = 48;

    /// Active transformation mode.
    private GizmoMode mode = GizmoMode.TRANSLATE;
    /// Requested coordinate space ({@link GizmoMode#SCALE} always uses {@link GizmoSpace#LOCAL}).
    private GizmoSpace space = GizmoSpace.WORLD;
    /// Current target transform edited by the gizmo.
    private Transform3D targetTransform = Transform3D.IDENTITY;
    /// Desired gizmo handle span in logical pixels regardless of camera zoom.
    private float targetScreenSpanDp = DEFAULT_SCREEN_SPAN_DP;
    /// Snap increment for {@link GizmoMode#TRANSLATE} when {@code Ctrl} is active.
    private float translateSnap = DEFAULT_TRANSLATE_SNAP;
    /// Snap increment in radians for {@link GizmoMode#ROTATE} when {@code Ctrl} is active.
    private float rotateSnapRadians = DEFAULT_ROTATE_SNAP_RADIANS;
    /// Snap increment for {@link GizmoMode#SCALE} when {@code Ctrl} is active.
    private float scaleSnap = DEFAULT_SCALE_SNAP;
    /// Delta multiplier applied when {@code Shift} is active.
    private float finePrecisionFactor = DEFAULT_FINE_PRECISION_FACTOR;

    /// Currently hovered handle axis.
    private GizmoAxis hoveredAxis = GizmoAxis.NONE;
    /// Currently dragged handle axis.
    private GizmoAxis activeAxis = GizmoAxis.NONE;
    /// Whether a drag gesture is currently active.
    private boolean dragging;
    /// Optional live change callback invoked during drag updates and cancel rollback.
    private @Nullable Consumer<Transform3D> onChange;
    /// Optional atomic commit callback invoked on {@link #endDrag()} when transform changed.
    private @Nullable Consumer<Transform3D> onCommit;

    // --- Active drag state ---
    /// Snapshot of {@link #targetTransform} at {@link #beginDrag}.
    private Transform3D startTransform = Transform3D.IDENTITY;
    /// Start transform retained across {@link #endDrag()} so {@link #onCommit} sees the exact {@code before} state.
    private Transform3D lastDragStartTransform = Transform3D.IDENTITY;
    /// Snapshot of the coordinate space active at drag start.
    private GizmoSpace dragSpace = GizmoSpace.WORLD;
    /// Snapshot of the world scale at drag start.
    private float dragWorldScale = 1f;
    /// Snapshot of the active axis direction in world space at drag start.
    private Vec3 dragAxisDir = Vec3.UNIT_X;
    /// Snapshot of the secondary plane basis U axis in world space at drag start.
    private Vec3 dragPlaneU = Vec3.UNIT_X;
    /// Snapshot of the secondary plane basis V axis in world space at drag start.
    private Vec3 dragPlaneV = Vec3.UNIT_Y;
    /// Snapshot of the active drag plane normal in world space at drag start.
    private Vec3 dragPlaneNormal = Vec3.UNIT_Z;
    /// Initial axis line parameter at drag start.
    private float dragStartParam;
    /// Initial plane intersection point at drag start.
    private Vec3 dragStartHit = Vec3.ZERO;
    /// Reference radial unit vector on the active rotation plane at drag start.
    private Vec3 dragRotateRefU = Vec3.UNIT_X;
    /// Orthogonal radial unit vector on the active rotation plane at drag start.
    private Vec3 dragRotateRefV = Vec3.UNIT_Y;
    /// Last raw {@code atan2} angle on the rotation plane for smooth unwrapping across {@code ±π}.
    private float dragLastRawAngle;
    /// Accumulated continuous signed rotation angle in radians before snapping/fine scaling.
    private float dragUnwrappedAngle;
    /// Effective signed rotation angle in radians exposed for arc-sector visual feedback.
    private float activeRotationAngleRadians;

    /// Creates a transform gizmo initialized to {@link GizmoMode#TRANSLATE} in {@link GizmoSpace#WORLD}.
    public TransformGizmo3D() {}

    /// Active gizmo manipulation mode.
    public GizmoMode mode() {
        return mode;
    }

    /// Sets the active gizmo manipulation mode.
    public TransformGizmo3D mode(GizmoMode value) {
        this.mode = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Configured coordinate space.
    public GizmoSpace space() {
        return space;
    }

    /// Sets the configured coordinate space.
    public TransformGizmo3D space(GizmoSpace value) {
        this.space = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Returns the effective coordinate space ({@link GizmoSpace#LOCAL} for {@link GizmoMode#SCALE}).
    public GizmoSpace effectiveSpace() {
        return mode == GizmoMode.SCALE ? GizmoSpace.LOCAL : space;
    }

    /// Current target transform.
    public Transform3D targetTransform() {
        return targetTransform;
    }

    /// Sets the current target transform.
    public TransformGizmo3D targetTransform(Transform3D value) {
        this.targetTransform = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Target gizmo span in logical pixels.
    public float targetScreenSpanDp() {
        return targetScreenSpanDp;
    }

    /// Sets the target gizmo span in logical pixels (must be positive and finite).
    public TransformGizmo3D targetScreenSpanDp(float value) {
        if (!(value > 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("targetScreenSpanDp must be positive and finite: " + value);
        }
        this.targetScreenSpanDp = value;
        return this;
    }

    /// Translation snap increment in world units.
    public float translateSnap() {
        return translateSnap;
    }

    /// Sets the translation snap increment in world units (must be positive and finite).
    public TransformGizmo3D translateSnap(float value) {
        if (!(value > 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("translateSnap must be positive and finite: " + value);
        }
        this.translateSnap = value;
        return this;
    }

    /// Rotation snap increment in radians.
    public float rotateSnapRadians() {
        return rotateSnapRadians;
    }

    /// Sets the rotation snap increment in radians (must be positive and finite).
    public TransformGizmo3D rotateSnapRadians(float value) {
        if (!(value > 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("rotateSnapRadians must be positive and finite: " + value);
        }
        this.rotateSnapRadians = value;
        return this;
    }

    /// Scale snap increment.
    public float scaleSnap() {
        return scaleSnap;
    }

    /// Sets the scale snap increment (must be positive and finite).
    public TransformGizmo3D scaleSnap(float value) {
        if (!(value > 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("scaleSnap must be positive and finite: " + value);
        }
        this.scaleSnap = value;
        return this;
    }

    /// Fine-precision delta multiplier applied when {@code Shift} is active.
    public float finePrecisionFactor() {
        return finePrecisionFactor;
    }

    /// Sets the fine-precision delta multiplier (must be in {@code (0, 1]}).
    public TransformGizmo3D finePrecisionFactor(float value) {
        if (!(value > 0f && value <= 1f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("finePrecisionFactor must be in (0, 1]: " + value);
        }
        this.finePrecisionFactor = value;
        return this;
    }

    /// Currently hovered handle axis.
    public GizmoAxis hoveredAxis() {
        return hoveredAxis;
    }

    /// Sets the currently hovered handle axis.
    public TransformGizmo3D hoveredAxis(GizmoAxis value) {
        this.hoveredAxis = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Currently dragged handle axis, or {@link GizmoAxis#NONE} when idle.
    public GizmoAxis activeAxis() {
        return activeAxis;
    }

    /// Whether a drag gesture is currently in progress.
    public boolean isDragging() {
        return dragging;
    }

    /// Effective signed rotation delta in radians during an active {@link GizmoMode#ROTATE} drag.
    public float activeRotationAngleRadians() {
        return activeRotationAngleRadians;
    }

    /// Transform snapshot captured when the current or most recent drag began.
    public Transform3D dragStartTransform() {
        return dragging ? startTransform : lastDragStartTransform;
    }

    /// Registers a live update callback invoked during {@link #updateDrag} and {@link #cancelDrag}.
    public TransformGizmo3D onChange(@Nullable Consumer<Transform3D> listener) {
        this.onChange = listener;
        return this;
    }

    /// Registers an atomic commit callback invoked on {@link #endDrag()} when the transform changed.
    public TransformGizmo3D onCommit(@Nullable Consumer<Transform3D> listener) {
        this.onCommit = listener;
        return this;
    }

    /// Wires {@link #onCommit(Consumer)} to record atomic {@code before -> after} commands in {@code undoStack}.
    public void bindUndoStack(UndoStack undoStack, String commandName, Consumer<Transform3D> applyTransform) {
        Objects.requireNonNull(undoStack, "undoStack");
        Objects.requireNonNull(commandName, "commandName");
        Objects.requireNonNull(applyTransform, "applyTransform");
        this.onCommit = after -> {
            Transform3D before = lastDragStartTransform;
            if (before.equals(after)) {
                return;
            }
            undoStack.pushApplied(new UndoCommand() {
                @Override
                public String label() {
                    return commandName;
                }

                @Override
                public void undo() {
                    targetTransform = before;
                    applyTransform.accept(before);
                }

                @Override
                public void redo() {
                    targetTransform = after;
                    applyTransform.accept(after);
                }
            });
        };
    }

    /// Computes the world-space scale factor keeping a unit-length handle spanning {@link #targetScreenSpanDp()}
    /// logical pixels on screen regardless of camera distance or projection type.
    public float computeWorldScale(Camera3D camera, float viewportHeightDp) {
        Objects.requireNonNull(camera, "camera");
        float safeHeight = Math.max(1f, viewportHeightDp);
        float worldHeightAtTarget;
        if (camera instanceof PerspectiveCamera persp) {
            float dist = Math.max(1e-3f, camera.position().distanceTo(targetTransform.position()));
            worldHeightAtTarget = 2f * dist * (float) Math.tan(persp.fovYRadians() * 0.5);
        } else if (camera instanceof OrthographicCamera ortho) {
            worldHeightAtTarget = 2f * ortho.halfHeight();
        } else {
            worldHeightAtTarget = 1f;
        }
        return worldHeightAtTarget * (targetScreenSpanDp / safeHeight);
    }

    /// Returns the unit world-space axis vector for {@code axis} in the current {@link #effectiveSpace()}.
    public Vec3 axisDirection(GizmoAxis axis) {
        Vec3 local = localUnitAxis(axis);
        if (effectiveSpace() == GizmoSpace.LOCAL) {
            Vec3 rotated = targetTransform.rotation().rotate(local).normalized();
            return rotated.lengthSquared() > 0.5f ? rotated : local;
        }
        return local;
    }

    /// Returns the canonical unit vector for single-axis constants {@code X}, {@code Y}, or {@code Z}.
    private static Vec3 localUnitAxis(GizmoAxis axis) {
        return switch (axis) {
            case X -> Vec3.UNIT_X;
            case Y -> Vec3.UNIT_Y;
            case Z -> Vec3.UNIT_Z;
            default -> throw new IllegalArgumentException("Expected single axis, got " + axis);
        };
    }

    /// Tests {@code ray} against all active gizmo handles and returns the closest hit axis or {@link GizmoAxis#NONE}.
    public GizmoAxis hitTest(Ray ray, Camera3D camera, float viewportHeightDp) {
        Objects.requireNonNull(ray, "ray");
        Objects.requireNonNull(camera, "camera");
        float s = computeWorldScale(camera, viewportHeightDp);
        Vec3 origin = targetTransform.position();

        // Check the center free-drag sphere first for predictable interaction priority.
        if (distanceRayToPoint(ray, origin) <= CENTER_RADIUS * s) {
            return GizmoAxis.VIEW_FREE;
        }

        Vec3 ax = axisDirection(GizmoAxis.X);
        Vec3 ay = axisDirection(GizmoAxis.Y);
        Vec3 az = axisDirection(GizmoAxis.Z);

        if (mode == GizmoMode.ROTATE) {
            float bestRayT = Float.POSITIVE_INFINITY;
            float bestBandErr = Float.POSITIVE_INFINITY;
            GizmoAxis bestAxis = GizmoAxis.NONE;
            float ringR = RING_RADIUS * s;
            float band = RING_PICK_BAND * s;
            GizmoAxis[] axes = {GizmoAxis.X, GizmoAxis.Y, GizmoAxis.Z};
            Vec3[] normals = {ax, ay, az};
            for (int i = 0; i < 3; i++) {
                float t = intersectPlaneDistance(ray, origin, normals[i]);
                if (!Float.isFinite(t)) continue;
                Vec3 hit = ray.pointAt(t);
                float bandErr = Math.abs(hit.distanceTo(origin) - ringR);
                if (bandErr <= band && (t < bestRayT - 1e-4f || (Math.abs(t - bestRayT) <= 1e-4f && bandErr < bestBandErr))) {
                    bestRayT = t;
                    bestBandErr = bandErr;
                    bestAxis = axes[i];
                }
            }
            return bestAxis;
        }

        GizmoAxis bestAxis = GizmoAxis.NONE;
        float bestRayT = Float.POSITIVE_INFINITY;

        if (mode == GizmoMode.TRANSLATE) {
            float minCoord = (PLANE_MIN - 0.03f) * s;
            float maxCoord = (PLANE_MAX + 0.03f) * s;
            float xyT = testPlaneHandle(ray, origin, ax, ay, az, minCoord, maxCoord, bestRayT);
            if (Float.isFinite(xyT) && xyT < bestRayT) {
                bestRayT = xyT;
                bestAxis = GizmoAxis.XY;
            }
            float xzT = testPlaneHandle(ray, origin, ax, az, ay, minCoord, maxCoord, bestRayT);
            if (Float.isFinite(xzT) && xzT < bestRayT) {
                bestRayT = xzT;
                bestAxis = GizmoAxis.XZ;
            }
            float yzT = testPlaneHandle(ray, origin, ay, az, ax, minCoord, maxCoord, bestRayT);
            if (Float.isFinite(yzT) && yzT < bestRayT) {
                bestRayT = yzT;
                bestAxis = GizmoAxis.YZ;
            }
        }

        float pickRadius = AXIS_PICK_RADIUS * s;
        float segStart = STEM_START * s;
        float segEnd = (STEM_END + 0.08f) * s;
        GizmoAxis[] axes = {GizmoAxis.X, GizmoAxis.Y, GizmoAxis.Z};
        Vec3[] dirs = {ax, ay, az};
        float bestDist = pickRadius;
        GizmoAxis bestLineAxis = GizmoAxis.NONE;
        float bestLineT = Float.POSITIVE_INFINITY;
        for (int i = 0; i < 3; i++) {
            Vec3 p0 = origin.add(dirs[i].scale(segStart));
            Vec3 p1 = origin.add(dirs[i].scale(segEnd));
            float[] hit = raySegmentClosest(ray, p0, p1);
            float rayT = hit[0];
            float dist = hit[1];
            if (dist <= bestDist && rayT >= 0f) {
                if (dist < bestDist - 1e-4f || rayT < bestLineT) {
                    bestDist = dist;
                    bestLineT = rayT;
                    bestLineAxis = axes[i];
                }
            }
        }
        if (bestLineAxis != GizmoAxis.NONE) {
            return bestLineAxis;
        }
        return bestAxis;
    }

    /// Tests a dual-axis plane handle quad and returns the hit distance along {@code ray}, or {@link Float#NaN}.
    private static float testPlaneHandle(
            Ray ray,
            Vec3 origin,
            Vec3 axisU,
            Vec3 axisV,
            Vec3 normal,
            float minCoord,
            float maxCoord,
            float currentBestT
    ) {
        float t = intersectPlaneDistance(ray, origin, normal);
        if (!Float.isFinite(t) || t >= currentBestT) {
            return Float.NaN;
        }
        Vec3 delta = ray.pointAt(t).sub(origin);
        float u = delta.dot(axisU);
        float v = delta.dot(axisV);
        if (u >= minCoord && u <= maxCoord && v >= minCoord && v <= maxCoord) {
            return t;
        }
        return Float.NaN;
    }

    /// Begins an interactive drag if {@code ray} hits a gizmo handle. Returns {@code true} when a drag starts.
    public boolean beginDrag(Ray ray, Camera3D camera, float viewportHeightDp) {
        Objects.requireNonNull(ray, "ray");
        Objects.requireNonNull(camera, "camera");
        GizmoAxis hit = hitTest(ray, camera, viewportHeightDp);
        if (hit == GizmoAxis.NONE) {
            return false;
        }
        this.activeAxis = hit;
        this.hoveredAxis = hit;
        this.dragging = true;
        this.startTransform = targetTransform;
        this.lastDragStartTransform = targetTransform;
        this.dragSpace = effectiveSpace();
        this.dragWorldScale = computeWorldScale(camera, viewportHeightDp);
        this.activeRotationAngleRadians = 0f;
        this.dragUnwrappedAngle = 0f;
        this.dragLastRawAngle = 0f;

        Vec3 origin = startTransform.position();
        Vec3 ax = axisDirection(GizmoAxis.X);
        Vec3 ay = axisDirection(GizmoAxis.Y);
        Vec3 az = axisDirection(GizmoAxis.Z);
        Mat4.CameraBasis camBasis = Mat4.cameraBasis(camera.position(), camera.target(), camera.up());
        Vec3 camForward = camBasis.back().negate();

        if (hit == GizmoAxis.VIEW_FREE) {
            this.dragPlaneNormal = camForward;
            this.dragPlaneU = camBasis.right();
            this.dragPlaneV = camBasis.up();
            @Nullable Vec3 planeHit = intersectPlane(ray, origin, dragPlaneNormal);
            this.dragStartHit = planeHit != null ? planeHit : origin;
            return true;
        }

        if (mode == GizmoMode.ROTATE) {
            this.dragAxisDir = switch (hit) {
                case X -> ax;
                case Y -> ay;
                case Z -> az;
                default -> camForward;
            };
            this.dragPlaneNormal = dragAxisDir;
            @Nullable Vec3 planeHit = intersectPlane(ray, origin, dragPlaneNormal);
            Vec3 ref = planeHit != null ? planeHit.sub(origin).normalized() : Vec3.ZERO;
            if (ref.lengthSquared() < 0.5f) {
                Vec3 fallback = Math.abs(dragAxisDir.y()) < 0.9f ? Vec3.UNIT_Y : Vec3.UNIT_X;
                ref = fallback.cross(dragAxisDir).normalized();
            }
            this.dragRotateRefU = ref;
            this.dragRotateRefV = dragAxisDir.cross(ref).normalized();
            this.dragStartHit = planeHit != null ? planeHit : origin.add(ref.scale(RING_RADIUS * dragWorldScale));
            return true;
        }

        if (hit == GizmoAxis.XY || hit == GizmoAxis.XZ || hit == GizmoAxis.YZ) {
            switch (hit) {
                case XY -> {
                    dragPlaneU = ax;
                    dragPlaneV = ay;
                    dragPlaneNormal = az;
                }
                case XZ -> {
                    dragPlaneU = ax;
                    dragPlaneV = az;
                    dragPlaneNormal = ay;
                }
                default -> {
                    dragPlaneU = ay;
                    dragPlaneV = az;
                    dragPlaneNormal = ax;
                }
            }
            @Nullable Vec3 planeHit = intersectPlane(ray, origin, dragPlaneNormal);
            this.dragStartHit = planeHit != null ? planeHit : origin;
            return true;
        }

        this.dragAxisDir = switch (hit) {
            case X -> ax;
            case Y -> ay;
            default -> az;
        };
        @Nullable Float param = closestAxisParam(ray, origin, dragAxisDir);
        this.dragStartParam = param != null ? param : 0f;
        return true;
    }

    /// Updates the target transform from the latest pointer {@code ray} while dragging.
    ///
    /// Applies {@link #finePrecisionFactor()} when {@code shiftFine} is {@code true}, and rounds deltas
    /// to the active snap increment when {@code ctrlSnap} is {@code true}.
    public Transform3D updateDrag(Ray ray, Camera3D camera, boolean ctrlSnap, boolean shiftFine) {
        Objects.requireNonNull(ray, "ray");
        Objects.requireNonNull(camera, "camera");
        if (!dragging || activeAxis == GizmoAxis.NONE) {
            return targetTransform;
        }

        Vec3 origin = startTransform.position();
        Transform3D next = switch (mode) {
            case TRANSLATE -> computeTranslateUpdate(ray, origin, ctrlSnap, shiftFine);
            case ROTATE -> computeRotateUpdate(ray, origin, ctrlSnap, shiftFine);
            case SCALE -> computeScaleUpdate(ray, origin, ctrlSnap, shiftFine);
        };

        this.targetTransform = next;
        @Nullable Consumer<Transform3D> listener = onChange;
        if (listener != null) {
            listener.accept(next);
        }
        return next;
    }

    /// Computes updated translation transform during drag.
    private Transform3D computeTranslateUpdate(Ray ray, Vec3 origin, boolean ctrlSnap, boolean shiftFine) {
        if (activeAxis == GizmoAxis.X || activeAxis == GizmoAxis.Y || activeAxis == GizmoAxis.Z) {
            @Nullable Float param = closestAxisParam(ray, origin, dragAxisDir);
            if (param == null) {
                return targetTransform;
            }
            float delta = param - dragStartParam;
            if (shiftFine) {
                delta *= finePrecisionFactor;
            }
            if (ctrlSnap) {
                delta = snapValue(delta, translateSnap);
            }
            Vec3 newPos = origin.add(dragAxisDir.scale(delta));
            return new Transform3D(newPos, startTransform.rotation(), startTransform.scale());
        }

        @Nullable Vec3 hit = intersectPlane(ray, origin, dragPlaneNormal);
        if (hit == null) {
            return targetTransform;
        }
        Vec3 deltaVec = hit.sub(dragStartHit);
        float du = deltaVec.dot(dragPlaneU);
        float dv = deltaVec.dot(dragPlaneV);
        if (shiftFine) {
            du *= finePrecisionFactor;
            dv *= finePrecisionFactor;
        }
        if (ctrlSnap) {
            du = snapValue(du, translateSnap);
            dv = snapValue(dv, translateSnap);
        }
        Vec3 newPos = origin.add(dragPlaneU.scale(du)).add(dragPlaneV.scale(dv));
        return new Transform3D(newPos, startTransform.rotation(), startTransform.scale());
    }

    /// Computes updated rotation transform during drag with continuous angle unwrapping across {@code ±π}.
    private Transform3D computeRotateUpdate(Ray ray, Vec3 origin, boolean ctrlSnap, boolean shiftFine) {
        @Nullable Vec3 hit = intersectPlane(ray, origin, dragPlaneNormal);
        if (hit == null) {
            return targetTransform;
        }
        Vec3 v = hit.sub(origin);
        if (v.lengthSquared() < 1e-6f) {
            return targetTransform;
        }
        float rawAngle = (float) Math.atan2(v.dot(dragRotateRefV), v.dot(dragRotateRefU));
        float step = rawAngle - dragLastRawAngle;
        while (step > (float) Math.PI) step -= (float) (Math.PI * 2.0);
        while (step < -(float) Math.PI) step += (float) (Math.PI * 2.0);
        dragLastRawAngle = rawAngle;
        dragUnwrappedAngle += step;

        float delta = dragUnwrappedAngle;
        if (shiftFine) {
            delta *= finePrecisionFactor;
        }
        if (ctrlSnap) {
            delta = snapValue(delta, rotateSnapRadians);
        }
        activeRotationAngleRadians = delta;

        Quat nextRot;
        if (dragSpace == GizmoSpace.LOCAL && (activeAxis == GizmoAxis.X || activeAxis == GizmoAxis.Y || activeAxis == GizmoAxis.Z)) {
            nextRot = startTransform.rotation().multiply(Quat.fromAxisAngle(localUnitAxis(activeAxis), delta)).normalized();
        } else {
            nextRot = Quat.fromAxisAngle(dragAxisDir, delta).multiply(startTransform.rotation()).normalized();
        }
        return new Transform3D(startTransform.position(), nextRot, startTransform.scale());
    }

    /// Computes updated scale transform during drag, clamping components away from zero.
    private Transform3D computeScaleUpdate(Ray ray, Vec3 origin, boolean ctrlSnap, boolean shiftFine) {
        Vec3 startScale = startTransform.scale();
        float invScale = 1f / Math.max(1e-4f, dragWorldScale);

        if (activeAxis == GizmoAxis.VIEW_FREE) {
            @Nullable Vec3 hit = intersectPlane(ray, origin, dragPlaneNormal);
            if (hit == null) {
                return targetTransform;
            }
            Vec3 deltaVec = hit.sub(dragStartHit);
            float delta = (deltaVec.dot(dragPlaneU) + deltaVec.dot(dragPlaneV)) * invScale;
            if (shiftFine) {
                delta *= finePrecisionFactor;
            }
            if (ctrlSnap) {
                delta = snapValue(delta, scaleSnap);
            }
            Vec3 nextScale = new Vec3(
                    Math.max(MIN_SCALE, startScale.x() + delta),
                    Math.max(MIN_SCALE, startScale.y() + delta),
                    Math.max(MIN_SCALE, startScale.z() + delta));
            return new Transform3D(startTransform.position(), startTransform.rotation(), nextScale);
        }

        @Nullable Float param = closestAxisParam(ray, origin, dragAxisDir);
        if (param == null) {
            return targetTransform;
        }
        float delta = (param - dragStartParam) * invScale;
        if (shiftFine) {
            delta *= finePrecisionFactor;
        }
        if (ctrlSnap) {
            delta = snapValue(delta, scaleSnap);
        }
        Vec3 nextScale = switch (activeAxis) {
            case X -> new Vec3(Math.max(MIN_SCALE, startScale.x() + delta), startScale.y(), startScale.z());
            case Y -> new Vec3(startScale.x(), Math.max(MIN_SCALE, startScale.y() + delta), startScale.z());
            case Z -> new Vec3(startScale.x(), startScale.y(), Math.max(MIN_SCALE, startScale.z() + delta));
            default -> startScale;
        };
        return new Transform3D(startTransform.position(), startTransform.rotation(), nextScale);
    }

    /// Cancels the active drag, restores {@link #dragStartTransform()}, notifies {@link #onChange},
    /// and deliberately skips {@link #onCommit}.
    public Transform3D cancelDrag() {
        if (!dragging) {
            return targetTransform;
        }
        Transform3D restored = startTransform;
        this.targetTransform = restored;
        this.dragging = false;
        this.activeAxis = GizmoAxis.NONE;
        this.activeRotationAngleRadians = 0f;
        @Nullable Consumer<Transform3D> listener = onChange;
        if (listener != null) {
            listener.accept(restored);
        }
        return restored;
    }

    /// Finishes the active drag and invokes {@link #onCommit} once only if the transform changed.
    public Transform3D endDrag() {
        if (!dragging) {
            return targetTransform;
        }
        Transform3D before = startTransform;
        Transform3D after = targetTransform;
        this.lastDragStartTransform = before;
        this.dragging = false;
        this.activeAxis = GizmoAxis.NONE;
        this.activeRotationAngleRadians = 0f;
        if (!before.equals(after)) {
            @Nullable Consumer<Transform3D> listener = onCommit;
            if (listener != null) {
                listener.accept(after);
            }
        }
        return after;
    }

    /// Generates screen-size-invariant non-pickable {@link Node3D} overlay geometry for the current gizmo state.
    public @Unmodifiable List<Node3D> buildOverlayNodes(Camera3D camera, float viewportHeightDp) {
        Objects.requireNonNull(camera, "camera");
        float s = computeWorldScale(camera, viewportHeightDp);
        Vec3 origin = targetTransform.position();
        Quat basisRot = effectiveSpace() == GizmoSpace.LOCAL ? targetTransform.rotation() : Quat.IDENTITY;
        List<Node3D> nodes = new ArrayList<>(12);

        Color cx = axisColor(GizmoAxis.X, COLOR_X);
        Color cy = axisColor(GizmoAxis.Y, COLOR_Y);
        Color cz = axisColor(GizmoAxis.Z, COLOR_Z);
        Color centerColor = axisColor(GizmoAxis.VIEW_FREE, COLOR_CENTER);

        nodes.add(Node3D.helper("gizmo-center",
                Primitives3D.box(CENTER_RADIUS * 1.4f * s, CENTER_RADIUS * 1.4f * s, CENTER_RADIUS * 1.4f * s, centerColor),
                unlitMaterial(centerColor, false),
                Mat4.trs(origin, basisRot, Vec3.ONE)));

        if (mode == GizmoMode.ROTATE) {
            nodes.add(Node3D.helper("gizmo-ring-x",
                    buildRingMesh(RING_RADIUS * s, Vec3.UNIT_X, cx),
                    unlitMaterial(cx, false),
                    Mat4.trs(origin, basisRot, Vec3.ONE)));
            nodes.add(Node3D.helper("gizmo-ring-y",
                    buildRingMesh(RING_RADIUS * s, Vec3.UNIT_Y, cy),
                    unlitMaterial(cy, false),
                    Mat4.trs(origin, basisRot, Vec3.ONE)));
            nodes.add(Node3D.helper("gizmo-ring-z",
                    buildRingMesh(RING_RADIUS * s, Vec3.UNIT_Z, cz),
                    unlitMaterial(cz, false),
                    Mat4.trs(origin, basisRot, Vec3.ONE)));

            if (dragging && Math.abs(activeRotationAngleRadians) > 1e-4f) {
                Mesh3D arc = buildRotationArcMesh(origin, RING_RADIUS * s, dragRotateRefU, dragRotateRefV,
                        activeRotationAngleRadians, COLOR_ARC);
                nodes.add(Node3D.helper("gizmo-rotate-arc", arc, unlitMaterial(COLOR_ARC, true), Mat4.IDENTITY));
            }
            return List.copyOf(nodes);
        }

        addAxisHandle(nodes, "x", origin, basisRot, GizmoAxis.X, cx, s, mode == GizmoMode.SCALE);
        addAxisHandle(nodes, "y", origin, basisRot, GizmoAxis.Y, cy, s, mode == GizmoMode.SCALE);
        addAxisHandle(nodes, "z", origin, basisRot, GizmoAxis.Z, cz, s, mode == GizmoMode.SCALE);

        if (mode == GizmoMode.TRANSLATE) {
            nodes.add(buildPlaneQuadNode("gizmo-plane-xy", origin, basisRot, Vec3.UNIT_X, Vec3.UNIT_Y,
                    axisColor(GizmoAxis.XY, Color.srgb(COLOR_Z.c0(), COLOR_Z.c1(), COLOR_Z.c2(), 0.35f)), s));
            nodes.add(buildPlaneQuadNode("gizmo-plane-xz", origin, basisRot, Vec3.UNIT_X, Vec3.UNIT_Z,
                    axisColor(GizmoAxis.XZ, Color.srgb(COLOR_Y.c0(), COLOR_Y.c1(), COLOR_Y.c2(), 0.35f)), s));
            nodes.add(buildPlaneQuadNode("gizmo-plane-yz", origin, basisRot, Vec3.UNIT_Y, Vec3.UNIT_Z,
                    axisColor(GizmoAxis.YZ, Color.srgb(COLOR_X.c0(), COLOR_X.c1(), COLOR_X.c2(), 0.35f)), s));
        }

        return List.copyOf(nodes);
    }

    /// Appends a single axis stem and arrow cone or scale tip cube.
    private static void addAxisHandle(
            List<Node3D> nodes,
            String name,
            Vec3 origin,
            Quat basisRot,
            GizmoAxis axis,
            Color color,
            float s,
            boolean scaleTip
    ) {
        float stemLen = (STEM_END - STEM_START - 0.14f) * s;
        float stemRadius = 0.022f * s;
        float tipSize = 0.14f * s;
        Quat align = switch (axis) {
            case X -> Quat.fromAxisAngle(Vec3.UNIT_Z, (float) (-Math.PI * 0.5));
            case Z -> Quat.fromAxisAngle(Vec3.UNIT_X, (float) (Math.PI * 0.5));
            default -> Quat.IDENTITY;
        };
        Quat worldRot = basisRot.multiply(align).normalized();
        Vec3 localDir = localUnitAxis(axis);
        Vec3 worldDir = basisRot.rotate(localDir).normalized();
        Vec3 stemCenter = origin.add(worldDir.scale((STEM_START * s) + stemLen * 0.5f));
        Vec3 tipCenter = origin.add(worldDir.scale((STEM_END - 0.07f) * s));

        nodes.add(Node3D.helper("gizmo-stem-" + name,
                Primitives3D.cylinder(stemRadius, stemRadius, stemLen, 10, true, color),
                unlitMaterial(color, false),
                Mat4.trs(stemCenter, worldRot, Vec3.ONE)));

        Mesh3D tipMesh = scaleTip
                ? Primitives3D.box(tipSize, tipSize, tipSize, color)
                : Primitives3D.cylinder(0f, tipSize * 0.45f, tipSize, 12, true, color);
        nodes.add(Node3D.helper("gizmo-tip-" + name,
                tipMesh,
                unlitMaterial(color, false),
                Mat4.trs(tipCenter, worldRot, Vec3.ONE)));
    }

    /// Builds a semi-transparent dual-axis translation plane quad node.
    private static Node3D buildPlaneQuadNode(
            String id,
            Vec3 origin,
            Quat basisRot,
            Vec3 axisU,
            Vec3 axisV,
            Color color,
            float s
    ) {
        Vec3 n = axisU.cross(axisV).normalized();
        float lo = PLANE_MIN * s;
        float hi = PLANE_MAX * s;
        Mesh3D.Builder b = Mesh3D.builder(GPUTopology.TRIANGLES);
        int i0 = b.vertex(axisU.scale(lo).add(axisV.scale(lo)), n, 0f, 0f, color);
        int i1 = b.vertex(axisU.scale(hi).add(axisV.scale(lo)), n, 1f, 0f, color);
        int i2 = b.vertex(axisU.scale(hi).add(axisV.scale(hi)), n, 1f, 1f, color);
        int i3 = b.vertex(axisU.scale(lo).add(axisV.scale(hi)), n, 0f, 1f, color);
        b.quad(i0, i1, i2, i3);
        return Node3D.helper(id, b.build(), unlitMaterial(color, true), Mat4.trs(origin, basisRot, Vec3.ONE));
    }

    /// Builds a circular line ring mesh centered at the origin in the plane perpendicular to {@code normal}.
    private static Mesh3D buildRingMesh(float radius, Vec3 normal, Color color) {
        Vec3 ref = Math.abs(normal.y()) < 0.9f ? Vec3.UNIT_Y : Vec3.UNIT_X;
        Vec3 u = ref.cross(normal).normalized();
        Vec3 v = normal.cross(u).normalized();
        Mesh3D.Builder b = Mesh3D.builder(GPUTopology.LINES);
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a = (i * Math.PI * 2.0) / RING_SEGMENTS;
            Vec3 p = u.scale((float) Math.cos(a) * radius).add(v.scale((float) Math.sin(a) * radius));
            b.vertex(p, normal, (float) i / RING_SEGMENTS, 0f, color);
        }
        for (int i = 0; i < RING_SEGMENTS; i++) {
            b.line(i, (i + 1) % RING_SEGMENTS);
        }
        return b.build();
    }

    /// Builds a triangle-fan arc sector visualizing the signed rotation delta during a {@link GizmoMode#ROTATE} drag.
    private static Mesh3D buildRotationArcMesh(
            Vec3 origin,
            float radius,
            Vec3 refU,
            Vec3 refV,
            float angleRadians,
            Color color
    ) {
        int segments = Math.max(4, Math.min(64, (int) Math.ceil(Math.abs(angleRadians) / (Math.PI / 24.0))));
        Vec3 normal = refU.cross(refV).normalized();
        Mesh3D.Builder b = Mesh3D.builder(GPUTopology.TRIANGLES);
        int center = b.vertex(origin, normal, 0.5f, 0.5f, color);
        for (int i = 0; i <= segments; i++) {
            float a = angleRadians * ((float) i / segments);
            Vec3 p = origin.add(refU.scale((float) Math.cos(a) * radius)).add(refV.scale((float) Math.sin(a) * radius));
            b.vertex(p, normal, 0.5f, 0.5f, color);
        }
        for (int i = 0; i < segments; i++) {
            if (angleRadians >= 0f) {
                b.triangle(center, center + 1 + i, center + 2 + i);
            } else {
                b.triangle(center, center + 2 + i, center + 1 + i);
            }
        }
        return b.build();
    }

    /// Selects the highlight color when {@code axis} is active or hovered.
    private Color axisColor(GizmoAxis axis, Color base) {
        if (activeAxis == axis || (!dragging && hoveredAxis == axis)) {
            return COLOR_HIGHLIGHT;
        }
        return base;
    }

    /// Creates an unlit double-sided material for gizmo overlay nodes.
    private static Material3D unlitMaterial(Color color, boolean transparent) {
        return Material3D.builder()
                .lit(false)
                .baseColor(color)
                .cullMode(GPUCullMode.NONE)
                .transparent(transparent)
                .build();
    }

    /// Rounds {@code value} to the nearest multiple of {@code step}.
    private static float snapValue(float value, float step) {
        return Math.round(value / step) * step;
    }

    /// Computes the parameter {@code t} along {@code lineOrigin + lineDir * t} closest to {@code ray}, or {@code null}.
    private static @Nullable Float closestAxisParam(Ray ray, Vec3 lineOrigin, Vec3 lineDir) {
        Vec3 w0 = lineOrigin.sub(ray.origin());
        float b = lineDir.dot(ray.direction());
        float d = lineDir.dot(w0);
        float e = ray.direction().dot(w0);
        float denom = 1f - b * b;
        if (Math.abs(denom) < 1e-5f || !Float.isFinite(denom)) {
            return null;
        }
        float t = (b * e - d) / denom;
        return Float.isFinite(t) ? t : null;
    }

    /// Intersects {@code ray} with the plane {@code (planeOrigin, planeNormal)} and returns the distance {@code t},
    /// or {@link Float#NaN} when parallel or behind the ray origin.
    private static float intersectPlaneDistance(Ray ray, Vec3 planeOrigin, Vec3 planeNormal) {
        float denom = planeNormal.dot(ray.direction());
        if (Math.abs(denom) < 1e-5f) {
            return Float.NaN;
        }
        float t = planeOrigin.sub(ray.origin()).dot(planeNormal) / denom;
        return t >= 0f && Float.isFinite(t) ? t : Float.NaN;
    }

    /// Intersects {@code ray} with the plane {@code (planeOrigin, planeNormal)} and returns the hit point, or {@code null}.
    private static @Nullable Vec3 intersectPlane(Ray ray, Vec3 planeOrigin, Vec3 planeNormal) {
        float t = intersectPlaneDistance(ray, planeOrigin, planeNormal);
        return Float.isFinite(t) ? ray.pointAt(t) : null;
    }

    /// Computes the shortest distance from {@code point} to the forward half-line {@code ray}.
    private static float distanceRayToPoint(Ray ray, Vec3 point) {
        Vec3 toPoint = point.sub(ray.origin());
        float t = Math.max(0f, toPoint.dot(ray.direction()));
        return ray.pointAt(t).distanceTo(point);
    }

    /// Computes {@code [rayT, distance]} between {@code ray} and finite segment {@code [p0, p1]}.
    private static float[] raySegmentClosest(Ray ray, Vec3 p0, Vec3 p1) {
        Vec3 seg = p1.sub(p0);
        float segLenSq = seg.lengthSquared();
        if (segLenSq < 1e-10f) {
            Vec3 toP0 = p0.sub(ray.origin());
            float rayT = Math.max(0f, toP0.dot(ray.direction()));
            return new float[] {rayT, ray.pointAt(rayT).distanceTo(p0)};
        }
        Vec3 w0 = ray.origin().sub(p0);
        float b = ray.direction().dot(seg);
        float d = ray.direction().dot(w0);
        float e = seg.dot(w0);
        float denom = segLenSq - b * b;

        float segU;
        if (Math.abs(denom) < 1e-6f) {
            segU = Math.clamp(e / segLenSq, 0f, 1f);
        } else {
            segU = Math.clamp((e - b * d) / denom, 0f, 1f);
        }
        Vec3 segPt = p0.add(seg.scale(segU));
        float rayT = Math.max(0f, segPt.sub(ray.origin()).dot(ray.direction()));
        Vec3 rayPt = ray.pointAt(rayT);
        // Refine segment projection once against the clamped ray point for accurate endpoints.
        segU = Math.clamp(rayPt.sub(p0).dot(seg) / segLenSq, 0f, 1f);
        segPt = p0.add(seg.scale(segU));
        return new float[] {rayT, rayPt.distanceTo(segPt)};
    }
}
