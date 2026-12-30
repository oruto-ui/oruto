package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.base.geometry.Point;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Affine calibration matrix mapping raw normalized touch coordinates `[0, 1] x [0, 1]`
/// into calibrated normalized panel coordinates `(clamp(a*nx + b*ny + c, 0, 1), clamp(d*nx + e*ny + f, 0, 1))`.
@NotNullByDefault
public record KMSTouchCalibration(float a, float b, float c, float d, float e, float f) {
    /// Identity transform leaving normalized touch coordinates unchanged.
    public static final KMSTouchCalibration IDENTITY = new KMSTouchCalibration(1f, 0f, 0f, 0f, 1f, 0f);

    /// Validates that every matrix entry is finite.
    public KMSTouchCalibration {
        if (!Float.isFinite(a) || !Float.isFinite(b) || !Float.isFinite(c)
                || !Float.isFinite(d) || !Float.isFinite(e) || !Float.isFinite(f)) {
            throw new IllegalArgumentException("Touch calibration entries must be finite");
        }
    }

    /// Applies the affine calibration and clamps the result to `[0, 1] x [0, 1]`.
    public Point apply(float normX, float normY) {
        float x = Math.clamp(a * normX + b * normY + c, 0f, 1f);
        float y = Math.clamp(d * normX + e * normY + f, 0f, 1f);
        return new Point(x, y);
    }

    /// Resolves calibration from `ORUTO_KMS_TOUCH_MATRIX` or `-Doruto.kms.touchMatrix`,
    /// falling back to {@link #IDENTITY} when unset or invalid.
    public static KMSTouchCalibration fromEnvironment() {
        @Nullable String env = System.getenv("ORUTO_KMS_TOUCH_MATRIX");
        if (env != null && !env.isBlank()) {
            return parseOrIdentity(env);
        }
        return parseOrIdentity(System.getProperty("oruto.kms.touchMatrix"));
    }

    /// Parses six whitespace- or comma-separated finite floats, returning {@link #IDENTITY} if blank or malformed.
    public static KMSTouchCalibration parseOrIdentity(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return IDENTITY;
        }
        String[] parts = value.strip().split("[,\\s]+");
        if (parts.length != 6) {
            return IDENTITY;
        }
        float[] parsed = new float[6];
        for (int i = 0; i < 6; i++) {
            try {
                float v = Float.parseFloat(parts[i]);
                if (!Float.isFinite(v)) {
                    return IDENTITY;
                }
                parsed[i] = v;
            } catch (NumberFormatException ignored) {
                return IDENTITY;
            }
        }
        return new KMSTouchCalibration(parsed[0], parsed[1], parsed[2], parsed[3], parsed[4], parsed[5]);
    }
}
