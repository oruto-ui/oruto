package org.glavo.oruto.svg;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.svg.SvgXmlParser.XmlElement;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable, thread-safe parsed SVG document ready to render into any Oruto {@link Canvas},
/// {@link DisplayList}, or {@link Scene}.
@NotNullByDefault
public final class SvgDocument {
    /// Compiled draw tree node.
    @NotNullByDefault
    sealed interface SvgNode permits SvgGroup, SvgShape {}

    /// Group node with optional transform, clip, opacity, and blend mode.
    @NotNullByDefault
    record SvgGroup(
            Rect objectBounds,
            Affine transform,
            float opacity,
            BlendMode blendMode,
            @Nullable ClipDef clip,
            @Unmodifiable List<SvgNode> children) implements SvgNode {}

    /// Shape node carrying normalized vector geometry and resolved paints.
    @NotNullByDefault
    record SvgShape(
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
    @NotNullByDefault
    record ClipDef(
            @Unmodifiable List<Path> paths,
            @Nullable Path staticPath,
            FillRule fillRule,
            boolean objectBoundingBox,
            Affine transform) {}

    /// Resolved paint source for fill or stroke.
    @NotNullByDefault
    sealed interface PaintSpec permits PaintSpec.Solid, PaintSpec.Current, PaintSpec.Grad, PaintSpec.Palette {
        /// An indexed color resolved when the document is painted.
        @NotNullByDefault
        record Palette(SvgColorParser.ColorValue.Palette value) implements PaintSpec {}
        /// Concrete sRGB color.
        @NotNullByDefault
        record Solid(Color color) implements PaintSpec {}
        /// Dynamic `currentColor` resolved at paint time.
        @NotNullByDefault
        record Current() implements PaintSpec {}
        /// Linear or radial gradient reference.
        @NotNullByDefault
        record Grad(GradientDef gradient) implements PaintSpec {}

        /// Shared dynamic `currentColor` marker.
        Current CURRENT = new Current();
    }

    /// Resolved gradient stop referencing either a concrete color or `currentColor`.
    @NotNullByDefault
    record StopDef(float offset, @Nullable Color color, boolean usesCurrentColor, float opacity,
                   SvgColorParser.ColorValue.@Nullable Palette palette) {}

    /// Normalized gradient definition supporting both `objectBoundingBox` and `userSpaceOnUse`.
    @NotNullByDefault
    record GradientDef(
            boolean radial,
            float x1, float y1, float x2, float y2,
            float cx, float cy, float r,
            boolean objectBoundingBox,
            GradientSpread spread,
            Affine transform,
            @Unmodifiable List<StopDef> stops) {}

    /// Horizontal/vertical alignment parsed from `preserveAspectRatio`.
    @NotNullByDefault
    enum AlignMode {
        /// No aspect preservation (`none`).
        NONE,
        /// `xMin/xMid/xMax` × `YMin/YMid/YMax` with `meet` or `slice`.
        PRESERVE
    }

    /// Parsed `preserveAspectRatio` specification.
    @NotNullByDefault
    record AspectRatio(AlignMode mode, float alignX, float alignY, boolean slice) {
        /// Default SVG value: `xMidYMid meet`.
        static final AspectRatio DEFAULT = new AspectRatio(AlignMode.PRESERVE, 0.5f, 0.5f, false);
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
    SvgDocument(Size intrinsicSize, Rect viewBox, AspectRatio aspectRatio,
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
        return new SvgTreeBuilder(xmlRoot, options).compile();
    }

    /// Reusable document index for a range of OpenType glyphs.
    @NotNullByDefault
    public static final class OpenTypeGlyphs {
        /// Shared XML, CSS and local reference index.
        private final SvgTreeBuilder builder;

        /// Parses UTF-8 artwork with the standard resource limits.
        public OpenTypeGlyphs(byte[] xmlUtf8, SvgParseOptions options) {
            if (xmlUtf8.length > options.maxDocumentBytes()) throw new SvgException("Oversized SVG glyph");
            var root = SvgXmlParser.parse(new String(xmlUtf8, StandardCharsets.UTF_8), options);
            if (!root.tag().equals("svg")) throw new SvgException("Expected an SVG root");
            builder = new SvgTreeBuilder(root, options);
        }

        /// Compiles only the selected ancestor chain and subtree, preserving shared definitions.
        public synchronized @Nullable SvgDocument glyph(int id) {
            if (id < 0) throw new IllegalArgumentException("Negative glyph index");
            return builder.glyph(id);
        }
    }

    /// Parses one OpenType glyph with standard limits.
    public static @Nullable SvgDocument parseOpenTypeGlyph(byte[] xmlUtf8, int glyphId) {
        return parseOpenTypeGlyph(xmlUtf8, glyphId, SvgParseOptions.DEFAULT);
    }

    /// Returns null if an indexed document has no matching glyph.
    public static @Nullable SvgDocument parseOpenTypeGlyph(byte[] xmlUtf8, int glyphId, SvgParseOptions options) {
        return new OpenTypeGlyphs(xmlUtf8, options).glyph(glyphId);
    }

    /// Scales directly about the baseline origin, bypassing viewport fitting and clipping.
    public DisplayList toGlyphDisplayList(float scale, SvgRenderOptions options) {
        if (!(scale > 0 && Float.isFinite(scale))) throw new IllegalArgumentException("Invalid glyph scale");
        return DisplayList.record(canvas -> canvas.withTransform(Affine.scale(scale, scale),
                inner -> SvgCanvasRenderer.paintGroup(inner, root, options)));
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
        Affine transform = SvgCanvasRenderer.computeViewportTransform(viewBox, destination, aspectRatio, options.fit());
        canvas.withClip(destination, clipped ->
                clipped.withTransform(transform, inner ->
                        SvgCanvasRenderer.paintGroup(inner, root, options)));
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
}
