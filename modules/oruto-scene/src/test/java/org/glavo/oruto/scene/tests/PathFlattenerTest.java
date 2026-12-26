package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.geometry.LineSegmentSink;
import org.glavo.oruto.scene.geometry.PathFlattener;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Numeric subdivision and closure checks.
@NotNullByDefault
class PathFlattenerTest {
    /// Sample each chord against the corresponding transformed analytic curve.
    @Test
    void curves() {
        for (boolean cubic : new boolean[]{true, false}) {
            var path = Path.builder();
            path.moveTo(0, 0);
            if (cubic) path.cubicTo(0, 100, 100, 100, 100, 0);
            else path.quadTo(50, 100, 100, 0);
            var edges = new ArrayList<float[]>();
            PathFlattener.flatten(path.build(), Affine.scale(2, 1), 0.1f, false,
                    (x, y, u, v) -> edges.add(new float[]{x, y, u, v}));
            assertEquals(0, edges.getFirst()[0]);
            assertEquals(200, edges.getLast()[2]);
            for (int i = 0; i < edges.size(); i++) {
                var p = edges.get(i);
                for (int j = 0; j <= 20; j++) {
                    double f = j / 20.0, t = (i + f) / edges.size();
                    double x = 200 * (cubic ? t*t*(3-2*t) : t);
                    double y = (cubic ? 300 : 200) * t * (1-t);
                    assertTrue(Math.hypot(x - p[0] - f*(p[2]-p[0]), y - p[1] - f*(p[3]-p[1])) <= 0.1);
                }
            }
        }
    }

    /// Long curves retain their chord count and pass through each sampled position.
    @Test
    void longCurves() {
        for (boolean cubic : new boolean[]{true, false}) {
            var path = Path.builder();
            path.moveTo(0, 0);
            if (cubic) path.cubicTo(0, 8192, 8192, -8192, 8192, 0);
            else path.quadTo(4096, 8192, 8192, 0);
            var points = new ArrayList<float[]>();
            PathFlattener.flatten(path.build(), Affine.IDENTITY, 0.003f, false,
                    (x, y, u, v) -> points.add(new float[]{u, v}));
            int n = (int) Math.ceil(Math.sqrt((cubic ? 0.75 * Math.hypot(8192, 24576) : 4096) / 0.003f));
            assertEquals(n, points.size());
            for (int i = 1; i <= n; i++) {
                double t = (double) i / n;
                double x = 8192 * (cubic ? t * t * (3 - 2 * t) : t);
                double y = 8192 * t * (1 - t) * (cubic ? 3 * (1 - 2 * t) : 2);
                assertEquals(x, points.get(i - 1)[0], 0.0003);
                assertEquals(y, points.get(i - 1)[1], 0.0003);
            }
        }
    }

    /// Filling implicitly closes open contours.
    @Test
    void closure() {
        var b = Path.builder();
        b.lineTo(1, 1);
        b.moveTo(2, 3);
        b.lineTo(4, 5);
        b.closePath();
        int[] n = {0};
        LineSegmentSink sink = (x, y, u, v) -> n[0]++;
        PathFlattener.flatten(b.build(), Affine.IDENTITY, 1, false, sink);
        assertEquals(3, n[0]);
        PathFlattener.flatten(b.build(), Affine.IDENTITY, 1, true, sink);
        assertEquals(7, n[0]);
        assertThrows(IllegalArgumentException.class, () -> PathFlattener.flatten(b.build(), Affine.IDENTITY, 0, true, sink));
    }
}
