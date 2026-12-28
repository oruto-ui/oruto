package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.strips.*;
import org.lwjgl.util.freetype.FT_Vector;

/// Measures control bounds and replays Oruto curves into the CPU glyph rasterizer.
@NotNullByDefault
final class OutlineProbe implements GlyphOutlineSink {
    /// Flattening workspace for one glyph.
    private final PathFlattener path = new PathFlattener();
    /// Input selected for the current rasterization mode.
    private PathSink drawing = path;
    /// Device-space edges.
    private final LineBuffer lines = new LineBuffer();
    /// Reusable grayscale descriptors.
    private final StripRasterizer strips = new StripRasterizer();
    /// Reusable outline state.
    final GlyphOutlineScratch scratch = new GlyphOutlineScratch();
    /// Whether the current walk can merge distinct compact points on the device grid.
    private boolean fittedCompact;
    /// Number of move commands.
    int contours;
    /// Leftmost control point.
    float left;
    /// Lowest control point.
    float bottom;
    /// Rightmost control point.
    float right;
    /// Highest control point.
    float top;
    /// Whether to forward the current outline to the rasterizer.
    private boolean painting;

    /// Explicit cubic points in drawing order, without synthetic closing lines.
    private float[] coordinates = new float[256];
    /// FreeType curve types in point order, excluding scan-mode bits.
    private byte[] types = new byte[128];
    /// Start of the current contour in scalar coordinates.
    private int contourStart;
    /// Endpoints in FreeType point numbering, including both cubic controls.
    private int[] ends = new int[16];
    /// Number of stored scalar coordinates.
    private int used;

    /// Compares compact outlines directly against the slot's original cubic points.
    float compactDelta(org.lwjgl.util.freetype.FT_Outline outline) {
        if (contours != outline.n_contours() || used != 2 * outline.n_points()) return Float.NaN;
        float delta = 0;
        var endpoints = outline.contours();
        for (int c = 0; c < contours; c++) if (ends[c] != endpoints.get(c)) return Float.NaN;
        var points = outline.points();
        var tags = outline.tags();
        for (int i = 0; i < used; i += 2) {
            if ((tags.get(i / 2) & 3) != types[i / 2]) return Float.NaN;
            var p = points.get(i / 2);
            delta = Math.max(delta, Math.max(Math.abs(coordinates[i] - p.x() / 64f),
                    Math.abs(coordinates[i + 1] - p.y() / 64f)));
        }
        return delta;
    }

    /// Clears the previous bounds.
    void reset() {
        fittedCompact = false;
        used = contours = 0;
        left = bottom = Float.POSITIVE_INFINITY;
        right = top = Float.NEGATIVE_INFINITY;
    }

    /// Records native coordinates in design units.
    int point(long address) {
        var v = FT_Vector.create(address);
        include(v.x(), v.y());
        return 0;
    }

    /// Accumulates extrema including off-curve points.
    private void include(float x, float y) {
        include(x, y, 1);
    }

    /// Records either an on-curve point or a tagged control point.
    private void include(float x, float y, int type) {
        if (used == coordinates.length) {
            coordinates = java.util.Arrays.copyOf(coordinates, used * 2);
            types = java.util.Arrays.copyOf(types, used);
        }
        types[used / 2] = (byte) type;
        coordinates[used++] = x;
        coordinates[used++] = y;
        left = Math.min(left, x);
        bottom = Math.min(bottom, y);
        right = Math.max(right, x);
        top = Math.max(top, y);
    }

    /// Compares contours and control bounds in font units.
    boolean matches(OutlineProbe other, float tolerance) {
        return contours == other.contours && (contours == 0 ||
                Math.abs(left - other.left) <= tolerance && Math.abs(right - other.right) <= tolerance
                && Math.abs(top - other.top) <= tolerance && Math.abs(bottom - other.bottom) <= tolerance);
    }

    /// Captures design geometry.
    void measure(FontFace font, int id) {
        reset();
        painting = false;
        font.emitOutline(id, font.unitsPerEm(), false, this, scratch);
    }

    /// Captures grid-fitted points in physical pixels.
    void measureHinted(FontFace font, int id, float size, OutlineHinting mode) {
        reset();
        painting = false;
        fittedCompact = font.hasCffOutlines() && (mode == OutlineHinting.SMOOTH || mode == OutlineHinting.AUTO_LIGHT);
        font.emitOutline(id, size, false, mode, this, scratch);
    }

    /// Produces CPU text coverage and reports whether the channels are already resolved.
    boolean render(FontFace font, int id, int size, float x, int y, int width, int height, float[] mask,
                   OutlineHinting mode, boolean lcd) {
        lines.reset(0, 0, width, height);
        path.begin(1, 0, x, 0, 1, y, 0.003f, true, lines);
        boolean deviceGrid = mode != OutlineHinting.AUTO_LIGHT || font.lightHinting() == OutlineHinting.SMOOTH;
        drawing = deviceGrid ? path.hintedGlyph(lcd) : path;
        painting = true;
        font.emitRasterOutline(id, size, mode, this, scratch);
        path.finish();
        strips.reset();
        boolean resolved = deviceGrid && strips.appendHintedGlyph(lines, lcd, path.oversampledGlyph());
        if (!resolved) {
            lines.finishGlyph(lcd);
            strips.append(lines, FillRule.NON_ZERO);
        }
        strips.copy(0, strips.size(), 0, 0, lcd ? width * 3 : width, height, mask);
        return resolved;
    }

    /// Propagates overlap only to device-grid raster paths.
    @Override public void overlappingContours() {
        if (painting && drawing instanceof org.glavo.oruto.scene.geometry.HintedGlyphPath glyph)
            glyph.overlappingContours();
    }

    /// Begins a contour.
    @Override public void moveTo(float x, float y) {
        if (painting) drawing.moveTo(x, y);
        else {
            contourStart = used;
            if (contours == ends.length) ends = java.util.Arrays.copyOf(ends, contours * 2);
            contours++;
            include(x, y);
        }
    }

    /// Adds a straight segment.
    @Override public void lineTo(float x, float y) {
        if (painting) drawing.lineTo(x, y);
        else include(x, y);
    }

    /// Adds a quadratic segment.
    @Override public void quadTo(float cx, float cy, float x, float y) {
        if (painting) drawing.quadTo(cx, cy, x, y);
        else {
            include(cx, cy, 0);
            include(x, y);
        }
    }

    /// Adds a cubic segment.
    @Override public void cubicTo(float a, float b, float c, float d, float x, float y) {
        if (painting) drawing.cubicTo(a, b, c, d, x, y);
        else {
            include(a, b, 2);
            include(c, d, 2);
            include(x, y);
        }
    }

    /// Closes the current contour.
    @Override public void closePath() {
        if (painting) {
            drawing.closePath();
        } else {
            // FT_Outline links the final controls back to the first on-curve point implicitly.
            if (used > contourStart + 2 && coordinates[used - 2] == coordinates[contourStart]
                    && coordinates[used - 1] == coordinates[contourStart + 1]
                    && (!fittedCompact || DecodedFont.repeatsStart(scratch))) used -= 2;
            ends[contours - 1] = used / 2 - 1;
        }
    }
}
