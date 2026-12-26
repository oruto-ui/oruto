package org.glavo.oruto.base.resource;

import org.jetbrains.annotations.*;
/// Stable identity of an offscreen producer.
@NotNullByDefault
@SuppressWarnings("exports")
public record ExternalSurfaceId(long value) {
    /// Reserves zero for missing surfaces.
    public ExternalSurfaceId {
        if (value <= 0) throw new IllegalArgumentException("Invalid external surface ID");
    }
}
