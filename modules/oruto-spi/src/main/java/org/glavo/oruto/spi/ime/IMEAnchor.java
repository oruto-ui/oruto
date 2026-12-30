package org.glavo.oruto.spi.ime;

import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Logical exclusion and insertion rectangles.
@NotNullByDefault
public record IMEAnchor(Rect targetClauseLogical, Rect caretLogical, IMETextOrientation orientation) {
    /// Requires both rectangles even for an empty target clause.
    public IMEAnchor {
        Objects.requireNonNull(targetClauseLogical);
        Objects.requireNonNull(caretLogical);
        Objects.requireNonNull(orientation);
    }
}
