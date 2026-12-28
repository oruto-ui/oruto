package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;

/// Script reference calibration and curve-preserving light grid fitting.
@NotNullByDefault
final class AutoHintingTest {
    /// One horizontal stroke with an arbitrary top edge.
    private static byte[] bar(int height) {
        return cat(words(1, 0, 0, 500, height, 3, 0), bytes(1, 1, 1, 1),
                words(0, 500, 0, -500, 0, 0, height, 0));
    }

    /// Maps H, O, x and a Han character onto distinct synthetic outlines.
    private static FontFace sample() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(64, 0, 4,
                72, 72, 1, 79, 79, 2, 120, 120, 3, 0x4e09, 0x4e09, 4));
        return FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(714), bar(485),
                composite(35, 5, 0, 0, 35, 5, 0, 100, 3, 5, 0, 200), bar(60))
                .put(TableTag.CMAP, cmap).build());
    }

    /// The cap and x-height are sampled independently.
    @Test void calibrated() {
        var face = sample();
        var sink = new OutlineProbe();
        var scratch = new GlyphOutlineScratch();
        for (int i = 1; i <= 3; i++) {
            sink.reset();
            face.emitOutline(i, 12, false, OutlineHinting.AUTO_LIGHT, sink, scratch);
            assertEquals(i == 3 ? 6 : 8, sink.coords[5]);
            assertEquals(6, sink.coords[4]);
        }
    }

    /// Three closely spaced bars retain their ink and counters after reflection.
    @Test void denseStems() {
        var sink = new OutlineProbe();
        sample().emitOutline(4, 10, true, OutlineHinting.AUTO_LIGHT, sink);
        assertEquals(3, sink.contours);
        for (int i = 5; i < sink.used; i += 4) assertTrue(sink.coords[i] < sink.coords[i - 4]);
    }

    /// Cubic commands retain their horizontal positions and curve count.
    @Test void cubic() {
        var face = CffOutlineTest.classic(false);
        var before = new OutlineProbe();
        var after = new OutlineProbe();
        face.emitOutline(0, 14, false, before);
        face.emitOutline(0, 14, false, OutlineHinting.AUTO_LIGHT, after);
        assertEquals(before.curves, after.curves);
        for (int i = 0; i < before.used; i += 2) assertEquals(before.coords[i], after.coords[i], 1e-5);
    }
}
