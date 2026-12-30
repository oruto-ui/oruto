package org.glavo.oruto.core.scroll;

import java.util.Objects;
import java.util.function.BiFunction;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.composition.ScrollExpression;
import org.glavo.oruto.scene.composition.ScrollTransformTrack;
import org.jetbrains.annotations.NotNullByDefault;

/// Declarative builder producing a compositor {@link ScrollTransformTrack} from a scroll source's live offsets.
@FunctionalInterface
@NotNullByDefault
public interface ScrollTransformSpec {
    /// Builds a transform track for {@code slotId} given the source viewport's X/Y scroll expressions and target bounds.
    ScrollTransformTrack build(long slotId, ScrollExpression offsetX, ScrollExpression offsetY, Rect targetBounds);

    /// Creates a pure vertical translation driven by {@code offsetY}.
    static ScrollTransformSpec translateY(BiFunction<ScrollExpression, ScrollExpression, ScrollExpression> fn) {
        Objects.requireNonNull(fn, "fn");
        return (slotId, ox, oy, bounds) -> ScrollTransformTrack.translateY(slotId, fn.apply(ox, oy));
    }

    /// Creates a clamped vertical parallax translation multiplying `offsetY` by {@code speed}.
    static ScrollTransformSpec parallaxY(float speed, float minOffset, float maxOffset) {
        return (slotId, ox, oy, bounds) -> ScrollTransformTrack.translateY(
                slotId, oy.multiply(speed).clamp(minOffset, maxOffset));
    }
}
