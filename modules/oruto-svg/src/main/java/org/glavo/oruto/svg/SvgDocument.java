package org.glavo.oruto.svg;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.LineCap;
import org.glavo.oruto.scene.LineJoin;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.svg.SvgColorParser.ColorValue;
import org.glavo.oruto.svg.SvgXmlParser.XmlElement;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable, thread-safe parsed SVG document ready to render into any Oruto {@link Canvas},
/// {@link DisplayList}, or {@link Scene}.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SvgDocument {
    /// Compiled draw tree node.
    private sealed interface SvgNode permits SvgGroup, SvgShape {}

    /// Group node with optional transform, clip, opacity, and blend mode.
    private record SvgGroup(
            Rect objectBounds,
            Affine transform,
            float opacity,
            BlendMode blendMode,
            @Nullable ClipDef clip,
            @Unmodifiable List<SvgNode> children) implements SvgNode {}

    /// Shape node carrying normalized vector geometry and resolved paints.
    private record SvgShape(
            Path path,
            Rect objectBounds,
            Affine transform,
            float opacity,
            BlendMode blendMode,
            @Nullable ClipDef clip,
            @Nullable PaintSpec fill,
            float fillOpacity,
            FillRule fillRule,
            @Nullable PaintSpec stroke,
            float strokeOpacity,
            @Nullable Stroke strokeStyle) implements SvgNode {}

    /// Resolved clip path geometry, pre-combined for static `userSpaceOnUse` clips.
    private record ClipDef(
            @Unmodifiable List<Path> paths,
            @Nullable Path staticPath,
            FillRule fillRule,
            boolean objectBoundingBox,
            Affine transform) {}

    /// Resolved paint source for fill or stroke.
    private sealed interface PaintSpec permits PaintSpec.Solid, PaintSpec.Current, PaintSpec.Grad {
        /// Concrete sRGB color.
        record Solid(Color color) implements PaintSpec {}
        /// Dynamic `currentColor` resolved at paint time.
        record Current() implements PaintSpec {}
        /// Linear or radial gradient reference.
        record Grad(GradientDef gradient) implements PaintSpec {}

        /// Shared dynamic `currentColor` marker.
        Current CURRENT = new Current();
    }

    /// Resolved gradient stop referencing either a concrete color or `currentColor`.
    private record StopDef(float offset, @Nullable Color color, boolean usesCurrentColor, float opacity) {}

    /// Normalized gradient definition supporting both `objectBoundingBox` and `userSpaceOnUse`.
    private record GradientDef(
            boolean radial,
            float x1, float y1, float x2, float y2,
            float cx, float cy, float r,
            boolean objectBoundingBox,
            GradientSpread spread,
            Affine transform,
            @Unmodifiable List<StopDef> stops) {}

    /// Horizontal/vertical alignment parsed from `preserveAspectRatio`.
    private enum AlignMode {
        /// No aspect preservation (`none`).
        NONE,
        /// `xMin/xMid/xMax` × `YMin/YMid/YMax` with `meet` or `slice`.
        PRESERVE
    }

    /// Parsed `preserveAspectRatio` specification.
    private record AspectRatio(AlignMode mode, float alignX, float alignY, boolean slice) {
        /// Default SVG value: `xMidYMid meet`.
        static final AspectRatio DEFAULT = new AspectRatio(AlignMode.PRESERVE, 0.5f, 0.5f, false);
    }

    /// Inherited presentation state carried during tree compilation.
    private record InheritedState(
            @Nullable PaintSpec fill,
            float fillOpacity,
            FillRule fillRule,
            @Nullable PaintSpec stroke,
            float strokeOpacity,
            float strokeWidth,
            LineCap lineCap,
            LineJoin lineJoin,
            float miterLimit,
            float @Unmodifiable [] dashArray,
            float dashOffset,
            @Nullable Color localColor,
            boolean localColorIsRoot,
            boolean visible) {
        /// SVG initial property values.
        static final InheritedState INITIAL = new InheritedState(
                new PaintSpec.Solid(Color.BLACK),
                1f,
                FillRule.NON_ZERO,
                null,
                1f,
                1f,
                LineCap.BUTT,
                LineJoin.MITER,
                4f,
                new float[0],
                0f,
                null,
                true,
                true);
    }

    /// Document intrinsic dimensions resolved from `width`/`height` or `viewBox`.
    private final Size intrinsicSize;
    /// Document coordinate space viewBox.
    private final Rect viewBox;
    /// Document `preserveAspectRatio` setting.
    private final AspectRatio aspectRatio;
    /// Compiled immutable vector tree.
    private final SvgGroup root;
    /// Whether any paint or stop references dynamic `currentColor`.
    private final boolean usesCurrentColor;
    /// Total compiled node count.
    private final int nodeCount;

    /// Constructs an immutable compiled document.
    private SvgDocument(Size intrinsicSize, Rect viewBox, AspectRatio aspectRatio,
                        SvgGroup root, boolean usesCurrentColor, int nodeCount) {
        this.intrinsicSize = intrinsicSize;
        this.viewBox = viewBox;
        this.aspectRatio = aspectRatio;
        this.root = root;
        this.usesCurrentColor = usesCurrentColor;
        this.nodeCount = nodeCount;
    }

    /// Parses an SVG XML string with {@link SvgParseOptions#DEFAULT}.
    public static SvgDocument parse(String svgXml) {
        return parse(svgXml, SvgParseOptions.DEFAULT);
    }

    /// Parses an SVG XML string with custom safety limits and DPI.
    public static SvgDocument parse(String svgXml, SvgParseOptions options) {
        Objects.requireNonNull(svgXml, "svgXml");
        Objects.requireNonNull(options, "options");
        XmlElement xmlRoot = SvgXmlParser.parse(svgXml, options);
        if (!xmlRoot.tag().equalsIgnoreCase("svg")) {
            throw new SvgException("Root element must be <svg>, found <" + xmlRoot.tag() + ">");
        }
        return new Compiler(xmlRoot, options).compile();
    }

    /// Parses raw SVG or GZIP-compressed `.svgz` bytes with {@link SvgParseOptions#DEFAULT}.
    public static SvgDocument parse(byte[] bytes) {
        return parse(bytes, SvgParseOptions.DEFAULT);
    }

    /// Parses raw SVG or GZIP-compressed `.svgz` bytes with custom options.
    public static SvgDocument parse(byte[] bytes, SvgParseOptions options) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(options, "options");
        if (bytes.length > options.maxDocumentBytes()) {
            throw new SvgException("SVG input exceeds maxDocumentBytes limit of " + options.maxDocumentBytes());
        }
        byte[] decoded = maybeGunzip(bytes, options.maxDocumentBytes());
        return parse(new String(decoded, StandardCharsets.UTF_8), options);
    }

    /// Reads and parses an SVG or `.svgz` stream with {@link SvgParseOptions#DEFAULT}.
    public static SvgDocument parse(InputStream in) {
        return parse(in, SvgParseOptions.DEFAULT);
    }

    /// Reads and parses an SVG or `.svgz` stream with custom options.
    public static SvgDocument parse(InputStream in, SvgParseOptions options) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(options, "options");
        try {
            byte[] raw = readBounded(in, options.maxDocumentBytes(),
                    "SVG stream exceeds maxDocumentBytes limit of " + options.maxDocumentBytes());
            return parse(raw, options);
        } catch (IOException ex) {
            throw new SvgException("Failed to read SVG stream", ex);
        }
    }

    /// Returns the resolved positive intrinsic size of the document.
    public Size intrinsicSize() {
        return intrinsicSize;
    }

    /// Returns the document's `viewBox` rectangle.
    public Rect viewBox() {
        return viewBox;
    }

    /// Returns whether any fill, stroke, or gradient stop dynamically references `currentColor`.
    public boolean usesCurrentColor() {
        return usesCurrentColor;
    }

    /// Returns the number of compiled vector nodes in the document.
    public int nodeCount() {
        return nodeCount;
    }

    /// Paints this document into `destination` on `canvas` using the supplied rendering options.
    public void paint(Canvas canvas, Rect destination, SvgRenderOptions options) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(options, "options");
        if (destination.isEmpty() || viewBox.isEmpty()) {
            return;
        }
        Affine transform = computeViewportTransform(viewBox, destination, aspectRatio, options.fit());
        canvas.withClip(destination, clipped ->
                clipped.withTransform(transform, inner ->
                        paintGroup(inner, root, options)));
    }

    /// Compiles this document into a reusable {@link DisplayList} at its {@link #intrinsicSize()}.
    public DisplayList toDisplayList(SvgRenderOptions options) {
        return toDisplayList(intrinsicSize, options);
    }

    /// Compiles this document into a reusable {@link DisplayList} fitted to `size`.
    public DisplayList toDisplayList(Size size, SvgRenderOptions options) {
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(options, "options");
        return DisplayList.record(canvas -> paint(canvas, new Rect(0, 0, size.width(), size.height()), options));
    }

    /// Wraps the rendered SVG in an immutable {@link Scene} ready for CPU/GPU rendering or PDF export.
    public Scene toScene(Size size, Color background, SvgRenderOptions options) {
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(background, "background");
        Objects.requireNonNull(options, "options");
        DisplayList list = toDisplayList(size, options);
        return Scene.of(0, size, 1f, background, new DisplayListNode(1, Point.ZERO, list));
    }

    /// Decompresses GZIP bytes when the `0x1F 0x8B` magic header is present, enforcing `maxBytes`.
    private static byte[] maybeGunzip(byte[] bytes, int maxBytes) {
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0x1F && (bytes[1] & 0xFF) == 0x8B) {
            try (var gz = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                return readBounded(gz, maxBytes,
                        "Decompressed SVG (.svgz) exceeds maxDocumentBytes limit of " + maxBytes);
            } catch (IOException ex) {
                throw new SvgException("Invalid GZIP-compressed SVG (.svgz)", ex);
            }
        }
        return bytes;
    }

    /// Reads a stream in chunks and rejects payloads larger than `maxBytes`.
    private static byte[] readBounded(InputStream in, int maxBytes, String message) throws IOException {
        var out = new ByteArrayOutputStream(Math.min(maxBytes, 8192));
        byte[] buf = new byte[8192];
        int total = 0;
        while (true) {
            int remaining = maxBytes - total;
            int toRead = Math.min(buf.length, remaining + 1);
            int read = in.read(buf, 0, toRead);
            if (read < 0) {
                return out.toByteArray();
            }
            total += read;
            if (total > maxBytes) {
                throw new SvgException(message);
            }
            out.write(buf, 0, read);
        }
    }

    /// Computes the viewport transform mapping `viewBox` into `destination`.
    private static Affine computeViewportTransform(
            Rect viewBox, Rect dest, AspectRatio docAspect, SvgAspectFit fit) {
        if (fit == SvgAspectFit.NONE) {
            return Affine.translate(dest.x() - viewBox.x(), dest.y() - viewBox.y());
        }
        float sx = dest.width() / viewBox.width();
        float sy = dest.height() / viewBox.height();
        if (fit == SvgAspectFit.FILL || (fit == SvgAspectFit.SVG_DEFAULT && docAspect.mode() == AlignMode.NONE)) {
            return Affine.translate(dest.x(), dest.y())
                    .multiply(Affine.scale(sx, sy))
                    .multiply(Affine.translate(-viewBox.x(), -viewBox.y()));
        }
        boolean slice = fit == SvgAspectFit.COVER || (fit == SvgAspectFit.SVG_DEFAULT && docAspect.slice());
        float alignX = fit == SvgAspectFit.SVG_DEFAULT ? docAspect.alignX() : 0.5f;
        float alignY = fit == SvgAspectFit.SVG_DEFAULT ? docAspect.alignY() : 0.5f;
        float scale = slice ? Math.max(sx, sy) : Math.min(sx, sy);
        float offsetX = dest.x() + (dest.width() - viewBox.width() * scale) * alignX;
        float offsetY = dest.y() + (dest.height() - viewBox.height() * scale) * alignY;
        return Affine.translate(offsetX, offsetY)
                .multiply(Affine.scale(scale, scale))
                .multiply(Affine.translate(-viewBox.x(), -viewBox.y()));
    }

    /// Emits a compiled group node onto `canvas`.
    private static void paintGroup(Canvas canvas, SvgGroup group, SvgRenderOptions options) {
        if (group.children().isEmpty()) {
            return;
        }
        if (!group.transform().isIdentity()) {
            canvas.withTransform(group.transform(), c -> paintGroupClip(c, group, options));
        } else {
            paintGroupClip(canvas, group, options);
        }
    }

    /// Applies optional group clip before layer/children emission.
    private static void paintGroupClip(Canvas canvas, SvgGroup group, SvgRenderOptions options) {
        if (group.clip() != null) {
            applyClip(canvas, group.clip(), group.objectBounds(), c -> paintGroupLayer(c, group, options));
        } else {
            paintGroupLayer(canvas, group, options);
        }
    }

    /// Wraps the group in an isolated layer when opacity < 1 or blend mode is non-default.
    private static void paintGroupLayer(Canvas canvas, SvgGroup group, SvgRenderOptions options) {
        if (group.opacity() < 1f || group.blendMode() != BlendMode.SRC_OVER) {
            canvas.withLayer(LayerSpec.of(Math.clamp(group.opacity(), 0f, 1f), group.blendMode()), c -> {
                for (SvgNode child : group.children()) {
                    paintNode(c, child, options);
                }
            });
        } else {
            for (SvgNode child : group.children()) {
                paintNode(canvas, child, options);
            }
        }
    }

    /// Dispatches a compiled SVG node to the appropriate emitter.
    private static void paintNode(Canvas canvas, SvgNode node, SvgRenderOptions options) {
        switch (node) {
            case SvgGroup g -> paintGroup(canvas, g, options);
            case SvgShape s -> paintShape(canvas, s, options);
        }
    }

    /// Emits a compiled shape node with its transform, clip, opacity layer, fill, and stroke.
    private static void paintShape(Canvas canvas, SvgShape shape, SvgRenderOptions options) {
        if (shape.fill() == null && (shape.stroke() == null || shape.strokeStyle() == null)) {
            return;
        }
        if (!shape.transform().isIdentity()) {
            canvas.withTransform(shape.transform(), c -> paintShapeClip(c, shape, options));
        } else {
            paintShapeClip(canvas, shape, options);
        }
    }

    /// Applies optional shape clip before layer/paint emission.
    private static void paintShapeClip(Canvas canvas, SvgShape shape, SvgRenderOptions options) {
        if (shape.clip() != null) {
            applyClip(canvas, shape.clip(), shape.objectBounds(), c -> paintShapeLayer(c, shape, options));
        } else {
            paintShapeLayer(canvas, shape, options);
        }
    }

    /// Wraps a shape in an isolated layer when needed, then paints fill and stroke.
    private static void paintShapeLayer(Canvas canvas, SvgShape shape, SvgRenderOptions options) {
        if (shape.opacity() < 1f || shape.blendMode() != BlendMode.SRC_OVER) {
            canvas.withLayer(LayerSpec.of(Math.clamp(shape.opacity(), 0f, 1f), shape.blendMode()),
                    c -> drawShapePaints(c, shape, options));
        } else {
            drawShapePaints(canvas, shape, options);
        }
    }

    /// Resolves and emits fill and stroke brushes for a shape.
    private static void drawShapePaints(Canvas canvas, SvgShape shape, SvgRenderOptions options) {
        if (shape.fill() != null) {
            Brush fillBrush = resolveBrush(shape.fill(), shape.fillOpacity(), shape.objectBounds(), options);
            if (fillBrush != null) {
                canvas.fillPath(shape.path(), shape.fillRule(), fillBrush);
            }
        }
        if (shape.stroke() != null && shape.strokeStyle() != null) {
            Brush strokeBrush = resolveBrush(shape.stroke(), shape.strokeOpacity(), shape.objectBounds(), options);
            if (strokeBrush != null) {
                canvas.strokePath(shape.path(), shape.strokeStyle(), strokeBrush);
            }
        }
    }

    /// Applies a `<clipPath>` definition onto `canvas`, clipping all content for empty clip paths.
    private static void applyClip(Canvas canvas, ClipDef clip, Rect objectBounds,
                                  java.util.function.Consumer<Canvas> body) {
        if (clip.paths().isEmpty()) {
            return;
        }
        Path combined;
        if (!clip.objectBoundingBox()) {
            combined = clip.staticPath() != null ? clip.staticPath() : combinePaths(clip.paths(), clip.transform());
        } else {
            if (objectBounds.isEmpty()) {
                return;
            }
            Affine tx = Affine.translate(objectBounds.x(), objectBounds.y())
                    .multiply(Affine.scale(objectBounds.width(), objectBounds.height()))
                    .multiply(clip.transform());
            combined = combinePaths(clip.paths(), tx);
        }
        if (combined.isEmpty()) {
            return;
        }
        canvas.withClip(combined, clip.fillRule(), body);
    }

    /// Combines one or more clip paths under `tx`.
    private static Path combinePaths(List<Path> paths, Affine tx) {
        if (paths.size() == 1) {
            return tx.isIdentity() ? paths.get(0) : paths.get(0).transformed(tx);
        }
        var builder = Path.builder();
        for (Path p : paths) {
            (tx.isIdentity() ? p : p.transformed(tx)).forEach(builder);
        }
        return builder.build();
    }

    /// Resolves a {@link PaintSpec} into an Oruto {@link Brush} using dynamic render options.
    private static @Nullable Brush resolveBrush(
            PaintSpec spec, float paintOpacity, Rect objectBounds, SvgRenderOptions options) {
        if (paintOpacity <= 0f) {
            return null;
        }
        return switch (spec) {
            case PaintSpec.Solid solid -> {
                Color base = solid.color();
                if (options.tintOverride() != null && base.alpha() > 0f) {
                    base = applyTint(base, options.tintOverride());
                }
                yield Brush.solid(multiplyAlpha(base, paintOpacity));
            }
            case PaintSpec.Current ignored -> {
                Color base = options.tintOverride() != null ? options.tintOverride() : options.currentColor();
                yield Brush.solid(multiplyAlpha(base, paintOpacity));
            }
            case PaintSpec.Grad grad -> buildGradientBrush(grad.gradient(), paintOpacity, objectBounds, options);
        };
    }

    /// Builds an Oruto {@link Brush} for a linear or radial gradient definition.
    private static @Nullable Brush buildGradientBrush(
            GradientDef def, float paintOpacity, Rect bounds, SvgRenderOptions options) {
        if (def.stops().isEmpty()) {
            return null;
        }
        var resolvedStops = new ArrayList<ColorStop>(Math.max(2, def.stops().size()));
        float lastOffset = 0f;
        for (StopDef s : def.stops()) {
            float off = Math.max(lastOffset, Math.clamp(s.offset(), 0f, 1f));
            lastOffset = off;
            Color c = s.usesCurrentColor() ? options.currentColor()
                    : (s.color() != null ? s.color() : Color.BLACK);
            if (options.tintOverride() != null && c.alpha() > 0f) {
                c = applyTint(c, options.tintOverride());
            }
            resolvedStops.add(new ColorStop(off, multiplyAlpha(c, s.opacity() * paintOpacity)));
        }
        if (resolvedStops.size() == 1) {
            return Brush.solid(resolvedStops.get(0).color());
        }
        Affine tx = def.transform();
        if (def.objectBoundingBox()) {
            float bx = bounds.isEmpty() ? 0f : bounds.x();
            float by = bounds.isEmpty() ? 0f : bounds.y();
            float bw = bounds.isEmpty() ? 1f : bounds.width();
            float bh = bounds.isEmpty() ? 1f : bounds.height();
            Affine bboxTx = Affine.translate(bx, by).multiply(Affine.scale(bw, bh));
            tx = bboxTx.multiply(tx);
        }
        if (def.radial()) {
            Point center = tx.transform(new Point(def.cx(), def.cy()));
            float rx = (float) Math.hypot(tx.m00() * def.r(), tx.m10() * def.r());
            float ry = (float) Math.hypot(tx.m01() * def.r(), tx.m11() * def.r());
            float radius = Math.max(0f, (rx + ry) * 0.5f);
            if (radius <= 0f) {
                return Brush.solid(resolvedStops.get(resolvedStops.size() - 1).color());
            }
            return Gradient.radial(center, radius, resolvedStops, def.spread(), GradientInterpolation.SRGB);
        } else {
            Point start = tx.transform(new Point(def.x1(), def.y1()));
            Point end = tx.transform(new Point(def.x2(), def.y2()));
            return Gradient.linear(start, end, resolvedStops, def.spread(), GradientInterpolation.SRGB);
        }
    }

    /// Applies a tint color while preserving its color space and modulating by both alphas.
    private static Color applyTint(Color base, Color tint) {
        return Color.of(tint.space(), tint.c0(), tint.c1(), tint.c2(), Math.clamp(base.alpha() * tint.alpha(), 0f, 1f));
    }

    /// Multiplies a color's alpha channel by a unit-range opacity factor without losing its color space.
    private static Color multiplyAlpha(Color c, float factor) {
        if (factor >= 1f) {
            return c;
        }
        return Color.of(c.space(), c.c0(), c.c1(), c.c2(), Math.clamp(c.alpha() * factor, 0f, 1f));
    }

    /// Internal compiler transforming an {@link XmlElement} tree into an immutable {@link SvgDocument}.
    @NotNullByDefault
    private static final class Compiler {
        /// Parsed XML root element.
        private final XmlElement xmlRoot;
        /// Parsing limits and DPI.
        private final SvgParseOptions options;
        /// Parsed `<style>` rules.
        private final SvgCss css;
        /// All elements indexed by `id`.
        private final Map<String, XmlElement> idIndex = new HashMap<>();
        /// Active `<use>` resolution stack to detect cycles cleanly.
        private final List<String> useStack = new ArrayList<>();
        /// Set if any paint or stop references `currentColor`.
        private boolean usesCurrentColor;
        /// Resolved document `viewBox` used for percentage lengths.
        private Rect viewBox = new Rect(0, 0, 300, 150);
        /// Normalized diagonal reference for percentage radii and strokes.
        private float diagRef = (float) (Math.hypot(300, 150) / Math.sqrt(2.0));
        /// Total compiled nodes.
        private int nodeCount;

        /// Increments the compiled node count and enforces {@link SvgParseOptions#maxNodes()}.
        private void countNode() {
            if (++nodeCount > options.maxNodes()) {
                throw new SvgException("Compiled SVG node count exceeds limit of " + options.maxNodes());
            }
        }

        /// Creates a compiler for the given root `<svg>` element.
        Compiler(XmlElement xmlRoot, SvgParseOptions options) {
            this.xmlRoot = xmlRoot;
            this.options = options;
            this.css = SvgCss.parseFromTree(xmlRoot);
            indexIds(xmlRoot);
        }

        /// Recursively records all `id` attributes across the document.
        private void indexIds(XmlElement element) {
            String id = element.attr("id");
            if (id != null && !id.isEmpty()) {
                idIndex.putIfAbsent(id, element);
            }
            for (XmlElement child : element.children()) {
                indexIds(child);
            }
        }

        /// Compiles the full document.
        SvgDocument compile() {
            Rect viewBox = parseViewBox(xmlRoot.attr("viewBox"));
            float dpi = options.defaultDpi();
            Float attrW = parseLength(xmlRoot.attr("width"), viewBox != null ? viewBox.width() : 0f, dpi);
            Float attrH = parseLength(xmlRoot.attr("height"), viewBox != null ? viewBox.height() : 0f, dpi);

            float width;
            float height;
            if (attrW != null && attrH != null && attrW > 0f && attrH > 0f) {
                width = attrW;
                height = attrH;
            } else if (viewBox != null && !viewBox.isEmpty()) {
                if (attrW != null && attrW > 0f) {
                    width = attrW;
                    height = attrW * (viewBox.height() / viewBox.width());
                } else if (attrH != null && attrH > 0f) {
                    height = attrH;
                    width = attrH * (viewBox.width() / viewBox.height());
                } else {
                    width = viewBox.width();
                    height = viewBox.height();
                }
            } else {
                width = attrW != null && attrW > 0f ? attrW : 300f;
                height = attrH != null && attrH > 0f ? attrH : 150f;
            }
            if (!Float.isFinite(width) || width <= 0f) {
                width = 300f;
            }
            if (!Float.isFinite(height) || height <= 0f) {
                height = 150f;
            }
            Rect finalViewBox = (viewBox != null && !viewBox.isEmpty()) ? viewBox : new Rect(0, 0, width, height);
            this.viewBox = finalViewBox;
            this.diagRef = (float) (Math.hypot(finalViewBox.width(), finalViewBox.height()) / Math.sqrt(2.0));
            AspectRatio aspectRatio = parsePreserveAspectRatio(xmlRoot.attr("preserveAspectRatio"));
            SvgGroup rootGroup = compileGroup(xmlRoot, InheritedState.INITIAL, Affine.IDENTITY, 0);
            return new SvgDocument(new Size(width, height), finalViewBox, aspectRatio,
                    rootGroup, usesCurrentColor, nodeCount);
        }

        /// Compiles a container element (`<svg>`, `<g>`, `<symbol>`) into an {@link SvgGroup}.
        private SvgGroup compileGroup(XmlElement element, InheritedState parent, Affine extraTransform, int useDepth) {
            countNode();
            var props = resolveProps(element);
            InheritedState state = deriveState(props, parent);
            float opacity = clampOpacity(props.get("opacity"));
            BlendMode blend = parseBlendMode(props.get("mix-blend-mode"));
            Affine tx = extraTransform.multiply(SvgTransformParser.parse(element.attr("transform")));
            ClipDef clip = resolveClipPath(props.get("clip-path"));

            var children = new ArrayList<SvgNode>();
            Rect objectBounds = Rect.EMPTY;
            for (XmlElement child : element.children()) {
                SvgNode node = compileNode(child, state, useDepth);
                if (node != null) {
                    children.add(node);
                    Rect childBounds = switch (node) {
                        case SvgGroup g -> g.objectBounds().isEmpty() ? Rect.EMPTY
                                : g.transform().isIdentity() ? g.objectBounds()
                                : g.transform().transformBounds(g.objectBounds());
                        case SvgShape s -> s.objectBounds().isEmpty() ? Rect.EMPTY
                                : s.transform().isIdentity() ? s.objectBounds()
                                : s.transform().transformBounds(s.objectBounds());
                    };
                    if (!childBounds.isEmpty()) {
                        objectBounds = objectBounds.isEmpty() ? childBounds : objectBounds.union(childBounds);
                    }
                }
            }
            return new SvgGroup(objectBounds, tx, opacity, blend, clip, List.copyOf(children));
        }

        /// Compiles any SVG element, returning `null` for non-rendering or hidden elements.
        private @Nullable SvgNode compileNode(XmlElement element, InheritedState parent, int useDepth) {
            String tag = element.tag();
            switch (tag) {
                case "defs", "style", "title", "desc", "metadata", "clipPath",
                     "linearGradient", "radialGradient", "symbol", "filter", "mask", "pattern" -> {
                    return null;
                }
                default -> {}
            }
            var props = resolveProps(element);
            if ("none".equalsIgnoreCase(props.get("display"))) {
                return null;
            }
            return switch (tag) {
                case "g", "svg", "a" -> compileGroup(element, parent, Affine.IDENTITY, useDepth);
                case "use" -> compileUse(element, parent, props, useDepth);
                case "path", "rect", "circle", "ellipse", "line", "polyline", "polygon" ->
                        compileShape(element, parent, props);
                default -> null;
            };
        }

        /// Resolves `<use href="#id">` with cycle and depth protection.
        private @Nullable SvgNode compileUse(
                XmlElement element, InheritedState parent, Map<String, String> props, int useDepth) {
            if (useDepth >= options.maxUseDepth()) {
                throw new SvgException("<use> recursion depth exceeds limit of " + options.maxUseDepth());
            }
            String href = element.attr("href", "xlink:href");
            String id = extractFragmentId(href);
            if (id == null) {
                return null;
            }
            if (useStack.contains(id)) {
                throw new SvgException("Cyclic <use> reference detected for #" + id);
            }
            XmlElement target = idIndex.get(id);
            if (target == null) {
                return null;
            }
            float x = parseFloatOr(element.attr("x"), 0f, viewBox.width());
            float y = parseFloatOr(element.attr("y"), 0f, viewBox.height());
            Affine tx = SvgTransformParser.parse(element.attr("transform")).multiply(Affine.translate(x, y));
            InheritedState state = deriveState(props, parent);
            float opacity = clampOpacity(props.get("opacity"));
            BlendMode blend = parseBlendMode(props.get("mix-blend-mode"));
            ClipDef clip = resolveClipPath(props.get("clip-path"));

            useStack.add(id);
            try {
                SvgNode resolved;
                if (target.tag().equals("symbol") || target.tag().equals("g") || target.tag().equals("svg")) {
                    resolved = compileGroup(target, state, Affine.IDENTITY, useDepth + 1);
                } else {
                    resolved = compileNode(target, state, useDepth + 1);
                }
                if (resolved == null) {
                    return null;
                }
                countNode();
                Rect childBounds = switch (resolved) {
                    case SvgGroup g -> g.objectBounds().isEmpty() ? Rect.EMPTY
                            : g.transform().isIdentity() ? g.objectBounds()
                            : g.transform().transformBounds(g.objectBounds());
                    case SvgShape s -> s.objectBounds().isEmpty() ? Rect.EMPTY
                            : s.transform().isIdentity() ? s.objectBounds()
                            : s.transform().transformBounds(s.objectBounds());
                };
                return new SvgGroup(childBounds, tx, opacity, blend, clip, List.of(resolved));
            } finally {
                useStack.remove(useStack.size() - 1);
            }
        }

        /// Compiles one basic shape or `<path>` element into an {@link SvgShape}.
        private @Nullable SvgShape compileShape(
                XmlElement element, InheritedState parent, Map<String, String> props) {
            InheritedState state = deriveState(props, parent);
            if (!state.visible()) {
                return null;
            }
            Path path = buildShapePath(element);
            if (path.isEmpty()) {
                return null;
            }
            countNode();
            Rect bounds = path.controlBounds();
            Affine tx = SvgTransformParser.parse(element.attr("transform"));
            float opacity = clampOpacity(props.get("opacity"));
            BlendMode blend = parseBlendMode(props.get("mix-blend-mode"));
            ClipDef clip = resolveClipPath(props.get("clip-path"));

            Stroke strokeStyle = null;
            if (state.stroke() != null && state.strokeWidth() > 0f) {
                var st = Stroke.width(state.strokeWidth())
                        .cap(state.lineCap())
                        .join(state.lineJoin())
                        .miterLimit(Math.max(1f, state.miterLimit()));
                if (state.dashArray().length > 0) {
                    st = st.dashed(state.dashArray()).dashOffset(state.dashOffset());
                }
                strokeStyle = st;
            }
            return new SvgShape(
                    path,
                    bounds,
                    tx,
                    opacity,
                    blend,
                    clip,
                    state.fill(),
                    state.fillOpacity(),
                    state.fillRule(),
                    state.stroke(),
                    state.strokeOpacity(),
                    strokeStyle);
        }

        /// Converts basic shape XML elements into Oruto {@link Path} geometry.
        private Path buildShapePath(XmlElement el) {
            return switch (el.tag()) {
                case "path" -> SvgPathParser.parse(el.attr("d"));
                case "rect" -> buildRect(el);
                case "circle" -> {
                    float cx = parseFloatOr(el.attr("cx"), 0f, viewBox.width());
                    float cy = parseFloatOr(el.attr("cy"), 0f, viewBox.height());
                    float r = parseFloatOr(el.attr("r"), 0f, diagRef);
                    if (r <= 0f) {
                        yield Path.EMPTY;
                    }
                    yield Path.builder().addCircle(cx, cy, r).build();
                }
                case "ellipse" -> buildEllipse(el);
                case "line" -> {
                    float x1 = parseFloatOr(el.attr("x1"), 0f, viewBox.width());
                    float y1 = parseFloatOr(el.attr("y1"), 0f, viewBox.height());
                    float x2 = parseFloatOr(el.attr("x2"), 0f, viewBox.width());
                    float y2 = parseFloatOr(el.attr("y2"), 0f, viewBox.height());
                    var b = Path.builder();
                    b.moveTo(x1, y1);
                    b.lineTo(x2, y2);
                    yield b.build();
                }
                case "polyline" -> buildPoly(el.attr("points"), false);
                case "polygon" -> buildPoly(el.attr("points"), true);
                default -> Path.EMPTY;
            };
        }

        /// Builds a `<rect>` path following the W3C rule for `rx`/`ry` fallback and clamping.
        private Path buildRect(XmlElement el) {
            float x = parseFloatOr(el.attr("x"), 0f, viewBox.width());
            float y = parseFloatOr(el.attr("y"), 0f, viewBox.height());
            float w = parseFloatOr(el.attr("width"), 0f, viewBox.width());
            float h = parseFloatOr(el.attr("height"), 0f, viewBox.height());
            if (w <= 0f || h <= 0f) {
                return Path.EMPTY;
            }
            String rxAttr = el.attr("rx");
            String ryAttr = el.attr("ry");
            if (rxAttr == null && ryAttr == null) {
                return Path.builder().addRect(new Rect(x, y, w, h)).build();
            }
            float rx = rxAttr != null ? parseFloatOr(rxAttr, 0f, viewBox.width())
                    : parseFloatOr(ryAttr, 0f, viewBox.height());
            float ry = ryAttr != null ? parseFloatOr(ryAttr, 0f, viewBox.height()) : rx;
            rx = Math.clamp(rx, 0f, w * 0.5f);
            ry = Math.clamp(ry, 0f, h * 0.5f);
            if (rx == 0f || ry == 0f) {
                return Path.builder().addRect(new Rect(x, y, w, h)).build();
            }
            if (Math.abs(rx - ry) < 1e-4f) {
                return Path.builder().addRoundedRect(RoundedRect.of(x, y, w, h, rx)).build();
            }
            // Elliptical corner rounded rectangle using exact kappa handles.
            float k = (float) (4.0 / 3.0 * Math.tan(Math.PI / 8.0));
            float kx = k * rx;
            float ky = k * ry;
            var b = Path.builder();
            b.moveTo(x + rx, y);
            b.lineTo(x + w - rx, y);
            b.cubicTo(x + w - rx + kx, y, x + w, y + ry - ky, x + w, y + ry);
            b.lineTo(x + w, y + h - ry);
            b.cubicTo(x + w, y + h - ry + ky, x + w - rx + kx, y + h, x + w - rx, y + h);
            b.lineTo(x + rx, y + h);
            b.cubicTo(x + rx - kx, y + h, x, y + h - ry + ky, x, y + h - ry);
            b.lineTo(x, y + ry);
            b.cubicTo(x, y + ry - ky, x + rx - kx, y, x + rx, y);
            b.closePath();
            return b.build();
        }

        /// Builds an `<ellipse>` path as four exact cubic Bezier quadrants.
        private Path buildEllipse(XmlElement el) {
            float cx = parseFloatOr(el.attr("cx"), 0f, viewBox.width());
            float cy = parseFloatOr(el.attr("cy"), 0f, viewBox.height());
            float rx = parseFloatOr(el.attr("rx"), 0f, viewBox.width());
            float ry = parseFloatOr(el.attr("ry"), 0f, viewBox.height());
            if (rx <= 0f || ry <= 0f) {
                return Path.EMPTY;
            }
            float k = (float) (4.0 / 3.0 * Math.tan(Math.PI / 8.0));
            float kx = k * rx;
            float ky = k * ry;
            var b = Path.builder();
            b.moveTo(cx + rx, cy);
            b.cubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry);
            b.cubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy);
            b.cubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry);
            b.cubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy);
            b.closePath();
            return b.build();
        }

        /// Builds a `<polyline>` or `<polygon>` path from space/comma-separated coordinate pairs.
        private Path buildPoly(@Nullable String points, boolean close) {
            if (points == null || points.isBlank()) {
                return Path.EMPTY;
            }
            float[] coords = parseFloatList(points);
            if (coords.length < 4) {
                return Path.EMPTY;
            }
            var b = Path.builder();
            b.moveTo(coords[0], coords[1]);
            for (int i = 2; i + 1 < coords.length; i += 2) {
                b.lineTo(coords[i], coords[i + 1]);
            }
            if (close) {
                b.closePath();
            }
            return b.build();
        }

        /// Merges presentation attributes, CSS `<style>` rules, and inline `style="..."` in cascade order.
        private Map<String, String> resolveProps(XmlElement element) {
            var map = new LinkedHashMap<String, String>();
            for (var entry : element.attributes().entrySet()) {
                String k = entry.getKey().toLowerCase(Locale.ROOT);
                if (!k.equals("style") && !k.equals("id") && !k.equals("class") && !k.equals("d")
                        && !k.equals("points") && !k.equals("transform")) {
                    map.put(k, entry.getValue());
                }
            }
            map.putAll(css.resolve(element));
            String inline = element.attr("style");
            if (inline != null && !inline.isBlank()) {
                map.putAll(SvgCss.parseDeclarations(inline));
            }
            return map;
        }

        /// Derives the child {@link InheritedState} from resolved properties and parent state.
        private InheritedState deriveState(Map<String, String> props, InheritedState parent) {
            Color localColor = parent.localColor();
            boolean localColorIsRoot = parent.localColorIsRoot();
            String colorAttr = props.get("color");
            if (colorAttr != null) {
                ColorValue parsed = SvgColorParser.parse(colorAttr);
                if (parsed instanceof ColorValue.Solid solid) {
                    localColor = solid.color();
                    localColorIsRoot = false;
                } else if (parsed instanceof ColorValue.CurrentColor) {
                    localColor = parent.localColor();
                    localColorIsRoot = parent.localColorIsRoot();
                }
            }

            PaintSpec fill = parent.fill();
            String fillAttr = props.get("fill");
            if (fillAttr != null) {
                fill = parsePaint(fillAttr, localColor, localColorIsRoot);
            }

            float fillOpacity = parent.fillOpacity();
            String fillOpAttr = props.get("fill-opacity");
            if (fillOpAttr != null) {
                fillOpacity = clampOpacity(fillOpAttr);
            }

            FillRule fillRule = parent.fillRule();
            String fillRuleAttr = props.get("fill-rule");
            if (fillRuleAttr != null) {
                fillRule = fillRuleAttr.equalsIgnoreCase("evenodd") ? FillRule.EVEN_ODD : FillRule.NON_ZERO;
            }

            PaintSpec stroke = parent.stroke();
            String strokeAttr = props.get("stroke");
            if (strokeAttr != null) {
                stroke = parsePaint(strokeAttr, localColor, localColorIsRoot);
            }

            float strokeOpacity = parent.strokeOpacity();
            String strokeOpAttr = props.get("stroke-opacity");
            if (strokeOpAttr != null) {
                strokeOpacity = clampOpacity(strokeOpAttr);
            }

            float strokeWidth = parent.strokeWidth();
            String swAttr = props.get("stroke-width");
            if (swAttr != null) {
                Float parsed = parseLength(swAttr, diagRef, options.defaultDpi());
                if (parsed != null && parsed >= 0f) {
                    strokeWidth = parsed;
                }
            }

            LineCap lineCap = parent.lineCap();
            String capAttr = props.get("stroke-linecap");
            if (capAttr != null) {
                lineCap = switch (capAttr.trim().toLowerCase(Locale.ROOT)) {
                    case "round" -> LineCap.ROUND;
                    case "square" -> LineCap.SQUARE;
                    default -> LineCap.BUTT;
                };
            }

            LineJoin lineJoin = parent.lineJoin();
            String joinAttr = props.get("stroke-linejoin");
            if (joinAttr != null) {
                lineJoin = switch (joinAttr.trim().toLowerCase(Locale.ROOT)) {
                    case "round" -> LineJoin.ROUND;
                    case "bevel" -> LineJoin.BEVEL;
                    default -> LineJoin.MITER;
                };
            }

            float miterLimit = parent.miterLimit();
            String miterAttr = props.get("stroke-miterlimit");
            if (miterAttr != null) {
                float parsed = parseFloatOr(miterAttr, 4f, 0f);
                if (Float.isFinite(parsed) && parsed >= 1f) {
                    miterLimit = parsed;
                }
            }

            float @Unmodifiable [] dashArray = parent.dashArray();
            String dashAttr = props.get("stroke-dasharray");
            if (dashAttr != null) {
                if (dashAttr.trim().equalsIgnoreCase("none")) {
                    dashArray = new float[0];
                } else {
                    float[] parsed = parseFloatList(dashAttr);
                    boolean positive = false;
                    for (int i = 0; i < parsed.length; i++) {
                        parsed[i] = Math.max(0f, parsed[i]);
                        positive |= parsed[i] > 0f;
                    }
                    dashArray = positive ? parsed : new float[0];
                }
            }

            float dashOffset = parent.dashOffset();
            String dashOffAttr = props.get("stroke-dashoffset");
            if (dashOffAttr != null) {
                Float parsed = parseLength(dashOffAttr, diagRef, options.defaultDpi());
                if (parsed != null && Float.isFinite(parsed)) {
                    dashOffset = parsed;
                }
            }

            boolean visible = parent.visible();
            String visAttr = props.get("visibility");
            if (visAttr != null) {
                String v = visAttr.trim().toLowerCase(Locale.ROOT);
                visible = !(v.equals("hidden") || v.equals("collapse"));
            }

            return new InheritedState(
                    fill, fillOpacity, fillRule,
                    stroke, strokeOpacity, strokeWidth,
                    lineCap, lineJoin, miterLimit,
                    dashArray, dashOffset,
                    localColor, localColorIsRoot, visible);
        }

        /// Parses a paint attribute (`none`, `currentColor`, `url(#id)`, or concrete color).
        private @Nullable PaintSpec parsePaint(String raw, @Nullable Color localColor, boolean localColorIsRoot) {
            String s = raw.trim();
            if (s.equalsIgnoreCase("none")) {
                return null;
            }
            if (s.toLowerCase(Locale.ROOT).startsWith("url(")) {
                String id = extractUrlId(s);
                if (id != null) {
                    GradientDef grad = resolveGradient(id, 0);
                    if (grad != null) {
                        return new PaintSpec.Grad(grad);
                    }
                }
                return null;
            }
            ColorValue cv = SvgColorParser.parse(s);
            return switch (cv) {
                case ColorValue.None ignored -> null;
                case ColorValue.CurrentColor ignored -> {
                    if (!localColorIsRoot && localColor != null) {
                        yield new PaintSpec.Solid(localColor);
                    }
                    usesCurrentColor = true;
                    yield PaintSpec.CURRENT;
                }
                case ColorValue.Solid solid -> new PaintSpec.Solid(solid.color());
                case null -> null;
            };
        }

        /// Resolves a `<clipPath>` element referenced via `url(#id)`.
        private @Nullable ClipDef resolveClipPath(@Nullable String clipAttr) {
            if (clipAttr == null || clipAttr.equalsIgnoreCase("none")) {
                return null;
            }
            String id = extractUrlId(clipAttr);
            if (id == null) {
                return null;
            }
            XmlElement el = idIndex.get(id);
            if (el == null || !el.tag().equals("clipPath")) {
                return null;
            }
            boolean bbox = "objectBoundingBox".equalsIgnoreCase(el.attr("clipPathUnits"));
            Affine tx = SvgTransformParser.parse(el.attr("transform"));
            FillRule rule = "evenodd".equalsIgnoreCase(el.attr("clip-rule"))
                    ? FillRule.EVEN_ODD : FillRule.NON_ZERO;
            var paths = new ArrayList<Path>();
            for (XmlElement child : el.children()) {
                Path p = buildShapePath(child);
                if (!p.isEmpty()) {
                    Affine childTx = SvgTransformParser.parse(child.attr("transform"));
                    paths.add(childTx.isIdentity() ? p : p.transformed(childTx));
                }
            }
            @Unmodifiable List<Path> immutablePaths = List.copyOf(paths);
            Path staticPath = (!bbox && !immutablePaths.isEmpty()) ? combinePaths(immutablePaths, tx) : null;
            return new ClipDef(immutablePaths, staticPath, rule, bbox, tx);
        }

        /// Resolves `<linearGradient>` or `<radialGradient>` including `href`/`xlink:href` inheritance.
        private @Nullable GradientDef resolveGradient(String id, int depth) {
            if (depth > options.maxUseDepth()) {
                return null;
            }
            XmlElement el = idIndex.get(id);
            if (el == null) {
                return null;
            }
            boolean isLinear = el.tag().equals("linearGradient");
            boolean isRadial = el.tag().equals("radialGradient");
            if (!isLinear && !isRadial) {
                return null;
            }
            GradientDef inherited = null;
            String href = el.attr("href", "xlink:href");
            String refId = extractFragmentId(href);
            if (refId != null && !refId.equals(id)) {
                inherited = resolveGradient(refId, depth + 1);
            }

            boolean bbox = el.attr("gradientUnits") != null
                    ? !"userSpaceOnUse".equalsIgnoreCase(el.attr("gradientUnits"))
                    : (inherited == null || inherited.objectBoundingBox());

            GradientSpread spread = inherited != null ? inherited.spread() : GradientSpread.CLAMP;
            String spreadAttr = el.attr("spreadMethod");
            if (spreadAttr != null) {
                spread = switch (spreadAttr.trim().toLowerCase(Locale.ROOT)) {
                    case "reflect" -> GradientSpread.REFLECT;
                    case "repeat" -> GradientSpread.REPEAT;
                    default -> GradientSpread.CLAMP;
                };
            }

            Affine tx = el.attr("gradientTransform") != null
                    ? SvgTransformParser.parse(el.attr("gradientTransform"))
                    : (inherited != null ? inherited.transform() : Affine.IDENTITY);

            float x1 = parseCoord(el.attr("x1"), inherited != null ? inherited.x1() : 0f, bbox, viewBox.width());
            float y1 = parseCoord(el.attr("y1"), inherited != null ? inherited.y1() : 0f, bbox, viewBox.height());
            float x2 = parseCoord(el.attr("x2"), inherited != null ? inherited.x2() : 1f, bbox, viewBox.width());
            float y2 = parseCoord(el.attr("y2"), inherited != null ? inherited.y2() : 0f, bbox, viewBox.height());
            float cx = parseCoord(el.attr("cx"), inherited != null ? inherited.cx() : 0.5f, bbox, viewBox.width());
            float cy = parseCoord(el.attr("cy"), inherited != null ? inherited.cy() : 0.5f, bbox, viewBox.height());
            float r = parseCoord(el.attr("r"), inherited != null ? inherited.r() : 0.5f, bbox, diagRef);

            var stops = new ArrayList<StopDef>();
            for (XmlElement child : el.children()) {
                if (!child.tag().equals("stop")) {
                    continue;
                }
                var stopProps = resolveProps(child);
                float offset = parsePercentOrFloat(stopProps.get("offset"), 0f);
                String colorStr = stopProps.get("stop-color");
                Color color = Color.BLACK;
                boolean usesCurr = false;
                if (colorStr != null) {
                    ColorValue cv = SvgColorParser.parse(colorStr);
                    if (cv instanceof ColorValue.Solid solid) {
                        color = solid.color();
                    } else if (cv instanceof ColorValue.CurrentColor) {
                        usesCurr = true;
                        usesCurrentColor = true;
                    }
                }
                float opacity = clampOpacity(stopProps.get("stop-opacity"));
                stops.add(new StopDef(offset, color, usesCurr, opacity));
            }
            if (stops.isEmpty() && inherited != null) {
                stops.addAll(inherited.stops());
            }
            if (stops.isEmpty()) {
                return null;
            }
            return new GradientDef(isRadial, x1, y1, x2, y2, cx, cy, r, bbox, spread, tx, List.copyOf(stops));
        }

        /// Parses a gradient coordinate in `objectBoundingBox` (`0..1` / `%`) or `userSpaceOnUse` units.
        private float parseCoord(@Nullable String raw, float fallback, boolean objectBoundingBox, float userRef) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            if (objectBoundingBox) {
                return parsePercentOrFloat(raw, fallback);
            }
            Float len = parseLength(raw, userRef, options.defaultDpi());
            return len != null ? len : fallback;
        }

        /// Parses a single length using document DPI and optional percentage reference, or returns `fallback`.
        private float parseFloatOr(@Nullable String raw, float fallback, float reference) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            Float parsed = parseLength(raw, reference, options.defaultDpi());
            return parsed != null && Float.isFinite(parsed) ? parsed : fallback;
        }
    }

    /// Parses an SVG `viewBox="minX minY width height"` attribute.
    private static @Nullable Rect parseViewBox(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        float[] vals = parseFloatList(raw);
        if (vals.length != 4 || vals[2] <= 0f || vals[3] <= 0f) {
            return null;
        }
        return new Rect(vals[0], vals[1], vals[2], vals[3]);
    }

    /// Parses all 9 `preserveAspectRatio` alignment modes (`meet`/`slice`) and `none`.
    private static AspectRatio parsePreserveAspectRatio(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return AspectRatio.DEFAULT;
        }
        String[] parts = raw.trim().split("\\s+");
        int idx = parts[0].equalsIgnoreCase("defer") ? 1 : 0;
        if (idx >= parts.length) {
            return AspectRatio.DEFAULT;
        }
        String align = parts[idx];
        if (align.equalsIgnoreCase("none")) {
            return new AspectRatio(AlignMode.NONE, 0f, 0f, false);
        }
        float ax = align.startsWith("xMin") ? 0f : align.startsWith("xMax") ? 1f : 0.5f;
        float ay = align.contains("YMin") ? 0f : align.contains("YMax") ? 1f : 0.5f;
        boolean slice = idx + 1 < parts.length && parts[idx + 1].equalsIgnoreCase("slice");
        return new AspectRatio(AlignMode.PRESERVE, ax, ay, slice);
    }

    /// Maps CSS `mix-blend-mode` strings onto Oruto {@link BlendMode}.
    private static BlendMode parseBlendMode(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return BlendMode.SRC_OVER;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "multiply" -> BlendMode.MULTIPLY;
            case "screen" -> BlendMode.SCREEN;
            case "overlay" -> BlendMode.OVERLAY;
            case "darken" -> BlendMode.DARKEN;
            case "lighten" -> BlendMode.LIGHTEN;
            case "plus-lighter" -> BlendMode.PLUS;
            default -> BlendMode.SRC_OVER;
        };
    }

    /// Extracts the fragment ID from `url(#id)`.
    private static @Nullable String extractUrlId(String raw) {
        String s = raw.trim();
        int hash = s.indexOf('#');
        int close = s.indexOf(')', hash + 1);
        if (hash < 0 || close <= hash + 1) {
            return null;
        }
        String id = s.substring(hash + 1, close).trim();
        // Strip optional surrounding quotes inside url('#id').
        if ((id.endsWith("'") || id.endsWith("\"")) && id.length() > 1) {
            id = id.substring(0, id.length() - 1).trim();
        }
        return id.isEmpty() ? null : id;
    }

    /// Extracts the fragment ID from `#id`.
    private static @Nullable String extractFragmentId(@Nullable String href) {
        if (href == null || href.isBlank()) {
            return null;
        }
        String s = href.trim();
        if (s.startsWith("#") && s.length() > 1) {
            return s.substring(1);
        }
        return null;
    }

    /// Parses an SVG length with unit conversion (`px`, `pt`, `pc`, `mm`, `cm`, `in`, `%`).
    private static @Nullable Float parseLength(@Nullable String raw, float reference, float dpi) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        try {
            float value;
            if (s.endsWith("px")) {
                value = Float.parseFloat(s.substring(0, s.length() - 2));
            } else if (s.endsWith("pt")) {
                value = Float.parseFloat(s.substring(0, s.length() - 2)) * (dpi / 72f);
            } else if (s.endsWith("pc")) {
                value = Float.parseFloat(s.substring(0, s.length() - 2)) * (dpi / 6f);
            } else if (s.endsWith("in")) {
                value = Float.parseFloat(s.substring(0, s.length() - 2)) * dpi;
            } else if (s.endsWith("cm")) {
                value = Float.parseFloat(s.substring(0, s.length() - 2)) * (dpi / 2.54f);
            } else if (s.endsWith("mm")) {
                value = Float.parseFloat(s.substring(0, s.length() - 2)) * (dpi / 25.4f);
            } else if (s.endsWith("%")) {
                if (reference <= 0f) {
                    return null;
                }
                value = Float.parseFloat(s.substring(0, s.length() - 1)) * reference * 0.01f;
            } else {
                value = Float.parseFloat(s);
            }
            return Float.isFinite(value) ? value : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// Parses a unit float or percentage string (`50%` -> `0.5f`).
    private static float parsePercentOrFloat(@Nullable String raw, float fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String s = raw.trim();
        try {
            float value = s.endsWith("%")
                    ? Float.parseFloat(s.substring(0, s.length() - 1)) * 0.01f
                    : Float.parseFloat(s);
            return Float.isFinite(value) ? value : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /// Parses a finite opacity clamped to `[0, 1]`, defaulting to `1f`.
    private static float clampOpacity(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return 1f;
        }
        try {
            float v = Float.parseFloat(raw.trim());
            return Float.isFinite(v) ? Math.clamp(v, 0f, 1f) : 1f;
        } catch (NumberFormatException ignored) {
            return 1f;
        }
    }

    /// Splits a comma- or whitespace-separated float list, rejecting malformed or non-finite values.
    private static float[] parseFloatList(String raw) {
        String normalized = raw.replace(',', ' ').trim();
        if (normalized.isEmpty()) {
            return new float[0];
        }
        String[] tokens = normalized.split("\\s+");
        float[] arr = new float[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            float v;
            try {
                v = Float.parseFloat(tokens[i]);
            } catch (NumberFormatException ex) {
                throw new SvgException("Invalid number '" + tokens[i] + "' in numeric list", ex);
            }
            if (!Float.isFinite(v)) {
                throw new SvgException("Non-finite number '" + tokens[i] + "' in numeric list");
            }
            arr[i] = v;
        }
        return arr;
    }
}
