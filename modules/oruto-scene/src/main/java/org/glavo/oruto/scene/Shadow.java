package org.glavo.oruto.scene;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Offset and blur of an inset or outer shadow.
@SuppressWarnings("exports")
@NotNullByDefault
public record Shadow(float offsetX, float offsetY, float blurRadius, float spreadRadius, Color color, boolean inset) {
    /// Requires finite geometry and a nonnegative blur.
    public Shadow {
        Objects.requireNonNull(color);
        if (!Float.isFinite(offsetX) || !Float.isFinite(offsetY) || !Float.isFinite(spreadRadius)
                || !Float.isFinite(blurRadius) || blurRadius < 0) {
            throw new IllegalArgumentException("Invalid shadow");
        }
    }

    /// Creates an outer shadow without spread.
    public static Shadow outer(float offsetX, float offsetY, float blurRadius, Color color) {
        return outer(offsetX, offsetY, blurRadius, 0, color);
    }

    /// Creates an outer shadow with signed spread.
    public static Shadow outer(float offsetX, float offsetY, float blurRadius, float spreadRadius, Color color) {
        return new Shadow(offsetX, offsetY, blurRadius, spreadRadius, color, false);
    }

    /// Creates an inset shadow with signed spread.
    public static Shadow inset(float offsetX, float offsetY, float blurRadius, float spreadRadius, Color color) {
        return new Shadow(offsetX, offsetY, blurRadius, spreadRadius, color, true);
    }

    /// Encloses the original box and the shifted three-radius blur footprint.
    public Rect expandBounds(Rect box) {
        if (inset || box.isEmpty()) {
            return box;
        }
        float pad = Math.max(0, spreadRadius) + (float) Math.ceil(3f * blurRadius);
        var shifted = new Rect(box.x() + offsetX, box.y() + offsetY, box.width(), box.height());
        return box.union(shifted.outset(pad, pad));
    }
}
