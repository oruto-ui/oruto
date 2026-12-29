package org.glavo.oruto.widgets.svg;

import org.glavo.oruto.svg.SvgAspectFit;
import org.glavo.oruto.svg.SvgDocument;
import org.glavo.oruto.svg.SvgRenderOptions;
import java.util.Objects;
import org.glavo.oruto.widgets.IconPainter;
import org.jetbrains.annotations.NotNullByDefault;

/// Helpers for adapting immutable {@link SvgDocument} assets to widget icon slots.
@NotNullByDefault
public final class SvgIcons {
    /// Static utility class.
    private SvgIcons() {
    }

    /// Creates an {@link IconPainter} that renders `document` fitted inside icon bounds using the
    /// button's dynamic foreground ink as `currentColor`.
    public static IconPainter painter(SvgDocument document) {
        Objects.requireNonNull(document, "document");
        return (canvas, bounds, ink, strokeWidth) -> document.paint(
                canvas,
                bounds,
                SvgRenderOptions.DEFAULT.withCurrentColor(ink).withFit(SvgAspectFit.CONTAIN));
    }
}
