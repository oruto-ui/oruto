package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;

/// Ergonomic 3D camera controller supporting exponential damping, canonical view transitions,
/// bounding-box framing, Perspective/Orthographic projection toggling with preserved apparent scale,
/// and both {@link CameraControlMode#ORBIT} and {@link CameraControlMode#FLY} navigation.
@NotNullByDefault
public final class CameraControls3D {
    /// Default exponential damping factor calibrated for 60 Hz frame steps.
    public static final float DEFAULT_DAMPING_FACTOR = 0.12f;
    /// Minimum allowed angular/linear settling tolerance.
    private static final float SETTLE_EPSILON = 1e-4f;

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

    /// Active navigation mode.
    private CameraControlMode mode = CameraControlMode.ORBIT;
    /// Whether orthographic projection is active instead of perspective.
    private boolean orthographic;
    /// Whether exponential damping is enabled for orbit, pan, zoom, and preset transitions.
    private boolean damping = true;
    /// Per-60Hz-frame exponential smoothing factor in {@code (0, 1]}.
    private float dampingFactor = DEFAULT_DAMPING_FACTOR;

    /// Minimum allowed orbit distance.
    private float minDistance = 0.4f;
    /// Maximum allowed orbit distance.
    private float maxDistance = 120f;
    /// Vertical field of view in degrees.
    private float fovYDegrees;
    /// Near clipping plane distance.
    private float near = 0.1f;
    /// Far clipping plane distance.
    private float far = 200f;

    // --- Current interpolated state ---
    /// Current look-at target.
    private Vec3 target;
    /// Current orbit radius.
    private float distance;
    /// Current azimuth angle in radians around {@code +Y}.
    private float azimuthRad;
    /// Current elevation angle in radians above the {@code XZ} plane.
    private float elevationRad;
    /// Current orthographic frustum half-height in world units.
    private float orthoHalfHeight;

    // --- Goal state approached during damped stepping ---
    /// Goal look-at target.
    private Vec3 goalTarget;
    /// Goal orbit radius.
    private float goalDistance;
    /// Goal azimuth angle in radians.
    private float goalAzimuthRad;
    /// Goal elevation angle in radians.
    private float goalElevationRad;
    /// Goal orthographic frustum half-height.
    private float goalOrthoHalfHeight;

    /// Creates camera controls with default studio framing.
    public CameraControls3D() {
        this(Vec3.ZERO, 6.2f, 0.62f, 0.42f, 45f);
    }

    /// Creates camera controls initialized from an existing {@link OrbitCameraController}.
    public CameraControls3D(OrbitCameraController controller) {
        this(
                Objects.requireNonNull(controller, "controller").target(),
                controller.distance(),
                controller.azimuthRad(),
                controller.elevationRad(),
                controller.fovYDegrees()
        );
    }

    /// Creates camera controls with explicit initial spherical framing.
    public CameraControls3D(Vec3 target, float distance, float azimuthRad, float elevationRad, float fovYDegrees) {
        this.initialTarget = Objects.requireNonNull(target, "target");
        this.initialDistance = Math.max(0.1f, distance);
        this.initialAzimuth = azimuthRad;
        this.initialElevation = Math.clamp(elevationRad,
                OrbitCameraController.MIN_ELEVATION, OrbitCameraController.MAX_ELEVATION);
        this.initialFovYDegrees = Math.clamp(fovYDegrees, 5f, 120f);
        this.fovYDegrees = this.initialFovYDegrees;

        this.target = initialTarget;
        this.distance = initialDistance;
        this.azimuthRad = initialAzimuth;
        this.elevationRad = initialElevation;
        this.orthoHalfHeight = computeOrthoHalfHeight(initialDistance, initialFovYDegrees);

        this.goalTarget = target;
        this.goalDistance = distance;
        this.goalAzimuthRad = azimuthRad;
        this.goalElevationRad = elevationRad;
        this.goalOrthoHalfHeight = orthoHalfHeight;
    }

    /// Active navigation mode ({@link CameraControlMode#ORBIT} or {@link CameraControlMode#FLY}).
    public CameraControlMode mode() {
        return mode;
    }

