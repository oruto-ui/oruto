package org.glavo.oruto.scene;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Color at a normalized gradient position.
@SuppressWarnings("exports")
@NotNullByDefault
public record ColorStop(float offset, Color color) {
    /// Requires a position in the closed unit interval.
    public ColorStop {
        if (!(offset >= 0 && offset <= 1)) {
            throw new IllegalArgumentException("Invalid gradient stop");
        }
        Objects.requireNonNull(color);
    }
}
