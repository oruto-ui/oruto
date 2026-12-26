package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Placement relative to the owner's logical coordinate system.
@SuppressWarnings("exports")
@NotNullByDefault
public record PopupAnchor(Rect anchorRectLogical, Point offsetLogical, PopupFlipRule flipRule) {
    /// Requires the owner rectangle, offset and flip policy.
    public PopupAnchor {
        Objects.requireNonNull(anchorRectLogical);
        Objects.requireNonNull(offsetLogical);
        Objects.requireNonNull(flipRule);
    }
}
