package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.LineCap;
import org.glavo.oruto.scene.LineJoin;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.geometry.StrokeExpander;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Stroke geometry under degenerate and dashed inputs.
@NotNullByDefault
class StrokeExpanderTest {
    /// Finite vertices are enforced by the receiving path builder.
    private static Path expand(Path p, Stroke s) {
        var out = Path.builder();
        StrokeExpander.expand(p, s, 0.01f, out);
        var path = out.build();
        float reach = s.conservativeOutset();
        var limit = p.controlBounds().outset(reach, reach);
        var box = path.controlBounds();
        assertTrue(path.isEmpty() || box.intersect(limit).equals(box));
        return path;
    }

    /// Covers each cap, join, dash phase and closing seam.
    @Test
    void joins() {
        var b = Path.builder();
        b.lineTo(10, 0);
        b.lineTo(2, 6);
        var open = b.build();
        b.closePath();
        var closed = b.build();
        for (var cap : LineCap.values()) {
            for (var join : LineJoin.values()) {
                var s = Stroke.width(2).cap(cap).join(join);
                assertFalse(expand(open, s).isEmpty());
                assertFalse(expand(closed, s).isEmpty());
                var dash = s.dashed(3, 1, 2);
                assertEquals(expand(closed, dash.dashOffset(-1)), expand(closed, dash.dashOffset(11)));
            }
        }
        assertEquals(expand(open, Stroke.width(2).joinBevel()), expand(open, Stroke.width(2).miterLimit(1)));
        assertNotEquals(expand(open, Stroke.width(2).joinBevel()), expand(open, Stroke.width(2)));
    }

    /// The inner corner reaches the offset intersection without doubling back at either tip.
    @Test
    void trimmedInnerCorner() {
        var b = Path.builder();
        b.moveTo(0, 0);
        b.lineTo(10, 0);
        b.lineTo(10, 10);
        var expected = Path.builder();
        expected.moveTo(0, 1);
        expected.lineTo(9, 1);
        expected.lineTo(9, 10);
        expected.lineTo(11, 10);
        expected.lineTo(11, 0);
        expected.lineTo(10, -1);
        expected.lineTo(0, -1);
        expected.closePath();
        assertEquals(expected.build(), expand(b.build(), Stroke.width(2).joinBevel()));
    }

    /// Isolated points produce only round or square caps.
    @Test
    void points() {
        var b = Path.builder();
        b.moveTo(3, 3);
        b.lineTo(3, 3);
        b.closePath();
        assertTrue(expand(b.build(), Stroke.width(2)).isEmpty());
        assertEquals(new Rect(2, 2, 2, 2), expand(b.build(), Stroke.width(2).capSquare()).controlBounds());
        assertTrue(expand(b.build(), Stroke.width(2).capRound()).verbCount() > 10);
    }

    /// Zero-length leading dash segments do not stall or skip when dash offset is zero.
    @Test
    void zeroLeadingDash() {
        var b = Path.builder();
        b.moveTo(0, 0);
        b.lineTo(40, 0);
        var expanded = expand(b.build(), Stroke.width(2).dashed(0f, 20f));
        assertTrue(expanded.isEmpty());
    }

    /// Thick closed strokes never flip their inner contour and leave a hole in the solid center.
    @Test
    void thickClosedStrokeKeepsCenterSolid() {
        var b = Path.builder();
        b.moveTo(0, 0);
        b.lineTo(10, 0);
        b.lineTo(10, 10);
        b.lineTo(0, 10);
        b.closePath();
        var expanded = expand(b.build(), Stroke.width(14));
        assertFalse(expanded.isEmpty());
        // Compute non-zero winding at the square center (5, 5).
        var pts = new java.util.ArrayList<float[]>();
        var starts = new java.util.ArrayList<Integer>();
        final int[] start = {0};
        expanded.forEach(new org.glavo.oruto.scene.PathSink() {
            @Override public void moveTo(float x, float y) {
                start[0] = pts.size();
                starts.add(start[0]);
                pts.add(new float[]{x, y});
            }
            @Override public void lineTo(float x, float y) {
                pts.add(new float[]{x, y});
            }
            @Override public void quadTo(float x1, float y1, float x, float y) { lineTo(x, y); }
            @Override public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) { lineTo(x, y); }
            @Override public void closePath() {
                if (pts.size() > start[0]) pts.add(pts.get(start[0]));
            }
        });
        int winding = 0;
        var startSet = new java.util.HashSet<>(starts);
        for (int i = 0; i + 1 < pts.size(); i++) {
            if (startSet.contains(i + 1)) continue;
            float[] p0 = pts.get(i), p1 = pts.get(i + 1);
            if (p0[1] <= 5f && p1[1] > 5f && (p1[0] - p0[0]) * (5f - p0[1]) - (5f - p0[0]) * (p1[1] - p0[1]) > 0f) {
                winding++;
            } else if (p0[1] > 5f && p1[1] <= 5f && (p1[0] - p0[0]) * (5f - p0[1]) - (5f - p0[0]) * (p1[1] - p0[1]) < 0f) {
                winding--;
            }
        }
        assertNotEquals(0, winding, "Center of width-14 stroke over 10x10 square must be filled");
    }
}
