package org.glavo.oruto.scene3d.mesh;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.Texture3D;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Procedural 3D primitive mesh generators using counter-clockwise ({@code CCW}) outward-facing winding.
@NotNullByDefault
public final class Primitives3D {
    /// Static utility class.
    private Primitives3D() {}

    /// Creates a centered axis-aligned box with clean per-face normals and UVs.
    public static Mesh3D box(float width, float height, float depth) {
        return box(width, height, depth, Color.WHITE);
    }

    /// Creates a centered axis-aligned box with the specified vertex tint.
    public static Mesh3D box(float width, float height, float depth, Color color) {
        float hx = width * 0.5f;
        float hy = height * 0.5f;
        float hz = depth * 0.5f;
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        // +Z front
        addQuad(b, new Vec3(-hx, -hy, hz), new Vec3(hx, -hy, hz), new Vec3(hx, hy, hz), new Vec3(-hx, hy, hz),
                Vec3.UNIT_Z, color);
        // -Z back
        addQuad(b, new Vec3(hx, -hy, -hz), new Vec3(-hx, -hy, -hz), new Vec3(-hx, hy, -hz), new Vec3(hx, hy, -hz),
                Vec3.UNIT_Z.negate(), color);
        // +X right
        addQuad(b, new Vec3(hx, -hy, hz), new Vec3(hx, -hy, -hz), new Vec3(hx, hy, -hz), new Vec3(hx, hy, hz),
                Vec3.UNIT_X, color);
        // -X left
        addQuad(b, new Vec3(-hx, -hy, -hz), new Vec3(-hx, -hy, hz), new Vec3(-hx, hy, hz), new Vec3(-hx, hy, -hz),
                Vec3.UNIT_X.negate(), color);
        // +Y top
        addQuad(b, new Vec3(-hx, hy, hz), new Vec3(hx, hy, hz), new Vec3(hx, hy, -hz), new Vec3(-hx, hy, -hz),
                Vec3.UNIT_Y, color);
        // -Y bottom
        addQuad(b, new Vec3(-hx, -hy, -hz), new Vec3(hx, -hy, -hz), new Vec3(hx, -hy, hz), new Vec3(-hx, -hy, hz),
                Vec3.UNIT_Y.negate(), color);
        return b.build();
    }

    /// Creates a centered cube of side length {@code size}.
    public static Mesh3D cube(float size) {
        return box(size, size, size);
    }

    /// Appends one outward-facing CCW quad with standard {@code [0,1]} UVs.
    private static void addQuad(Mesh3D.Builder b, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, Vec3 n, Color color) {
        int i0 = b.vertex(p0, n, 0f, 1f, color);
        int i1 = b.vertex(p1, n, 1f, 1f, color);
        int i2 = b.vertex(p2, n, 1f, 0f, color);
        int i3 = b.vertex(p3, n, 0f, 0f, color);
        b.quad(i0, i1, i2, i3);
    }

    /// Creates a centered UV sphere with outward-facing CCW triangles and smooth normals.
    public static Mesh3D uvSphere(float radius, int slices, int stacks) {
        return uvSphere(radius, slices, stacks, Color.WHITE);
    }

    /// Creates a centered UV sphere with the specified vertex color.
    public static Mesh3D uvSphere(float radius, int slices, int stacks, Color color) {
        int s = Math.max(3, slices);
        int st = Math.max(2, stacks);
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        for (int stack = 0; stack <= st; stack++) {
            double v = (double) stack / st;
            double phi = v * Math.PI;
            float sinPhi = (float) Math.sin(phi);
            float cosPhi = (float) Math.cos(phi);
            for (int slice = 0; slice <= s; slice++) {
                double u = (double) slice / s;
                double theta = u * Math.PI * 2.0;
                float nx = sinPhi * (float) Math.cos(theta);
                float ny = cosPhi;
                float nz = sinPhi * (float) Math.sin(theta);
                Vec3 n = new Vec3(nx, ny, nz);
                b.vertex(n.scale(radius), n, (float) u, (float) v, color);
            }
        }
        int row = s + 1;
        for (int stack = 0; stack < st; stack++) {
            for (int slice = 0; slice < s; slice++) {
                int i0 = stack * row + slice;
                int i1 = i0 + 1;
                int i2 = i0 + row;
                int i3 = i2 + 1;
                if (stack > 0) b.triangle(i0, i1, i2);
                if (stack < st - 1) b.triangle(i1, i3, i2);
            }
        }
        return b.build();
    }

