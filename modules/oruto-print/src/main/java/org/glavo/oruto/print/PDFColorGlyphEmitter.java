package org.glavo.oruto.print;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.GlyphOutlineScratch;
import org.glavo.oruto.font.GlyphOutlineSink;
import org.glavo.oruto.font.color.COLRColorLine;
import org.glavo.oruto.font.color.COLRCompositeMode;
import org.glavo.oruto.font.color.COLRExtend;
import org.glavo.oruto.font.color.COLRPainter;
import org.glavo.oruto.font.color.GlyphBitmap;
import org.glavo.oruto.font.color.GlyphBitmapFormat;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.SolidBrush;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Emits COLRv0/COLRv1/SVG/bitmap color glyphs, vector glyph outlines, PDF gradient shadings, and path operators.
@NotNullByDefault
final class PDFColorGlyphEmitter {
    /// Owning page emitter supplying graphics state stack, content buffer, and page resource dictionaries.
    private final PDFPageEmitter emitter;
    /// Reusable scratch buffer for glyph outline extraction.
    private final GlyphOutlineScratch outlineScratch = new GlyphOutlineScratch();

    /// Creates a color glyph and shading emitter bound to one page emitter.
    PDFColorGlyphEmitter(PDFPageEmitter emitter) {
        this.emitter = emitter;
    }

