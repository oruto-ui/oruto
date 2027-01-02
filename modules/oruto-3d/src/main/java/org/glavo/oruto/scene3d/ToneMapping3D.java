package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;

/// Tone-mapping operators converting linear HDR scene radiance into display-referred linear {@code [0, 1]}.
@NotNullByDefault
public enum ToneMapping3D {
    /// Pass-through linear clamp to {@code [0, 1]} without shoulder compression.
    NONE,
    /// Narkowicz ACES filmic approximation offering strong highlight roll-off and contrast.
    ACES_FILMIC,
    /// Khronos PBR Neutral tone mapper preserving UI and brand color accuracy without hue shift.
    NEUTRAL_KHR;

    /// Khronos PBR Neutral compression onset threshold.
    private static final float NEUTRAL_START_COMPRESSION = 0.8f - 0.04f;
    /// Khronos PBR Neutral highlight desaturation factor.
    private static final float NEUTRAL_DESATURATION = 0.15f;

    /// Applies this tone-mapping operator to a linear RGB radiance triplet.
    public Vec3 apply(Vec3 linearRgb) {
        Objects.requireNonNull(linearRgb, "linearRgb");
        return switch (this) {
            case NONE -> new Vec3(
                    clampUnit(linearRgb.x()),
                    clampUnit(linearRgb.y()),
                    clampUnit(linearRgb.z()));
            case ACES_FILMIC -> new Vec3(
                    acesChannel(linearRgb.x()),
                    acesChannel(linearRgb.y()),
                    acesChannel(linearRgb.z()));
            case NEUTRAL_KHR -> applyNeutralKhr(linearRgb.x(), linearRgb.y(), linearRgb.z());
        };
    }

    /// Evaluates this operator component-wise into {@code out[0..2]} without allocation.
    void applyInto(float r, float g, float b, float[] out) {
        switch (this) {
            case NONE -> {
                out[0] = clampUnit(r);
                out[1] = clampUnit(g);
                out[2] = clampUnit(b);
            }
            case ACES_FILMIC -> {
                out[0] = acesChannel(r);
                out[1] = acesChannel(g);
                out[2] = acesChannel(b);
            }
            case NEUTRAL_KHR -> neutralKhrInto(r, g, b, out);
        }
    }

    /// Clamps a potentially non-finite channel to {@code [0, 1]}.
    private static float clampUnit(float v) {
        if (!Float.isFinite(v) || v <= 0f) return 0f;
        return Math.min(v, 1f);
    }

    /// Applies the Narkowicz ACES filmic rational curve to a single linear channel.
    private static float acesChannel(float x) {
        if (!Float.isFinite(x) || x <= 0f) return 0f;
        return clampUnit((x * (2.51f * x + 0.03f)) / (x * (2.43f * x + 0.59f) + 0.14f));
    }

    /// Applies the Khronos PBR Neutral curve returning an immutable {@link Vec3}.
    private static Vec3 applyNeutralKhr(float r, float g, float b) {
        float[] tmp = new float[3];
        neutralKhrInto(r, g, b, tmp);
        return new Vec3(tmp[0], tmp[1], tmp[2]);
    }

    /// Applies the exact Khronos PBR Neutral curve into {@code out[0..2]}.
    private static void neutralKhrInto(float r, float g, float b, float[] out) {
        float cr = !Float.isFinite(r) || r < 0f ? 0f : r;
        float cg = !Float.isFinite(g) || g < 0f ? 0f : g;
        float cb = !Float.isFinite(b) || b < 0f ? 0f : b;

        float x = Math.min(cr, Math.min(cg, cb));
        float offset = x < 0.08f ? x - 6.25f * x * x : 0.04f;
        cr -= offset;
        cg -= offset;
        cb -= offset;

        float peak = Math.max(cr, Math.max(cg, cb));
        if (peak < NEUTRAL_START_COMPRESSION) {
            out[0] = clampUnit(cr);
            out[1] = clampUnit(cg);
            out[2] = clampUnit(cb);
            return;
        }

        float d = 1f - NEUTRAL_START_COMPRESSION;
        float newPeak = 1f - (d * d) / (peak + d - NEUTRAL_START_COMPRESSION);
        float scale = newPeak / peak;
        cr *= scale;
        cg *= scale;
        cb *= scale;

        float t = 1f - 1f / (NEUTRAL_DESATURATION * (peak - newPeak) + 1f);
        out[0] = clampUnit(cr + (newPeak - cr) * t);
        out[1] = clampUnit(cg + (newPeak - cg) * t);
        out[2] = clampUnit(cb + (newPeak - cb) * t);
    }
}
