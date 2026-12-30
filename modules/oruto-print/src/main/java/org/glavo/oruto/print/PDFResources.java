package org.glavo.oruto.print;

import java.util.Objects;
import org.glavo.oruto.scene.GlyphColorResolver;
import org.jetbrains.annotations.NotNullByDefault;

/// Resource lookup bundle decouple-supplied by callers during PDF export.
@NotNullByDefault
public record PDFResources(PDFFontResolver fonts, PDFImageResolver images, PDFExternalSurfaceResolver externals,
                           GlyphColorResolver glyphs) {
    /// Empty bundle returning null for every font, image, and external surface.
    public static final PDFResources EMPTY = new PDFResources(
            PDFFontResolver.EMPTY, PDFImageResolver.EMPTY, PDFExternalSurfaceResolver.EMPTY);

    /// Validates non-null resolvers.
    public PDFResources {
        Objects.requireNonNull(fonts);
        Objects.requireNonNull(images);
        Objects.requireNonNull(externals);
        Objects.requireNonNull(glyphs);
    }

    /// Creates a bundle with built-in font artwork only.
    public PDFResources(PDFFontResolver fonts, PDFImageResolver images, PDFExternalSurfaceResolver externals) {
        this(fonts, images, externals, GlyphColorResolver.EMPTY);
    }

    /// Creates a bundle with no external surface resolver.
    public PDFResources(PDFFontResolver fonts, PDFImageResolver images) {
        this(fonts, images, PDFExternalSurfaceResolver.EMPTY);
    }
}
