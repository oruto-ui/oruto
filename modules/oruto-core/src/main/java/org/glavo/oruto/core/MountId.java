package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// Node identity qualified by its current binding generation.
@SuppressWarnings("exports")
@NotNullByDefault
public record MountId(long id, long generation) {
    /// A fresh node starts at generation zero.
    public MountId {
        if (id <= 0 || generation < 0) throw new IllegalArgumentException("Invalid mount identity");
    }
}