    /// Creates a centered Y-axis cylinder or frustum with optional top and bottom caps.
    public static Mesh3D cylinder(float radiusTop, float radiusBottom, float height, int segments, boolean capped) {
        return cylinder(radiusTop, radiusBottom, height, segments, capped, Color.WHITE);
    }

    /// Creates a centered Y-axis cylinder or frustum with the specified vertex color.
    public static Mesh3D cylinder(float radiusTop, float radiusBottom, float height, int segments,
                                  boolean capped, Color color) {
        int seg = Math.max(3, segments);
        float hy = height * 0.5f;
        float slope = (radiusBottom - radiusTop) / Math.max(1e-5f, height);
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        int sideBase = b.vertexCount();
        for (int i = 0; i <= seg; i++) {
            double u = (double) i / seg;
            double theta = u * Math.PI * 2.0;
            float cx = (float) Math.cos(theta);
            float sz = (float) Math.sin(theta);
            Vec3 n = new Vec3(cx, slope, sz).normalized();
            b.vertex(new Vec3(cx * radiusTop, hy, sz * radiusTop), n, (float) u, 0f, color);
            b.vertex(new Vec3(cx * radiusBottom, -hy, sz * radiusBottom), n, (float) u, 1f, color);
        }
        for (int i = 0; i < seg; i++) {
            int t0 = sideBase + i * 2;
            int b0 = t0 + 1;
            int t1 = t0 + 2;
            int b1 = t0 + 3;
            if (radiusTop > 0f) b.triangle(t0, t1, b0);
            if (radiusBottom > 0f) b.triangle(t1, b1, b0);
        }
        if (capped && radiusTop > 0f) {
            int center = b.vertex(new Vec3(0f, hy, 0f), Vec3.UNIT_Y, 0.5f, 0.5f, color);
            int ringStart = b.vertexCount();
            for (int i = 0; i <= seg; i++) {
                double theta = (double) i / seg * Math.PI * 2.0;
                float cx = (float) Math.cos(theta);
                float sz = (float) Math.sin(theta);
                b.vertex(new Vec3(cx * radiusTop, hy, sz * radiusTop), Vec3.UNIT_Y,
                        0.5f + cx * 0.5f, 0.5f + sz * 0.5f, color);
            }
            for (int i = 0; i < seg; i++) {
                b.triangle(center, ringStart + i + 1, ringStart + i);
            }
        }
        if (capped && radiusBottom > 0f) {
            Vec3 down = Vec3.UNIT_Y.negate();
            int center = b.vertex(new Vec3(0f, -hy, 0f), down, 0.5f, 0.5f, color);
            int ringStart = b.vertexCount();
            for (int i = 0; i <= seg; i++) {
                double theta = (double) i / seg * Math.PI * 2.0;
                float cx = (float) Math.cos(theta);
                float sz = (float) Math.sin(theta);
                b.vertex(new Vec3(cx * radiusBottom, -hy, sz * radiusBottom), down,
                        0.5f + cx * 0.5f, 0.5f - sz * 0.5f, color);
            }
            for (int i = 0; i < seg; i++) {
                b.triangle(center, ringStart + i, ringStart + i + 1);
            }
        }
        return b.build();
    }

    /// Creates a centered torus in the XZ plane with smooth outward-facing CCW triangles.
    public static Mesh3D torus(float majorRadius, float minorRadius, int majorSegments, int minorSegments) {
        return torus(majorRadius, minorRadius, majorSegments, minorSegments, Color.WHITE);
    }

