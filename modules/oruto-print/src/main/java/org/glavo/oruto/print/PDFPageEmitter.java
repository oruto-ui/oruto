package org.glavo.oruto.print;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorMapping;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.GlyphOutlineScratch;
import org.glavo.oruto.font.GlyphOutlineSink;
import org.glavo.oruto.font.color.COLRColorLine;
import org.glavo.oruto.font.color.COLRCompositeMode;
import org.glavo.oruto.font.color.COLRExtend;
import org.glavo.oruto.font.color.COLRPainter;
import org.glavo.oruto.font.color.GlyphBitmap;
import org.glavo.oruto.font.color.GlyphBitmapFormat;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LineCap;
import org.glavo.oruto.scene.LineJoin;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.PathClip;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Translates an immutable {@link SceneNode} tree and {@link DisplayList} commands into a PDF content stream.
@NotNullByDefault
final class PDFPageEmitter implements DisplayListSink {
    /// Cubic Bezier handle length approximating a quarter circle.
    private static final float KAPPA = 0.5522847498f;
    /// Reusable Gaussian weights for pure-vector soft shadow approximation.
    private static final float[] SHADOW_SIGMA_STEPS = {0.0f, 0.25f, 0.5f, 0.75f, 1.0f, 1.25f};
    /// Shared resource registry scoped to the whole PDF document.
    @NotNullByDefault
    static final class SharedState {
        /// Graphics state key deduplicating opacity and blend mode combinations.
        @NotNullByDefault
        private record GsKey(int fillAlpha1000, int strokeAlpha1000, String blendMode) {}

        final PDFObjectWriter writer;
        final PDFFontEmbedder fonts;
        final PDFImageEncoder images;
        final Map<GsKey, Integer> gsObjects = new LinkedHashMap<>();
        final Map<GsKey, String> gsNames = new LinkedHashMap<>();
        int nextShading;

        SharedState(PDFObjectWriter writer, PDFFontEmbedder fonts, PDFImageEncoder images) {
            this.writer = writer;
            this.fonts = fonts;
            this.images = images;
        }

