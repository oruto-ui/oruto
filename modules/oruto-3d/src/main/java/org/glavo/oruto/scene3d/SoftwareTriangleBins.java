package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Paint-ordered triangle chains for independent 64 × 64 pixel color and depth regions.
@NotNullByDefault
final class SoftwareTriangleBins {
    /// Tile side length in pixels.
    static final int SIZE = 64;
    /// Limits retained triangle references for meshes with extensive overdraw.
    private static final int LIMIT = 1 << 20;
    /// Pixel dimensions and row pitch in tiles.
    int width, height, pitch;
    /// Nonempty tile indices and their first entries.
    int[] active = new int[0], head = new int[0];
    /// Index-buffer offset across concatenated instances and successor per entry.
    int[] face = new int[256], next = new int[256];
    /// Number of face references in the current build.
    private int used;
    /// Number of live tiles.
    int count;
    /// Next unclaimed tile, shared by the caller and helpers.
    final AtomicInteger cursor = new AtomicInteger();

    /// Returns the signed screen area, or zero for a culled or degenerate face.
    static double visibleArea(float x0, float y0, float x1, float y1, float x2, float y2, GPUCullMode cull) {
        // A positive result is front facing in the Y-down viewport.
        double area = ((double) y1 - y0) * ((double) x2 - x0) - ((double) x1 - x0) * ((double) y2 - y0);
        if (Math.abs(area) < 1e-6f || (cull == GPUCullMode.BACK && area < 0)
                || (cull == GPUCullMode.FRONT && area > 0)) return 0;
        return area;
    }

    /// First potentially covered pixel center.
    static int first(float a, float b, float c, int limit) {
        return Math.max(limit, (int) Math.ceil(Math.min(a, Math.min(b, c)) - 0.5));
    }

    /// Last potentially covered pixel center.
    static int last(float a, float b, float c, int limit) {
        return Math.min(limit, (int) Math.floor(Math.max(a, Math.max(b, c)) - 0.5));
    }

    /// Rejects a tile entirely outside one edge, including a one-step allowance for rounding.
    private static boolean outside(float ax, float ay, float bx, float by, int sign,
                                   int left, int top, int right, int bottom) {
        double dx = ((double) by - ay) * sign, dy = ((double) ax - bx) * sign;
        double c = ((double) bx * ay - (double) ax * by) * sign + dx * (left + 0.5);
        // Use the same row origin as rasterization and bound at most SIZE - 1 additions.
        double start = c + dy * ((dy > 0 ? bottom : top) + 0.5);
        return start < -Math.max(0, dx) * (right - left + 1);
    }

    /// Bins projected faces in reverse order. False requests the streaming fallback.
    boolean build(Mesh3D mesh, int @Nullable [] indexOverride, float[] vertices, int stride,
                  int instances, GPUCullMode cull, int w, int h) {
        width = w;
        height = h;
        pitch = Math.ceilDiv(w, SIZE);
        int n = pitch * Math.ceilDiv(h, SIZE);
        if (head.length < n) {
            head = new int[n];
            active = new int[n];
        }
        Arrays.fill(head, 0, n, -1);
        count = 0;
        used = 0;
        for (int j = instances - 1; j >= 0; j--) {
            if (!prepend(mesh, indexOverride, vertices, stride, j, cull)) return false;
        }
        return count >= 8;
    }

    /// Prepends one projected instance in reverse triangle order.
    private boolean prepend(Mesh3D mesh, int @Nullable [] indexOverride, float[] vertices, int stride,
                            int instance, GPUCullMode cull) {
        int base = instance * mesh.vertexCount();
        int idxCount = mesh.indexCount();
        int offset = instance * idxCount;
        for (int i = idxCount - 3; i >= 0; i -= 3) {
            int i0 = indexOverride != null ? indexOverride[i] : mesh.indexAt(i);
            int i1 = indexOverride != null ? indexOverride[i + 1] : mesh.indexAt(i + 1);
            int i2 = indexOverride != null ? indexOverride[i + 2] : mesh.indexAt(i + 2);
            int a = (base + i0) * stride, b = (base + i1) * stride, c = (base + i2) * stride;
            float x0 = vertices[a], x1 = vertices[b], x2 = vertices[c];
            float y0 = vertices[a + 1], y1 = vertices[b + 1], y2 = vertices[c + 1];
            double area = visibleArea(x0, y0, x1, y1, x2, y2, cull);
            if (area == 0) continue;
            int l = first(x0, x1, x2, 0), r = last(x0, x1, x2, width - 1);
            int t = first(y0, y1, y2, 0), btm = last(y0, y1, y2, height - 1);
            if (l > r || t > btm) continue;
            boolean large = r - l >= SIZE && btm - t >= SIZE;
            for (int y = t / SIZE; y <= btm / SIZE; y++) {
                for (int x = l / SIZE; x <= r / SIZE; x++) {
                    if (large) {
                        int sign = area < 0 ? -1 : 1;
                        int left = Math.max(l, x * SIZE), right = Math.min(r, x * SIZE + SIZE - 1);
                        int top = Math.max(t, y * SIZE), bottom = Math.min(btm, y * SIZE + SIZE - 1);
                        if (outside(x0, y0, x1, y1, sign, left, top, right, bottom)
                                || outside(x1, y1, x2, y2, sign, left, top, right, bottom)
                                || outside(x2, y2, x0, y0, sign, left, top, right, bottom)) continue;
                    }
                    if (used == face.length) {
                        if (used == LIMIT) return false;
                        face = Arrays.copyOf(face, used * 2);
                        next = Arrays.copyOf(next, used * 2);
                    }
                    int tile = y * pitch + x;
                    if (head[tile] < 0) active[count++] = tile;
                    next[used] = head[tile];
                    face[used] = offset + i;
                    head[tile] = used++;
                }
            }
        }
        return true;
    }
}
