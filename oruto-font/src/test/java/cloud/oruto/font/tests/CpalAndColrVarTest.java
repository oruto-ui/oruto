package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Affine;
import cloud.oruto.font.*;
import cloud.oruto.font.table.GlyphPositionAdjustment;
import java.util.Objects;
import static cloud.oruto.font.TableTag.*;
import static cloud.oruto.font.tests.TestFontBuilder.*;

/// One shared variation region across paint, placement and anchor records.
@NotNullByDefault
final class CpalAndColrVarTest  {
    /// Observed translation.
    private float translation;
    /// Observed foreground opacity.
    private float opacity;

    /// Captures variable paint results.
    private final ColorFontTest painter = new ColorFontTest() {
        @Override public void pushTransform(Affine matrix) { translation = matrix.m02(); }
        @Override public void fillSolid(Color color) { opacity = color.alpha(); }
    };

    /// Distinct light and dark palettes and a positive weight-axis region.
    private static FontFace fixture() {
        var fvar = cat(words(1, 0, 16, 2, 1, 20, 0, 8), ints(VariationAxis.WGHT.value(),
                100 << 16, 400 << 16, 900 << 16), words(0, 256));
        var palette = cat(words(1, 1, 2, 2), ints(28), words(0, 1), ints(36, 0, 0, -1, 255, 1, 2));
        var store = cat(words(1), ints(12), words(1), ints(22),
                words(1, 1, 0, 16384, 16384, 3, 1, 1, 0, 30, 0, 8192));
        var solid = cat(bytes(3), words(65535, 4096), ints(2));
        var translate = cat(bytes(15, 0, 0, 12), words(1, 2), ints(0));
        var graph = cat(words(1, 0), ints(0, 0), words(0), ints(34, 0, 0, 0, 65),
                ints(1), words(1), ints(10), translate, solid, store);
        var gdef = cat(words(1, 3, 0, 0, 0, 0, 0), ints(18), store);
        var value = words(1, 8, 64, 14, 1, 1, 1, 0, 0, 0x8000);
        var mark = words(1, 12, 18, 1, 24, 36, 1, 1, 2, 1, 1, 1,
                1, 0, 6, 1, 0, 0, 1, 4, 3, 100, 200, 10, 0, 0, 0, 0x8000);
        var gpos = LayoutFixtures.layout("mark", LayoutFixtures.lookup(1, 0, value), LayoutFixtures.lookup(4, 0, mark));
        return FontFace.parse(new TestFontBuilder().put(CPAL, palette).put(COLR, graph)
                .put(FVAR, fvar).put(GDEF, gdef).put(GPOS, gpos).build());
    }

    /// Checks both default and peak coordinates.
    @Test void variation() {
        var base = fixture();
        assertEquals(0, base.selectColorPalette(false));
        assertEquals(1, base.selectColorPalette(true));
        assertEquals(2, base.colorPaletteCount());
        assertTrue(base.paintColorGlyph(1, 0, Color.WHITE, painter));
        assertEquals(1, translation);
        assertEquals(.25f, opacity);
        var heavy = base.withVariations(VariationSetting.weight(900));
        assertEquals(30, heavy.gdefVariationDelta(0, 0));
        assertEquals(0, heavy.gdefVariationDelta(0, 99));
        assertTrue(heavy.paintColorGlyph(1, 1, Color.WHITE, painter));
        assertEquals(31, translation);
        assertEquals(.75f, opacity);
        var table = Objects.requireNonNull(heavy.gpos());
        var adjustment = new GlyphPositionAdjustment();
        assertTrue(table.lookupSinglePos(table.subtableOffset(0, 0), 1, adjustment));
        assertEquals(30, adjustment.xAdvance());
        assertTrue(table.lookupMarkBasePos(table.subtableOffset(1, 0), 1, 2,
                (x, y, mx, my) -> assertEquals(130, x)));
    }
}
