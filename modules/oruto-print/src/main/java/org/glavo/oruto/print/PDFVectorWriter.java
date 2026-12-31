package org.glavo.oruto.print;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Emits PDF vector primitives, shadows, optical glass fallbacks, triangle meshes, images, and external surfaces.
@NotNullByDefault
final class PDFVectorWriter {
    /// Cubic Bezier handle length approximating a quarter circle.
    private static final float KAPPA = 0.5522847498f;
    /// Reusable Gaussian steps for pure-vector soft shadow approximation.
    private static final float[] SHADOW_SIGMA_STEPS = {0.0f, 0.25f, 0.5f, 0.75f, 1.0f, 1.25f};

    /// Owning page emitter supplying state stack, content stream buffer, and shader/image registries.
    private final PDFPageEmitter emitter;

    /// Creates a vector writer bound to one page emitter.
    PDFVectorWriter(PDFPageEmitter emitter) {
        this.emitter = emitter;
    }

    /// Fills an axis-aligned rectangle with a solid color or gradient shading.
    void fillRect(float x, float y, float width, float height, Brush brush) {
        if (width <= 0f || height <= 0f) return;
        var out = emitter.content();
        fillWithBrush(brush, () -> out.append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(' ')
                .append(PDFObjectWriter.num(width)).append(' ').append(PDFObjectWriter.num(height)).append(" re\n"),
                FillRule.NON_ZERO);
    }

    /// Fills a rounded rectangle with a solid color or gradient shading.
    void fillRoundedRect(float x, float y, float width, float height,
                         float tl, float tr, float br, float bl, Brush brush) {
        if (width <= 0f || height <= 0f) return;
        fillWithBrush(brush, () -> emitRoundedRectPath(x, y, width, height, tl, tr, br, bl), FillRule.NON_ZERO);
    }

    /// Strokes a rounded rectangle, approximating gradient strokes with their average color.
    void strokeRoundedRect(float x, float y, float width, float height,
                           float tl, float tr, float br, float bl, float strokeWidth, Brush brush) {
        if (width <= 0f || height <= 0f || strokeWidth <= 0f) return;
        Color color;
        if (brush instanceof SolidBrush solid) {
            if (solid.color().alpha() <= 0f) return;
            color = solid.color();
        } else {
            color = averageGradientColor(brush);
        }
        emitter.save();
        emitter.emitSolidStrokeState(color, strokeWidth);
        emitRoundedRectPath(x, y, width, height, tl, tr, br, bl);
        emitter.content().append("S\n");
        emitter.restore();
    }

    /// Fills each triangle of a mesh with its averaged RGBA8 vertex color.
    void drawTriangleMesh(TriangleMesh mesh) {
        if (mesh.triangleCount() == 0 || mesh.opacity() <= 0f) return;
        var out = emitter.content();
        emitter.save();
        for (int t = 0; t < mesh.triangleCount(); t++) {
            int i0 = mesh.index(t * 3);
            int i1 = mesh.index(t * 3 + 1);
            int i2 = mesh.index(t * 3 + 2);
            Color c = averageVertexColor(mesh.rgba8(i0), mesh.rgba8(i1), mesh.rgba8(i2), mesh.opacity());
            if (c.alpha() <= 0f) continue;
            emitter.emitSolidFillState(c, 1f);
            out.append(PDFObjectWriter.num(mesh.x(i0))).append(' ').append(PDFObjectWriter.num(mesh.y(i0))).append(" m ")
                    .append(PDFObjectWriter.num(mesh.x(i1))).append(' ').append(PDFObjectWriter.num(mesh.y(i1))).append(" l ")
                    .append(PDFObjectWriter.num(mesh.x(i2))).append(' ').append(PDFObjectWriter.num(mesh.y(i2))).append(" l h f\n");
        }
        emitter.restore();
    }

    /// Emits a static print fallback for optical glass using translucent tint and rim highlight.
    void drawOpticalGlass(RoundedRect bounds, OpticalGlassSpec spec) {
        var b = bounds.bounds();
        var r = bounds.normalizedRadii();
        if (b.width() <= 0f || b.height() <= 0f) return;
        Color tint = spec.tint();
        float effectiveAlpha = tint.alpha() > 0f ? Math.max(0.16f, tint.alpha()) : 0.16f;
        var fill = Color.of(tint.space(), tint.c0(), tint.c1(), tint.c2(), Math.min(1f, effectiveAlpha));
        fillRoundedRect(b.x(), b.y(), b.width(), b.height(), r.topLeft(), r.topRight(), r.bottomRight(), r.bottomLeft(),
                Brush.solid(fill));
        if (spec.rimHighlight() > 0f) {
            Color rim = Color.srgb(1f, 1f, 1f, Math.min(1f, 0.45f * spec.rimHighlight()));
            strokeRoundedRect(b.x(), b.y(), b.width(), b.height(), r.topLeft(), r.topRight(), r.bottomRight(), r.bottomLeft(),
                    1f, Brush.solid(rim));
        }
    }