    /// Sets the active navigation mode.
    public CameraControls3D mode(CameraControlMode value) {
        this.mode = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Returns whether exponential damping is enabled.
    public boolean damping() {
        return damping;
    }

    /// Enables or disables exponential damping. Disabling snaps pending goals immediately.
    public CameraControls3D damping(boolean value) {
        this.damping = value;
        if (!value) {
            snapToGoal();
        }
        return this;
    }

    /// Current exponential damping factor calibrated for 60 Hz steps.
    public float dampingFactor() {
        return dampingFactor;
    }

    /// Sets the exponential damping factor clamped to {@code (0, 1]}.
    public CameraControls3D dampingFactor(float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            throw new IllegalArgumentException("dampingFactor must be finite and positive: " + value);
        }
        this.dampingFactor = Math.min(1f, value);
        return this;
    }

    /// Current look-at target.
    public Vec3 target() {
        return target;
    }

    /// Sets the look-at target immediately or via damping depending on {@link #damping()}.
    public CameraControls3D target(Vec3 value) {
        Objects.requireNonNull(value, "value");
        this.goalTarget = value;
        if (!damping) {
            this.target = value;
        }
        return this;
    }

    /// Current orbit distance.
    public float distance() {
        return distance;
    }

    /// Sets the clamped orbit distance immediately or via damping depending on {@link #damping()}.
    public CameraControls3D distance(float value) {
        float clamped = Math.clamp(value, minDistance, maxDistance);
        this.goalDistance = clamped;
        this.goalOrthoHalfHeight = computeOrthoHalfHeight(clamped, fovYDegrees);
        if (!damping) {
            this.distance = clamped;
            this.orthoHalfHeight = goalOrthoHalfHeight;
        }
        return this;
    }

    /// Configures allowed orbit distance bounds.
    public CameraControls3D distanceBounds(float min, float max) {
        this.minDistance = Math.max(0.05f, min);
        this.maxDistance = Math.max(this.minDistance, max);
        this.distance = Math.clamp(this.distance, this.minDistance, this.maxDistance);
        this.goalDistance = Math.clamp(this.goalDistance, this.minDistance, this.maxDistance);
        return this;
    }

    /// Current azimuth angle in radians.
    public float azimuthRad() {
        return azimuthRad;
    }

    /// Sets the azimuth angle in radians immediately or via damping.
    public CameraControls3D azimuthRad(float value) {
        this.goalAzimuthRad = value;
        if (!damping) {
            this.azimuthRad = value;
        }
        return this;
    }

    /// Current elevation angle in radians.
    public float elevationRad() {
        return elevationRad;
    }

    /// Sets the elevation angle clamped to {@link OrbitCameraController}'s pole limits.
    public CameraControls3D elevationRad(float value) {
        float clamped = Math.clamp(value, OrbitCameraController.MIN_ELEVATION, OrbitCameraController.MAX_ELEVATION);
        this.goalElevationRad = clamped;
        if (!damping) {
            this.elevationRad = clamped;
        }
        return this;
    }

    /// Current vertical FOV in degrees.
    public float fovYDegrees() {
        return fovYDegrees;
    }

    /// Sets vertical FOV in degrees clamped to {@code [5, 120]}.
    public CameraControls3D fovYDegrees(float value) {
        this.fovYDegrees = Math.clamp(value, 5f, 120f);
        return this;
    }

    /// Current orthographic frustum half-height in world units.
    public float orthoHalfHeight() {
        return orthoHalfHeight;
    }

    /// Sets near and far clip planes.
    public CameraControls3D clipPlanes(float near, float far) {
        if (!(near > 0f && far > near)) {
            throw new IllegalArgumentException("Require 0 < near < far");
        }
        this.near = near;
        this.far = far;
        return this;
    }

    /// Returns whether orthographic projection is currently active.
    public boolean isOrthographic() {
        return orthographic;
    }

