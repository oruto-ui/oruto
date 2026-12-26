package org.glavo.oruto.spi.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Obligation at the end of a resource lifetime.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ResourceOwnership {
    /// Free the allocation.
    OWNED,
    /// Notify the external owner without destroying its allocation.
    BORROWED
}
