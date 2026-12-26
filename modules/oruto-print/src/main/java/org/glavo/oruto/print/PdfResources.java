package org.glavo.oruto.print;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Resource lookup bundle decouple-supplied by callers during PDF export.
@SuppressWarnings("exports")
@NotNullByDefault
public record PdfResources(PdfFontResolver fonts, PdfImageResolver images, PdfExternalSurfaceResolver externals) {
    /// Empty bundle returning null for every font, image, and external surface.
    public static final PdfResources EMPTY = new PdfResources(
            PdfFontResolver.EMPTY, PdfImageResolver.EMPTY, PdfExternalSurfaceResolver.EMPTY);

    /// Validates non-null resolvers.
    public PdfResources {
        Objects.requireNonNull(fonts);
        Objects.requireNonNull(images);
        Objects.requireNonNull(externals);
    }

    /// Creates a bundle with no external surface resolver.
    public PdfResources(PdfFontResolver fonts, PdfImageResolver images) {
        this(fonts, images, PdfExternalSurfaceResolver.EMPTY);
    }
}
