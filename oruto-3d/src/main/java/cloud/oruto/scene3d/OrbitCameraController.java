package cloud.oruto.scene3d;

import cloud.oruto.scene3d.math.Aabb;
import cloud.oruto.scene3d.math.Vec3;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Stateful spherical orbit camera controller emitting immutable {@link PerspectiveCamera} snapshots.
@SuppressWarnings("exports")
@NotNullByDefault
public final class OrbitCameraController {
    /// Minimum allowed elevation angle (~-88.8 degrees).
    public static final float MIN_ELEVATION = -1.55f;
    /// Maximum allowed elevation angle (~+88.8 degrees).
    public static final float MAX_ELEVATION = 1.55f;

    /// Initial target restored on {@link #reset()}.
    private final Vec3 initialTarget;
    /// Initial orbit distance restored on {@link #reset()}.
    private final float initialDistance;
    /// Initial azimuth angle restored on {@link #reset()}.
    private final float initialAzimuth;
    /// Initial elevation angle restored on {@link #reset()}.
    private final float initialElevation;
    /// Initial vertical field of view in degrees restored on {@link #reset()}.
    private final float initialFovYDegrees;

    /// Current look-at target.
    private Vec3 target;
    /// Current orbit radius.
    private float distance;
    /// Minimum allowed orbit radius.
    private float minDistance = 0.4f;
    /// Maximum allowed orbit radius.
    private float maxDistance = 120f;
    /// Horizontal angle in radians around +Y (0 places eye on +Z).
    private float azimuthRad;
    /// Vertical angle in radians above the XZ plane.
    private float elevationRad;
    /// Vertical field of view in degrees.
    private float fovYDegrees;
    /// Near clipping plane distance.
    private float near = 0.1f;
    /// Far clipping plane distance.
    private float far = 200f;

    /// Creates an orbit controller with sensible studio framing.
    public OrbitCameraController() {
        this(Vec3.ZERO, 6.2f, 0.62f, 0.42f, 45f);
    }

    /// Creates an orbit controller with explicit initial parameters.
    public OrbitCameraController(Vec3 target, float distance, float azimuthRad, float elevationRad, float fovYDegrees) {
        this.initialTarget = Objects.requireNonNull(target);
        this.initialDistance = Math.max(0.1f, distance);
        this.initialAzimuth = azimuthRad;
        this.initialElevation = Math.clamp(elevationRad, MIN_ELEVATION, MAX_ELEVATION);
        this.initialFovYDegrees = Math.clamp(fovYDegrees, 5f, 120f);
        this.target = initialTarget;
        this.distance = initialDistance;
        this.azimuthRad = initialAzimuth;
        this.elevationRad = initialElevation;
        this.fovYDegrees = initialFovYDegrees;
    }

    /// Current look target.
    public Vec3 target() { return target; }

    /// Sets the look target.
    public OrbitCameraController target(Vec3 value) { this.target = Objects.requireNonNull(value); return this; }

    /// Current orbit radius.
    public float distance() { return distance; }

    /// Sets the clamped orbit radius.
    public OrbitCameraController distance(float value) {
        this.distance = Math.clamp(value, minDistance, maxDistance);
        return this;
    }

    /// Sets allowed orbit distance bounds.
    public OrbitCameraController distanceBounds(float min, float max) {
        this.minDistance = Math.max(0.05f, min);
        this.maxDistance = Math.max(this.minDistance, max);
        this.distance = Math.clamp(this.distance, this.minDistance, this.maxDistance);
        return this;
    }

    /// Current azimuth angle in radians.
    public float azimuthRad() { return azimuthRad; }

    /// Sets azimuth angle in radians.
    public OrbitCameraController azimuthRad(float value) { this.azimuthRad = value; return this; }

    /// Current elevation angle in radians.
    public float elevationRad() { return elevationRad; }

    /// Sets elevation angle clamped within [{@value #MIN_ELEVATION}, {@value #MAX_ELEVATION}].
    public OrbitCameraController elevationRad(float value) {
        this.elevationRad = Math.clamp(value, MIN_ELEVATION, MAX_ELEVATION);
        return this;
    }

    /// Current vertical FOV in degrees.
    public float fovYDegrees() { return fovYDegrees; }

    /// Sets vertical FOV in degrees clamped to {@code [5, 120]}.
    public OrbitCameraController fovYDegrees(float value) {
        this.fovYDegrees = Math.clamp(value, 5f, 120f);
        return this;
    }

    /// Sets clip plane distances.
    public OrbitCameraController clipPlanes(float near, float far) {
        if (!(near > 0f && far > near)) throw new IllegalArgumentException("Require 0 < near < far");
        this.near = near;
        this.far = far;
        return this;
    }

    /// Orbits horizontally and vertically by pointer pixel deltas.
    public void orbit(float deltaX, float deltaY, float sensitivity) {
        azimuthRad -= deltaX * sensitivity;
        elevationRad = Math.clamp(elevationRad + deltaY * sensitivity, MIN_ELEVATION, MAX_ELEVATION);
    }

    /// Pans the target parallel to the active camera plane proportional to distance.
    public void pan(float deltaX, float deltaY, float viewportWidth, float viewportHeight) {
        float h = Math.max(1f, viewportHeight);
        float worldHeight = 2f * distance * (float) Math.tan(Math.toRadians(fovYDegrees * 0.5));
        float worldPerPx = worldHeight / h;
        PerspectiveCamera cam = camera();
        Vec3 forward = cam.target().sub(cam.position()).normalized();
        Vec3 right = forward.cross(Vec3.UNIT_Y).normalized();
        if (right.lengthSquared() < 0.5f) right = Vec3.UNIT_X;
        Vec3 up = right.cross(forward).normalized();
        target = target.add(right.scale(-deltaX * worldPerPx)).add(up.scale(deltaY * worldPerPx));
    }

    /// Scales orbit distance by {@code factor} (values {@code < 1} zoom in).
    public void zoom(float factor) {
        if (!(factor > 0f) || !Float.isFinite(factor)) return;
        distance = Math.clamp(distance * factor, minDistance, maxDistance);
    }

    /// Frames the supplied world-space bounds with padding.
    public void fitBounds(Aabb bounds, float paddingFactor) {
        if (bounds.isEmpty()) return;
        target = bounds.center();
        float radius = Math.max(0.1f, bounds.radius());
        double sinHalf = Math.sin(Math.toRadians(fovYDegrees * 0.5));
        float fit = (float) (radius / Math.max(0.05, sinHalf)) * Math.max(1f, paddingFactor);
        distance = Math.clamp(fit, minDistance, maxDistance);
    }

    /// Restores initial target, distance, angles, and FOV.
    public void reset() {
        target = initialTarget;
        distance = initialDistance;
        azimuthRad = initialAzimuth;
        elevationRad = initialElevation;
        fovYDegrees = initialFovYDegrees;
    }

    /// Computes an immutable {@link PerspectiveCamera} snapshot from the current orbit state.
    public PerspectiveCamera camera() {
        float cosE = (float) Math.cos(elevationRad);
        float sinE = (float) Math.sin(elevationRad);
        float sinA = (float) Math.sin(azimuthRad);
        float cosA = (float) Math.cos(azimuthRad);
        Vec3 eye = new Vec3(
                target.x() + distance * cosE * sinA,
                target.y() + distance * sinE,
                target.z() + distance * cosE * cosA);
        return new PerspectiveCamera(eye, target, Vec3.UNIT_Y,
                (float) Math.toRadians(fovYDegrees), near, far);
    }
}
