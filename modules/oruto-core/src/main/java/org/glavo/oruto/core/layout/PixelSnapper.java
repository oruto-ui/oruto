package org.glavo.oruto.core.layout;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Rounds absolute edges so neighboring boxes share the same pixel boundary.
@SuppressWarnings("exports")
@NotNullByDefault
public final class PixelSnapper {
    /// Static operations only.
    private PixelSnapper() {}

    /// Validates the device mapping.
    static void checkScale(float scale) {
        if (!(scale > 0) || !Float.isFinite(scale)) throw new IllegalArgumentException("Invalid scale");
    }

    /// Converts an absolute logical rectangle to device bounds.
    public static IntRect snap(Rect rect, float scale) {
        checkScale(scale);
        int x = Math.round(rect.x() * scale);
        int y = Math.round(rect.y() * scale);
        return new IntRect(x, y, Math.subtractExact(Math.round(rect.maxX() * scale), x),
                Math.subtractExact(Math.round(rect.maxY() * scale), y));
    }

    /// Maps shared device edges back to the logical scene.
    public static Rect toLogical(IntRect pixels, float scale) {
        checkScale(scale);
        return new Rect(pixels.x() / scale, pixels.y() / scale, pixels.width() / scale, pixels.height() / scale);
    }
}