    /// Creates a centered torus in the XZ plane with the specified vertex color.
    public static Mesh3D torus(float majorRadius, float minorRadius, int majorSegments, int minorSegments, Color color) {
        int maj = Math.max(3, majorSegments);
        int min = Math.max(3, minorSegments);
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        for (int i = 0; i <= maj; i++) {
            double u = (double) i / maj;
            double phi = u * Math.PI * 2.0;
            float cosPhi = (float) Math.cos(phi);
            float sinPhi = (float) Math.sin(phi);
            for (int j = 0; j <= min; j++) {
                double v = (double) j / min;
                double theta = v * Math.PI * 2.0;
                float cosT = (float) Math.cos(theta);
                float sinT = (float) Math.sin(theta);
                float r = majorRadius + minorRadius * cosT;
                Vec3 pos = new Vec3(r * cosPhi, minorRadius * sinT, r * sinPhi);
                Vec3 n = new Vec3(cosT * cosPhi, sinT, cosT * sinPhi).normalized();
                b.vertex(pos, n, (float) u, (float) v, color);
            }
        }
        int row = min + 1;
        for (int i = 0; i < maj; i++) {
            for (int j = 0; j < min; j++) {
                int i0 = i * row + j;
                int i1 = i0 + row;
                int i2 = i0 + 1;
                int i3 = i1 + 1;
                b.triangle(i0, i2, i1);
                b.triangle(i2, i3, i1);
            }
        }
        return b.build();
    }

    /// Creates a subdivided XZ plane centered at the origin with +Y normal.
    public static Mesh3D plane(float width, float depth, int segsX, int segsZ) {
        int sx = Math.max(1, segsX);
        int sz = Math.max(1, segsZ);
        float hw = width * 0.5f;
        float hd = depth * 0.5f;
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        for (int z = 0; z <= sz; z++) {
            float v = (float) z / sz;
            float pz = -hd + v * depth;
            for (int x = 0; x <= sx; x++) {
                float u = (float) x / sx;
                float px = -hw + u * width;
                b.vertex(new Vec3(px, 0f, pz), Vec3.UNIT_Y, u, v, Color.WHITE);
            }
        }
        int row = sx + 1;
        for (int z = 0; z < sz; z++) {
            for (int x = 0; x < sx; x++) {
                int i0 = z * row + x;
                int i1 = i0 + 1;
                int i2 = i0 + row;
                int i3 = i2 + 1;
                b.quad(i0, i2, i3, i1);
            }
        }
        return b.build();
    }

    /// Creates an XZ reference grid at {@code y = 0} using {@link GPUTopology#LINES}.
    public static Mesh3D gridLines(float halfExtent, int divisions, Color majorColor, Color minorColor) {
        int div = Math.max(2, divisions);
        var b = Mesh3D.builder(GPUTopology.LINES);
        for (int i = 0; i <= div; i++) {
            float t = -halfExtent + (2f * halfExtent * i) / div;
            boolean major = div % 2 == 0 && i == div / 2;
            Color c = major ? majorColor : minorColor;
            int a = b.vertex(new Vec3(t, 0f, -halfExtent), Vec3.UNIT_Y, 0f, 0f, c);
            int e = b.vertex(new Vec3(t, 0f, halfExtent), Vec3.UNIT_Y, 1f, 0f, c);
            b.line(a, e);
            int c0 = b.vertex(new Vec3(-halfExtent, 0f, t), Vec3.UNIT_Y, 0f, 0f, c);
            int c1 = b.vertex(new Vec3(halfExtent, 0f, t), Vec3.UNIT_Y, 1f, 0f, c);
            b.line(c0, c1);
        }
        return b.build();
    }

