package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A clip defined by a local Path.
@SuppressWarnings("exports")
@NotNullByDefault
public record PathClip(Path path, FillRule fillRule) implements ClipShape {
    /// Requires complete clip geometry.
    public PathClip {
        Objects.requireNonNull(path);
        Objects.requireNonNull(fillRule);
    }

    /// Encloses the clipping region.
    @Override
    public Rect bounds() {
        return path.controlBounds();
    }
}
