package org.glavo.oruto.print;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves external surface snapshots to packed 8-bit pixel data for printing.
@FunctionalInterface
@NotNullByDefault
public interface PDFExternalSurfaceResolver {
    /// Empty resolver returning null for every identifier.
    PDFExternalSurfaceResolver EMPTY = id -> null;

    /// Returns the matching external surface snapshot, or null when unavailable.
    @Nullable PDFImageData resolve(ExternalSurfaceId id);
}
