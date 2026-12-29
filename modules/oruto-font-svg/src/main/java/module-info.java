/// Optional OpenType SVG glyph compiler bridging oruto-core and oruto-svg.
module org.glavo.oruto.font.svg {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.svg;

    provides org.glavo.oruto.core.font.SvgGlyphRendererProvider
            with org.glavo.oruto.font.svg.OpenTypeSvgGlyphRendererProvider;

    exports org.glavo.oruto.font.svg;
}