    /// Switches between perspective and orthographic projection while preserving apparent visual height at target.
    public CameraControls3D setOrthographic(boolean ortho) {
        if (this.orthographic == ortho) {
            return this;
        }
        double tanHalf = Math.tan(Math.toRadians(fovYDegrees * 0.5));
        if (ortho) {
            this.orthoHalfHeight = Math.max(1e-3f, (float) (distance * tanHalf));
            this.goalOrthoHalfHeight = Math.max(1e-3f, (float) (goalDistance * tanHalf));
        } else {
            this.distance = Math.clamp((float) (orthoHalfHeight / Math.max(1e-4, tanHalf)), minDistance, maxDistance);
            this.goalDistance = Math.clamp((float) (goalOrthoHalfHeight / Math.max(1e-4, tanHalf)), minDistance, maxDistance);
        }
        this.orthographic = ortho;
        return this;
    }

    /// Toggles between perspective and orthographic projection while preserving apparent visual scale.
    public boolean toggleProjection() {
        setOrthographic(!orthographic);
        return orthographic;
    }

    /// Orbits horizontally and vertically by pointer pixel deltas.
    public void orbit(float deltaX, float deltaY, float sensitivity) {
        goalAzimuthRad -= deltaX * sensitivity;
        goalElevationRad = Math.clamp(goalElevationRad + deltaY * sensitivity,
                OrbitCameraController.MIN_ELEVATION, OrbitCameraController.MAX_ELEVATION);
        if (!damping) {
            azimuthRad = goalAzimuthRad;
            elevationRad = goalElevationRad;
        }
    }

    /// Pans the target parallel to the active camera plane proportional to viewport scale.
    public void pan(float deltaX, float deltaY, float viewportWidth, float viewportHeight) {
        float h = Math.max(1f, viewportHeight);
        float worldHeight = orthographic
                ? 2f * orthoHalfHeight
                : 2f * distance * (float) Math.tan(Math.toRadians(fovYDegrees * 0.5));
        float worldPerPx = worldHeight / h;
        Camera3D cam = camera();
        Mat4.CameraBasis basis = Mat4.cameraBasis(cam.position(), cam.target(), cam.up());
        Vec3 delta = basis.right().scale(-deltaX * worldPerPx).add(basis.up().scale(deltaY * worldPerPx));
        goalTarget = goalTarget.add(delta);
        if (!damping) {
            target = goalTarget;
        }
    }

    /// Scales orbit distance (and orthographic half-height) by {@code factor} (values {@code < 1} zoom in).
    public void zoom(float factor) {
        if (!(factor > 0f) || !Float.isFinite(factor)) {
            return;
        }
        goalDistance = Math.clamp(goalDistance * factor, minDistance, maxDistance);
        goalOrthoHalfHeight = computeOrthoHalfHeight(goalDistance, fovYDegrees);
        if (!damping) {
            distance = goalDistance;
            orthoHalfHeight = goalOrthoHalfHeight;
        }
    }

    /// Moves the camera eye and target together in {@link CameraControlMode#FLY} space ({@code WASD}/{@code QE}).
    public void flyMove(float forward, float right, float up, float speed) {
        if (!(speed > 0f) || !Float.isFinite(speed)) {
            return;
        }
        Camera3D cam = camera();
        Mat4.CameraBasis basis = Mat4.cameraBasis(cam.position(), cam.target(), cam.up());
        Vec3 viewForward = basis.back().negate();
        Vec3 move = viewForward.scale(forward * speed)
                .add(basis.right().scale(right * speed))
                .add(Vec3.UNIT_Y.scale(up * speed));
        target = target.add(move);
        goalTarget = target;
    }

    /// Pivots the look direction around the current eye position for {@link CameraControlMode#FLY} look control.
    public void flyLook(float deltaX, float deltaY, float sensitivity) {
        Vec3 eye = computeEyePosition(target, distance, azimuthRad, elevationRad);
        float nextAzimuth = azimuthRad - deltaX * sensitivity;
        float nextElevation = Math.clamp(elevationRad + deltaY * sensitivity,
                OrbitCameraController.MIN_ELEVATION, OrbitCameraController.MAX_ELEVATION);
        Vec3 offset = computeEyeOffset(distance, nextAzimuth, nextElevation);
        azimuthRad = nextAzimuth;
        elevationRad = nextElevation;
        goalAzimuthRad = nextAzimuth;
        goalElevationRad = nextElevation;
        // Target sits along the negative eye-offset ray so the eye stays fixed in world space.
        target = eye.sub(offset);
        goalTarget = target;
    }

