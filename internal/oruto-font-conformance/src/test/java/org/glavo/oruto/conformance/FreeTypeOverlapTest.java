package org.glavo.oruto.conformance;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Outline;
import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.util.freetype.FreeType.*;

/// Checks the reference rasterizer's handling of coincident contours.
@NotNullByDefault
final class FreeTypeOverlapTest {
    /// Touching boundaries and counter-wound holes do not imply multiple ink coverage.
    @Test void winding() {
        var probe = new OutlineOverlap();
        probe.accept(0, 0, 0, 1);
        probe.accept(2, 1, 2, 0);
        probe.accept(2, 0, 2, 1);
        probe.accept(3, 1, 3, 0);
        assertFalse(probe.detected());
        probe.accept(.5f, 1, .5f, 0);
        probe.accept(1, 0, 1, 1);
        assertFalse(probe.detected());
        probe.accept(1.5f, 0, 1.5f, 1);
        probe.accept(4, 1, 4, 0);
        assertTrue(probe.detected());
    }

    /// Both coordinates and curve tags must agree before adding the overlap flag.
    @Test void coincidentContours() {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        try (var stack = MemoryStack.stackPush()) {
            var pointer = stack.mallocPointer(1);
            assertEquals(0, FT_Init_FreeType(pointer));
            long library = pointer.get(0);
            try {
                var outline = FT_Outline.calloc(stack);
                assertEquals(0, FT_Outline_New(library, 9, 3, outline));
                try {
                    var points = outline.points();
                    var tags = outline.tags();
                    for (int i = 0; i < 3; i++) {
                        outline.contours().put(i, (short) (3 * i + 2));
                        int x = i == 1 ? 128 : 0;
                        points.get(3 * i).x(x).y(0);
                        points.get(3 * i + 1).x(x).y(64);
                        points.get(3 * i + 2).x(x + 64).y(0);
                    }
                    for (int i = 0; i < 9; i++) tags.put(i, (byte) 1);
                    var probe = new OutlineProbe();
                    probe.reset();
                    for (int i = 0; i < 3; i++) {
                        float x = i == 1 ? 2 : 0;
                        probe.moveTo(x, 0);
                        probe.lineTo(x, 1);
                        probe.lineTo(x + 1, 0);
                        if (i != 1) probe.lineTo(x, 0);
                        probe.closePath();
                    }
                    assertEquals(0, probe.compactDelta(outline));
                    outline.contours().put(0, (short) 1);
                    assertTrue(Float.isNaN(probe.compactDelta(outline)));
                    outline.contours().put(0, (short) 2);
                    int flags = outline.flags();
                    // Identical two-point contours retrace a segment without covering any area.
                    outline.contours().put(0, (short) 1).put(1, (short) 6);
                    points.get(7).x(0).y(0);
                    points.get(8).x(0).y(64);
                    assertFalse(FreeTypeParityOracle.prepareOverlap(outline));
                    assertEquals(flags, outline.flags());
                    outline.contours().put(0, (short) 2).put(1, (short) 5);
                    points.get(7).x(0).y(64);
                    points.get(8).x(64).y(0);
                    assertTrue(OutlineOverlap.detect(outline));
                    points.get(8).x(65);
                    assertFalse(FreeTypeParityOracle.prepareOverlap(outline));
                    points.get(8).x(64);
                    tags.put(7, (byte) 2);
                    assertTrue(Float.isNaN(probe.compactDelta(outline)));
                    tags.put(7, (byte) 5);
                    assertEquals(0, probe.compactDelta(outline));
                    tags.put(7, (byte) 0);
                    assertFalse(FreeTypeParityOracle.prepareOverlap(outline));
                    tags.put(7, (byte) 1);
                    assertTrue(FreeTypeParityOracle.prepareOverlap(outline));
                    assertEquals(flags | FT_OUTLINE_OVERLAP, outline.flags());
                } finally {
                    FT_Outline_Done(library, outline);
                }
            } finally {
                FT_Done_FreeType(library);
            }
        }
    }
}
