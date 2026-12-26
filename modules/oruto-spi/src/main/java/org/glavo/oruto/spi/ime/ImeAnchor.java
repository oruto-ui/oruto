package org.glavo.oruto.spi.ime;

import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Logical exclusion and insertion rectangles.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImeAnchor(Rect targetClauseLogical, Rect caretLogical, ImeTextOrientation orientation) {
    /// Requires both rectangles even for an empty target clause.
    public ImeAnchor {
        Objects.requireNonNull(targetClauseLogical);
        Objects.requireNonNull(caretLogical);
        Objects.requireNonNull(orientation);
    }
}
