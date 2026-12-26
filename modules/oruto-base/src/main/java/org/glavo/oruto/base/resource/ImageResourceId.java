package org.glavo.oruto.base.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical image identity independent of storage and device lifetime.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImageResourceId(long value) {
    /// Requires a positive identifier.
    public ImageResourceId {
        if (value <= 0) {
            throw new IllegalArgumentException("Resource ID must be positive");
        }
    }
}
