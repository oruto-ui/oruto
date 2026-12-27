package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Independently animated local clip edges and uniform corner radius.
/// Crossed edges collapse the corresponding dimension to zero.
@SuppressWarnings("exports")
@NotNullByDefault
public record MotionClipTrack(long slotId, ScalarMotion left, ScalarMotion top, ScalarMotion right,
                              ScalarMotion bottom, ScalarMotion cornerRadius) implements CompositionTrack {
    /// Requires a positive target slot and all five channels.
    public MotionClipTrack {
        if (slotId <= 0) throw new IllegalArgumentException("Invalid clip slot");
        Objects.requireNonNull(left);
        Objects.requireNonNull(top);
        Objects.requireNonNull(right);
        Objects.requireNonNull(bottom);
        Objects.requireNonNull(cornerRadius);
    }

    /// Whether all edges and the radius are time-independent.
    public boolean isConstant() {
        return left.isConstant() && top.isConstant() && right.isConstant()
                && bottom.isConstant() && cornerRadius.isConstant();
    }

    /// Presentation continues until all channels settle.
    @Override public boolean isActiveAt(long nowNanos) {
        return left.isActiveAt(nowNanos) || top.isActiveAt(nowNanos) || right.isActiveAt(nowNanos)
                || bottom.isActiveAt(nowNanos) || cornerRadius.isActiveAt(nowNanos);
    }
}
