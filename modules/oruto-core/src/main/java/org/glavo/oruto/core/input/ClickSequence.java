package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Summary of an active consecutive click sequence on a stable logical target.
@SuppressWarnings("exports")
@NotNullByDefault
public record ClickSequence(int count, long firstTimestampNanos, long lastTimestampNanos) {
    /// Empty sequence before any click.
    public static final ClickSequence NONE = new ClickSequence(0, 0L, 0L);

    /// Validates non-negative click count.
    public ClickSequence {
        if (count < 0) throw new IllegalArgumentException("Negative click count");
    }
}