    /// Emits either color layers (COLR / SVG / raw BGRA bitmap) or vector outline paths for one glyph.
    void emitColorOrOutlineGlyph(FontFace face, int gid, GlyphRun run, float gx, float gy, Brush brush) {
        if (gid < 0 || gid >= face.glyphCount()) return;
        var out = emitter.content();
        var shared = emitter.shared();
        if (face.hasColorGlyph(gid)) {
            Color fg = brush instanceof SolidBrush solid ? solid.color() : Color.BLACK;
            int palette = face.selectColorPalette(false);
            emitter.save();
            float scale = run.fontSize() / face.unitsPerEm();
            if (run.orientation() == GlyphOrientation.ROTATED_90_CW) {
                out.append("0 ").append(PDFObjectWriter.num(scale)).append(' ')
                        .append(PDFObjectWriter.num(scale)).append(" 0 ")
                        .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" cm\n");
            } else {
                out.append(PDFObjectWriter.num(scale)).append(" 0 0 ").append(PDFObjectWriter.num(-scale)).append(' ')
                        .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" cm\n");
            }
            var painter = new ColorGlyphPainter(face);
            boolean painted = face.paintColorGlyph(gid, palette, fg, painter);
            emitter.restore();
            if (painted) return;
        }
        if (face.hasSVGGlyph(gid)) {
            Color fg = brush instanceof SolidBrush solid ? solid.color() : Color.BLACK;
            @Nullable var artwork = shared.fonts.glyphs.resolve(run.fontId(), gid, run.fontSize(), fg, run.variations());
            if (artwork != null) {
                if (run.orientation() == GlyphOrientation.ROTATED_90_CW) emitter.pushTransform(0, -1, gx, 1, 0, gy);
                else emitter.pushTransform(1, 0, gx, 0, 1, gy);
                artwork.replayFlattened(emitter);
                emitter.popTransform();
                return;
            }
        }
        if (face.hasBitmapStrikes()) {
            @Nullable GlyphBitmap bitmap = face.findBitmapGlyph(gid, run.fontSize());
            if (bitmap != null && bitmap.format() == GlyphBitmapFormat.RAW_BGRA32) {
                try {
                    var data = new PDFImageData(bitmap.data(), bitmap.width(), bitmap.height(),
                            bitmap.width() * 4, PDFPixelFormat.BGRA8_UNORM, true);
                    var embedded = shared.images.embedAnonymous(shared.writer, data);
                    float scale = run.fontSize() / bitmap.ppem();
                    float w = bitmap.width() * scale;
                    float h = bitmap.height() * scale;
                    float bx = gx + bitmap.originOffsetX() * scale;
                    float by = gy - bitmap.originOffsetY() * scale;
                    emitter.vectors().emitImageDraw(embedded, bx, by, w, h, 1f);
                    return;
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                } catch (RuntimeException ignored) {
                    // Fall through to outline emission if strike bytes are incompatible.
                }
            }
        }
        emitOutlineGlyph(face, gid, run, gx, gy, brush);
    }

    /// Streams a glyph's TrueType/CFF outline as native PDF vector path commands.
    void emitOutlineGlyph(FontFace face, int gid, GlyphRun run, float gx, float gy, Brush brush) {
        if (gid < 0 || gid >= face.glyphCount()) return;
        var out = emitter.content();
        FontFace active = run.variations().isDefault() ? face : face.withVariations(run.variations());
        emitter.save();
        float skew = run.syntheticObliqueSkew();
        if (run.orientation() == GlyphOrientation.ROTATED_90_CW) {
            out.append("0 1 ").append(PDFObjectWriter.num(-1)).append(' ').append(PDFObjectWriter.num(-skew)).append(' ')
                    .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" cm\n");
        } else {
            out.append("1 0 ").append(PDFObjectWriter.num(-skew)).append(" 1 ")
                    .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" cm\n");
        }
        var sink = new PDFPathSink(out);
        boolean emitted = active.emitOutline(gid, run.fontSize(), true, sink, outlineScratch);
        if (emitted) {
            if (brush instanceof SolidBrush solid) {
                if (solid.color().alpha() > 0f) {
                    emitter.emitSolidFillState(solid.color(), 1f);
                    if (run.syntheticBold()) {
                        emitter.emitSolidStrokeState(solid.color(), Math.max(0.25f, run.fontSize() * 0.04f));
                        out.append("B\n");
                    } else {
                        out.append("f\n");
                    }
                }
            } else {
                out.append("W n\n");
                emitGradientShading(brush);
            }
        }
        emitter.restore();
    }

    /// Emits a native PDF axial (`/ShadingType 2`) or radial (`/ShadingType 3`) gradient inside the active clip.
    void emitGradientShading(Brush brush) {
        if (brush instanceof LinearGradient lg) {
            emitShading(lg.stops(), lg.interpolation(), lg.spread(), false,
                    lg.start().x(), lg.start().y(), 0f, lg.end().x(), lg.end().y(), 0f);
        } else {
            var rg = (RadialGradient) brush;
            emitShading(rg.stops(), rg.interpolation(), rg.spread(), true,
                    rg.center().x(), rg.center().y(), 0f, rg.center().x(), rg.center().y(), rg.radius());
        }
    }

    /// Emits a native PDF axial (`/ShadingType 2`) or two-circle radial (`/ShadingType 3`) shading inside the active clip.
    private void emitShading(List<ColorStop> stops, GradientInterpolation interp, GradientSpread spread,
                             boolean radial, float x0, float y0, float r0, float x1, float y1, float r1) {
        var out = emitter.content();
        var shared = emitter.shared();
        List<ColorStop> expanded = expandStops(stops, interp);
        float minAlpha = 1f, maxAlpha = 0f;
        for (var s : expanded) {
            minAlpha = Math.min(minAlpha, s.color().alpha());
            maxAlpha = Math.max(maxAlpha, s.color().alpha());
        }
        if (maxAlpha <= 0f) return;
        float uniformAlpha = (maxAlpha - minAlpha < 0.005f) ? maxAlpha : 1f;
        float effectiveAlpha = emitter.currentAlpha() * uniformAlpha;
        if (effectiveAlpha < 1f) {
            String gs = shared.extGState(effectiveAlpha, effectiveAlpha, emitter.currentBlendMode(), emitter.pageExtGStates);
            out.append('/').append(gs).append(" gs\n");
        }
        try {
            boolean useDisplayP3 = false;
            for (var s : expanded) {
                if (s.color().space() == ColorSpace.DISPLAY_P3) {
                    useDisplayP3 = true;
                    break;
                }
            }
            int funcId = writeColorFunction(shared.writer, expanded, useDisplayP3);
            String colorSpaceToken = useDisplayP3
                    ? PDFObjectWriter.ref(shared.images.displayP3ColorSpace(shared.writer))
                    : "/DeviceRGB";
            boolean extend = spread == GradientSpread.CLAMP;
            String dict;
            if (!radial) {
                dict = "<< /ShadingType 2 /ColorSpace " + colorSpaceToken + " /Coords ["
                        + PDFObjectWriter.num(x0) + " " + PDFObjectWriter.num(y0) + " "
                        + PDFObjectWriter.num(x1) + " " + PDFObjectWriter.num(y1) + "]"
                        + " /Function " + PDFObjectWriter.ref(funcId)
                        + " /Extend [" + extend + " " + extend + "] >>";
            } else {
                dict = "<< /ShadingType 3 /ColorSpace " + colorSpaceToken + " /Coords ["
                        + PDFObjectWriter.num(x0) + " " + PDFObjectWriter.num(y0) + " " + PDFObjectWriter.num(Math.max(0f, r0)) + " "
                        + PDFObjectWriter.num(x1) + " " + PDFObjectWriter.num(y1) + " " + PDFObjectWriter.num(Math.max(0f, r1)) + "]"
                        + " /Function " + PDFObjectWriter.ref(funcId)
                        + " /Extend [" + extend + " " + extend + "] >>";
            }
            int shId = shared.writer.addObject(dict);
            String name = "Sh" + (++shared.nextShading);
            emitter.pageShadings.put(name, shId);
            out.append('/').append(name).append(" sh\n");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /// Samples OKLab or linear-sRGB gradient intervals into smooth stops for PDF shadings.
    private static List<ColorStop> expandStops(List<ColorStop> stops, GradientInterpolation interpolation) {
        if (interpolation == GradientInterpolation.SRGB || stops.size() < 2) return stops;
        var out = new ArrayList<ColorStop>();
        for (int i = 0; i < stops.size() - 1; i++) {
            var a = stops.get(i);
            var b = stops.get(i + 1);
            if (i == 0) out.add(a);
            if (Math.abs(b.offset() - a.offset()) < 1e-5f) {
                out.add(b);
                continue;
            }
            int steps = 8;
            if (interpolation == GradientInterpolation.OKLAB) {
                var labA = a.color().toOklab();
                var labB = b.color().toOklab();
                for (int k = 1; k < steps; k++) {
                    float t = k / (float) steps;
                    float off = a.offset() + (b.offset() - a.offset()) * t;
                    var c = Color.oklab(
                            labA.l() + (labB.l() - labA.l()) * t,
                            labA.a() + (labB.a() - labA.a()) * t,
                            labA.b() + (labB.b() - labA.b()) * t,
                            a.color().alpha() + (b.color().alpha() - a.color().alpha()) * t).toSRGB();
                    out.add(new ColorStop(off, c));
                }
            } else {
                var linA = a.color().toExtendedLinearSRGB();
                var linB = b.color().toExtendedLinearSRGB();
                for (int k = 1; k < steps; k++) {
                    float t = k / (float) steps;
                    float off = a.offset() + (b.offset() - a.offset()) * t;
                    var c = PDFGraphicsStateRegistry.toPDFColor(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB,
                            linA.c0() + (linB.c0() - linA.c0()) * t,
                            linA.c1() + (linB.c1() - linA.c1()) * t,
                            linA.c2() + (linB.c2() - linA.c2()) * t,
                            a.color().alpha() + (b.color().alpha() - a.color().alpha()) * t), false);
                    out.add(new ColorStop(off, c));
                }
            }
            out.add(b);
        }
        return out;
    }

    /// Writes a PDF Type 2 exponential function (2 stops) or Type 3 stitching function (3+ stops).
    private static int writeColorFunction(PDFObjectWriter writer, List<ColorStop> rawStops, boolean useDisplayP3) throws IOException {
        var stops = new ArrayList<ColorStop>(rawStops.size() + 2);
        for (var stop : rawStops) {
            stops.add(new ColorStop(Math.clamp(stop.offset(), 0f, 1f), stop.color()));
        }
        stops.sort(Comparator.comparingDouble(ColorStop::offset));
        if (stops.getFirst().offset() > 1e-5f) {
            stops.addFirst(new ColorStop(0f, stops.getFirst().color()));
        }
        if (stops.getLast().offset() < 1f - 1e-5f) {
            stops.addLast(new ColorStop(1f, stops.getLast().color()));
        }
        var intervals = new ArrayList<int[]>();
        for (int i = 0; i < stops.size() - 1; i++) {
            if (stops.get(i + 1).offset() - stops.get(i).offset() > 1e-5f) {
                intervals.add(new int[]{i, i + 1});
            }
        }
        if (intervals.isEmpty()) {
            Color c = PDFGraphicsStateRegistry.toPDFColor(stops.getLast().color(), useDisplayP3);
            String rgb = PDFGraphicsStateRegistry.rgbTriplet(c);
            return writer.addObject(
                    "<< /FunctionType 2 /Domain [0 1] /C0 [" + rgb + "] /C1 [" + rgb + "] /N 1 >>");
        }
        if (intervals.size() == 1) {
            int[] pair = intervals.getFirst();
            return writer.addObject(expFunction(stops.get(pair[0]).color(), stops.get(pair[1]).color(), useDisplayP3));
        }
        var funcRefs = new StringBuilder();
        var bounds = new StringBuilder();
        var encode = new StringBuilder();
        for (int i = 0; i < intervals.size(); i++) {
            int[] pair = intervals.get(i);
            int subId = writer.addObject(expFunction(stops.get(pair[0]).color(), stops.get(pair[1]).color(), useDisplayP3));
            if (i > 0) {
                funcRefs.append(' ');
                bounds.append(' ').append(PDFObjectWriter.num(stops.get(pair[0]).offset()));
                encode.append(' ');
            }
            funcRefs.append(PDFObjectWriter.ref(subId));
            encode.append("0 1");
        }
        return writer.addObject("<< /FunctionType 3 /Domain [0 1] /Functions [" + funcRefs
                + "] /Bounds [" + bounds.toString().trim() + "] /Encode [" + encode + "] >>");
    }

    /// Builds a linear Type 2 exponential interpolation dictionary in sRGB or Display P3.
    private static String expFunction(Color c0, Color c1, boolean useDisplayP3) {
        return "<< /FunctionType 2 /Domain [0 1] /C0 ["
                + PDFGraphicsStateRegistry.rgbTriplet(PDFGraphicsStateRegistry.toPDFColor(c0, useDisplayP3))
                + "] /C1 ["
                + PDFGraphicsStateRegistry.rgbTriplet(PDFGraphicsStateRegistry.toPDFColor(c1, useDisplayP3))
                + "] /N 1 >>";
    }

    /// Translates {@link PathSink} and {@link GlyphOutlineSink} segments with exact quadratic-to-cubic elevation.
    @NotNullByDefault
    static final class PDFPathSink implements PathSink, GlyphOutlineSink {
        /// Target PDF content stream buffer.
        private final StringBuilder out;
        /// Current pen position for exact quadratic-to-cubic degree elevation.
        private float curX, curY;

        /// Creates a path sink writing operators into {@code out}.
        PDFPathSink(StringBuilder out) {
            this.out = out;
        }

        @Override
        public void moveTo(float x, float y) {
            out.append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(" m ");
            curX = x;
            curY = y;
        }

        @Override
        public void lineTo(float x, float y) {
            out.append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(" l ");
            curX = x;
            curY = y;
        }

        @Override
        public void quadTo(float cx, float cy, float x, float y) {
            // Exact degree elevation from quadratic to cubic Bezier.
            float c1x = curX + (2f / 3f) * (cx - curX);
            float c1y = curY + (2f / 3f) * (cy - curY);
            float c2x = x + (2f / 3f) * (cx - x);
            float c2y = y + (2f / 3f) * (cy - y);
            cubicTo(c1x, c1y, c2x, c2y, x, y);
        }

        @Override
        public void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y) {
            out.append(PDFObjectWriter.num(c1x)).append(' ').append(PDFObjectWriter.num(c1y)).append(' ')
                    .append(PDFObjectWriter.num(c2x)).append(' ').append(PDFObjectWriter.num(c2y)).append(' ')
                    .append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(" c ");
            curX = x;
            curY = y;
        }

        @Override
        public void closePath() {
            out.append("h\n");
        }
    }

    /// Minimal COLRv0/COLRv1 painter translating design-space vector color glyph layers directly into PDF commands.
    @NotNullByDefault
    private final class ColorGlyphPainter implements COLRPainter {
        /// Font face supplying glyph clip outlines and bounding boxes.
        private final FontFace face;
        /// Active clip bounds used to fill paint layers.
        private final Deque<Rect> clipBounds = new ArrayDeque<>();

        /// Creates a painter anchored to the given font face.
        ColorGlyphPainter(FontFace face) {
            this.face = face;
            clipBounds.push(face.metrics().boundingBox());
        }

        @Override
        public void pushTransform(Affine t) {
            emitter.pushTransform(t.m00(), t.m01(), t.m02(), t.m10(), t.m11(), t.m12());
        }

        @Override
        public void popTransform() {
            emitter.popTransform();
        }

        @Override
        public void pushClipGlyph(int glyphId) {
            emitter.save();
            var out = emitter.content();
            var sink = new PDFPathSink(out);
            boolean has = face.emitOutline(glyphId, face.unitsPerEm(), false, sink, outlineScratch);
            if (has) out.append("W n\n");
            else out.append("0 0 0 0 re W n\n");
            clipBounds.push(face.metrics().boundingBox());
        }

        @Override
        public void pushClipRect(Rect bounds) {
            emitter.pushRectClip(bounds.x(), bounds.y(), bounds.width(), bounds.height());
            clipBounds.push(bounds);
        }

        @Override
        public void popClip() {
            emitter.restore();
            if (clipBounds.size() > 1) clipBounds.pop();
        }

        @Override
        public void pushLayer(COLRCompositeMode mode) {
            emitter.pushBlendLayer(mapCompositeMode(mode));
        }

        @Override
        public void popLayer() {
            emitter.restore();
        }

        @Override
        public void fillSolid(Color color) {
            var b = clipBounds.peek();
            if (b == null || color.alpha() <= 0f) return;
            emitter.fillRect(b.x(), b.y(), b.width(), b.height(), Brush.solid(color));
        }

        @Override
        public void fillLinearGradient(Point p0, Point p1, Point p2, COLRExtend extend, COLRColorLine line) {
            if (line.stopCount() == 0) return;
            var stops = toStops(line);
            var b = clipBounds.peek();
            if (b == null) return;
            // Per OpenType COLRv1, p2 defines the rotation line perpendicular to the color axis.
            // Project (p1 - p0) onto the normal of (p2 - p0) to preserve shear/rotation in PDF /ShadingType 2.
            float rx = p2.x() - p0.x(), ry = p2.y() - p0.y();
            float nx = -ry, ny = rx;
            float lenSq = nx * nx + ny * ny;
            float endX = p1.x(), endY = p1.y();
            if (lenSq > 1e-6f) {
                float dot = ((p1.x() - p0.x()) * nx + (p1.y() - p0.y()) * ny) / lenSq;
                endX = p0.x() + dot * nx;
                endY = p0.y() + dot * ny;
            }
            emitter.save();
            emitter.content().append(PDFObjectWriter.num(b.x())).append(' ').append(PDFObjectWriter.num(b.y())).append(' ')
                    .append(PDFObjectWriter.num(b.width())).append(' ').append(PDFObjectWriter.num(b.height()))
                    .append(" re W n\n");
            emitShading(stops, GradientInterpolation.SRGB, mapExtend(extend), false,
                    p0.x(), p0.y(), 0f, endX, endY, 0f);
            emitter.restore();
        }

        @Override
        public void fillRadialGradient(Point c0, float r0, Point c1, float r1,
                                       COLRExtend extend, COLRColorLine line) {
            if (line.stopCount() == 0) return;
            var stops = toStops(line);
            var b = clipBounds.peek();
            if (b == null) return;
            emitter.save();
            emitter.content().append(PDFObjectWriter.num(b.x())).append(' ').append(PDFObjectWriter.num(b.y())).append(' ')
                    .append(PDFObjectWriter.num(b.width())).append(' ').append(PDFObjectWriter.num(b.height()))
                    .append(" re W n\n");
            emitShading(stops, GradientInterpolation.SRGB, mapExtend(extend), true,
                    c0.x(), c0.y(), Math.max(0f, r0), c1.x(), c1.y(), Math.max(0f, r1));
            emitter.restore();
        }

        /// Maps OpenType COLRv1 composite modes onto PDF 1.7 standard blend mode names.
        private static String mapCompositeMode(COLRCompositeMode mode) {
            return switch (mode) {
                case MULTIPLY -> "Multiply";
                case SCREEN -> "Screen";
                case OVERLAY -> "Overlay";
                case DARKEN -> "Darken";
                case LIGHTEN -> "Lighten";
                case COLOR_DODGE -> "ColorDodge";
                case COLOR_BURN -> "ColorBurn";
                case HARD_LIGHT -> "HardLight";
                case SOFT_LIGHT -> "SoftLight";
                case DIFFERENCE -> "Difference";
                case EXCLUSION -> "Exclusion";
                case HSL_HUE -> "Hue";
                case HSL_SATURATION -> "Saturation";
                case HSL_COLOR -> "Color";
                case HSL_LUMINOSITY -> "Luminosity";
                default -> "Normal";
            };
        }

        @Override
        public void fillSweepGradient(Point center, float startAngleDegrees, float endAngleDegrees,
                                      COLRExtend extend, COLRColorLine line) {
            if (line.stopCount() == 0) return;
            fillSolid(line.stopColor(0));
        }

        /// Converts a COLR color line into sorted normalized stops.
        private List<ColorStop> toStops(COLRColorLine line) {
            var list = new ArrayList<ColorStop>(Math.max(2, line.stopCount()));
            for (int i = 0; i < line.stopCount(); i++) {
                list.add(new ColorStop(Math.clamp(line.stopOffset(i), 0f, 1f), line.stopColor(i)));
            }
            list.sort(Comparator.comparingDouble(ColorStop::offset));
            if (list.size() == 1) list.add(new ColorStop(1f, list.getFirst().color()));
            return list;
        }

        /// Maps COLR extend modes onto scene gradient spread modes.
        private GradientSpread mapExtend(COLRExtend extend) {
            return switch (extend) {
                case REPEAT -> GradientSpread.REPEAT;
                case REFLECT -> GradientSpread.REFLECT;
                case PAD -> GradientSpread.CLAMP;
            };
        }
    }
}
