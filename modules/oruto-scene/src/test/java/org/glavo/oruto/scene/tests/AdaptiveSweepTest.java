package org.glavo.oruto.scene.tests;

import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.geometry.StrokeExpander;
import org.glavo.oruto.scene.strips.LineBuffer;
import org.glavo.oruto.scene.strips.StripRasterizer;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/// Checks adaptive stroke coverage against the original device-row sweep.
@NotNullByDefault
final class AdaptiveSweepTest {
    /// Includes sharp reversals, repeated coordinates, intersections and horizontal joins.
    private static Path wave() {
        var path = Path.builder();
        path.moveTo(-10, 20);
        var random = new Random(46);
        for (int i = 0; i < 400; i++) {
            float x = i * 0.75f - 10;
            float y = (i % 2 == 0 ? 22 : 45) + random.nextFloat() * 8;
            path.lineTo(x, y);
            if (i % 17 == 0) {
                path.lineTo(x + 0.35f, y);
                path.lineTo(x + 0.35f, y + 2);
            }
        }
        return path.build();
    }

    /// Checks nonaligned clipping and repeated reuse of the same line and strip workspaces.
    @Test void clippedStroke() {
        var path = wave();
        var lines = new LineBuffer();
        var strips = new StripRasterizer();
        var flat = new PathFlattener();
        for (boolean vertical : new boolean[]{false, true, false}) {
            int width = vertical ? 53 : 263;
            int height = vertical ? 263 : 53;
            float[] expected = new float[width * height];
            float[] actual = new float[width * height];
            for (boolean adaptive : new boolean[]{false, true}) {
                lines.reset(9, 13, width, height);
                if (adaptive) lines.enableAdaptiveSweep(path.verbCount());
                if (vertical) flat.begin(0, 1, 0.25, 1, 0, 0.5, 0.003f, true, lines);
                else flat.begin(1, 0, 0.5, 0, 1, 0.25, 0.003f, true, lines);
                StrokeExpander.expand(path, Stroke.width(1.5f).capRound().joinRound(), 0.05f, flat);
                flat.finish();
                strips.reset();
                strips.append(lines, FillRule.NON_ZERO);
                int count = strips.size();
                assertTrue(count > 0);
                for (int i = 1; i < count; i++) {
                    assertTrue(strips.top(i) > strips.top(i - 1) || strips.top(i) == strips.top(i - 1)
                            && strips.left(i) >= strips.right(i - 1));
                }
                strips.append(lines, FillRule.NON_ZERO);
                assertEquals(2 * count, strips.size());
                strips.copy(count, 2 * count, 0, 0, width, height, adaptive ? actual : expected);
            }
            assertArrayEquals(expected, actual, 1f / 255 + 1e-7f);
        }
    }

    /// Dense vertical rectangles produce long repeated spans in the transposed grid.
    @Test void repeatedSpansAndClippedEdges() {
        var lines = new LineBuffer();
        var strips = new StripRasterizer();
        for (var rule : FillRule.values()) {
            lines.reset(3, 7, 301, 93);
            lines.enableAdaptiveSweep(800);
            for (int i = -10; i < 320; i += 2) {
                lines.accept(i, -5, i + 1, -5);
                lines.accept(i + 1, -5, i + 1, 99);
                lines.accept(i + 1, 99, i, 99);
                lines.accept(i, 99, i, -5);
            }
            strips.reset();
            strips.append(lines, rule);
            float[] mask = new float[304 * 96];
            strips.copy(0, strips.size(), 0, 0, 304, 96, mask);
            for (int y = 0; y < 96; y++) {
                for (int x = 0; x < 304; x++) {
                    assertEquals(y >= 7 && y < 93 && x < 301 && x % 2 == 0 ? 1f : 0f, mask[y * 304 + x]);
                }
            }
        }
    }
}
