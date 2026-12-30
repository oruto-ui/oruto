package org.glavo.oruto.scene.composition;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Compositor transform track driven purely by live {@link org.glavo.oruto.scene.tree.ScrollNode} state.
/// Returns {@code isActiveAt(...) == false} so stationary scroll views never wake the frame pump.
@NotNullByDefault
public record ScrollTransformTrack(
        long slotId,
        ScrollExpression translateX,
        ScrollExpression translateY,
        ScrollExpression scaleX,
        ScrollExpression scaleY,
        ScrollExpression rotationRadians,
        float pivotX,
        float pivotY) implements CompositionTrack {
    /// Validates slot ID, expression references, and finite pivot coordinates.
    public ScrollTransformTrack {
        if (slotId <= 0L) throw new IllegalArgumentException("Invalid slotId: " + slotId);
        Objects.requireNonNull(translateX, "translateX");
        Objects.requireNonNull(translateY, "translateY");
        Objects.requireNonNull(scaleX, "scaleX");
        Objects.requireNonNull(scaleY, "scaleY");
        Objects.requireNonNull(rotationRadians, "rotationRadians");
        if (!Float.isFinite(pivotX) || !Float.isFinite(pivotY)) {
            throw new IllegalArgumentException("Nonfinite pivot");
        }
    }

    /// Creates a pure vertical translation track driven by {@code expr}.
    public static ScrollTransformTrack translateY(long slotId, ScrollExpression expr) {
        return new ScrollTransformTrack(slotId,
                ScrollExpression.constant(0f),
                expr,
                ScrollExpression.constant(1f),
                ScrollExpression.constant(1f),
                ScrollExpression.constant(0f),
                0f, 0f);
    }

    /// Creates a clamped vertical parallax translation track multiplying `scrollOffsetY` by {@code factor}.
    public static ScrollTransformTrack parallaxY(long slotId, long scrollNodeId, float factor,
                                                 float minY, float maxY) {
        var expr = ScrollExpression.scrollOffsetY(scrollNodeId).multiply(factor).clamp(minY, maxY);
        return translateY(slotId, expr);
    }

    /// Pure scroll-driven tracks never require time-based idle ticks.
    @Override public boolean isActiveAt(long nowNanos) {
        return false;
    }
}
