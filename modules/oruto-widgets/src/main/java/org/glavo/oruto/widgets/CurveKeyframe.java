package org.glavo.oruto.widgets;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable piecewise curve keyframe storing coordinates, tangent mode, and relative Bezier handles.
///
/// Handle coordinates are offsets relative to {@code (time, value)}: {@code inTangentX} is typically
/// non-positive (pointing left toward the previous keyframe) and {@code outTangentX} is typically
/// non-negative (pointing right toward the next keyframe).
@NotNullByDefault
public record CurveKeyframe(
        float time,
        float value,
        CurveTangentMode tangentMode,
        float inTangentX,
        float inTangentY,
        float outTangentX,
        float outTangentY
) {
    /// Validates finite coordinates and tangent offsets.
    public CurveKeyframe {
        Objects.requireNonNull(tangentMode, "tangentMode");
        if (!Float.isFinite(time) || !Float.isFinite(value)
                || !Float.isFinite(inTangentX) || !Float.isFinite(inTangentY)
                || !Float.isFinite(outTangentX) || !Float.isFinite(outTangentY)) {
            throw new IllegalArgumentException("Curve keyframe coordinates and tangents must be finite");
        }
    }

    /// Creates a linear keyframe with zero tangent offsets.
    public static CurveKeyframe linear(float time, float value) {
        return new CurveKeyframe(time, value, CurveTangentMode.LINEAR, 0f, 0f, 0f, 0f);
    }

    /// Creates an auto-smoothed monotone cubic keyframe.
    public static CurveKeyframe autoSmooth(float time, float value) {
        return new CurveKeyframe(time, value, CurveTangentMode.AUTO_SMOOTH, 0f, 0f, 0f, 0f);
    }

    /// Creates a constant-step keyframe holding {@code value} until the next keyframe.
    public static CurveKeyframe constantStep(float time, float value) {
        return new CurveKeyframe(time, value, CurveTangentMode.CONSTANT_STEP, 0f, 0f, 0f, 0f);
    }

    /// Creates a free Bezier keyframe with mirrored incoming and outgoing tangent offsets.
    public static CurveKeyframe freeBezier(float time, float value, float outTangentX, float outTangentY) {
        float ox = Math.max(0f, outTangentX);
        return new CurveKeyframe(time, value, CurveTangentMode.FREE_BEZIER, -ox, -outTangentY, ox, outTangentY);
    }

    /// Creates a broken Bezier keyframe with independent incoming and outgoing tangent offsets.
    public static CurveKeyframe brokenBezier(float time, float value,
                                             float inTangentX, float inTangentY,
                                             float outTangentX, float outTangentY) {
        return new CurveKeyframe(time, value, CurveTangentMode.BROKEN_BEZIER,
                Math.min(0f, inTangentX), inTangentY, Math.max(0f, outTangentX), outTangentY);
    }

    /// Returns a copy positioned at {@code nextTime}.
    public CurveKeyframe withTime(float nextTime) {
        return new CurveKeyframe(nextTime, value, tangentMode, inTangentX, inTangentY, outTangentX, outTangentY);
    }

    /// Returns a copy positioned at {@code nextValue}.
    public CurveKeyframe withValue(float nextValue) {
        return new CurveKeyframe(time, nextValue, tangentMode, inTangentX, inTangentY, outTangentX, outTangentY);
    }

    /// Returns a copy positioned at {@code (nextTime, nextValue)}.
    public CurveKeyframe withPosition(float nextTime, float nextValue) {
        return new CurveKeyframe(nextTime, nextValue, tangentMode, inTangentX, inTangentY, outTangentX, outTangentY);
    }

    /// Returns a copy with an updated tangent mode, preserving existing handle offsets.
    public CurveKeyframe withTangentMode(CurveTangentMode nextMode) {
        return new CurveKeyframe(time, value, nextMode, inTangentX, inTangentY, outTangentX, outTangentY);
    }

    /// Returns a copy with an updated incoming handle, mirroring the outgoing handle in {@link CurveTangentMode#FREE_BEZIER}.
    public CurveKeyframe withInTangent(float nextInX, float nextInY) {
        float ix = Math.min(0f, nextInX);
        if (tangentMode == CurveTangentMode.FREE_BEZIER) {
            return new CurveKeyframe(time, value, tangentMode, ix, nextInY, -ix, -nextInY);
        }
        return new CurveKeyframe(time, value, tangentMode, ix, nextInY, outTangentX, outTangentY);
    }

    /// Returns a copy with an updated outgoing handle, mirroring the incoming handle in {@link CurveTangentMode#FREE_BEZIER}.
    public CurveKeyframe withOutTangent(float nextOutX, float nextOutY) {
        float ox = Math.max(0f, nextOutX);
        if (tangentMode == CurveTangentMode.FREE_BEZIER) {
            return new CurveKeyframe(time, value, tangentMode, -ox, -nextOutY, ox, nextOutY);
        }
        return new CurveKeyframe(time, value, tangentMode, inTangentX, inTangentY, ox, nextOutY);
    }
}
