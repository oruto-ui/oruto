package org.glavo.oruto.scene3d.animation;

import java.util.Objects;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable keyframe track targeting a single node property inside an {@link AnimationClip3D}.
///
/// For {@link AnimationInterpolation#STEP} and {@link AnimationInterpolation#LINEAR}, {@code values} stores
/// {@code componentCount} floats per keyframe. For {@link AnimationInterpolation#CUBICSPLINE}, {@code values}
/// stores {@code 3 * componentCount} floats per keyframe in glTF 2.0 order:
/// {@code (inTangent, value, outTangent)}.
@NotNullByDefault
public final class AnimationChannel3D {
    /// Logical identifier of the animated scene-graph node.
    private final String nodeId;
    /// Animated TRS property.
    private final AnimationProperty property;
    /// Interpolation mode between adjacent keyframes.
    private final AnimationInterpolation interpolation;
    /// Monotonic non-decreasing keyframe timestamps in seconds.
    private final float @Unmodifiable [] timestamps;
    /// Packed immutable keyframe values (and tangents for {@link AnimationInterpolation#CUBICSPLINE}).
    private final float @Unmodifiable [] values;

    /// Validates timestamps and value array lengths, copying both arrays defensively.
    public AnimationChannel3D(String nodeId, AnimationProperty property, AnimationInterpolation interpolation,
                              float[] timestamps, float[] values) {
        this.nodeId = Objects.requireNonNull(nodeId, "nodeId");
        this.property = Objects.requireNonNull(property, "property");
        this.interpolation = Objects.requireNonNull(interpolation, "interpolation");
        Objects.requireNonNull(timestamps, "timestamps");
        Objects.requireNonNull(values, "values");
        if (timestamps.length == 0) {
            throw new IllegalArgumentException("timestamps must contain at least one keyframe");
        }
        float prev = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < timestamps.length; i++) {
            float t = timestamps[i];
            if (!Float.isFinite(t)) {
                throw new IllegalArgumentException("Non-finite timestamp at index " + i + ": " + t);
            }
            if (i > 0 && t < prev) {
                throw new IllegalArgumentException(
                        "timestamps must be monotonic non-decreasing at index " + i + ": " + t + " < " + prev);
            }
            prev = t;
        }
        int stride = property.componentCount() * (interpolation == AnimationInterpolation.CUBICSPLINE ? 3 : 1);
        long expected = (long) timestamps.length * stride;
        if (values.length != expected) {
            throw new IllegalArgumentException(
                    "Expected " + expected + " value floats for " + timestamps.length
                            + " keyframes (" + property + ", " + interpolation + "), got " + values.length);
        }
        this.timestamps = timestamps.clone();
        this.values = values.clone();
    }

    /// Logical identifier of the targeted node.
    public String nodeId() {
        return nodeId;
    }

    /// Animated TRS property.
    public AnimationProperty property() {
        return property;
    }

    /// Interpolation mode applied between adjacent keyframes.
    public AnimationInterpolation interpolation() {
        return interpolation;
    }

    /// Number of keyframes in this channel.
    public int keyframeCount() {
        return timestamps.length;
    }

    /// Timestamp of the first keyframe in seconds.
    public float startTime() {
        return timestamps[0];
    }

    /// Timestamp of the final keyframe in seconds.
    public float endTime() {
        return timestamps[timestamps.length - 1];
    }

    /// Returns a defensive copy of the keyframe timestamps in seconds.
    public float[] copyTimestamps() {
        return timestamps.clone();
    }

    /// Returns a defensive copy of the packed keyframe values.
    public float[] copyValues() {
        return values.clone();
    }

    /// Samples this channel at {@code timeSeconds}, writing {@link AnimationProperty#componentCount()} floats into {@code out}.
    ///
    /// Times outside {@code [startTime(), endTime()]} are clamped to the boundary keyframe value.
    public void sample(float timeSeconds, float[] out) {
        Objects.requireNonNull(out, "out");
        int count = property.componentCount();
        if (out.length < count) {
            throw new IllegalArgumentException("Output buffer too small: need " + count + ", got " + out.length);
        }
        int last = timestamps.length - 1;
        if (timeSeconds <= timestamps[0] || last == 0) {
            writeValue(0, out);
            return;
        }
        if (timeSeconds >= timestamps[last]) {
            writeValue(last, out);
            return;
        }

        // Binary search for segment [low, low + 1] containing timeSeconds.
        int low = 0;
        int high = last;
        while (high - low > 1) {
            int mid = (low + high) >>> 1;
            if (timestamps[mid] <= timeSeconds) {
                low = mid;
            } else {
                high = mid;
            }
        }

        float t0 = timestamps[low];
        float t1 = timestamps[high];
        float dt = t1 - t0;

        switch (interpolation) {
            case STEP -> writeValue(low, out);
            case LINEAR -> {
                if (dt <= 0f) {
                    writeValue(low, out);
                    return;
                }
                float s = (timeSeconds - t0) / dt;
                int o0 = valueOffset(low);
                int o1 = valueOffset(high);
                if (property == AnimationProperty.ROTATION) {
                    Quat q0 = new Quat(values[o0], values[o0 + 1], values[o0 + 2], values[o0 + 3]).normalized();
                    Quat q1 = new Quat(values[o1], values[o1 + 1], values[o1 + 2], values[o1 + 3]).normalized();
                    Quat q = q0.slerp(q1, s);
                    out[0] = q.x();
                    out[1] = q.y();
                    out[2] = q.z();
                    out[3] = q.w();
                } else {
                    for (int i = 0; i < count; i++) {
                        float v0 = values[o0 + i];
                        out[i] = v0 + (values[o1 + i] - v0) * s;
                    }
                }
            }
            case CUBICSPLINE -> {
                if (dt <= 0f) {
                    writeValue(low, out);
                    return;
                }
                float s = (timeSeconds - t0) / dt;
                float s2 = s * s;
                float s3 = s2 * s;
                float h00 = 2f * s3 - 3f * s2 + 1f;
                float h10 = dt * (s3 - 2f * s2 + s);
                float h01 = -2f * s3 + 3f * s2;
                float h11 = dt * (s3 - s2);

                int stride = count * 3;
                int base0 = low * stride;
                int base1 = high * stride;
                int v0Off = base0 + count;
                int out0Off = base0 + count * 2;
                int in1Off = base1;
                int v1Off = base1 + count;

                for (int i = 0; i < count; i++) {
                    out[i] = h00 * values[v0Off + i]
                            + h10 * values[out0Off + i]
                            + h01 * values[v1Off + i]
                            + h11 * values[in1Off + i];
                }
                if (property == AnimationProperty.ROTATION) {
                    normalizeQuat(out);
                }
            }
        }
    }

    /// Samples a {@link AnimationProperty#TRANSLATION} or {@link AnimationProperty#SCALE} channel as a {@link Vec3}.
    ///
    /// @throws IllegalStateException if {@link #property()} is {@link AnimationProperty#ROTATION}
    public Vec3 sampleVec3(float timeSeconds) {
        if (property == AnimationProperty.ROTATION) {
            throw new IllegalStateException("Cannot sample ROTATION channel as Vec3");
        }
        float[] tmp = new float[3];
        sample(timeSeconds, tmp);
        return new Vec3(tmp[0], tmp[1], tmp[2]);
    }

    /// Samples a {@link AnimationProperty#ROTATION} channel as a unit {@link Quat}.
    ///
    /// @throws IllegalStateException if {@link #property()} is not {@link AnimationProperty#ROTATION}
    public Quat sampleQuat(float timeSeconds) {
        if (property != AnimationProperty.ROTATION) {
            throw new IllegalStateException("Cannot sample " + property + " channel as Quat");
        }
        float[] tmp = new float[4];
        sample(timeSeconds, tmp);
        return new Quat(tmp[0], tmp[1], tmp[2], tmp[3]);
    }

    /// Offset of the value payload (skipping {@code inTangent} for cubic splines) for {@code keyframe}.
    private int valueOffset(int keyframe) {
        int count = property.componentCount();
        return interpolation == AnimationInterpolation.CUBICSPLINE
                ? keyframe * (count * 3) + count
                : keyframe * count;
    }

    /// Copies keyframe value components into {@code out}, normalizing rotation quaternions.
    private void writeValue(int keyframe, float[] out) {
        int count = property.componentCount();
        int offset = valueOffset(keyframe);
        System.arraycopy(values, offset, out, 0, count);
        if (property == AnimationProperty.ROTATION) {
            normalizeQuat(out);
        }
    }

    /// Normalizes a 4-float quaternion buffer in place, falling back to identity if degenerate.
    private static void normalizeQuat(float[] q) {
        float x = q[0], y = q[1], z = q[2], w = q[3];
        float lenSq = x * x + y * y + z * z + w * w;
        if (lenSq < 1e-12f || !Float.isFinite(lenSq)) {
            q[0] = 0f;
            q[1] = 0f;
            q[2] = 0f;
            q[3] = 1f;
            return;
        }
        float inv = 1f / (float) Math.sqrt(lenSq);
        q[0] = x * inv;
        q[1] = y * inv;
        q[2] = z * inv;
        q[3] = w * inv;
    }
}
