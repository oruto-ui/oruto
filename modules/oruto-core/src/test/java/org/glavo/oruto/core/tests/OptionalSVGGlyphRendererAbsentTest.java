package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.font.SVGGlyphRenderer;
import org.glavo.oruto.font.color.SVGGlyphDocument;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies graceful behavior when the optional {@code org.glavo.oruto.svg} module is absent.
@NotNullByDefault
final class OptionalSVGGlyphRendererAbsentTest {
    @Test
    void returnsNullWithoutLinkageErrorWhenSvgModuleAbsent() {
        assertNull(SVGGlyphRenderer.createDefault(),
                "oruto-core test runtime excludes oruto-svg, so createDefault() must return null cleanly");
    }

    private static final SystemFontProvider EMPTY_FONTS = new SystemFontProvider() {
        @Override public List<org.glavo.oruto.spi.font.SystemFontDescriptor> availableFonts() { return List.of(); }
        @Override public org.glavo.oruto.spi.font.@org.jetbrains.annotations.Nullable SystemFontDescriptor match(
                String familyName, int weight, boolean italic) { return null; }
        @Override public List<org.glavo.oruto.spi.font.SystemFontDescriptor> defaultFallbackChain(
                java.util.Locale locale) { return List.of(); }
    };

    @Test
    void fontManagerStillAllowsExplicitCustomSVGRenderer() {
        try (var manager = new FontManager(EMPTY_FONTS, null)) {
            var calls = new AtomicInteger();
            SVGGlyphRenderer custom = (fontId, doc, glyphId, unitsPerEm, fontSize, foreground, palette) -> {
                calls.incrementAndGet();
                return null;
            };
            manager.setSVGGlyphRenderer(custom);
            var doc = new SVGGlyphDocument(1, 1, "<svg/>".getBytes(StandardCharsets.UTF_8));
            assertNull(custom.render(new FontResourceId(1), doc, 1, 1000, 16f, Color.BLACK, List.of()));
            assertEquals(1, calls.get());
            manager.setSVGGlyphRenderer(null);
        }
    }
}
