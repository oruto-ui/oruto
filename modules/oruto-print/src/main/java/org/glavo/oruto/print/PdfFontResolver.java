package org.glavo.oruto.print;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.FontFace;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves scene font resource identifiers to parsed {@link FontFace} instances.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface PdfFontResolver {
    /// Empty resolver returning null for every identifier.
    PdfFontResolver EMPTY = id -> null;

    /// Returns the matching font face, or null when unavailable.
    @Nullable FontFace resolve(FontResourceId id);
}
