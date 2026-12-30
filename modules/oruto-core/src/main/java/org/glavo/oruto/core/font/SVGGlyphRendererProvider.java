package org.glavo.oruto.core.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Service-provider interface supplying an optional OpenType SVG glyph compiler.
@FunctionalInterface
@NotNullByDefault
public interface SVGGlyphRendererProvider {
    /// Creates a new OpenType SVG glyph renderer instance.
    SVGGlyphRenderer create();
}
