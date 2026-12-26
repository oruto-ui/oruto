package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// Stable identity independent of physical mounts.
@SuppressWarnings("exports")
@NotNullByDefault
public record StateOwnerId(long value) {
    /// Positive IDs are never reused.
    public StateOwnerId {
        if (value <= 0) throw new IllegalArgumentException("Invalid state owner");
    }
}
