package org.glavo.oruto.example.chat;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java image cropper and annotation compositor producing pixel-accurate exports matching the live overlay.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ScreenshotCompositor {
    /// Utility container only.
    private ScreenshotCompositor() {}

    /// Active interaction mode inside the fullscreen screenshot capture overlay.
    enum Tool {
        /// Select, move, or resize the capture region.
        SELECT,
        /// Draw an unfilled rectangle outline.
        RECT,
        /// Draw an unfilled ellipse outline.
        ELLIPSE,
        /// Draw a straight shaft with filled triangular arrowhead.
        ARROW,
        /// Draw a smooth freehand stroke.
        BRUSH,
        /// Pixelate underlying image blocks along a freehand path.
        MOSAIC
    }

    /// Sealed hierarchy of immutable vector and pixel-mosaic screenshot annotations in full-screen logical coordinates.
    public sealed interface Annotation
            permits RectAnnotation, EllipseAnnotation, ArrowAnnotation, BrushAnnotation, MosaicAnnotation {}

    /// Stroked rectangle annotation.
    @NotNullByDefault
    public record RectAnnotation(Rect bounds, int argb, float strokeWidth) implements Annotation {}

    /// Stroked ellipse annotation.
    @NotNullByDefault
    public record EllipseAnnotation(Rect bounds, int argb, float strokeWidth) implements Annotation {}

    /// Stroked arrow annotation pointing from `start` to `end`.
    @NotNullByDefault
    public record ArrowAnnotation(Point start, Point end, int argb, float strokeWidth) implements Annotation {}

    /// Freehand round-capped polyline annotation.
    @NotNullByDefault
    public record BrushAnnotation(@Unmodifiable List<Point> points, int argb, float strokeWidth) implements Annotation {
        /// Freezes the point sequence.
        public BrushAnnotation {
            points = List.copyOf(points);
        }
    }

    /// Pixelation brush annotation averaging square blocks inside `radius` around each point.
    @NotNullByDefault
    public record MosaicAnnotation(@Unmodifiable List<Point> points, float radius, int blockSize) implements Annotation {
        /// Freezes the point sequence and ensures valid block size.
        public MosaicAnnotation {
            points = List.copyOf(points);
            blockSize = Math.max(4, blockSize);
        }
    }

    /// Cropped and composited straight-alpha pixel buffer ready for PNG encoding, clipboard copy, or pinning.
    @NotNullByDefault
    public record CompositedImage(byte[] pixels, int width, int height, int strideBytes, boolean bgra) {}

    /// Samples one clamped pixel from `pixels` and returns its packed ARGB8 value.
    public static int sampleColor(byte[] pixels, int width, int height, int stride, boolean bgra, int px, int py) {
        int x = Math.clamp(px, 0, width - 1);
        int y = Math.clamp(py, 0, height - 1);
        int off = y * stride + x * 4;
        int c0 = pixels[off] & 255;
        int c1 = pixels[off + 1] & 255;
        int c2 = pixels[off + 2] & 255;
        int a = pixels[off + 3] & 255;
        int r = bgra ? c2 : c0;
        int g = c1;
        int b = bgra ? c0 : c2;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /// Crops the selected logical rectangle from `sourcePixels` and composites mosaics followed by vector annotations.
    public static CompositedImage cropAndComposite(byte[] sourcePixels, int srcW, int srcH, int srcStride, boolean bgra,
                                            float scaleX, float scaleY, Rect cropLogical,
                                            @Unmodifiable List<Annotation> annotations) {
        int x0 = Math.clamp(Math.round(cropLogical.x() * scaleX), 0, Math.max(0, srcW - 1));
        int y0 = Math.clamp(Math.round(cropLogical.y() * scaleY), 0, Math.max(0, srcH - 1));
        int x1 = Math.clamp(Math.round(cropLogical.maxX() * scaleX), x0 + 1, srcW);
        int y1 = Math.clamp(Math.round(cropLogical.maxY() * scaleY), y0 + 1, srcH);
        int outW = Math.max(1, x1 - x0);
        int outH = Math.max(1, y1 - y0);
        int outStride = outW * 4;
        byte[] out = new byte[outStride * outH];
        for (int row = 0; row < outH; row++) {
            System.arraycopy(sourcePixels, (y0 + row) * srcStride + x0 * 4, out, row * outStride, outStride);
        }

        float scale = (scaleX + scaleY) * 0.5f;
        // Clone once across all mosaic strokes instead of cloning the full buffer per stroke.
        byte @Nullable [] mosaicSnapshot = null;
        for (var ann : annotations) {
            if (ann instanceof MosaicAnnotation mosaic) {
                if (mosaicSnapshot == null) mosaicSnapshot = out.clone();
                applyMosaic(out, mosaicSnapshot, outW, outH, outStride, bgra, x0, y0, scaleX, scaleY, mosaic);
            }
        }
        for (var ann : annotations) {
            switch (ann) {
                case RectAnnotation rect -> drawRect(out, outW, outH, outStride, bgra,
                        rect.bounds(), x0, y0, scaleX, scaleY, rect.argb(), Math.max(1f, rect.strokeWidth() * scale));
                case EllipseAnnotation ellipse -> drawEllipse(out, outW, outH, outStride, bgra,
                        ellipse.bounds(), x0, y0, scaleX, scaleY, ellipse.argb(), Math.max(1f, ellipse.strokeWidth() * scale));
                case ArrowAnnotation arrow -> drawArrow(out, outW, outH, outStride, bgra,
                        arrow.start(), arrow.end(), x0, y0, scaleX, scaleY, arrow.argb(), Math.max(1f, arrow.strokeWidth() * scale));
                case BrushAnnotation brush -> drawBrush(out, outW, outH, outStride, bgra,
                        brush.points(), x0, y0, scaleX, scaleY, brush.argb(), Math.max(1f, brush.strokeWidth() * scale));
                case MosaicAnnotation ignored -> {}
            }
        }
        return new CompositedImage(out, outW, outH, outStride, bgra);
    }

    /// Block-averages square regions touched by a mosaic stroke to redact sensitive text or imagery.
    private static void applyMosaic(byte[] buf, byte[] snapshot, int w, int h, int stride, boolean bgra,
                                    int originX, int originY, float scaleX, float scaleY, MosaicAnnotation mosaic) {
        if (mosaic.points().isEmpty()) return;
        int cell = Math.max(4, Math.round(mosaic.blockSize() * ((scaleX + scaleY) * 0.5f)));
        float radiusPx = Math.max(cell, mosaic.radius() * ((scaleX + scaleY) * 0.5f));
        float rSq = radiusPx * radiusPx;
        int cols = (w + cell - 1) / cell;
        int rows = (h + cell - 1) / cell;
        boolean[] touched = new boolean[cols * rows];
        for (int i = 0; i < mosaic.points().size(); i++) {
            var p = mosaic.points().get(i);
            float px = p.x() * scaleX - originX;
            float py = p.y() * scaleY - originY;
            int minC = Math.clamp((int) Math.floor((px - radiusPx) / cell), 0, cols - 1);
            int maxC = Math.clamp((int) Math.floor((px + radiusPx) / cell), 0, cols - 1);
            int minR = Math.clamp((int) Math.floor((py - radiusPx) / cell), 0, rows - 1);
            int maxR = Math.clamp((int) Math.floor((py + radiusPx) / cell), 0, rows - 1);
            for (int r = minR; r <= maxR; r++) {
                float cy = (r + 0.5f) * cell;
                for (int c = minC; c <= maxC; c++) {
                    float cx = (c + 0.5f) * cell;
                    float dx = cx - px;
                    float dy = cy - py;
                    if (dx * dx + dy * dy <= rSq) touched[r * cols + c] = true;
                }
            }
        }
        // Read averages from the unmodified snapshot so neighboring cells never bleed into each other.
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (!touched[r * cols + c]) continue;
                int bx0 = c * cell;
                int by0 = r * cell;
                int bx1 = Math.min(w, bx0 + cell);
                int by1 = Math.min(h, by0 + cell);
                long sr = 0;
                long sg = 0;
                long sb = 0;
                long sa = 0;
                int count = 0;
                for (int y = by0; y < by1; y++) {
                    for (int x = bx0; x < bx1; x++) {
                        int off = y * stride + x * 4;
                        sr += snapshot[off] & 255;
                        sg += snapshot[off + 1] & 255;
                        sb += snapshot[off + 2] & 255;
                        sa += snapshot[off + 3] & 255;
                        count++;
                    }
                }
                if (count == 0) continue;
                byte b0 = (byte) (sr / count);
                byte b1 = (byte) (sg / count);
                byte b2 = (byte) (sb / count);
                byte b3 = (byte) (sa / count);
                for (int y = by0; y < by1; y++) {
                    for (int x = bx0; x < bx1; x++) {
                        int off = y * stride + x * 4;
                        buf[off] = b0;
                        buf[off + 1] = b1;
                        buf[off + 2] = b2;
                        buf[off + 3] = b3;
                    }
                }
            }
        }
    }

    /// Rasterizes an anti-aliased stroked rectangle outline.
    private static void drawRect(byte[] buf, int w, int h, int stride, boolean bgra,
                                 Rect bounds, int ox, int oy, float sx, float sy, int argb, float strokeW) {
        float x0 = bounds.x() * sx - ox;
        float y0 = bounds.y() * sy - oy;
        float x1 = bounds.maxX() * sx - ox;
        float y1 = bounds.maxY() * sy - oy;
        drawSegment(buf, w, h, stride, bgra, x0, y0, x1, y0, argb, strokeW);
        drawSegment(buf, w, h, stride, bgra, x1, y0, x1, y1, argb, strokeW);
        drawSegment(buf, w, h, stride, bgra, x1, y1, x0, y1, argb, strokeW);
        drawSegment(buf, w, h, stride, bgra, x0, y1, x0, y0, argb, strokeW);
    }

    /// Rasterizes an anti-aliased ellipse outline by adaptive chord subdivision.
    private static void drawEllipse(byte[] buf, int w, int h, int stride, boolean bgra,
                                    Rect bounds, int ox, int oy, float sx, float sy, int argb, float strokeW) {
        float cx = bounds.centerX() * sx - ox;
        float cy = bounds.centerY() * sy - oy;
        float rx = Math.max(0.5f, bounds.width() * sx * 0.5f);
        float ry = Math.max(0.5f, bounds.height() * sy * 0.5f);
        int segments = Math.clamp((int) Math.ceil((rx + ry) * 0.8), 24, 180);
        float prevX = cx + rx;
        float prevY = cy;
        for (int i = 1; i <= segments; i++) {
            double ang = (Math.PI * 2.0 * i) / segments;
            float nx = cx + (float) Math.cos(ang) * rx;
            float ny = cy + (float) Math.sin(ang) * ry;
            drawSegment(buf, w, h, stride, bgra, prevX, prevY, nx, ny, argb, strokeW);
            prevX = nx;
            prevY = ny;
        }
    }

    /// Rasterizes an arrow shaft ending cleanly inside a filled triangular arrowhead.
    private static void drawArrow(byte[] buf, int w, int h, int stride, boolean bgra,
                                  Point start, Point end, int ox, int oy, float sx, float sy, int argb, float strokeW) {
        float x0 = start.x() * sx - ox;
        float y0 = start.y() * sy - oy;
        float x1 = end.x() * sx - ox;
        float y1 = end.y() * sy - oy;
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1f) return;
        float ux = dx / len;
        float uy = dy / len;
        float headLen = Math.min(len * 0.6f, Math.max(12f, strokeW * 4.2f));
        float headHalf = headLen * 0.44f;
        float baseX = x1 - ux * headLen;
        float baseY = y1 - uy * headLen;
        drawSegment(buf, w, h, stride, bgra, x0, y0, baseX + ux * 2f, baseY + uy * 2f, argb, strokeW);
        float leftX = baseX - uy * headHalf;
        float leftY = baseY + ux * headHalf;
        float rightX = baseX + uy * headHalf;
        float rightY = baseY - ux * headHalf;
        fillTriangle(buf, w, h, stride, bgra, x1, y1, leftX, leftY, rightX, rightY, argb);
    }

    /// Rasterizes a smooth freehand polyline with round caps.
    private static void drawBrush(byte[] buf, int w, int h, int stride, boolean bgra,
                                  @Unmodifiable List<Point> points, int ox, int oy, float sx, float sy,
                                  int argb, float strokeW) {
        if (points.isEmpty()) return;
        if (points.size() == 1) {
            float x = points.getFirst().x() * sx - ox;
            float y = points.getFirst().y() * sy - oy;
            drawSegment(buf, w, h, stride, bgra, x, y, x, y, argb, strokeW);
            return;
        }
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            drawSegment(buf, w, h, stride, bgra,
                    a.x() * sx - ox, a.y() * sy - oy, b.x() * sx - ox, b.y() * sy - oy, argb, strokeW);
        }
    }

    /// Draws one round-capped anti-aliased line segment using exact point-to-segment distance.
    private static void drawSegment(byte[] buf, int w, int h, int stride, boolean bgra,
                                    float x0, float y0, float x1, float y1, int argb, float strokeW) {
        float half = strokeW * 0.5f;
        float pad = half + 1.5f;
        int minX = Math.clamp((int) Math.floor(Math.min(x0, x1) - pad), 0, w - 1);
        int maxX = Math.clamp((int) Math.ceil(Math.max(x0, x1) + pad), 0, w - 1);
        int minY = Math.clamp((int) Math.floor(Math.min(y0, y1) - pad), 0, h - 1);
        int maxY = Math.clamp((int) Math.ceil(Math.max(y0, y1) + pad), 0, h - 1);
        float vx = x1 - x0;
        float vy = y1 - y0;
        float lenSq = vx * vx + vy * vy;
        for (int y = minY; y <= maxY; y++) {
            float py = y + 0.5f;
            for (int x = minX; x <= maxX; x++) {
                float px = x + 0.5f;
                float t = lenSq == 0f ? 0f : Math.clamp(((px - x0) * vx + (py - y0) * vy) / lenSq, 0f, 1f);
                float dist = (float) Math.hypot(px - (x0 + t * vx), py - (y0 + t * vy));
                float cov = Math.clamp(half + 0.65f - dist, 0f, 1f);
                if (cov > 0f) blendPixel(buf, y * stride + x * 4, bgra, argb, cov);
            }
        }
    }

    /// Fills an arrowhead triangle using edge-function coverage with anti-aliased borders.
    private static void fillTriangle(byte[] buf, int w, int h, int stride, boolean bgra,
                                     float x0, float y0, float x1, float y1, float x2, float y2, int argb) {
        int minX = Math.clamp((int) Math.floor(Math.min(x0, Math.min(x1, x2)) - 1.5f), 0, w - 1);
        int maxX = Math.clamp((int) Math.ceil(Math.max(x0, Math.max(x1, x2)) + 1.5f), 0, w - 1);
        int minY = Math.clamp((int) Math.floor(Math.min(y0, Math.min(y1, y2)) - 1.5f), 0, h - 1);
        int maxY = Math.clamp((int) Math.ceil(Math.max(y0, Math.max(y1, y2)) + 1.5f), 0, h - 1);
        float area = edge(x0, y0, x1, y1, x2, y2);
        if (Math.abs(area) < 0.001f) return;
        float sign = area > 0f ? 1f : -1f;
        for (int y = minY; y <= maxY; y++) {
            float py = y + 0.5f;
            for (int x = minX; x <= maxX; x++) {
                float px = x + 0.5f;
                float e0 = edge(x0, y0, x1, y1, px, py) * sign;
                float e1 = edge(x1, y1, x2, y2, px, py) * sign;
                float e2 = edge(x2, y2, x0, y0, px, py) * sign;
                if (e0 >= 0f && e1 >= 0f && e2 >= 0f) {
                    blendPixel(buf, y * stride + x * 4, bgra, argb, 1f);
                }
            }
        }
    }

    /// Computes signed 2D cross product for triangle inclusion tests.
    private static float edge(float ax, float ay, float bx, float by, float px, float py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    /// Composites a source ARGB8 color over a straight-alpha destination pixel.
    private static void blendPixel(byte[] buf, int off, boolean bgra, int argb, float coverage) {
        float srcA = ((argb >>> 24) & 255) / 255f * coverage;
        if (srcA <= 0f) return;
        float srcR = ((argb >>> 16) & 255) / 255f;
        float srcG = ((argb >>> 8) & 255) / 255f;
        float srcB = (argb & 255) / 255f;

        float dstR = (bgra ? buf[off + 2] & 255 : buf[off] & 255) / 255f;
        float dstG = (buf[off + 1] & 255) / 255f;
        float dstB = (bgra ? buf[off] & 255 : buf[off + 2] & 255) / 255f;
        float dstA = (buf[off + 3] & 255) / 255f;

        float outA = srcA + dstA * (1f - srcA);
        if (outA <= 0f) return;
        float outR = (srcR * srcA + dstR * dstA * (1f - srcA)) / outA;
        float outG = (srcG * srcA + dstG * dstA * (1f - srcA)) / outA;
        float outB = (srcB * srcA + dstB * dstA * (1f - srcA)) / outA;

        byte bR = (byte) Math.clamp(Math.round(outR * 255f), 0, 255);
        byte bG = (byte) Math.clamp(Math.round(outG * 255f), 0, 255);
        byte bB = (byte) Math.clamp(Math.round(outB * 255f), 0, 255);
        byte bA = (byte) Math.clamp(Math.round(outA * 255f), 0, 255);
        buf[off] = bgra ? bB : bR;
        buf[off + 1] = bG;
        buf[off + 2] = bgra ? bR : bB;
        buf[off + 3] = bA;
    }
}
