package org.glavo.oruto.print;

import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves scene image identifiers to packed 8-bit pixel data.
@FunctionalInterface
@NotNullByDefault
public interface PDFImageResolver {
    /// Empty resolver returning null for every identifier.
    PDFImageResolver EMPTY = id -> null;

    /// Returns the matching image data, or null when unavailable.
    @Nullable PDFImageData resolve(ImageResourceId id);
}
