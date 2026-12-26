package org.glavo.oruto.spi.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Independent frame recipient, such as a window, scanout or session.
@SuppressWarnings("exports")
@NotNullByDefault
public record ConsumerId(long value) {
    /// Requires a positive identifier.
    public ConsumerId {
        if (value <= 0) throw new IllegalArgumentException("Consumer ID must be positive");
    }
}