    /// Emits an outer or inset rounded-rectangle shadow approximated with concentric translucent vector rings.
    void drawShadow(float x, float y, float width, float height,
                    float tl, float tr, float br, float bl,
                    float offsetX, float offsetY, float blurRadius, float spreadRadius,
                    Color color, boolean inset) {
        if (color.alpha() <= 0f || width <= 0f || height <= 0f) return;
        var out = emitter.content();
        float sx = x + offsetX - spreadRadius;
        float sy = y + offsetY - spreadRadius;
        float sw = width + spreadRadius * 2f;
        float sh = height + spreadRadius * 2f;
        float stl = Math.max(0f, tl + spreadRadius);
        float str = Math.max(0f, tr + spreadRadius);
        float sbr = Math.max(0f, br + spreadRadius);
        float sbl = Math.max(0f, bl + spreadRadius);

        emitter.save();
        if (inset) {
            emitRoundedRectPath(x, y, width, height, tl, tr, br, bl);
            out.append("W n\n");
            if (blurRadius <= 0.5f) {
                emitter.emitSolidFillState(color, 1f);
                emitInsetRing(x, y, width, height, tl, tr, br, bl, sx, sy, sw, sh, stl, str, sbr, sbl);
            } else {
                float[] weights = gaussianWeights();
                float totalWeight = sumWeights(weights);
                for (int i = SHADOW_SIGMA_STEPS.length - 1; i >= 0; i--) {
                    float shrink = SHADOW_SIGMA_STEPS[i] * blurRadius * 0.75f;
                    float layerAlpha = color.alpha() * (weights[i] / totalWeight) * 0.9f;
                    if (layerAlpha <= 0.002f) continue;
                    emitter.emitSolidFillState(Color.of(color.space(), color.c0(), color.c1(), color.c2(), layerAlpha), 1f);
                    emitInsetRing(x, y, width, height, tl, tr, br, bl,
                            sx + shrink, sy + shrink, sw - shrink * 2f, sh - shrink * 2f,
                            Math.max(0f, stl - shrink), Math.max(0f, str - shrink),
                            Math.max(0f, sbr - shrink), Math.max(0f, sbl - shrink));
                }
            }
        } else if (blurRadius <= 0.5f) {
            emitter.emitSolidFillState(color, 1f);
            emitRoundedRectPath(sx, sy, Math.max(0f, sw), Math.max(0f, sh), stl, str, sbr, sbl);
            out.append("f\n");
        } else {
            float[] weights = gaussianWeights();
            float totalWeight = sumWeights(weights);
            for (int i = SHADOW_SIGMA_STEPS.length - 1; i >= 0; i--) {
                float expand = SHADOW_SIGMA_STEPS[i] * blurRadius * 0.75f;
                float layerAlpha = color.alpha() * (weights[i] / totalWeight) * 0.9f;
                if (layerAlpha <= 0.002f) continue;
                emitter.emitSolidFillState(Color.of(color.space(), color.c0(), color.c1(), color.c2(), layerAlpha), 1f);
                emitRoundedRectPath(sx - expand, sy - expand,
                        Math.max(0f, sw + expand * 2f), Math.max(0f, sh + expand * 2f),
                        stl + expand, str + expand, sbr + expand, sbl + expand);
                out.append("f\n");
            }
        }
        emitter.restore();
    }

    /// Fills an arbitrary closed path using the supplied fill rule and brush.
    void fillPath(Path path, FillRule fillRule, Brush brush) {
        if (path.isEmpty()) return;
        fillWithBrush(brush, () -> emitPath(path), fillRule);
    }

    /// Strokes an arbitrary path with cap, join, miter limit, and normalized dash phase.
    void strokePath(Path path, Stroke stroke, Brush brush) {
        if (path.isEmpty()) return;
        Color color = brush instanceof SolidBrush solid ? solid.color() : averageGradientColor(brush);
        if (color.alpha() <= 0f) return;
        var out = emitter.content();
        emitter.save();
        emitter.emitSolidStrokeState(color, stroke.width());
        int cap = switch (stroke.cap()) {
            case BUTT -> 0;
            case ROUND -> 1;
            case SQUARE -> 2;
        };
        int join = switch (stroke.join()) {
            case MITER -> 0;
            case ROUND -> 1;
            case BEVEL -> 2;
        };
        out.append(cap).append(" J ").append(join).append(" j ")
                .append(PDFObjectWriter.num(stroke.miterLimit())).append(" M\n");
        if (stroke.isDashed()) {
            double period = 0.0;
            out.append('[');
            for (int i = 0; i < stroke.dashCount(); i++) {
                if (i > 0) out.append(' ');
                float length = stroke.dashLength(i);
                period += length;
                out.append(PDFObjectWriter.num(length));
            }
            if ((stroke.dashCount() & 1) != 0) period *= 2.0;
            double offset = stroke.dashOffset();
            if (period > 0.0 && offset < 0.0) {
                offset = ((offset % period) + period) % period;
            }
            out.append("] ").append(PDFObjectWriter.num(offset)).append(" d\n");
        }
        emitPath(path);
        out.append("S\n");
        emitter.restore();
    }

