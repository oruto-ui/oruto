package org.glavo.oruto.scene;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// High-level N×M mesh gradient tessellated directly into a {@link TriangleMesh}
/// so all CPU, GPU, and PDF backends support it with zero new command-tape opcodes.
@NotNullByDefault
public record MeshGradient(
        int columns,
        int rows,
        @Unmodifiable List<Point> points,
        @Unmodifiable List<Color> colors,
        int subdivisionsPerCell,
        boolean smoothColors,
        GradientInterpolation interpolation,
        float opacity) {
    /// Maximum allowed control-point count (`columns * rows`) guarding tessellation size.
    public static final int MAX_CONTROL_POINTS = 1024;
    /// Default mesh subdivisions per control cell along each axis.
    public static final int DEFAULT_SUBDIVISIONS = 8;

    /// Validates dimensions, arrays, interpolation space, and opacity.
    public MeshGradient {
        if (columns < 2 || rows < 2) {
            throw new IllegalArgumentException("MeshGradient requires at least 2x2 grid: " + columns + "x" + rows);
        }
        long count = (long) columns * rows;
        if (count > MAX_CONTROL_POINTS) {
            throw new IllegalArgumentException("MeshGradient control point count exceeds " + MAX_CONTROL_POINTS + ": " + count);
        }
        Objects.requireNonNull(points, "points");
        Objects.requireNonNull(colors, "colors");
        if (points.size() != count || colors.size() != count) {
            throw new IllegalArgumentException("Expected " + count + " points and colors, got "
                    + points.size() + " points and " + colors.size() + " colors");
        }
        if (subdivisionsPerCell < 1 || subdivisionsPerCell > 32) {
            throw new IllegalArgumentException("subdivisionsPerCell must be in [1, 32]: " + subdivisionsPerCell);
        }
        Objects.requireNonNull(interpolation, "interpolation");
        if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
            throw new IllegalArgumentException("opacity must be finite in [0, 1]: " + opacity);
        }
        var ptCopy = List.copyOf(points);
        for (var pt : ptCopy) {
            if (!Float.isFinite(pt.x()) || !Float.isFinite(pt.y())) {
                throw new IllegalArgumentException("Control point must be finite: " + pt);
            }
        }
        points = ptCopy;
        colors = List.copyOf(colors);
    }

    /// Creates a mesh gradient with evenly spaced normalized `[0, 1] × [0, 1]` control points.
    public static MeshGradient uniform(int columns, int rows, List<Color> colors) {
        if (columns < 2 || rows < 2) {
            throw new IllegalArgumentException("MeshGradient requires at least 2x2 grid: " + columns + "x" + rows);
        }
        var points = new ArrayList<Point>(columns * rows);
        for (int r = 0; r < rows; r++) {
            float y = (float) r / (rows - 1);
            for (int c = 0; c < columns; c++) {
                float x = (float) c / (columns - 1);
                points.add(new Point(x, y));
            }
        }
        return of(columns, rows, points, colors);
    }

    /// Creates a mesh gradient with explicit control points, OKLab smoothing, and default subdivisions.
    public static MeshGradient of(int columns, int rows, List<Point> points, List<Color> colors) {
        return new MeshGradient(columns, rows, points, colors, DEFAULT_SUBDIVISIONS,
                true, GradientInterpolation.OKLAB, 1f);
    }

    /// Returns a copy with the requested subdivision count per cell (`[1, 32]`).
    public MeshGradient withSubdivisions(int subdivisionsPerCell) {
        return this.subdivisionsPerCell == subdivisionsPerCell ? this
                : new MeshGradient(columns, rows, points, colors, subdivisionsPerCell,
                        smoothColors, interpolation, opacity);
    }

    /// Returns a copy toggling bicubic color smoothing versus bilinear interpolation.
    public MeshGradient withSmoothColors(boolean smoothColors) {
        return this.smoothColors == smoothColors ? this
                : new MeshGradient(columns, rows, points, colors, subdivisionsPerCell,
                        smoothColors, interpolation, opacity);
    }

    /// Returns a copy interpolating in {@code interpolation} color space.
    public MeshGradient withInterpolation(GradientInterpolation interpolation) {
        return this.interpolation == interpolation ? this
                : new MeshGradient(columns, rows, points, colors, subdivisionsPerCell,
                        smoothColors, interpolation, opacity);
    }

    /// Returns a copy with the supplied overall opacity (`[0, 1]`).
    public MeshGradient withOpacity(float opacity) {
        return Float.compare(this.opacity, opacity) == 0 ? this
                : new MeshGradient(columns, rows, points, colors, subdivisionsPerCell,
                        smoothColors, interpolation, opacity);
    }

    /// Tessellates this mesh gradient into an indexed {@link TriangleMesh} covering {@code destination}.
    public TriangleMesh tessellate(Rect destination) {
        Objects.requireNonNull(destination, "destination");
        int cellsX = columns - 1;
        int cellsY = rows - 1;
        int sub = subdivisionsPerCell;
        int vertsX = cellsX * sub + 1;
        int vertsY = cellsY * sub + 1;
        int vertCount = vertsX * vertsY;

        float[] positions = new float[vertCount * 2];
        int[] packedColors = new int[vertCount];
        int[] indices = new int[cellsX * sub * cellsY * sub * 6];

        // Pre-convert control colors into the requested interpolation space (4 floats per vertex).
        float[] ctrlColors = new float[columns * rows * 4];
        for (int i = 0; i < colors.size(); i++) {
            Color c = colors.get(i);
            int base = i * 4;
            switch (interpolation) {
                case OKLAB -> {
                    var lab = c.toOklab();
                    ctrlColors[base] = lab.l();
                    ctrlColors[base + 1] = lab.a();
                    ctrlColors[base + 2] = lab.b();
                    ctrlColors[base + 3] = c.alpha();
                }
                case LINEAR_SRGB -> {
                    var lin = c.toLinearSRGB();
                    ctrlColors[base] = lin.c0();
                    ctrlColors[base + 1] = lin.c1();
                    ctrlColors[base + 2] = lin.c2();
                    ctrlColors[base + 3] = lin.alpha();
                }
                case SRGB -> {
                    var srgb = c.toSRGB();
                    ctrlColors[base] = srgb.c0();
                    ctrlColors[base + 1] = srgb.c1();
                    ctrlColors[base + 2] = srgb.c2();
                    ctrlColors[base + 3] = srgb.alpha();
                }
            }
        }

        float dstX = destination.x();
        float dstY = destination.y();
        float dstW = destination.width();
        float dstH = destination.height();

        float[] rowEval = new float[16];
        for (int vy = 0; vy < vertsY; vy++) {
            int cellY = Math.min(cellsY - 1, vy / sub);
            float v = vy == vertsY - 1 ? 1f : (float) (vy - cellY * sub) / sub;
            for (int vx = 0; vx < vertsX; vx++) {
                int cellX = Math.min(cellsX - 1, vx / sub);
                float u = vx == vertsX - 1 ? 1f : (float) (vx - cellX * sub) / sub;

                int vi = vy * vertsX + vx;
                float px = evalCoord(cellX, cellY, u, v, true);
                float py = evalCoord(cellX, cellY, u, v, false);
                positions[vi * 2] = dstX + px * dstW;
                positions[vi * 2 + 1] = dstY + py * dstH;

                float c0 = evalChannel(ctrlColors, cellX, cellY, u, v, 0, rowEval);
                float c1 = evalChannel(ctrlColors, cellX, cellY, u, v, 1, rowEval);
                float c2 = evalChannel(ctrlColors, cellX, cellY, u, v, 2, rowEval);
                float alpha = Math.clamp(evalChannel(ctrlColors, cellX, cellY, u, v, 3, rowEval), 0f, 1f);
                Color srgb = switch (interpolation) {
                    case OKLAB -> Color.oklab(c0, c1, c2, alpha).toSRGB();
                    case LINEAR_SRGB -> Color.srgb(
                            Color.linearToSRGB(Math.clamp(c0, 0f, 1f)),
                            Color.linearToSRGB(Math.clamp(c1, 0f, 1f)),
                            Color.linearToSRGB(Math.clamp(c2, 0f, 1f)),
                            alpha);
                    case SRGB -> Color.srgb(Math.clamp(c0, 0f, 1f), Math.clamp(c1, 0f, 1f), Math.clamp(c2, 0f, 1f), alpha);
                };
                int r = Math.clamp(Math.round(Math.clamp(srgb.c0(), 0f, 1f) * 255f), 0, 255);
                int g = Math.clamp(Math.round(Math.clamp(srgb.c1(), 0f, 1f) * 255f), 0, 255);
                int b = Math.clamp(Math.round(Math.clamp(srgb.c2(), 0f, 1f) * 255f), 0, 255);
                int a = Math.clamp(Math.round(Math.clamp(srgb.alpha(), 0f, 1f) * 255f), 0, 255);
                // TriangleMesh packs straight sRGB colors with red in the low byte.
                packedColors[vi] = r | (g << 8) | (b << 16) | (a << 24);
            }
        }

        int out = 0;
        for (int vy = 0; vy < vertsY - 1; vy++) {
            for (int vx = 0; vx < vertsX - 1; vx++) {
                int i00 = vy * vertsX + vx;
                int i10 = i00 + 1;
                int i01 = i00 + vertsX;
                int i11 = i01 + 1;
                indices[out++] = i00;
                indices[out++] = i10;
                indices[out++] = i11;
                indices[out++] = i00;
                indices[out++] = i11;
                indices[out++] = i01;
            }
        }
        return TriangleMesh.of(positions, null, packedColors, indices, null,
                ImageSampling.LINEAR, BlendMode.SRC_OVER, opacity);
    }

    /// Evaluates control-point X or Y coordinate via clamped Catmull-Rom bicubic interpolation.
    private float evalCoord(int cellX, int cellY, float u, float v, boolean isX) {
        float y0 = catmullRom(coord(cellX - 1, cellY - 1, isX), coord(cellX, cellY - 1, isX),
                coord(cellX + 1, cellY - 1, isX), coord(cellX + 2, cellY - 1, isX), u);
        float y1 = catmullRom(coord(cellX - 1, cellY, isX), coord(cellX, cellY, isX),
                coord(cellX + 1, cellY, isX), coord(cellX + 2, cellY, isX), u);
        float y2 = catmullRom(coord(cellX - 1, cellY + 1, isX), coord(cellX, cellY + 1, isX),
                coord(cellX + 1, cellY + 1, isX), coord(cellX + 2, cellY + 1, isX), u);
        float y3 = catmullRom(coord(cellX - 1, cellY + 2, isX), coord(cellX, cellY + 2, isX),
                coord(cellX + 1, cellY + 2, isX), coord(cellX + 2, cellY + 2, isX), u);
        return catmullRom(y0, y1, y2, y3, v);
    }

    /// Evaluates one color channel using either clamped bicubic Catmull-Rom or bilinear blending.
    private float evalChannel(float[] ctrlColors, int cellX, int cellY, float u, float v, int ch, float[] scratch) {
        if (!smoothColors) {
            float c00 = sampleColor(ctrlColors, cellX, cellY, ch);
            float c10 = sampleColor(ctrlColors, cellX + 1, cellY, ch);
            float c01 = sampleColor(ctrlColors, cellX, cellY + 1, ch);
            float c11 = sampleColor(ctrlColors, cellX + 1, cellY + 1, ch);
            float top = c00 + (c10 - c00) * u;
            float bot = c01 + (c11 - c01) * u;
            return top + (bot - top) * v;
        }
        for (int dr = -1; dr <= 2; dr++) {
            float s0 = sampleColor(ctrlColors, cellX - 1, cellY + dr, ch);
            float s1 = sampleColor(ctrlColors, cellX, cellY + dr, ch);
            float s2 = sampleColor(ctrlColors, cellX + 1, cellY + dr, ch);
            float s3 = sampleColor(ctrlColors, cellX + 2, cellY + dr, ch);
            scratch[dr + 1] = catmullRomClamped(s0, s1, s2, s3, u);
        }
        return catmullRomClamped(scratch[0], scratch[1], scratch[2], scratch[3], v);
    }

    /// Returns clamped control point coordinate.
    private float coord(int col, int row, boolean isX) {
        int c = Math.clamp(col, 0, columns - 1);
        int r = Math.clamp(row, 0, rows - 1);
        Point p = points.get(r * columns + c);
        return isX ? p.x() : p.y();
    }

    /// Returns clamped control color channel.
    private float sampleColor(float[] ctrlColors, int col, int row, int ch) {
        int c = Math.clamp(col, 0, columns - 1);
        int r = Math.clamp(row, 0, rows - 1);
        return ctrlColors[(r * columns + c) * 4 + ch];
    }

    /// Uniform Catmull-Rom spline segment evaluated at `t` in `[0, 1]`.
    private static float catmullRom(float p0, float p1, float p2, float p3, float t) {
        float t2 = t * t;
        float t3 = t2 * t;
        return 0.5f * ((2f * p1)
                + (-p0 + p2) * t
                + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2
                + (-p0 + 3f * p1 - 3f * p2 + p3) * t3);
    }

    /// Clamped Catmull-Rom segment preventing overshoot outside `[min(p1, p2), max(p1, p2)]`.
    private static float catmullRomClamped(float p0, float p1, float p2, float p3, float t) {
        float value = catmullRom(p0, p1, p2, p3, t);
        return Math.clamp(value, Math.min(p1, p2), Math.max(p1, p2));
    }
}
