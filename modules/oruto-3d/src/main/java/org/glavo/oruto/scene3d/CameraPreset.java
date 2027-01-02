package org.glavo.oruto.scene3d;

import org.jetbrains.annotations.NotNullByDefault;

/// Canonical camera viewpoints exposed by {@link CameraControls3D} and {@link ViewCube3D}.
@NotNullByDefault
public enum CameraPreset {
    /// Looks from {@code +Z} toward the target.
    FRONT(0f, 0f, "FRONT"),
    /// Looks from {@code -Z} toward the target.
    BACK((float) Math.PI, 0f, "BACK"),
    /// Looks from {@code -X} toward the target.
    LEFT((float) (-Math.PI * 0.5), 0f, "LEFT"),
    /// Looks from {@code +X} toward the target.
    RIGHT((float) (Math.PI * 0.5), 0f, "RIGHT"),
    /// Looks from {@code +Y} toward the target.
    TOP(0f, OrbitCameraController.MAX_ELEVATION, "TOP"),
    /// Looks from {@code -Y} toward the target.
    BOTTOM(0f, OrbitCameraController.MIN_ELEVATION, "BOT"),
    /// Standard three-quarter isometric view ({@code 45°} azimuth, {@code ~35.264°} elevation).
    ISOMETRIC((float) (Math.PI * 0.25), (float) Math.atan(1.0 / Math.sqrt(2.0)), "ISO");

    /// Canonical azimuth angle in radians around {@code +Y}.
    private final float azimuthRad;
    /// Canonical elevation angle in radians above the {@code XZ} plane.
    private final float elevationRad;
    /// Short display label used on orientation gizmos.
    private final String shortLabel;

    /// Creates a preset constant with canonical spherical angles and short label.
    CameraPreset(float azimuthRad, float elevationRad, String shortLabel) {
        this.azimuthRad = azimuthRad;
        this.elevationRad = elevationRad;
        this.shortLabel = shortLabel;
    }

    /// Returns the canonical azimuth angle in radians.
    public float azimuthRad() {
        return azimuthRad;
    }

    /// Returns the canonical elevation angle in radians.
    public float elevationRad() {
        return elevationRad;
    }

    /// Returns the concise uppercase label for compact UI indicators.
    public String shortLabel() {
        return shortLabel;
    }
}
