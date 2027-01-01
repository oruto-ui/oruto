package org.glavo.oruto.print;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.PathClip;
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
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Translates an immutable {@link SceneNode} tree and {@link DisplayList} commands into a PDF content stream.
@NotNullByDefault
final class PDFPageEmitter implements DisplayListSink {
    /// Shared resource registry scoped to the whole PDF document.
    @NotNullByDefault
    static final class SharedState {
        /// PDF indirect object writer shared across pages.
        final PDFObjectWriter writer;
        /// Font subsetter and embedder shared across pages.
        final PDFFontEmbedder fonts;
        /// Image encoder shared across pages.
        final PDFImageEncoder images;
        /// ExtGState and color space deduplication registry.
        final PDFGraphicsStateRegistry graphicsState;
        /// Monotonic shading resource counter.
        int nextShading;

        /// Creates document-wide shared state.
        SharedState(PDFObjectWriter writer, PDFFontEmbedder fonts, PDFImageEncoder images) {
            this.writer = writer;
            this.fonts = fonts;
            this.images = images;
            this.graphicsState = new PDFGraphicsStateRegistry(writer, images);
        }

        /// Returns a cached ExtGState resource name and registers its indirect object ID on the active page.
        String extGState(float fillAlpha, float strokeAlpha, String blendMode, Map<String, Integer> pageGs) {
            return graphicsState.extGState(fillAlpha, strokeAlpha, blendMode, pageGs);
        }

        /// Returns a cached Display P3 `/CalRGB` color space resource name and registers it on the active page.
        String displayP3ColorSpace(Map<String, Integer> pageColorSpaces) {
            return graphicsState.displayP3ColorSpace(pageColorSpaces);
        }
    }

    /// Document-shared resource manager.
    private final SharedState shared;
    /// Emitted content stream operators for the current page.
    private final StringBuilder out = new StringBuilder(4096);
    /// Vector, shadow, glass, mesh, and image writer.
    private final PDFVectorWriter vectors;
    /// Color glyph, outline, and shading emitter.
    private final PDFColorGlyphEmitter colorGlyphs;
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
    /// Current inherited opacity in {@code [0, 1]}.
    private float currentAlpha = 1f;
    /// Current inherited PDF blend mode name.
    private String currentBlendMode = "Normal";

    /// Creates an emitter for one page.
    PDFPageEmitter(SharedState shared) {
        this.shared = shared;
        this.vectors = new PDFVectorWriter(this);
        this.colorGlyphs = new PDFColorGlyphEmitter(this);
    }

    /// Returns the document-shared resource state.
    SharedState shared() {
        return shared;
    }

    /// Returns the page content stream buffer.
    StringBuilder content() {
        return out;
    }

    /// Returns the vector and image writer collaborator.
    PDFVectorWriter vectors() {
        return vectors;
    }

    /// Returns the color glyph and shading emitter collaborator.
    PDFColorGlyphEmitter colorGlyphs() {
        return colorGlyphs;
    }

    /// Returns the current inherited opacity.
    float currentAlpha() {
        return currentAlpha;
    }

    /// Returns the current inherited PDF blend mode name.
    String currentBlendMode() {
        return currentBlendMode;
    }

    /// Emits fill color state through the shared graphics state registry.
    void emitSolidFillState(Color color, float extraAlpha) {
        shared.graphicsState.emitSolidFillState(out, color, extraAlpha,
                currentAlpha, currentBlendMode, pageColorSpaces, pageExtGStates);
    }

    /// Emits stroke color state through the shared graphics state registry.
    void emitSolidStrokeState(Color color, float strokeWidth) {
        shared.graphicsState.emitSolidStrokeState(out, color, strokeWidth,
                currentAlpha, currentBlendMode, pageColorSpaces, pageExtGStates);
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
            out.append(PDFObjectWriter.num(0)).append(' ').append(PDFObjectWriter.num(0)).append(' ')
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
        save();
        float clipBottom = pageH - margins.topPt() - printableH;
        out.append(PDFObjectWriter.num(margins.leftPt())).append(' ')
                .append(PDFObjectWriter.num(clipBottom)).append(' ')
                .append(PDFObjectWriter.num(printableW)).append(' ')
                .append(PDFObjectWriter.num(printableH)).append(" re W n\n");

        // Map Oruto logical Y-down space into PDF Y-up page coordinates.
        out.append(PDFObjectWriter.num(scale)).append(" 0 0 ").append(PDFObjectWriter.num(-scale)).append(' ')
                .append(PDFObjectWriter.num(originX)).append(' ')
                .append(PDFObjectWriter.num(pageH - originY)).append(" cm\n");

        visitNode(scene.root());
        restore();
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
    void save() {
        out.append("q\n");
        alphaStack.push(currentAlpha);
        blendStack.push(currentBlendMode);
    }

    /// Restores graphics state and inherited alpha and blend mode.
    void restore() {
        out.append("Q\n");
        if (!alphaStack.isEmpty()) currentAlpha = alphaStack.pop();
        if (!blendStack.isEmpty()) currentBlendMode = blendStack.pop();
    }

    @Override
    public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
        save();
        // Convert row-major affine matrix to PDF column-vector [a b c d e f].
        out.append(PDFObjectWriter.num(m00)).append(' ').append(PDFObjectWriter.num(m10)).append(' ')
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
        out.append(PDFObjectWriter.num(x)).append(' ').append(PDFObjectWriter.num(y)).append(' ')
                .append(PDFObjectWriter.num(width)).append(' ').append(PDFObjectWriter.num(height))
                .append(" re W n\n");
    }

    @Override
    public void pushRoundedRectClip(float x, float y, float width, float height,
                                    float tl, float tr, float br, float bl) {
        save();
        vectors.emitRoundedRectPath(x, y, width, height, tl, tr, br, bl);
        out.append("W n\n");
    }

