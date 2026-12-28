package org.glavo.oruto.scene.strips;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Signed area coverage for a bounded native glyph. LCD channels use separate pixel apertures.
@NotNullByDefault
final class GlyphCoverage {
    /// Bounds the scratch space and traversal cost of a cache miss.
    private static final int MAX_SPAN = 512, MAX_PIXELS = 65536;
    /// One pixel in the eight-bit fractional coverage grid.
    private static final int UNIT = 256;
    /// Horizontal separation from the center channel, in 1/64 pixel units.
    private static final int OFFSET = 21;
    /// Per-row area differences, with a sentinel after the last column.
    private int[] differences = new int[0];
    /// Interleaved output in increasing physical X order.
    private byte[] samples = new byte[0];

    /// Appends unclipped masks in viewport coordinates. Returns false without writing for generic fallback.
    boolean append(StripRasterizer output, LineBuffer edges, boolean lcd, boolean overlap) {
        if (edges.clipped) return false;
        if (edges.size == 0) return true;
        // A winding contribution per edge is at most twice one pixel's area.
        if (edges.size >= 16384) return false;
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < edges.size; i++) {
            minX = Math.min(minX, Math.min(edges.x0[i], edges.x1[i]));
            maxX = Math.max(maxX, Math.max(edges.x0[i], edges.x1[i]));
            minY = Math.min(minY, Math.min(edges.y0[i], edges.y1[i]));
            maxY = Math.max(maxY, Math.max(edges.y0[i], edges.y1[i]));
        }
        double fringe = lcd ? OFFSET / 64.0 : 0;
        if (!(minX - fringe >= edges.left && maxX + fringe <= edges.right
                && minY >= edges.top && maxY <= edges.bottom
                && maxX - minX <= MAX_SPAN && maxY - minY <= MAX_SPAN)) return false;
        int left = (int) Math.floor(minX - fringe), top = (int) Math.floor(minY);
        int width = (int) Math.ceil(maxX + fringe) - left, height = (int) Math.ceil(maxY) - top;
        if (width == 0 || height == 0) return true;
        int scale = overlap && !lcd ? 4 : 1;
        int columns = width * scale, rows = height * scale;
        if (columns * rows > MAX_PIXELS) return false;

        int stride = columns + 1, channels = lcd ? 3 : 1;
        int cells = stride * rows, bytes = width * height * channels;
        if (differences.length < cells) differences = new int[Math.max(cells, differences.length * 2)];
        if (samples.length < bytes) samples = new byte[Math.max(bytes, samples.length * 2)];
        if (scale > 1) Arrays.fill(samples, 0, bytes, (byte) 0);
        int units = UNIT * scale;
        for (int channel = 0; channel < channels; channel++) {
            Arrays.fill(differences, 0, cells, 0);
            int bias = lcd ? (1 - channel) * (UNIT / 64 * OFFSET) : 0;
            for (int i = 0; i < edges.size; i++) {
                // Integrate in upward-positive coordinates relative to the top of the mask.
                edge(Math.round((edges.x0[i] - left) * units) + bias, Math.round((top - edges.y0[i]) * units),
                        Math.round((edges.x1[i] - left) * units) + bias, Math.round((top - edges.y1[i]) * units),
                        stride, rows);
            }
            int dst = channel;
            for (int y = 0; y < rows; y++) {
                int area = 0;
                for (int x = 0; x < columns; x++) {
                    area += differences[y * stride + x];
                    // Twice the signed area in 1/256 units. Negative windings use the opposite half-open edge.
                    int alpha = area >> 9;
                    int coverage = Math.min(alpha < 0 ? ~alpha : alpha, 255);
                    if (scale == 1) {
                        samples[dst] = (byte) coverage;
                        dst += channels;
                    } else {
                        // Saturate each subcell before combining the sixteen contributions.
                        int pixel = (y >> 2) * width + (x >> 2);
                        int sum = (samples[pixel] & 255) + ((coverage + 8) >> 4);
                        samples[pixel] = (byte) Math.min(255, sum);
                    }
                }
            }
        }
        output.appendMask(samples, (left - edges.left) * channels, top - edges.top, width * channels, height);
        return true;
    }

    /// Walks crossed cells in parametric order, using a fixed reciprocal for each axis.
    private void edge(int x0, int y0, int x1, int y1, int stride, int height) {
        int dx = x1 - x0, dy = y1 - y0;
        if (dy == 0) return;
        int sx = Integer.signum(dx), sy = Integer.signum(dy);
        int u = Math.abs(dx), v = Math.abs(dy);
        int col = x0 >> 8, row = y0 >> 8, endCol = x1 >> 8, endRow = y1 >> 8;
        long invX = col == endCol ? 0 : 0xffffffffL / u;
        long invY = row == endRow ? 0 : 0xffffffffL / v;
        int x = x0, y = y0;
        while (true) {
            int nx = x1, ny = y1;
            boolean done = col == endCol && row == endRow;
            boolean crossX = false;
            if (!done) {
                int bx = (col + (sx > 0 ? 1 : 0)) * UNIT;
                int by = (row + (sy > 0 ? 1 : 0)) * UNIT;
                long order = (long) Math.abs(bx - x0) * v - (long) Math.abs(by - y0) * u;
                // A vertex on a corner belongs to just one of the two crossing edges.
                crossX = col != endCol && (row == endRow || order < 0 || order == 0 && (sx > 0 || sy < 0));
                if (crossX) {
                    long numerator = (long) (y0 - row * UNIT) * u + (long) dy * Math.abs(bx - x0);
                    nx = bx;
                    ny = row * UNIT + (int) (numerator * invX >>> 32);
                } else {
                    long numerator = (long) (x0 - col * UNIT) * v + (long) dx * Math.abs(by - y0);
                    nx = dx == 0 ? x0 : col * UNIT + (int) (numerator * invY >>> 32);
                    ny = by;
                }
            }
            int screen = -row - 1;
            if (screen >= 0 && screen < height && col >= 0 && col < stride - 1) {
                int index = screen * stride + col;
                // A trapezoid in this column, then the full signed height in every column to its right.
                int area = (ny - y) * (nx + x - 2 * col * UNIT);
                differences[index] += (ny - y) * 2 * UNIT - area;
                differences[index + 1] += area;
            }
            if (done) return;
            if (crossX) col += sx;
            else row += sy;
            x = nx;
            y = ny;
        }
    }
}
