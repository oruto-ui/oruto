package org.glavo.oruto.widgets.svg;

import org.glavo.oruto.svg.SVGAspectFit;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.svg.SVGRenderOptions;
import java.util.Objects;
import org.glavo.oruto.widgets.IconPainter;
import org.jetbrains.annotations.NotNullByDefault;

/// Helpers for adapting immutable {@link SVGDocument} assets to widget icon slots.
@NotNullByDefault
public final class SvgIcons {
    /// Static utility class.
    private SvgIcons() {
    }

    /// Creates an {@link IconPainter} that renders `document` fitted inside icon bounds using the
    /// button's dynamic foreground ink as `currentColor`.
    public static IconPainter painter(SVGDocument document) {
        Objects.requireNonNull(document, "document");
        return (canvas, bounds, ink, strokeWidth) -> document.paint(
                canvas,
                bounds,
                SVGRenderOptions.DEFAULT.withCurrentColor(ink).withFit(SVGAspectFit.CONTAIN));
    }
}
