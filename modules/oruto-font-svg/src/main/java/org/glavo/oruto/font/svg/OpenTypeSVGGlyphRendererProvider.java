package org.glavo.oruto.font.svg;

import org.glavo.oruto.core.font.SVGGlyphRenderer;
import org.glavo.oruto.core.font.SVGGlyphRendererProvider;
import org.jetbrains.annotations.NotNullByDefault;

/// ServiceLoader provider creating {@link OpenTypeSVGGlyphRenderer} instances.
@NotNullByDefault
public final class OpenTypeSVGGlyphRendererProvider implements SVGGlyphRendererProvider {
    /// Public no-arg constructor for {@link java.util.ServiceLoader}.
    public OpenTypeSVGGlyphRendererProvider() {}

    /// Creates a fresh OpenType SVG glyph compiler.
    @Override
    public SVGGlyphRenderer create() {
        return new OpenTypeSVGGlyphRenderer();
    }
}
