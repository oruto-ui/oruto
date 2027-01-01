package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.jetbrains.annotations.NotNullByDefault;

/// Exact pure-Java geometric queries over immutable {@link Path} outlines.
@NotNullByDefault
public final class PathGeometry {
    /// Flattening tolerance in path coordinates used during point-in-fill ray casting.
    private static final float FLATTEN_TOLERANCE = 0.5f;

    /// Static utility methods only.
    private PathGeometry() {}

    /// Reports whether {@code (x, y)} lies inside {@code path} according to {@code fillRule}.
    ///
    /// Flattens contours lazily using {@link PathFlattener} with half-open vertical ray crossings
    /// to avoid double-counting vertices and requires zero heap allocations beyond the thread-local worker.
    public static boolean contains(Path path, float x, float y, FillRule fillRule) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || path.isEmpty()) return false;
        if (!path.controlBounds().contains(x, y)) return false;

        int[] winding = {0};
        boolean[] odd = {false};
        boolean evenOdd = fillRule == FillRule.EVEN_ODD;
        PathFlattener.flatten(path, Affine.IDENTITY, FLATTEN_TOLERANCE, true, (x0, y0, x1, y1) -> {
            if (y0 == y1) return;
            boolean upward = y1 > y0;
            // Half-open [minY, maxY) interval prevents double-counting shared contour vertices.
            if (upward) {
                if (y < y0 || y >= y1) return;
            } else {
                if (y < y1 || y >= y0) return;
            }
            double t = ((double) y - y0) / ((double) y1 - y0);
            double xIntersect = x0 + t * ((double) x1 - x0);
            if (xIntersect > x) {
                if (evenOdd) odd[0] = !odd[0];
                else winding[0] += upward ? 1 : -1;
            }
        });
        return evenOdd ? odd[0] : winding[0] != 0;
    }
}
