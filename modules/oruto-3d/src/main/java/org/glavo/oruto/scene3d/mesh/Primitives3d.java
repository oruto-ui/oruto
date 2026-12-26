package org.glavo.oruto.scene3d.mesh;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.Texture3d;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.spi.gpu.GpuFilterMode;
import org.glavo.oruto.spi.gpu.GpuTopology;
import org.jetbrains.annotations.NotNullByDefault;

/// Procedural 3D primitive mesh generators using counter-clockwise ({@code CCW}) outward-facing winding.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Primitives3d {
    /// Static utility class.
    private Primitives3d() {}

    /// Creates a centered axis-aligned box with clean per-face normals and UVs.
    public static Mesh3d box(float width, float height, float depth) {
        return box(width, height, depth, Color.WHITE);
    }

    /// Creates a centered axis-aligned box with the specified vertex tint.
    public static Mesh3d box(float width, float height, float depth, Color color) {
        float hx = width * 0.5f;
        float hy = height * 0.5f;
        float hz = depth * 0.5f;
        var b = Mesh3d.builder(GpuTopology.TRIANGLES);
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
    public static Mesh3d cube(float size) {
        return box(size, size, size);
    }

    /// Appends one outward-facing CCW quad with standard {@code [0,1]} UVs.
    private static void addQuad(Mesh3d.Builder b, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, Vec3 n, Color color) {
        int i0 = b.vertex(p0, n, 0f, 1f, color);
        int i1 = b.vertex(p1, n, 1f, 1f, color);
        int i2 = b.vertex(p2, n, 1f, 0f, color);
        int i3 = b.vertex(p3, n, 0f, 0f, color);
        b.quad(i0, i1, i2, i3);
    }

    /// Creates a centered UV sphere with outward-facing CCW triangles and smooth normals.
    public static Mesh3d uvSphere(float radius, int slices, int stacks) {
        return uvSphere(radius, slices, stacks, Color.WHITE);
    }

    /// Creates a centered UV sphere with the specified vertex color.
    public static Mesh3d uvSphere(float radius, int slices, int stacks, Color color) {
        int s = Math.max(3, slices);
        int st = Math.max(2, stacks);
        var b = Mesh3d.builder(GpuTopology.TRIANGLES);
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
    public static Mesh3d cylinder(float radiusTop, float radiusBottom, float height, int segments, boolean capped) {
        return cylinder(radiusTop, radiusBottom, height, segments, capped, Color.WHITE);
    }

    /// Creates a centered Y-axis cylinder or frustum with the specified vertex color.
    public static Mesh3d cylinder(float radiusTop, float radiusBottom, float height, int segments,
                                  boolean capped, Color color) {
        int seg = Math.max(3, segments);
        float hy = height * 0.5f;
        float slope = (radiusBottom - radiusTop) / Math.max(1e-5f, height);
        var b = Mesh3d.builder(GpuTopology.TRIANGLES);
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
    public static Mesh3d torus(float majorRadius, float minorRadius, int majorSegments, int minorSegments) {
        return torus(majorRadius, minorRadius, majorSegments, minorSegments, Color.WHITE);
    }

    /// Creates a centered torus in the XZ plane with the specified vertex color.
    public static Mesh3d torus(float majorRadius, float minorRadius, int majorSegments, int minorSegments, Color color) {
        int maj = Math.max(3, majorSegments);
        int min = Math.max(3, minorSegments);
        var b = Mesh3d.builder(GpuTopology.TRIANGLES);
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
    public static Mesh3d plane(float width, float depth, int segsX, int segsZ) {
        int sx = Math.max(1, segsX);
        int sz = Math.max(1, segsZ);
        float hw = width * 0.5f;
        float hd = depth * 0.5f;
        var b = Mesh3d.builder(GpuTopology.TRIANGLES);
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

    /// Creates an XZ reference grid at {@code y = 0} using {@link GpuTopology#LINES}.
    public static Mesh3d gridLines(float halfExtent, int divisions, Color majorColor, Color minorColor) {
        int div = Math.max(2, divisions);
        var b = Mesh3d.builder(GpuTopology.LINES);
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

    /// Creates RGB coordinate axes from the origin (X=red, Y=green, Z=blue) using {@link GpuTopology#LINES}.
    public static Mesh3d axesLines(float length) {
        var b = Mesh3d.builder(GpuTopology.LINES);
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

    /// Creates a crisp procedural RGBA8 checkerboard texture suitable for UV and parity tests.
    public static Texture3d checkerTexture(int size, int tileSize, Color a, Color b) {
        int s = Math.max(2, size);
        int t = Math.max(1, tileSize);
        int rgbaA = a.toRgba8();
        int rgbaB = b.toRgba8();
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
        return Texture3d.ofRgba8(s, s, pixels, GpuFilterMode.NEAREST);
    }
}
