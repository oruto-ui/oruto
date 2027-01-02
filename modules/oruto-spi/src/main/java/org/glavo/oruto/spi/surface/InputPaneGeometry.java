package org.glavo.oruto.spi.surface;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Snapshot of the software keyboard or input pane geometry in logical surface coordinates.
@NotNullByDefault
public record InputPaneGeometry(InputPaneState state, Rect occludedRect, boolean animating) {
    /// Canonical closed state with zero occlusion.
    public static final InputPaneGeometry CLOSED = new InputPaneGeometry(InputPaneState.CLOSED, Rect.EMPTY, false);

    /// Validates non-null state and occlusion rectangle.
    public InputPaneGeometry {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(occludedRect, "occludedRect");
    }
}
