package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Common physical and logical axis conversions for adaptive containers.
@NotNullByDefault
final class AdaptiveLayout {
    /// No instances.
    private AdaptiveLayout() {}

    /// Checks finite, non-negative dimensions.
    static float extent(float value) {
        if (!(value >= 0 && Float.isFinite(value))) throw new IllegalArgumentException("Invalid extent");
        return value;
    }

    /// Checks strictly positive dimensions and weights.
    static float positive(float value) {
        if (extent(value) == 0) throw new IllegalArgumentException("Expected a positive value");
        return value;
    }

    /// Inline requests follow the writing direction.
    static boolean inline(IntrinsicKind kind) {
        return kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
    }

    /// Physical horizontal origin, including vertical right-to-left block progression.
    static boolean reverseX(Widget owner, WritingMode mode) {
        return mode.isVertical() ? mode == WritingMode.VERTICAL_RL
                : owner.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    /// Transposes logical dimensions before applying physical constraints.
    static Size constrain(BoxConstraints limits, boolean vertical, float inline, float block) {
        return limits.constrain(vertical ? new Size(block, inline) : new Size(inline, block));
    }

    /// Places a child from the logical start edges.
    static void place(LayoutContext cx, Widget child, Size size, boolean vertical, boolean reverse,
                      float inline, float block) {
        float x = vertical ? block : inline;
        cx.place(child, reverse ? size.width() - x - cx.metrics(child).width() : x, vertical ? inline : block);
    }
}
