package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A clip defined by a local Rect.
@SuppressWarnings("exports")
@NotNullByDefault
public record RectClip(Rect rect) implements ClipShape {
    /// Requires complete clip geometry.
    public RectClip {
        Objects.requireNonNull(rect);
    }

    /// Encloses the clipping region.
    @Override
    public Rect bounds() {
        return rect;
    }
}
