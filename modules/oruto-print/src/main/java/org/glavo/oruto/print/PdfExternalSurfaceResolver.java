package org.glavo.oruto.print;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves external surface snapshots to packed 8-bit pixel data for printing.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface PdfExternalSurfaceResolver {
    /// Empty resolver returning null for every identifier.
    PdfExternalSurfaceResolver EMPTY = id -> null;

    /// Returns the matching external surface snapshot, or null when unavailable.
    @Nullable PdfImageData resolve(ExternalSurfaceId id);
}