        /// Returns a cached ExtGState resource name and indirect object ID for the requested state.
        String extGState(float fillAlpha, float strokeAlpha, String blendMode, Map<String, Integer> pageGs) {
            int ca = Math.clamp(Math.round(fillAlpha * 1000f), 0, 1000);
            int cap = Math.clamp(Math.round(strokeAlpha * 1000f), 0, 1000);
            var key = new GsKey(ca, cap, blendMode);
            @Nullable String name = gsNames.get(key);
            if (name == null) {
                name = "GS" + (gsNames.size() + 1);
                String body = "<< /Type /ExtGState /ca " + PDFObjectWriter.num(ca / 1000.0)
                        + " /CA " + PDFObjectWriter.num(cap / 1000.0)
                        + " /BM /" + blendMode + " >>";
                try {
                    int id = writer.addObject(body);
                    gsNames.put(key, name);
                    gsObjects.put(key, id);
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
            }
            pageGs.put(name, gsObjects.get(key));
            return name;
        }
        /// Returns a cached Display P3 `/CalRGB` color space resource name and registers it on the active page.
        String displayP3ColorSpace(Map<String, Integer> pageColorSpaces) {
            try {
                int id = images.displayP3ColorSpace(writer);
                pageColorSpaces.put(PDFImageEncoder.DISPLAY_P3_RESOURCE_NAME, id);
                return PDFImageEncoder.DISPLAY_P3_RESOURCE_NAME;
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
    }

    /// Document-shared resource manager.
    private final SharedState shared;
    /// Emitted content stream operators for the current page.
    private final StringBuilder out = new StringBuilder(4096);
    /// Page-scoped resource dictionaries.
    final Map<String, Integer> pageFonts = new LinkedHashMap<>();
    final Map<String, Integer> pageImages = new LinkedHashMap<>();
    final Map<String, Integer> pageExtGStates = new LinkedHashMap<>();
    final Map<String, Integer> pageShadings = new LinkedHashMap<>();
    final Map<String, Integer> pageColorSpaces = new LinkedHashMap<>();
    /// Inherited opacity stack aligned with {@code q} / {@code Q} saves.
    private final Deque<Float> alphaStack = new ArrayDeque<>();
    /// Inherited PDF blend mode stack aligned with {@code q} / {@code Q} saves.
    private final Deque<String> blendStack = new ArrayDeque<>();
    /// Reusable scratch buffer for glyph outline extraction.
    private final GlyphOutlineScratch outlineScratch = new GlyphOutlineScratch();
    /// Current inherited opacity in {@code [0, 1]}.
    private float currentAlpha = 1f;
    /// Current inherited PDF blend mode name.
    private String currentBlendMode = "Normal";

    /// Creates an emitter for one page.
    PDFPageEmitter(SharedState shared) {
        this.shared = shared;
    }

    /// Emits page background, margin clipping, Y-down CTM, and scene tree commands.
    byte[] emit(PDFDocument.Page page) {
        var scene = page.scene();
        var opts = page.options();
        var size = opts.size();
        var margins = opts.margins();
        float pageW = size.widthPt();
        float pageH = size.heightPt();
        float printableW = pageW - margins.leftPt() - margins.rightPt();
        float printableH = pageH - margins.topPt() - margins.bottomPt();

        if (opts.paintBackground() && scene.backgroundColor().alpha() > 0f) {
            boolean customCs = scene.backgroundColor().space() == ColorSpace.DISPLAY_P3;
            if (customCs) save();
            emitSolidFillState(scene.backgroundColor(), 1f);
            append(PDFObjectWriter.num(0)).append(' ').append(PDFObjectWriter.num(0)).append(' ')
                    .append(PDFObjectWriter.num(pageW)).append(' ').append(PDFObjectWriter.num(pageH))
                    .append(" re f\n");
            if (customCs) restore();
        }

        float sceneW = scene.viewportSize().width();
        float sceneH = scene.viewportSize().height();
        float scale = switch (opts.fitMode()) {
            case ACTUAL_SIZE -> 0.75f;
            case FIT_CONTAIN -> (sceneW > 0f && sceneH > 0f)
                    ? Math.min(printableW / sceneW, printableH / sceneH) : 0.75f;
            case FIT_WIDTH -> sceneW > 0f ? printableW / sceneW : 0.75f;
        };
        float originX = margins.leftPt();
        float originY = margins.topPt();
        if (opts.fitMode() == PageFitMode.FIT_CONTAIN && sceneW > 0f && sceneH > 0f) {
            originX += (printableW - sceneW * scale) * 0.5f;
            originY += (printableH - sceneH * scale) * 0.5f;
        }
        originY -= page.contentOffsetY() * scale;

        // Clip strictly to the printable area inside margins.
        append("q\n");
        alphaStack.push(currentAlpha);
        blendStack.push(currentBlendMode);
        float clipBottom = pageH - margins.topPt() - printableH;
        append(PDFObjectWriter.num(margins.leftPt())).append(' ')
                .append(PDFObjectWriter.num(clipBottom)).append(' ')
                .append(PDFObjectWriter.num(printableW)).append(' ')
                .append(PDFObjectWriter.num(printableH)).append(" re W n\n");

        // Map Oruto logical Y-down space into PDF Y-up page coordinates.
        append(PDFObjectWriter.num(scale)).append(" 0 0 ").append(PDFObjectWriter.num(-scale)).append(' ')
                .append(PDFObjectWriter.num(originX)).append(' ')
                .append(PDFObjectWriter.num(pageH - originY)).append(" cm\n");

        visitNode(scene.root());

        currentAlpha = alphaStack.pop();
        currentBlendMode = blendStack.pop();
        append("Q\n");
        return out.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    /// Walks a scene tree node recursively.
    private void visitNode(SceneNode node) {
        switch (node) {
            case GroupNode group -> {
                var children = group.children();
                for (int i = 0; i < children.size(); i++) visitNode(children.get(i));
            }
            case TransformNode t -> {
                var a = t.transform();
                pushTransform(a.m00(), a.m01(), a.m02(), a.m10(), a.m11(), a.m12());
                visitNode(t.child());
                popTransform();
            }
            case ScrollNode s -> {
                pushRectClip(s.viewport().x(), s.viewport().y(), s.viewport().width(), s.viewport().height());
                pushTransform(1, 0, (float) (s.viewport().x() - s.scrollX()),
                        0, 1, (float) (s.viewport().y() - s.scrollY()));
                visitNode(s.child());
                popTransform();
                popClip();
            }
            case ClipNode c -> {
                pushClipShape(c.clip());
                visitNode(c.child());
                popClip();
            }
            case LayerNode l -> {
                var spec = l.spec();
                @Nullable Rect bounds = spec.bounds();
                pushLayer(spec.opacity(), spec.blendMode(), bounds != null,
                        bounds == null ? 0 : bounds.x(), bounds == null ? 0 : bounds.y(),
                        bounds == null ? 0 : bounds.width(), bounds == null ? 0 : bounds.height(),
                        spec.backdropBlurRadius());
                visitNode(l.child());
                popLayer();
            }
            case DisplayListNode leaf -> {
                var off = leaf.offset();
                boolean shifted = off.x() != 0f || off.y() != 0f;
                if (shifted) pushTransform(1, 0, off.x(), 0, 1, off.y());
                leaf.displayList().replayFlattened(this);
                if (shifted) popTransform();
            }
        }
    }

    /// Applies an immutable clip shape onto the PDF clip stack.
    private void pushClipShape(ClipShape shape) {
        switch (shape) {
            case RectClip r -> pushRectClip(r.rect().x(), r.rect().y(), r.rect().width(), r.rect().height());
            case RoundedRectClip rr -> {
                var b = rr.roundedRect().bounds();
                var rad = rr.roundedRect().normalizedRadii();
                pushRoundedRectClip(b.x(), b.y(), b.width(), b.height(),
                        rad.topLeft(), rad.topRight(), rad.bottomRight(), rad.bottomLeft());
            }
            case PathClip p -> pushPathClip(p.path(), p.fillRule());
        }
    }

    /// Saves graphics state and tracks inherited alpha and blend mode.
    private void save() {
        append("q\n");
        alphaStack.push(currentAlpha);
        blendStack.push(currentBlendMode);
    }

    /// Restores graphics state and inherited alpha and blend mode.
    private void restore() {
        append("Q\n");
        if (!alphaStack.isEmpty()) currentAlpha = alphaStack.pop();
        if (!blendStack.isEmpty()) currentBlendMode = blendStack.pop();
    }

    @Override
    public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
        save();
        // Convert row-major affine matrix to PDF column-vector [a b c d e f].
        append(PDFObjectWriter.num(m00)).append(' ').append(PDFObjectWriter.num(m10)).append(' ')
                .append(PDFObjectWriter.num(m01)).append(' ').append(PDFObjectWriter.num(m11)).append(' ')
                .append(PDFObjectWriter.num(m02)).append(' ').append(PDFObjectWriter.num(m12)).append(" cm\n");
    }

    @Override
    public void popTransform() {
        restore();
    }

    @Override
    public void pushRectClip(float x, float y, float width, float height) {
        save();
        append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(' ')
                .append(PDFObjectWriter.num(width)).append(' ').append(PDFObjectWriter.num(height))
                .append(" re W n\n");
    }

    @Override
    public void pushRoundedRectClip(float x, float y, float width, float height,
                                    float tl, float tr, float br, float bl) {
        save();
        emitRoundedRectPath(x, y, width, height, tl, tr, br, bl);
        append("W n\n");
    }

    @Override
    public void pushPathClip(Path path, FillRule fillRule) {
        save();
        if (!path.isEmpty()) {
            emitPath(path);
            append(fillRule == FillRule.EVEN_ODD ? "W* n\n" : "W n\n");
        } else {
            append("0 0 0 0 re W n\n");
        }
    }

    @Override
    public void popClip() {
        restore();
    }

    @Override
    public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds,
                          float bx, float by, float bw, float bh, float backdropBlurRadius) {
        save();
        if (hasBounds) {
            append(PDFObjectWriter.num(bx)).append(' ').append(PDFObjectWriter.num(by)).append(' ')
                    .append(PDFObjectWriter.num(bw)).append(' ').append(PDFObjectWriter.num(bh))
                    .append(" re W n\n");
        }
        String pdfBlend = mapBlendMode(blendMode);
        float nextAlpha = currentAlpha * opacity;
        if (opacity < 1f || !pdfBlend.equals(currentBlendMode)) {
            String gs = shared.extGState(nextAlpha, nextAlpha, pdfBlend, pageExtGStates);
            append('/').append(gs).append(" gs\n");
        }
        currentAlpha = nextAlpha;
        currentBlendMode = pdfBlend;
    }

    @Override
    public void popLayer() {
        restore();
    }

    @Override
    public void fillRect(float x, float y, float width, float height, Brush brush) {
        if (width <= 0f || height <= 0f) return;
        fillWithBrush(brush, () -> append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(' ')
                .append(PDFObjectWriter.num(width)).append(' ').append(PDFObjectWriter.num(height)).append(" re\n"),
                FillRule.NON_ZERO);
    }

    @Override
    public void fillRoundedRect(float x, float y, float width, float height,
                                float tl, float tr, float br, float bl, Brush brush) {
        if (width <= 0f || height <= 0f) return;
        fillWithBrush(brush, () -> emitRoundedRectPath(x, y, width, height, tl, tr, br, bl), FillRule.NON_ZERO);
    }

    @Override
    public void strokeRoundedRect(float x, float y, float width, float height,
                                  float tl, float tr, float br, float bl, float strokeWidth, Brush brush) {
        if (width <= 0f || height <= 0f || strokeWidth <= 0f) return;
        if (brush instanceof SolidBrush solid) {
            if (solid.color().alpha() <= 0f) return;
            save();
            emitSolidStrokeState(solid.color(), strokeWidth);
            emitRoundedRectPath(x, y, width, height, tl, tr, br, bl);
            append("S\n");
            restore();
        } else {
            // Paint gradient strokes by approximating with average color so output remains crisp and valid.
            Color fallback = averageGradientColor(brush);
            save();
            emitSolidStrokeState(fallback, strokeWidth);
            emitRoundedRectPath(x, y, width, height, tl, tr, br, bl);
            append("S\n");
            restore();
        }
    }

    @Override
    public void drawTriangleMesh(TriangleMesh mesh) {
        if (mesh.triangleCount() == 0 || mesh.opacity() <= 0f) return;
        save();
        for (int t = 0; t < mesh.triangleCount(); t++) {
            int i0 = mesh.index(t * 3);
            int i1 = mesh.index(t * 3 + 1);
            int i2 = mesh.index(t * 3 + 2);
            Color c = averageVertexColor(mesh.rgba8(i0), mesh.rgba8(i1), mesh.rgba8(i2), mesh.opacity());
            if (c.alpha() <= 0f) continue;
            emitSolidFillState(c, 1f);
            append(PDFObjectWriter.num(mesh.x(i0))).append(' ').append(PDFObjectWriter.num(mesh.y(i0))).append(" m ")
                    .append(PDFObjectWriter.num(mesh.x(i1))).append(' ').append(PDFObjectWriter.num(mesh.y(i1))).append(" l ")
                    .append(PDFObjectWriter.num(mesh.x(i2))).append(' ').append(PDFObjectWriter.num(mesh.y(i2))).append(" l h f\n");
        }
        restore();
    }

    @Override
    public void drawOpticalGlass(RoundedRect bounds, OpticalGlassSpec spec) {
        var b = bounds.bounds();
        var r = bounds.normalizedRadii();
        if (b.width() <= 0f || b.height() <= 0f) return;
        // Graceful static print fallback: frosted translucent tint plus crisp rim highlight.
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

    @Override
    public void drawShadow(float x, float y, float width, float height,
                           float tl, float tr, float br, float bl,
                           float offsetX, float offsetY, float blurRadius, float spreadRadius,
                           Color color, boolean inset) {
        if (color.alpha() <= 0f || width <= 0f || height <= 0f) return;
        float sx = x + offsetX - spreadRadius;
        float sy = y + offsetY - spreadRadius;
        float sw = width + spreadRadius * 2f;
        float sh = height + spreadRadius * 2f;
        float stl = Math.max(0f, tl + spreadRadius);
        float str = Math.max(0f, tr + spreadRadius);
        float sbr = Math.max(0f, br + spreadRadius);
        float sbl = Math.max(0f, bl + spreadRadius);

        save();
        if (inset) {
            emitRoundedRectPath(x, y, width, height, tl, tr, br, bl);
            append("W n\n");
            if (blurRadius <= 0.5f) {
                emitSolidFillState(color, 1f);
                emitInsetRing(x, y, width, height, tl, tr, br, bl, sx, sy, sw, sh, stl, str, sbr, sbl);
            } else {
                float totalWeight = 0f;
                float[] weights = new float[SHADOW_SIGMA_STEPS.length];
                for (int i = 0; i < SHADOW_SIGMA_STEPS.length; i++) {
                    float s = SHADOW_SIGMA_STEPS[i];
                    weights[i] = (float) Math.exp(-s * s * 1.4);
                    totalWeight += weights[i];
                }
                for (int i = SHADOW_SIGMA_STEPS.length - 1; i >= 0; i--) {
                    float shrink = SHADOW_SIGMA_STEPS[i] * blurRadius * 0.75f;
                    float layerAlpha = color.alpha() * (weights[i] / totalWeight) * 0.9f;
                    if (layerAlpha <= 0.002f) continue;
                    emitSolidFillState(Color.of(color.space(), color.c0(), color.c1(), color.c2(), layerAlpha), 1f);
                    emitInsetRing(x, y, width, height, tl, tr, br, bl,
                            sx + shrink, sy + shrink, sw - shrink * 2f, sh - shrink * 2f,
                            Math.max(0f, stl - shrink), Math.max(0f, str - shrink),
                            Math.max(0f, sbr - shrink), Math.max(0f, sbl - shrink));
                }
            }
        } else if (blurRadius <= 0.5f) {
            emitSolidFillState(color, 1f);
            emitRoundedRectPath(sx, sy, Math.max(0f, sw), Math.max(0f, sh), stl, str, sbr, sbl);
            append("f\n");
        } else {
            // Pure-vector Gaussian approximation using concentric translucent rounded rects.
            float totalWeight = 0f;
            float[] weights = new float[SHADOW_SIGMA_STEPS.length];
            for (int i = 0; i < SHADOW_SIGMA_STEPS.length; i++) {
                float s = SHADOW_SIGMA_STEPS[i];
                weights[i] = (float) Math.exp(-s * s * 1.4);
                totalWeight += weights[i];
            }
            for (int i = SHADOW_SIGMA_STEPS.length - 1; i >= 0; i--) {
                float expand = SHADOW_SIGMA_STEPS[i] * blurRadius * 0.75f;
                float layerAlpha = color.alpha() * (weights[i] / totalWeight) * 0.9f;
                if (layerAlpha <= 0.002f) continue;
                emitSolidFillState(Color.of(color.space(), color.c0(), color.c1(), color.c2(), layerAlpha), 1f);
                emitRoundedRectPath(sx - expand, sy - expand,
                        Math.max(0f, sw + expand * 2f), Math.max(0f, sh + expand * 2f),
                        stl + expand, str + expand, sbr + expand, sbl + expand);
                append("f\n");
            }
        }
        restore();
    }

    /// Fills the even-odd region between the outer clip box and the unshadowed inner hole.
    private void emitInsetRing(float ox, float oy, float ow, float oh,
                               float otl, float otr, float obr, float obl,
                               float ix, float iy, float iw, float ih,
                               float itl, float itr, float ibr, float ibl) {
        emitRoundedRectPath(ox, oy, ow, oh, otl, otr, obr, obl);
        if (iw > 0f && ih > 0f) {
            emitRoundedRectPath(ix, iy, iw, ih, itl, itr, ibr, ibl);
            append("f*\n");
        } else {
            append("f\n");
        }
    }

    @Override
    public void fillPath(Path path, FillRule fillRule, Brush brush) {
        if (path.isEmpty()) return;
        fillWithBrush(brush, () -> emitPath(path), fillRule);
    }

    @Override
    public void strokePath(Path path, Stroke stroke, Brush brush) {
        if (path.isEmpty()) return;
        Color color = brush instanceof SolidBrush solid ? solid.color() : averageGradientColor(brush);
        if (color.alpha() <= 0f) return;
        save();
        emitSolidStrokeState(color, stroke.width());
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
        append(cap).append(" J ").append(join).append(" j ")
                .append(PDFObjectWriter.num(stroke.miterLimit())).append(" M\n");
        if (stroke.isDashed()) {
            double period = 0.0;
            append('[');
            for (int i = 0; i < stroke.dashCount(); i++) {
                if (i > 0) append(' ');
                float length = stroke.dashLength(i);
                period += length;
                append(PDFObjectWriter.num(length));
            }
            if ((stroke.dashCount() & 1) != 0) period *= 2.0;
            double offset = stroke.dashOffset();
            if (period > 0.0 && offset < 0.0) {
                offset = ((offset % period) + period) % period;
            }
            append("] ").append(PDFObjectWriter.num(offset)).append(" d\n");
        }
        emitPath(path);
        append("S\n");
        restore();
    }

    @Override
    public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                          boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                          ImageSampling sampling, float opacity) {
        if (dstW <= 0f || dstH <= 0f || opacity <= 0f) return;
        try {
            @Nullable var img = shared.images.embedImage(shared.writer, imageId, hasSourceRect, srcX, srcY, srcW, srcH);
            if (img != null) emitImageDraw(img, dstX, dstY, dstW, dstH, opacity);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Override
    public void drawExternalSurface(ExternalSurfaceId id, long revision, Rect destination,
                                    ImageSampling sampling, float opacity) {
        if (destination.width() <= 0f || destination.height() <= 0f || opacity <= 0f) return;
        try {
            @Nullable var img = shared.images.embedExternal(shared.writer, id, revision);
            if (img != null) {
                emitImageDraw(img, destination.x(), destination.y(), destination.width(), destination.height(), opacity);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Override
    public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
        if (run.isEmpty()) return;
        @Nullable var embedded = shared.fonts.find(run.fontId());
        @Nullable var face = shared.fonts.resolveFace(run.fontId());
        boolean canEmbedRun = embedded != null && brush instanceof SolidBrush && face != null
                && shared.fonts.isRunEligible(run, face);
        if (canEmbedRun && ((SolidBrush) brush).color().alpha() <= 0f) return;

        if (canEmbedRun) {
            var solid = (SolidBrush) brush;
            save();
            emitSolidFillState(solid.color(), 1f);
            pageFonts.put(embedded.resourceName, embedded.objectId);
            boolean inText = false;
            for (int i = 0; i < run.glyphCount(); i++) {
                int gid = run.glyphId(i);
                float gx = x + run.xOffset(i);
                float gy = y + run.yOffset(i);
                if (shared.fonts.isColorGlyph(face, gid, run.fontSize())) {
                    if (inText) {
                        append("ET\n");
                        inText = false;
                    }
                    emitColorOrOutlineGlyph(face, gid, run, gx, gy, brush);
                    continue;
                }
                @Nullable Integer newGid = embedded.oldToNew.get(gid);
                if (newGid == null) {
                    if (inText) {
                        append("ET\n");
                        inText = false;
                    }
                    emitOutlineGlyph(face, gid, run, gx, gy, brush);
                    continue;
                }
                if (!inText) {
                    append("BT\n/").append(embedded.resourceName).append(' ')
                            .append(PDFObjectWriter.num(run.fontSize())).append(" Tf\n");
                    inText = true;
                }
                float skew = run.syntheticObliqueSkew();
                if (run.orientation() == GlyphOrientation.ROTATED_90_CW) {
                    append("0 1 1 ").append(PDFObjectWriter.num(skew)).append(' ')
                            .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" Tm\n");
                } else {
                    append("1 0 ").append(PDFObjectWriter.num(skew)).append(" -1 ")
                            .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" Tm\n");
                }
                append(String.format(Locale.ROOT, "<%04X> Tj\n", newGid & 0xffff));
            }
            if (inText) append("ET\n");
            restore();
            return;
        }

        // Fallback path: variable axes, synthetic bold, CFF/CFF2, restricted fonts, gradient text, or color emoji.
        if (face == null) return;
        for (int i = 0; i < run.glyphCount(); i++) {
            float gx = x + run.xOffset(i);
            float gy = y + run.yOffset(i);
            emitColorOrOutlineGlyph(face, run.glyphId(i), run, gx, gy, brush);
        }
    }

    @Override
    public void drawDisplayList(DisplayList child) {
        child.replayFlattened(this);
    }

    /// Emits a placed image XObject upright under the active Y-down CTM.
    private void emitImageDraw(PDFImageEncoder.EmbeddedImage img, float x, float y, float w, float h, float opacity) {
        pageImages.put(img.resourceName, img.objectId);
        save();
        float effective = currentAlpha * opacity;
        if (effective < 1f) {
            String gs = shared.extGState(effective, effective, currentBlendMode, pageExtGStates);
            append('/').append(gs).append(" gs\n");
        }
        // Row 0 of PDF image data sits at y=1 of the unit square, so flip Y by -h and shift to y+h.
        append(PDFObjectWriter.num(w)).append(" 0 0 ").append(PDFObjectWriter.num(-h)).append(' ')
                .append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y + h))
                .append(" cm /").append(img.resourceName).append(" Do\n");
        restore();
    }

    /// Emits either color layers (COLR / raw BGRA bitmap) or vector outline paths for one glyph.
    private void emitColorOrOutlineGlyph(FontFace face, int gid, GlyphRun run, float gx, float gy, Brush brush) {
        if (gid < 0 || gid >= face.glyphCount()) return;
        if (face.hasColorGlyph(gid)) {
            Color fg = brush instanceof SolidBrush solid ? solid.color() : Color.BLACK;
            int palette = face.selectColorPalette(false);
            save();
            float scale = run.fontSize() / face.unitsPerEm();
            if (run.orientation() == GlyphOrientation.ROTATED_90_CW) {
                append("0 ").append(PDFObjectWriter.num(scale)).append(' ')
                        .append(PDFObjectWriter.num(scale)).append(" 0 ")
                        .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" cm\n");
            } else {
                append(PDFObjectWriter.num(scale)).append(" 0 0 ").append(PDFObjectWriter.num(-scale)).append(' ')
                        .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" cm\n");
            }
            var painter = new ColorGlyphPainter(face);
            boolean painted = face.paintColorGlyph(gid, palette, fg, painter);
            restore();
            if (painted) return;
        }
        if (face.hasSVGGlyph(gid)) {
            Color fg = brush instanceof SolidBrush solid ? solid.color() : Color.BLACK;
            @Nullable var artwork = shared.fonts.glyphs.resolve(run.fontId(), gid, run.fontSize(), fg, run.variations());
            if (artwork != null) {
                if (run.orientation() == GlyphOrientation.ROTATED_90_CW) pushTransform(0, -1, gx, 1, 0, gy);
                else pushTransform(1, 0, gx, 0, 1, gy);
                artwork.replayFlattened(this);
                popTransform();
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
                    emitImageDraw(embedded, bx, by, w, h, 1f);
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
    private void emitOutlineGlyph(FontFace face, int gid, GlyphRun run, float gx, float gy, Brush brush) {
        if (gid < 0 || gid >= face.glyphCount()) return;
        FontFace active = run.variations().isDefault() ? face : face.withVariations(run.variations());
        save();
        float skew = run.syntheticObliqueSkew();
        if (run.orientation() == GlyphOrientation.ROTATED_90_CW) {
            append("0 1 ").append(PDFObjectWriter.num(-1)).append(' ').append(PDFObjectWriter.num(-skew)).append(' ')
                    .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" cm\n");
        } else {
            append("1 0 ").append(PDFObjectWriter.num(-skew)).append(" 1 ")
                    .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" cm\n");
        }
        var sink = new PDFPathSink(out);
        boolean emitted = active.emitOutline(gid, run.fontSize(), true, sink, outlineScratch);
        if (emitted) {
            if (brush instanceof SolidBrush solid) {
                if (solid.color().alpha() > 0f) {
                    emitSolidFillState(solid.color(), 1f);
                    if (run.syntheticBold()) {
                        emitSolidStrokeState(solid.color(), Math.max(0.25f, run.fontSize() * 0.04f));
                        append("B\n");
                    } else {
                        append("f\n");
                    }
                }
            } else {
                append("W n\n");
                emitGradientShading(brush);
            }
        }
        restore();
    }

