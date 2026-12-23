package cloud.oruto.scene.tests;

import cloud.oruto.base.geometry.Affine;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.geometry.LineSegmentSink;
import cloud.oruto.scene.geometry.PathFlattener;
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