    /// Creates RGB coordinate axes from the origin (X=red, Y=green, Z=blue) using {@link GPUTopology#LINES}.
    public static Mesh3D axesLines(float length) {
        var b = Mesh3D.builder(GPUTopology.LINES);
        Color red = Color.argb8(0xffef4444);
        Color green = Color.argb8(0xff22c55e);
        Color blue = Color.argb8(0xff3b82f6);
        int x0 = b.vertex(Vec3.ZERO, Vec3.UNIT_Y, 0f, 0f, red);
        int x1 = b.vertex(new Vec3(length, 0f, 0f), Vec3.UNIT_Y, 1f, 0f, red);
        b.line(x0, x1);
        int y0 = b.vertex(Vec3.ZERO, Vec3.UNIT_Y, 0f, 0f, green);
        int y1 = b.vertex(new Vec3(0f, length, 0f), Vec3.UNIT_Y, 1f, 0f, green);
        b.line(y0, y1);
        int z0 = b.vertex(Vec3.ZERO, Vec3.UNIT_Y, 0f, 0f, blue);
        int z1 = b.vertex(new Vec3(0f, 0f, length), Vec3.UNIT_Y, 1f, 0f, blue);
        b.line(z0, z1);
        return b.build();
    }

    /// Creates a centered Y-axis cone with optional bottom cap.
    public static Mesh3D cone(float radius, float height, int radialSegments, boolean capped) {
        return cone(radius, height, radialSegments, capped, Color.WHITE);
    }

    /// Creates a centered Y-axis cone with the specified vertex color.
    public static Mesh3D cone(float radius, float height, int radialSegments, boolean capped, Color color) {
        return cylinder(0f, radius, height, radialSegments, capped, color);
    }

    /// Creates a centered geodesic icosphere by subdividing a regular icosahedron.
    public static Mesh3D icosphere(float radius, int subdivisions) {
        return icosphere(radius, subdivisions, Color.WHITE);
    }

    /// Creates a centered geodesic icosphere with the specified vertex color.
    ///
    /// {@code subdivisions} is clamped to {@code [0, 6]} ({@code 20 * 4^subdivisions} triangles).
    public static Mesh3D icosphere(float radius, int subdivisions, Color color) {
        int levels = Math.clamp(subdivisions, 0, 6);
        float t = (float) ((1.0 + Math.sqrt(5.0)) * 0.5);
        List<Vec3> dirs = new ArrayList<>(12);
        dirs.add(new Vec3(-1f, t, 0f).normalized());
        dirs.add(new Vec3(1f, t, 0f).normalized());
        dirs.add(new Vec3(-1f, -t, 0f).normalized());
        dirs.add(new Vec3(1f, -t, 0f).normalized());
        dirs.add(new Vec3(0f, -1f, t).normalized());
        dirs.add(new Vec3(0f, 1f, t).normalized());
        dirs.add(new Vec3(0f, -1f, -t).normalized());
        dirs.add(new Vec3(0f, 1f, -t).normalized());
        dirs.add(new Vec3(t, 0f, -1f).normalized());
        dirs.add(new Vec3(t, 0f, 1f).normalized());
        dirs.add(new Vec3(-t, 0f, -1f).normalized());
        dirs.add(new Vec3(-t, 0f, 1f).normalized());

        int[] tris = {
                0, 11, 5,   0, 5, 1,    0, 1, 7,    0, 7, 10,   0, 10, 11,
                1, 5, 9,    5, 11, 4,   11, 10, 2,  10, 7, 6,   7, 1, 8,
                3, 9, 4,    3, 4, 2,    3, 2, 6,    3, 6, 8,    3, 8, 9,
                4, 9, 5,    2, 4, 11,   6, 2, 10,   8, 6, 7,    9, 8, 1
        };

        for (int s = 0; s < levels; s++) {
            Map<Long, Integer> midpointCache = new HashMap<>();
            int[] next = new int[tris.length * 4];
            int out = 0;
            for (int i = 0; i < tris.length; i += 3) {
                int a = tris[i];
                int b = tris[i + 1];
                int c = tris[i + 2];
                int ab = midpointIndex(a, b, dirs, midpointCache);
                int bc = midpointIndex(b, c, dirs, midpointCache);
                int ca = midpointIndex(c, a, dirs, midpointCache);
                next[out++] = a;  next[out++] = ab; next[out++] = ca;
                next[out++] = b;  next[out++] = bc; next[out++] = ab;
                next[out++] = c;  next[out++] = ca; next[out++] = bc;
                next[out++] = ab; next[out++] = bc; next[out++] = ca;
            }
            tris = next;
        }

        var builder = Mesh3D.builder(GPUTopology.TRIANGLES);
        for (int i = 0; i < dirs.size(); i++) {
            Vec3 n = dirs.get(i);
            float u = (float) (0.5 + Math.atan2(n.z(), n.x()) / (Math.PI * 2.0));
            float v = (float) (0.5 - Math.asin(Math.clamp(n.y(), -1f, 1f)) / Math.PI);
            builder.vertex(n.scale(radius), n, u, v, color);
        }
        for (int i = 0; i < tris.length; i += 3) {
            builder.triangle(tris[i], tris[i + 1], tris[i + 2]);
        }
        return builder.build();
    }