    /// Paints an arbitrary closed path using either a solid color or a native PDF shading gradient.
    private void fillWithBrush(Brush brush, Runnable emitContour, FillRule rule) {
        switch (brush) {
            case SolidBrush solid -> {
                if (solid.color().alpha() <= 0f) return;
                save();
                emitSolidFillState(solid.color(), 1f);
                emitContour.run();
                append(rule == FillRule.EVEN_ODD ? "f*\n" : "f\n");
                restore();
            }
            case LinearGradient _, RadialGradient _ -> {
                save();
                emitContour.run();
                append(rule == FillRule.EVEN_ODD ? "W* n\n" : "W n\n");
                emitGradientShading(brush);
                restore();
            }
        }
    }

    /// Emits a native PDF axial (/ShadingType 2) or radial (/ShadingType 3) gradient inside the active clip.
    private void emitGradientShading(Brush brush) {
        List<ColorStop> stops = brush instanceof LinearGradient lg ? lg.stops() : ((RadialGradient) brush).stops();
        GradientInterpolation interp = brush instanceof LinearGradient lg
                ? lg.interpolation() : ((RadialGradient) brush).interpolation();
        GradientSpread spread = brush instanceof LinearGradient lg
                ? lg.spread() : ((RadialGradient) brush).spread();

        List<ColorStop> expanded = expandStops(stops, interp);
        float minAlpha = 1f, maxAlpha = 0f;
        for (var s : expanded) {
            minAlpha = Math.min(minAlpha, s.color().alpha());
            maxAlpha = Math.max(maxAlpha, s.color().alpha());
        }
        if (maxAlpha <= 0f) return;
        float uniformAlpha = (maxAlpha - minAlpha < 0.005f) ? maxAlpha : 1f;
        float effectiveAlpha = currentAlpha * uniformAlpha;
        if (effectiveAlpha < 1f) {
            String gs = shared.extGState(effectiveAlpha, effectiveAlpha, currentBlendMode, pageExtGStates);
            append('/').append(gs).append(" gs\n");
        }
        try {
            boolean useDisplayP3 = false;
            for (var s : expanded) {
                if (s.color().space() == ColorSpace.DISPLAY_P3) {
                    useDisplayP3 = true;
                    break;
                }
            }
            int funcId = writeColorFunction(expanded, useDisplayP3);
            String colorSpaceToken = useDisplayP3
                    ? PDFObjectWriter.ref(shared.images.displayP3ColorSpace(shared.writer))
                    : "/DeviceRGB";
            boolean extend = spread == GradientSpread.CLAMP;
            String dict;
            if (brush instanceof LinearGradient lg) {
                dict = "<< /ShadingType 2 /ColorSpace " + colorSpaceToken + " /Coords ["
                        + PDFObjectWriter.num(lg.start().x()) + " " + PDFObjectWriter.num(lg.start().y()) + " "
                        + PDFObjectWriter.num(lg.end().x()) + " " + PDFObjectWriter.num(lg.end().y()) + "]"
                        + " /Function " + PDFObjectWriter.ref(funcId)
                        + " /Extend [" + extend + " " + extend + "] >>";
            } else {
                var rg = (RadialGradient) brush;
                dict = "<< /ShadingType 3 /ColorSpace " + colorSpaceToken + " /Coords ["
                        + PDFObjectWriter.num(rg.center().x()) + " " + PDFObjectWriter.num(rg.center().y()) + " 0 "
                        + PDFObjectWriter.num(rg.center().x()) + " " + PDFObjectWriter.num(rg.center().y()) + " "
                        + PDFObjectWriter.num(rg.radius()) + "]"
                        + " /Function " + PDFObjectWriter.ref(funcId)
                        + " /Extend [" + extend + " " + extend + "] >>";
            }
            int shId = shared.writer.addObject(dict);
            String name = "Sh" + (++shared.nextShading);
            pageShadings.put(name, shId);
            append('/').append(name).append(" sh\n");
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
                    var c = toPDFColor(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB,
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
    private int writeColorFunction(List<ColorStop> rawStops, boolean useDisplayP3) throws IOException {
        var stops = new ArrayList<ColorStop>(rawStops.size() + 2);
        for (var stop : rawStops) {
            stops.add(new ColorStop(Math.clamp(stop.offset(), 0f, 1f), stop.color()));
        }
        stops.sort(Comparator.comparingDouble(ColorStop::offset));
        if (stops.getFirst().offset() > 1e-5f) {
            stops.addFirst(new ColorStop(0f, stops.getFirst().color()));
        }
        if (stops.getLast().offset() < 1f - 1e-5f) {
            stops.add(new ColorStop(1f, stops.getLast().color()));
        }
        var intervals = new ArrayList<int[]>();
        for (int i = 0; i < stops.size() - 1; i++) {
            if (stops.get(i + 1).offset() - stops.get(i).offset() > 1e-5f) {
                intervals.add(new int[]{i, i + 1});
            }
        }
        if (intervals.isEmpty()) {
            Color c = toPDFColor(stops.getLast().color(), useDisplayP3);
            String rgb = rgbTriplet(c);
            return shared.writer.addObject(
                    "<< /FunctionType 2 /Domain [0 1] /C0 [" + rgb + "] /C1 [" + rgb + "] /N 1 >>");
        }
        if (intervals.size() == 1) {
            int[] pair = intervals.getFirst();
            return shared.writer.addObject(expFunction(stops.get(pair[0]).color(), stops.get(pair[1]).color(), useDisplayP3));
        }
        var funcRefs = new StringBuilder();
        var bounds = new StringBuilder();
        var encode = new StringBuilder();
        for (int i = 0; i < intervals.size(); i++) {
            int[] pair = intervals.get(i);
            int subId = shared.writer.addObject(expFunction(stops.get(pair[0]).color(), stops.get(pair[1]).color(), useDisplayP3));
            if (i > 0) {
                funcRefs.append(' ');
                bounds.append(' ').append(PDFObjectWriter.num(stops.get(pair[0]).offset()));
                encode.append(' ');
            }
            funcRefs.append(PDFObjectWriter.ref(subId));
            encode.append("0 1");
        }
        return shared.writer.addObject("<< /FunctionType 3 /Domain [0 1] /Functions [" + funcRefs
                + "] /Bounds [" + bounds.toString().trim() + "] /Encode [" + encode + "] >>");
    }

    /// Builds a linear Type 2 exponential interpolation dictionary in sRGB or Display P3.
    private static String expFunction(Color c0, Color c1, boolean useDisplayP3) {
        return "<< /FunctionType 2 /Domain [0 1] /C0 [" + rgbTriplet(toPDFColor(c0, useDisplayP3))
                + "] /C1 [" + rgbTriplet(toPDFColor(c1, useDisplayP3)) + "] /N 1 >>";
    }

    /// Converts a color to PDF sRGB or Display P3, tone-mapping HDR encodings safely instead of throwing.
    private static Color toPDFColor(Color color, boolean displayP3) {
        if (displayP3) {
            if (color.space() == ColorSpace.DISPLAY_P3) return color;
            return color.toDisplayP3();
        }
        if (color.space().isHDR()) {
            Color lin = color.toExtendedLinearSRGB();
            float[] mapped = new float[3];
            ColorMapping.encodeExtendedLinearToTarget(lin.c0(), lin.c1(), lin.c2(), ColorSpace.SRGB,
                    1.0f, ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED, mapped, 0);
            return Color.srgb(mapped[0], mapped[1], mapped[2], color.alpha());
        }
        return color.toSRGB();
    }

    /// Formats clamped RGB triplet for PDF operators.
    private static String rgbTriplet(Color rgb) {
        return PDFObjectWriter.num(Math.clamp(rgb.c0(), 0f, 1f)) + " "
                + PDFObjectWriter.num(Math.clamp(rgb.c1(), 0f, 1f)) + " "
                + PDFObjectWriter.num(Math.clamp(rgb.c2(), 0f, 1f));
    }

    /// Sets fill color (preserving Display P3 via `/CalRGB`) and optional per-brush alpha ExtGState.
    private void emitSolidFillState(Color color, float extraAlpha) {
        if (color.space() == ColorSpace.DISPLAY_P3) {
            String cs = shared.displayP3ColorSpace(pageColorSpaces);
            append('/').append(cs).append(" cs ").append(rgbTriplet(color)).append(" scn\n");
        } else {
            var srgb = toPDFColor(color, false);
            append(rgbTriplet(srgb)).append(" rg\n");
        }
        float a = Math.clamp(color.alpha() * extraAlpha, 0f, 1f);
        if (a < 1f) {
            String gs = shared.extGState(currentAlpha * a, currentAlpha, currentBlendMode, pageExtGStates);
            append('/').append(gs).append(" gs\n");
        }
    }

    /// Sets stroke color (preserving Display P3 via `/CalRGB`), line width, and optional per-brush alpha ExtGState.
    private void emitSolidStrokeState(Color color, float strokeWidth) {
        append(PDFObjectWriter.num(strokeWidth)).append(" w ");
        if (color.space() == ColorSpace.DISPLAY_P3) {
            String cs = shared.displayP3ColorSpace(pageColorSpaces);
            append('/').append(cs).append(" CS ").append(rgbTriplet(color)).append(" SCN\n");
        } else {
            var srgb = toPDFColor(color, false);
            append(rgbTriplet(srgb)).append(" RG\n");
        }
        float a = Math.clamp(color.alpha(), 0f, 1f);
        if (a < 1f) {
            String gs = shared.extGState(currentAlpha, currentAlpha * a, currentBlendMode, pageExtGStates);
            append('/').append(gs).append(" gs\n");
        }
    }

    /// Emits a closed rounded-rectangle path using exact cubic quarter-circle corner arcs.
    private void emitRoundedRectPath(float x, float y, float w, float h, float tl, float tr, float br, float bl) {
        float maxHalf = Math.min(w, h) * 0.5f;
        if (tl <= 0f && tr <= 0f && br <= 0f && bl <= 0f) {
            append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(' ')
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
        append(PDFObjectWriter.num(x + ctl)).append(' ').append(PDFObjectWriter.num(y)).append(" m ");
        append(PDFObjectWriter.num(r - ctr)).append(' ').append(PDFObjectWriter.num(y)).append(" l ");
        if (ctr > 0f) {
            cubic(r - ctr + KAPPA * ctr, y, r, y + ctr - KAPPA * ctr, r, y + ctr);
        }
        append(PDFObjectWriter.num(r)).append(' ').append(PDFObjectWriter.num(b - cbr)).append(" l ");
        if (cbr > 0f) {
            cubic(r, b - cbr + KAPPA * cbr, r - cbr + KAPPA * cbr, b, r - cbr, b);
        }
        append(PDFObjectWriter.num(x + cbl)).append(' ').append(PDFObjectWriter.num(b)).append(" l ");
        if (cbl > 0f) {
            cubic(x + cbl - KAPPA * cbl, b, x, b - cbl + KAPPA * cbl, x, b - cbl);
        }
        append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y + ctl)).append(" l ");
        if (ctl > 0f) {
            cubic(x, y + ctl - KAPPA * ctl, x + ctl - KAPPA * ctl, y, x + ctl, y);
        }
        append("h\n");
    }

    /// Emits a cubic Bezier operator.
    private void cubic(float c1x, float c1y, float c2x, float c2y, float x, float y) {
        append(PDFObjectWriter.num(c1x)).append(' ').append(PDFObjectWriter.num(c1y)).append(' ')
                .append(PDFObjectWriter.num(c2x)).append(' ').append(PDFObjectWriter.num(c2y)).append(' ')
                .append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(" c ");
    }

    /// Streams an arbitrary {@link Path} into PDF path operators.
    private void emitPath(Path path) {
        path.forEach(new PDFPathSink(out));
    }

    /// Maps Oruto blend modes onto PDF 1.7 standard blend mode names.
    private static String mapBlendMode(BlendMode mode) {
        return switch (mode) {
            case MULTIPLY -> "Multiply";
            case SCREEN -> "Screen";
            case OVERLAY -> "Overlay";
            case DARKEN -> "Darken";
            case LIGHTEN -> "Lighten";
            default -> "Normal";
        };
    }

    /// Computes a representative solid color from a gradient brush when stroking.
    private static Color averageGradientColor(Brush brush) {
        List<ColorStop> stops = brush instanceof LinearGradient lg ? lg.stops()
                : brush instanceof RadialGradient rg ? rg.stops() : List.of();
        if (stops.isEmpty()) return Color.BLACK;
        float r = 0f, g = 0f, b = 0f, a = 0f;
        for (var stop : stops) {
            var s = toPDFColor(stop.color(), false);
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

    /// Convenience delegate for appending to the content stream buffer.
    private StringBuilder append(String s) {
        return out.append(s);
    }

    /// Convenience delegate for appending a single character.
    private StringBuilder append(char c) {
        return out.append(c);
    }

    /// Convenience delegate for appending an integer.
    private StringBuilder append(int v) {
        return out.append(v);
    }

    /// Translates {@link PathSink} and {@link GlyphOutlineSink} segments with exact quadratic-to-cubic elevation.
    @NotNullByDefault
    private static final class PDFPathSink implements PathSink, GlyphOutlineSink {
        private final StringBuilder out;
        private float curX, curY;

        PDFPathSink(StringBuilder out) {
            this.out = out;
        }

        @Override public void moveTo(float x, float y) {
            out.append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(" m ");
            curX = x;
            curY = y;
        }

        @Override public void lineTo(float x, float y) {
            out.append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(" l ");
            curX = x;
            curY = y;
        }

        @Override public void quadTo(float cx, float cy, float x, float y) {
            // Exact degree elevation from quadratic to cubic Bezier.
            float c1x = curX + (2f / 3f) * (cx - curX);
            float c1y = curY + (2f / 3f) * (cy - curY);
            float c2x = x + (2f / 3f) * (cx - x);
            float c2y = y + (2f / 3f) * (cy - y);
            cubicTo(c1x, c1y, c2x, c2y, x, y);
        }

        @Override public void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y) {
            out.append(PDFObjectWriter.num(c1x)).append(' ').append(PDFObjectWriter.num(c1y)).append(' ')
                    .append(PDFObjectWriter.num(c2x)).append(' ').append(PDFObjectWriter.num(c2y)).append(' ')
                    .append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(" c ");
            curX = x;
            curY = y;
        }

        @Override public void closePath() {
            out.append("h\n");
        }
    }

    /// Minimal COLRv0/COLRv1 painter translating design-space vector color glyph layers directly into PDF commands.
    @NotNullByDefault
    private final class ColorGlyphPainter implements COLRPainter {
        private final FontFace face;
        private final Deque<Rect> clipBounds = new ArrayDeque<>();

        ColorGlyphPainter(FontFace face) {
            this.face = face;
            clipBounds.push(face.metrics().boundingBox());
        }

        @Override public void pushTransform(Affine t) {
            PDFPageEmitter.this.pushTransform(t.m00(), t.m01(), t.m02(), t.m10(), t.m11(), t.m12());
        }

        @Override public void popTransform() {
            PDFPageEmitter.this.popTransform();
        }

        @Override public void pushClipGlyph(int glyphId) {
            save();
            var sink = new PDFPathSink(out);
            boolean has = face.emitOutline(glyphId, face.unitsPerEm(), false, sink, outlineScratch);
            if (has) append("W n\n");
            else append("0 0 0 0 re W n\n");
            clipBounds.push(face.metrics().boundingBox());
        }

        @Override public void pushClipRect(Rect bounds) {
            pushRectClip(bounds.x(), bounds.y(), bounds.width(), bounds.height());
            clipBounds.push(bounds);
        }

        @Override public void popClip() {
            restore();
            if (clipBounds.size() > 1) clipBounds.pop();
        }

        @Override public void pushLayer(COLRCompositeMode mode) {
            save();
        }

        @Override public void popLayer() {
            restore();
        }

        @Override public void fillSolid(Color color) {
            var b = clipBounds.peek();
            if (b == null || color.alpha() <= 0f) return;
            fillRect(b.x(), b.y(), b.width(), b.height(), Brush.solid(color));
        }

        @Override public void fillLinearGradient(Point p0, Point p1, Point p2, COLRExtend extend, COLRColorLine line) {
            if (line.stopCount() == 0) return;
            var stops = toStops(line);
            var b = clipBounds.peek();
            if (b == null) return;
            fillRect(b.x(), b.y(), b.width(), b.height(), new LinearGradient(p0, p1, stops,
                    mapExtend(extend), GradientInterpolation.SRGB));
        }

        @Override public void fillRadialGradient(Point c0, float r0, Point c1, float r1,
                                                 COLRExtend extend, COLRColorLine line) {
            if (line.stopCount() == 0) return;
            var stops = toStops(line);
            var b = clipBounds.peek();
            if (b == null) return;
            fillRect(b.x(), b.y(), b.width(), b.height(), new RadialGradient(c1, Math.max(0f, r1), stops,
                    mapExtend(extend), GradientInterpolation.SRGB));
        }

        @Override public void fillSweepGradient(Point center, float startAngleDegrees, float endAngleDegrees,
                                                COLRExtend extend, COLRColorLine line) {
            if (line.stopCount() == 0) return;
            fillSolid(line.stopColor(0));
        }

        private List<ColorStop> toStops(COLRColorLine line) {
            var list = new ArrayList<ColorStop>(Math.max(2, line.stopCount()));
            for (int i = 0; i < line.stopCount(); i++) {
                list.add(new ColorStop(Math.clamp(line.stopOffset(i), 0f, 1f), line.stopColor(i)));
            }
            list.sort(Comparator.comparingDouble(ColorStop::offset));
            if (list.size() == 1) list.add(new ColorStop(1f, list.getFirst().color()));
            return list;
        }

        private GradientSpread mapExtend(COLRExtend extend) {
            return switch (extend) {
                case REPEAT -> GradientSpread.REPEAT;
                case REFLECT -> GradientSpread.REFLECT;
                case PAD -> GradientSpread.CLAMP;
            };
        }
    }
}
