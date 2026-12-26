package org.glavo.oruto.base.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical font face identity independent of storage and device lifetime.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontResourceId(long value) {
    /// Requires a positive identifier.
    public FontResourceId {
        if (value <= 0) {
            throw new IllegalArgumentException("Resource ID must be positive");
        }
    }
}