    /// Transitions smoothly (or immediately when damping is disabled) to the canonical {@code preset} viewpoint.
    public void animateToView(CameraPreset preset) {
        animateToView(preset, !damping);
    }

    /// Transitions to the canonical {@code preset} viewpoint, optionally snapping immediately.
    public void animateToView(CameraPreset preset, boolean instant) {
        Objects.requireNonNull(preset, "preset");
        float targetAzimuth = azimuthRad + shortestAngleDelta(azimuthRad, preset.azimuthRad());
        float targetElevation = Math.clamp(preset.elevationRad(),
                OrbitCameraController.MIN_ELEVATION, OrbitCameraController.MAX_ELEVATION);
        this.goalAzimuthRad = targetAzimuth;
        this.goalElevationRad = targetElevation;
        if (instant || !damping) {
            this.azimuthRad = targetAzimuth;
            this.elevationRad = targetElevation;
        }
    }

    /// Frames {@code bounds} cleanly with {@code paddingFactor}, honoring the current damping setting.
    public void fitToBounds(AABB bounds, float paddingFactor) {
        fitToBounds(bounds, paddingFactor, !damping);
    }

    /// Frames {@code bounds} cleanly for both perspective and orthographic modes, optionally snapping immediately.
    public void fitToBounds(AABB bounds, float paddingFactor, boolean instant) {
        Objects.requireNonNull(bounds, "bounds");
        if (bounds.isEmpty()) {
            return;
        }
        Vec3 center = bounds.center();
        float radius = Math.max(0.1f, bounds.radius());
        float pad = Math.max(1f, paddingFactor);
        double sinHalf = Math.sin(Math.toRadians(fovYDegrees * 0.5));
        float fitDist = Math.clamp((float) (radius / Math.max(0.05, sinHalf)) * pad, minDistance, maxDistance);
        float fitOrthoHalf = Math.max(0.05f, radius * pad);

        this.goalTarget = center;
        this.goalDistance = fitDist;
        this.goalOrthoHalfHeight = fitOrthoHalf;
        if (instant || !damping) {
            this.target = center;
            this.distance = fitDist;
            this.orthoHalfHeight = fitOrthoHalf;
        }
    }

    /// Restores the initial framing immediately.
    public void reset() {
        this.target = initialTarget;
        this.distance = initialDistance;
        this.azimuthRad = initialAzimuth;
        this.elevationRad = initialElevation;
        this.fovYDegrees = initialFovYDegrees;
        this.orthoHalfHeight = computeOrthoHalfHeight(initialDistance, initialFovYDegrees);
        this.goalTarget = target;
        this.goalDistance = distance;
        this.goalAzimuthRad = azimuthRad;
        this.goalElevationRad = elevationRad;
        this.goalOrthoHalfHeight = orthoHalfHeight;
    }

    /// Reports whether any damped parameter is still converging toward its goal.
    public boolean hasActiveMotion() {
        return target.distanceTo(goalTarget) > SETTLE_EPSILON
                || Math.abs(goalDistance - distance) > SETTLE_EPSILON
                || Math.abs(shortestAngleDelta(azimuthRad, goalAzimuthRad)) > SETTLE_EPSILON
                || Math.abs(goalElevationRad - elevationRad) > SETTLE_EPSILON
                || Math.abs(goalOrthoHalfHeight - orthoHalfHeight) > SETTLE_EPSILON;
    }