    /// Returns a cached normalized midpoint vertex index between unit directions {@code a} and {@code b}.
    private static int midpointIndex(int a, int b, List<Vec3> dirs, Map<Long, Integer> cache) {
        int lo = Math.min(a, b);
        int hi = Math.max(a, b);
        long key = ((long) lo << 32) | (hi & 0xFFFF_FFFFL);
        Integer existing = cache.get(key);
        if (existing != null) return existing;
        Vec3 mid = dirs.get(a).add(dirs.get(b)).normalized();
        int idx = dirs.size();
        dirs.add(mid);
        cache.put(key, idx);
        return idx;
    }

    /// Creates a centered Y-axis capsule (hemisphere caps plus cylindrical body).
    public static Mesh3D capsule(float radius, float cylinderHeight, int radialSegments, int capRings) {
        return capsule(radius, cylinderHeight, radialSegments, capRings, Color.WHITE);
    }

    /// Creates a centered Y-axis capsule with the specified vertex color.
    public static Mesh3D capsule(float radius, float cylinderHeight, int radialSegments, int capRings, Color color) {
        int seg = Math.max(3, radialSegments);
        int rings = Math.max(1, capRings);
        float halfH = Math.max(0f, cylinderHeight) * 0.5f;
        float totalHeight = Math.max(1e-5f, 2f * halfH + 2f * radius);
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);

        // Top hemisphere (from +Y pole down to +halfH equator).
        int totalRows = rings * 2 + 2;
        for (int r = 0; r <= rings; r++) {
            double phi = (double) r / rings * (Math.PI * 0.5);
            float sinPhi = (float) Math.sin(phi);
            float cosPhi = (float) Math.cos(phi);
            float y = halfH + radius * cosPhi;
            float v = (halfH + radius - y) / totalHeight;
            appendCapsuleRing(b, seg, radius, sinPhi, cosPhi, y, v, color);
        }
        // Bottom hemisphere (from -halfH equator down to -Y pole).
        for (int r = 0; r <= rings; r++) {
            double phi = (Math.PI * 0.5) + (double) r / rings * (Math.PI * 0.5);
            float sinPhi = (float) Math.sin(phi);
            float cosPhi = (float) Math.cos(phi);
            float y = -halfH + radius * cosPhi;
            float v = (halfH + radius - y) / totalHeight;
            appendCapsuleRing(b, seg, radius, sinPhi, cosPhi, y, v, color);
        }