    /// Embeds and draws an image resource into the target rectangle.
    void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                   boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                   ImageSampling sampling, float opacity) {
        if (dstW <= 0f || dstH <= 0f || opacity <= 0f) return;
        var shared = emitter.shared();
        try {
            @Nullable var img = shared.images.embedImage(shared.writer, imageId, hasSourceRect, srcX, srcY, srcW, srcH);
            if (img != null) emitImageDraw(img, dstX, dstY, dstW, dstH, opacity);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /// Embeds and draws a snapshot of an external surface into the target rectangle.
    void drawExternalSurface(ExternalSurfaceId id, long revision, Rect destination,
                             ImageSampling sampling, float opacity) {
        if (destination.width() <= 0f || destination.height() <= 0f || opacity <= 0f) return;
        var shared = emitter.shared();
        try {
            @Nullable var img = shared.images.embedExternal(shared.writer, id, revision);
            if (img != null) {
                emitImageDraw(img, destination.x(), destination.y(), destination.width(), destination.height(), opacity);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /// Emits a placed image XObject upright under the active Y-down CTM.
    void emitImageDraw(PDFImageEncoder.EmbeddedImage img, float x, float y, float w, float h, float opacity) {
        var out = emitter.content();
        var shared = emitter.shared();
        emitter.pageImages.put(img.resourceName, img.objectId);
        emitter.save();
        float effective = emitter.currentAlpha() * opacity;
        if (effective < 1f) {
            String gs = shared.extGState(effective, effective, emitter.currentBlendMode(), emitter.pageExtGStates);
            out.append('/').append(gs).append(" gs\n");
        }
        // Row 0 of PDF image data sits at y=1 of the unit square, so flip Y by -h and shift to y+h.
        out.append(PDFObjectWriter.num(w)).append(" 0 0 ").append(PDFObjectWriter.num(-h)).append(' ')
                .append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y + h))
                .append(" cm /").append(img.resourceName).append(" Do\n");
        emitter.restore();
    }

    /// Emits a closed rounded-rectangle path using exact cubic quarter-circle corner arcs.
    void emitRoundedRectPath(float x, float y, float w, float h, float tl, float tr, float br, float bl) {
        var out = emitter.content();
        float maxHalf = Math.min(w, h) * 0.5f;
        if (tl <= 0f && tr <= 0f && br <= 0f && bl <= 0f) {
            out.append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(' ')
                    .append(PDFObjectWriter.num(w)).append(' ').append(PDFObjectWriter.num(h)).append(" re\n");
            return;
        }
        float ctl = Math.clamp(tl, 0f, maxHalf);
        float ctr = Math.clamp(tr, 0f, maxHalf);
        float cbr = Math.clamp(br, 0f, maxHalf);
        float cbl = Math.clamp(bl, 0f, maxHalf);
        float scale = 1f;
        if (ctl + ctr > w) scale = Math.min(scale, w / (ctl + ctr));
        if (cbl + cbr > w) scale = Math.min(scale, w / (cbl + cbr));
        if (ctl + cbl > h) scale = Math.min(scale, h / (ctl + cbl));
        if (ctr + cbr > h) scale = Math.min(scale, h / (ctr + cbr));
        ctl *= scale;
        ctr *= scale;
        cbr *= scale;
        cbl *= scale;
        float r = x + w, b = y + h;
        out.append(PDFObjectWriter.num(x + ctl)).append(' ').append(PDFObjectWriter.num(y)).append(" m ");
        out.append(PDFObjectWriter.num(r - ctr)).append(' ').append(PDFObjectWriter.num(y)).append(" l ");
        if (ctr > 0f) cubic(out, r - ctr + KAPPA * ctr, y, r, y + ctr - KAPPA * ctr, r, y + ctr);
        out.append(PDFObjectWriter.num(r)).append(' ').append(PDFObjectWriter.num(b - cbr)).append(" l ");
        if (cbr > 0f) cubic(out, r, b - cbr + KAPPA * cbr, r - cbr + KAPPA * cbr, b, r - cbr, b);
        out.append(PDFObjectWriter.num(x + cbl)).append(' ').append(PDFObjectWriter.num(b)).append(" l ");
        if (cbl > 0f) cubic(out, x + cbl - KAPPA * cbl, b, x, b - cbl + KAPPA * cbl, x, b - cbl);
        out.append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y + ctl)).append(" l ");
        if (ctl > 0f) cubic(out, x, y + ctl - KAPPA * ctl, x + ctl - KAPPA * ctl, y, x + ctl, y);
        out.append("h\n");
    }

    /// Streams an arbitrary {@link Path} into PDF path operators.
    void emitPath(Path path) {
        path.forEach(new PDFColorGlyphEmitter.PDFPathSink(emitter.content()));
    }

    /// Paints an arbitrary closed path using either a solid color or a native PDF shading gradient.
    private void fillWithBrush(Brush brush, Runnable emitContour, FillRule rule) {
        var out = emitter.content();
        switch (brush) {
            case SolidBrush solid -> {
                if (solid.color().alpha() <= 0f) return;
                emitter.save();
                emitter.emitSolidFillState(solid.color(), 1f);
                emitContour.run();
                out.append(rule == FillRule.EVEN_ODD ? "f*\n" : "f\n");
                emitter.restore();
            }
            case LinearGradient _, RadialGradient _ -> {
                emitter.save();
                emitContour.run();
                out.append(rule == FillRule.EVEN_ODD ? "W* n\n" : "W n\n");
                emitter.colorGlyphs().emitGradientShading(brush);
                emitter.restore();
            }
        }
    }

    /// Fills the even-odd region between the outer clip box and the unshadowed inner hole.
    private void emitInsetRing(float ox, float oy, float ow, float oh,
                               float otl, float otr, float obr, float obl,
                               float ix, float iy, float iw, float ih,
                               float itl, float itr, float ibr, float ibl) {
        var out = emitter.content();
        emitRoundedRectPath(ox, oy, ow, oh, otl, otr, obr, obl);
        if (iw > 0f && ih > 0f) {
            emitRoundedRectPath(ix, iy, iw, ih, itl, itr, ibr, ibl);
            out.append("f*\n");
        } else {
            out.append("f\n");
        }
    }

    /// Computes Gaussian weights for concentric shadow rings.
    private static float[] gaussianWeights() {
        float[] weights = new float[SHADOW_SIGMA_STEPS.length];
        for (int i = 0; i < SHADOW_SIGMA_STEPS.length; i++) {
            float s = SHADOW_SIGMA_STEPS[i];
            weights[i] = (float) Math.exp(-s * s * 1.4);
        }
        return weights;
    }

    /// Sums an array of shadow weights.
    private static float sumWeights(float[] weights) {
        float total = 0f;
        for (float w : weights) total += w;
        return total;
    }

    /// Emits a cubic Bezier operator.
    private static void cubic(StringBuilder out, float c1x, float c1y, float c2x, float c2y, float x, float y) {
        out.append(PDFObjectWriter.num(c1x)).append(' ').append(PDFObjectWriter.num(c1y)).append(' ')
                .append(PDFObjectWriter.num(c2x)).append(' ').append(PDFObjectWriter.num(c2y)).append(' ')
                .append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(" c ");
    }

    /// Computes a representative solid color from a gradient brush when stroking.
    private static Color averageGradientColor(Brush brush) {
        List<ColorStop> stops = brush instanceof LinearGradient lg ? lg.stops()
                : brush instanceof RadialGradient rg ? rg.stops() : List.of();
        if (stops.isEmpty()) return Color.BLACK;
        float r = 0f, g = 0f, b = 0f, a = 0f;
        for (var stop : stops) {
            var s = PDFGraphicsStateRegistry.toPDFColor(stop.color(), false);
            r += s.c0();
            g += s.c1();
            b += s.c2();
            a += s.alpha();
        }
        float inv = 1f / stops.size();
        return Color.srgb(r * inv, g * inv, b * inv, a * inv);
    }

    /// Averages three packed RGBA8 vertex colors (red in low byte).
    private static Color averageVertexColor(int c0, int c1, int c2, float opacity) {
        float r = ((c0 & 0xff) + (c1 & 0xff) + (c2 & 0xff)) / (3f * 255f);
        float g = (((c0 >>> 8) & 0xff) + ((c1 >>> 8) & 0xff) + ((c2 >>> 8) & 0xff)) / (3f * 255f);
        float b = (((c0 >>> 16) & 0xff) + ((c1 >>> 16) & 0xff) + ((c2 >>> 16) & 0xff)) / (3f * 255f);
        float a = (((c0 >>> 24) & 0xff) + ((c1 >>> 24) & 0xff) + ((c2 >>> 24) & 0xff)) / (3f * 255f);
        return Color.srgb(r, g, b, Math.clamp(a * opacity, 0f, 1f));
    }
}
