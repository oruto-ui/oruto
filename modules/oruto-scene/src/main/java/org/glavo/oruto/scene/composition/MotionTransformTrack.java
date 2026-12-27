package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Independently timed channels. Scale and rotation share a pivot and precede translation.
@SuppressWarnings("exports")
@NotNullByDefault
public record MotionTransformTrack(long slotId, ScalarMotion translateX, ScalarMotion translateY,
                                   ScalarMotion scaleX, ScalarMotion scaleY, ScalarMotion rotationRadians,
                                   float pivotX, float pivotY) implements CompositionTrack {
    /// Neutral translation or rotation.
    private static final ScalarMotion ZERO = new ScalarMotion.Constant(0);
    /// Neutral scale.
    private static final ScalarMotion ONE = new ScalarMotion.Constant(1);

    /// Requires a positive target slot, all five channels and a finite pivot.
    public MotionTransformTrack {
        if (slotId <= 0 || !Float.isFinite(pivotX) || !Float.isFinite(pivotY)) {
            throw new IllegalArgumentException("Invalid transform slot or pivot");
        }
        Objects.requireNonNull(translateX);
        Objects.requireNonNull(translateY);
        Objects.requireNonNull(scaleX);
        Objects.requireNonNull(scaleY);
        Objects.requireNonNull(rotationRadians);
    }

    /// Starts with all channels at identity.
    public static MotionTransformTrack identity(long slotId, float pivotX, float pivotY) {
        return new MotionTransformTrack(slotId, ZERO, ZERO, ONE, ONE, ZERO, pivotX, pivotY);
    }

    /// Translates without scaling or rotation.
    public static MotionTransformTrack translation(long slotId, ScalarMotion x, ScalarMotion y) {
        return new MotionTransformTrack(slotId, x, y, ONE, ONE, ZERO, 0, 0);
    }

    /// Scales independently along each axis about a fixed point.
    public static MotionTransformTrack scale(long slotId, ScalarMotion x, ScalarMotion y, float pivotX, float pivotY) {
        return new MotionTransformTrack(slotId, ZERO, ZERO, x, y, ZERO, pivotX, pivotY);
    }

    /// Rotates about a fixed point.
    public static MotionTransformTrack rotation(long slotId, ScalarMotion radians, float pivotX, float pivotY) {
        return new MotionTransformTrack(slotId, ZERO, ZERO, ONE, ONE, radians, pivotX, pivotY);
    }

    /// Replaces both translation channels.
    public MotionTransformTrack withTranslation(ScalarMotion x, ScalarMotion y) {
        return new MotionTransformTrack(slotId, x, y, scaleX, scaleY, rotationRadians, pivotX, pivotY);
    }

    /// Replaces only horizontal translation.
    public MotionTransformTrack withTranslateX(ScalarMotion x) {
        return withTranslation(x, translateY);
    }

    /// Replaces only vertical translation.
    public MotionTransformTrack withTranslateY(ScalarMotion y) {
        return withTranslation(translateX, y);
    }

    /// Replaces both scale channels.
    public MotionTransformTrack withScale(ScalarMotion x, ScalarMotion y) {
        return new MotionTransformTrack(slotId, translateX, translateY, x, y, rotationRadians, pivotX, pivotY);
    }

    /// Replaces only the rotation channel.
    public MotionTransformTrack withRotation(ScalarMotion radians) {
        return new MotionTransformTrack(slotId, translateX, translateY, scaleX, scaleY, radians, pivotX, pivotY);
    }

    /// Relocates the pivot without restarting any motion.
    public MotionTransformTrack withPivot(float x, float y) {
        return new MotionTransformTrack(slotId, translateX, translateY, scaleX, scaleY, rotationRadians, x, y);
    }

    /// Whether all channels are time-independent, even before the first sample.
    public boolean isConstant() {
        return translateX.isConstant() && translateY.isConstant()
                && scaleX.isConstant() && scaleY.isConstant() && rotationRadians.isConstant();
    }

    /// Presentation can stop only once every channel has settled.
    @Override public boolean isActiveAt(long nowNanos) {
        return translateX.isActiveAt(nowNanos) || translateY.isActiveAt(nowNanos)
                || scaleX.isActiveAt(nowNanos) || scaleY.isActiveAt(nowNanos) || rotationRadians.isActiveAt(nowNanos);
    }
}