    @Override
    public void pushPathClip(Path path, FillRule fillRule) {
        save();
        if (!path.isEmpty()) {
            vectors.emitPath(path);
            out.append(fillRule == FillRule.EVEN_ODD ? "W* n\n" : "W n\n");
        } else {
            out.append("0 0 0 0 re W n\n");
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
            out.append(PDFObjectWriter.num(bx)).append(' ').append(PDFObjectWriter.num(by)).append(' ')
                    .append(PDFObjectWriter.num(bw)).append(' ').append(PDFObjectWriter.num(bh))
                    .append(" re W n\n");
        }
        String pdfBlend = PDFGraphicsStateRegistry.mapBlendMode(blendMode);
        float nextAlpha = currentAlpha * opacity;
        if (opacity < 1f || !pdfBlend.equals(currentBlendMode)) {
            String gs = shared.extGState(nextAlpha, nextAlpha, pdfBlend, pageExtGStates);
            out.append('/').append(gs).append(" gs\n");
        }
        currentAlpha = nextAlpha;
        currentBlendMode = pdfBlend;
    }

    /// Saves state and activates a PDF 1.7 blend mode name directly (used by COLRv1 layers).
    void pushBlendLayer(String pdfBlend) {
        save();
        if (!pdfBlend.equals(currentBlendMode)) {
            String gs = shared.extGState(currentAlpha, currentAlpha, pdfBlend, pageExtGStates);
            out.append('/').append(gs).append(" gs\n");
        }
        currentBlendMode = pdfBlend;
    }

    @Override
    public void popLayer() {
        restore();
    }

    @Override
    public void fillRect(float x, float y, float width, float height, Brush brush) {
        vectors.fillRect(x, y, width, height, brush);
    }

    @Override
    public void fillRoundedRect(float x, float y, float width, float height,
                                float tl, float tr, float br, float bl, Brush brush) {
        vectors.fillRoundedRect(x, y, width, height, tl, tr, br, bl, brush);
    }

    @Override
    public void strokeRoundedRect(float x, float y, float width, float height,
                                  float tl, float tr, float br, float bl, float strokeWidth, Brush brush) {
        vectors.strokeRoundedRect(x, y, width, height, tl, tr, br, bl, strokeWidth, brush);
    }

    @Override
    public void drawTriangleMesh(TriangleMesh mesh) {
        vectors.drawTriangleMesh(mesh);
    }

    @Override
    public void drawOpticalGlass(RoundedRect bounds, OpticalGlassSpec spec) {
        vectors.drawOpticalGlass(bounds, spec);
    }

    @Override
    public void drawShadow(float x, float y, float width, float height,
                           float tl, float tr, float br, float bl,
                           float offsetX, float offsetY, float blurRadius, float spreadRadius,
                           Color color, boolean inset) {
        vectors.drawShadow(x, y, width, height, tl, tr, br, bl, offsetX, offsetY, blurRadius, spreadRadius, color, inset);
    }

    @Override
    public void fillPath(Path path, FillRule fillRule, Brush brush) {
        vectors.fillPath(path, fillRule, brush);
    }

    @Override
    public void strokePath(Path path, Stroke stroke, Brush brush) {
        vectors.strokePath(path, stroke, brush);
    }

    @Override
    public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                          boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                          ImageSampling sampling, float opacity) {
        vectors.drawImage(imageId, dstX, dstY, dstW, dstH, hasSourceRect, srcX, srcY, srcW, srcH, sampling, opacity);
    }

    @Override
    public void drawExternalSurface(ExternalSurfaceId id, long revision, Rect destination,
                                    ImageSampling sampling, float opacity) {
        vectors.drawExternalSurface(id, revision, destination, sampling, opacity);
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
                        out.append("ET\n");
                        inText = false;
                    }
                    colorGlyphs.emitColorOrOutlineGlyph(face, gid, run, gx, gy, brush);
                    continue;
                }
                @Nullable Integer newGid = embedded.oldToNew.get(gid);
                if (newGid == null) {
                    if (inText) {
                        out.append("ET\n");
                        inText = false;
                    }
                    colorGlyphs.emitOutlineGlyph(face, gid, run, gx, gy, brush);
                    continue;
                }
                if (!inText) {
                    out.append("BT\n/").append(embedded.resourceName).append(' ')
                            .append(PDFObjectWriter.num(run.fontSize())).append(" Tf\n");
                    inText = true;
                }
                float skew = run.syntheticObliqueSkew();
                if (run.orientation() == GlyphOrientation.ROTATED_90_CW) {
                    out.append("0 1 1 ").append(PDFObjectWriter.num(skew)).append(' ')
                            .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" Tm\n");
                } else {
                    out.append("1 0 ").append(PDFObjectWriter.num(skew)).append(" -1 ")
                            .append(PDFObjectWriter.num(gx)).append(' ').append(PDFObjectWriter.num(gy)).append(" Tm\n");
                }
                out.append(String.format(Locale.ROOT, "<%04X> Tj\n", newGid & 0xffff));
            }
            if (inText) out.append("ET\n");
            restore();
            return;
        }

        // Fallback path: variable axes, synthetic bold, CFF/CFF2, restricted fonts, gradient text, or color emoji.
        if (face == null) return;
        for (int i = 0; i < run.glyphCount(); i++) {
            float gx = x + run.xOffset(i);
            float gy = y + run.yOffset(i);
            colorGlyphs.emitColorOrOutlineGlyph(face, run.glyphId(i), run, gx, gy, brush);
        }
    }

    @Override
    public void drawDisplayList(DisplayList child) {
        child.replayFlattened(this);
    }
}