    /// Advances damped camera motion by {@code dtSeconds}, snapping cleanly to goals once within tolerance.
    /// Returns {@code true} if motion remains active after this step.
    public boolean step(float dtSeconds) {
        if (!hasActiveMotion()) {
            return false;
        }
        if (!damping || dtSeconds <= 0f || !Float.isFinite(dtSeconds)) {
            snapToGoal();
            return false;
        }
        float alpha = (float) (1.0 - Math.pow(1.0 - dampingFactor, dtSeconds * 60.0));
        if (alpha >= 1f) {
            snapToGoal();
            return false;
        }

        target = target.lerp(goalTarget, alpha);
        if (target.distanceTo(goalTarget) <= SETTLE_EPSILON) {
            target = goalTarget;
        }
        distance = distance + (goalDistance - distance) * alpha;
        if (Math.abs(goalDistance - distance) <= SETTLE_EPSILON) {
            distance = goalDistance;
        }
        float azDiff = shortestAngleDelta(azimuthRad, goalAzimuthRad);
        azimuthRad = azimuthRad + azDiff * alpha;
        if (Math.abs(shortestAngleDelta(azimuthRad, goalAzimuthRad)) <= SETTLE_EPSILON) {
            azimuthRad = goalAzimuthRad;
        }
        elevationRad = elevationRad + (goalElevationRad - elevationRad) * alpha;
        if (Math.abs(goalElevationRad - elevationRad) <= SETTLE_EPSILON) {
            elevationRad = goalElevationRad;
        }
        orthoHalfHeight = orthoHalfHeight + (goalOrthoHalfHeight - orthoHalfHeight) * alpha;
        if (Math.abs(goalOrthoHalfHeight - orthoHalfHeight) <= SETTLE_EPSILON) {
            orthoHalfHeight = goalOrthoHalfHeight;
        }

        boolean active = hasActiveMotion();
        if (!active) {
            snapToGoal();
        }
        return active;
    }

    /// Synchronizes an {@link OrbitCameraController} from this controller's current pose.
    public void copyTo(OrbitCameraController controller) {
        Objects.requireNonNull(controller, "controller");
        controller.target(target)
                .distanceBounds(minDistance, maxDistance)
                .distance(distance)
                .azimuthRad(azimuthRad)
                .elevationRad(elevationRad)
                .fovYDegrees(fovYDegrees)
                .clipPlanes(near, far);
    }

    /// Builds an immutable {@link Camera3D} snapshot matching the active projection mode and pose.
    public Camera3D camera() {
        Vec3 eye = computeEyePosition(target, distance, azimuthRad, elevationRad);
        if (orthographic) {
            return new OrthographicCamera(eye, target, Vec3.UNIT_Y, orthoHalfHeight, near, far);
        }
        return new PerspectiveCamera(eye, target, Vec3.UNIT_Y,
                (float) Math.toRadians(fovYDegrees), near, far);
    }

    /// Immediately snaps current state to pending goal values.
    private void snapToGoal() {
        target = goalTarget;
        distance = goalDistance;
        azimuthRad = goalAzimuthRad;
        elevationRad = goalElevationRad;
        orthoHalfHeight = goalOrthoHalfHeight;
    }

    /// Computes orthographic half-height matching perspective vertical span at {@code dist}.
    private static float computeOrthoHalfHeight(float dist, float fovDegrees) {
        return Math.max(1e-3f, (float) (dist * Math.tan(Math.toRadians(fovDegrees * 0.5))));
    }

    /// Computes the eye-from-target offset vector for spherical angles.
    private static Vec3 computeEyeOffset(float dist, float azimuth, float elevation) {
        float cosE = (float) Math.cos(elevation);
        float sinE = (float) Math.sin(elevation);
        float sinA = (float) Math.sin(azimuth);
        float cosA = (float) Math.cos(azimuth);
        return new Vec3(dist * cosE * sinA, dist * sinE, dist * cosE * cosA);
    }

    /// Computes world-space eye position from spherical coordinates around {@code lookTarget}.
    private static Vec3 computeEyePosition(Vec3 lookTarget, float dist, float azimuth, float elevation) {
        return lookTarget.add(computeEyeOffset(dist, azimuth, elevation));
    }

    /// Computes the signed shortest-arc difference from {@code current} to {@code goal} in {@code [-π, π]}.
    private static float shortestAngleDelta(float current, float goal) {
        double diff = (goal - current) % (Math.PI * 2.0);
        if (diff > Math.PI) diff -= Math.PI * 2.0;
        if (diff < -Math.PI) diff += Math.PI * 2.0;
        return (float) diff;
    }
}
