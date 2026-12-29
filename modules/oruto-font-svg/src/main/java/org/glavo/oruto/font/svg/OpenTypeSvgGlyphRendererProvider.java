package org.glavo.oruto.font.svg;

import org.glavo.oruto.core.font.SvgGlyphRenderer;
import org.glavo.oruto.core.font.SvgGlyphRendererProvider;
import org.jetbrains.annotations.NotNullByDefault;

/// ServiceLoader provider creating {@link OpenTypeSvgGlyphRenderer} instances.
@NotNullByDefault
public final class OpenTypeSvgGlyphRendererProvider implements SvgGlyphRendererProvider {
    /// Public no-arg constructor for {@link java.util.ServiceLoader}.
    public OpenTypeSvgGlyphRendererProvider() {}

    /// Creates a fresh OpenType SVG glyph compiler.
    @Override
    public SvgGlyphRenderer create() {
        return new OpenTypeSvgGlyphRenderer();
    }
}
