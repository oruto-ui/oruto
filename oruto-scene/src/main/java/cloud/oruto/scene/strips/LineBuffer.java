package cloud.oruto.scene.strips;

import cloud.oruto.scene.geometry.LineSegmentSink;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Vertically clipped edges, retaining winding contributions left of the viewport.
@NotNullByDefault
public final class LineBuffer implements LineSegmentSink {
    /// Creates an empty buffer. Call reset before collecting edges.
    public LineBuffer() {}

    /// Directed segment endpoints.
    float[] x0 = new float[64], y0 = new float[64], x1 = new float[64], y1 = new float[64];
    /// Active edges and clip bounds.
    int size, left, top, right, bottom;

    /// Vertical range touched by retained edges.
    int minRow, maxRow;

    /// Starts an empty batch in device coordinates.
    public void reset(int left, int top, int right, int bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        minRow = bottom;
        maxRow = top;
        size = 0;
    }

    /// Clips only the vertical extent. Horizontal edges have zero signed area.
    @Override
    public void accept(float ax, float ay, float bx, float by) {
        if (ay == by || Math.max(ay, by) <= top || Math.min(ay, by) >= bottom || Math.min(ax, bx) >= right) return;
        if (size == x0.length) {
            int n = size * 2;
            x0 = Arrays.copyOf(x0, n);
            y0 = Arrays.copyOf(y0, n);
            x1 = Arrays.copyOf(x1, n);
            y1 = Arrays.copyOf(y1, n);
        }
        double slope = ((double) bx - ax) / ((double) by - ay);
        float u = Math.clamp(ay, top, bottom), v = Math.clamp(by, top, bottom);
        minRow = Math.min(minRow, (int)Math.min(u, v));
        maxRow = Math.max(maxRow, (int)Math.ceil(Math.max(u, v)));
        x0[size] = (float) (ax + (u - (double) ay) * slope);
        y0[size] = u;
        x1[size] = (float) (bx + (v - (double) by) * slope);
        y1[size++] = v;
    }
}
