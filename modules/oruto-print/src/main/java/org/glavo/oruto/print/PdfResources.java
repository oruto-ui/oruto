package org.glavo.oruto.print;

import java.util.Objects;
import org.glavo.oruto.scene.GlyphColorResolver;
import org.jetbrains.annotations.NotNullByDefault;

/// Resource lookup bundle decouple-supplied by callers during PDF export.
@NotNullByDefault
public record PdfResources(PdfFontResolver fonts, PdfImageResolver images, PdfExternalSurfaceResolver externals,
                           GlyphColorResolver glyphs) {
    /// Empty bundle returning null for every font, image, and external surface.
    public static final PdfResources EMPTY = new PdfResources(
            PdfFontResolver.EMPTY, PdfImageResolver.EMPTY, PdfExternalSurfaceResolver.EMPTY);

    /// Validates non-null resolvers.
    public PdfResources {
        Objects.requireNonNull(fonts);
        Objects.requireNonNull(images);
        Objects.requireNonNull(externals);
        Objects.requireNonNull(glyphs);
    }

    /// Creates a bundle with built-in font artwork only.
    public PdfResources(PdfFontResolver fonts, PdfImageResolver images, PdfExternalSurfaceResolver externals) {
        this(fonts, images, externals, GlyphColorResolver.EMPTY);
    }

    /// Creates a bundle with no external surface resolver.
    public PdfResources(PdfFontResolver fonts, PdfImageResolver images) {
        this(fonts, images, PdfExternalSurfaceResolver.EMPTY);
    }
}