        int stride = seg + 1;
        for (int row = 0; row < totalRows - 1; row++) {
            for (int i = 0; i < seg; i++) {
                int i0 = row * stride + i;
                int i1 = i0 + 1;
                int i2 = i0 + stride;
                int i3 = i2 + 1;
                if (row > 0) b.triangle(i0, i1, i2);
                if (row < totalRows - 2) b.triangle(i1, i3, i2);
            }
        }
        return b.build();
    }

    /// Appends one horizontal latitude ring for {@link #capsule(float, float, int, int, Color)}.
    private static void appendCapsuleRing(Mesh3D.Builder b, int seg, float radius,
                                          float sinPhi, float cosPhi, float y, float v, Color color) {
        for (int i = 0; i <= seg; i++) {
            double u = (double) i / seg;
            double theta = u * Math.PI * 2.0;
            float nx = sinPhi * (float) Math.cos(theta);
            float nz = sinPhi * (float) Math.sin(theta);
            Vec3 n = new Vec3(nx, cosPhi, nz).normalized();
            Vec3 pos = new Vec3(nx * radius, y, nz * radius);
            b.vertex(pos, n, (float) u, v, color);
        }
    }

    /// Creates a 12-edge wireframe box for {@code bounds} using {@link GPUTopology#LINES}.
    public static Mesh3D boundingBoxWireframe(AABB bounds) {
        return boundingBoxWireframe(bounds, Color.WHITE);
    }

    /// Creates a 12-edge wireframe box for {@code bounds} with the specified line color.
    /// Returns an empty {@link GPUTopology#LINES} mesh when {@code bounds} is empty.
    public static Mesh3D boundingBoxWireframe(AABB bounds, Color color) {
        Objects.requireNonNull(bounds);
        Objects.requireNonNull(color);
        var b = Mesh3D.builder(GPUTopology.LINES);
        if (bounds.isEmpty()) return b.build();
        Vec3 lo = bounds.min();
        Vec3 hi = bounds.max();
        int c000 = b.vertex(new Vec3(lo.x(), lo.y(), lo.z()), Vec3.UNIT_Y, 0f, 0f, color);
        int c100 = b.vertex(new Vec3(hi.x(), lo.y(), lo.z()), Vec3.UNIT_Y, 1f, 0f, color);
        int c010 = b.vertex(new Vec3(lo.x(), hi.y(), lo.z()), Vec3.UNIT_Y, 0f, 1f, color);
        int c110 = b.vertex(new Vec3(hi.x(), hi.y(), lo.z()), Vec3.UNIT_Y, 1f, 1f, color);
        int c001 = b.vertex(new Vec3(lo.x(), lo.y(), hi.z()), Vec3.UNIT_Y, 0f, 0f, color);
        int c101 = b.vertex(new Vec3(hi.x(), lo.y(), hi.z()), Vec3.UNIT_Y, 1f, 0f, color);
        int c011 = b.vertex(new Vec3(lo.x(), hi.y(), hi.z()), Vec3.UNIT_Y, 0f, 1f, color);
        int c111 = b.vertex(new Vec3(hi.x(), hi.y(), hi.z()), Vec3.UNIT_Y, 1f, 1f, color);
        // Bottom face
        b.line(c000, c100).line(c100, c101).line(c101, c001).line(c001, c000);
        // Top face
        b.line(c010, c110).line(c110, c111).line(c111, c011).line(c011, c010);
        // Vertical edges
        b.line(c000, c010).line(c100, c110).line(c101, c111).line(c001, c011);
        return b.build();
    }

    /// Creates a crisp procedural RGBA8 checkerboard texture suitable for UV and parity tests.
    public static Texture3D checkerTexture(int size, int tileSize, Color a, Color b) {
        int s = Math.max(2, size);
        int t = Math.max(1, tileSize);
        int rgbaA = a.toRGBA8();
        int rgbaB = b.toRGBA8();
        byte[] pixels = new byte[s * s * 4];
        for (int y = 0; y < s; y++) {
            int ty = y / t;
            for (int x = 0; x < s; x++) {
                int c = ((x / t + ty) & 1) == 0 ? rgbaA : rgbaB;
                int off = (y * s + x) * 4;
                pixels[off] = (byte) ((c >>> 24) & 0xff);
                pixels[off + 1] = (byte) ((c >>> 16) & 0xff);
                pixels[off + 2] = (byte) ((c >>> 8) & 0xff);
                pixels[off + 3] = (byte) (c & 0xff);
            }
        }
        return Texture3D.ofRGBA8(s, s, pixels, GPUFilterMode.NEAREST);
    }
}
