package org.glavo.oruto.svg;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.svg.SVGColorParser.ColorValue;
import org.glavo.oruto.svg.XMLParser.XMLElement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.svg.SVGDocument.*;
import org.glavo.oruto.svg.SVGStyleCascade.InheritedState;
import static org.glavo.oruto.svg.SVGStyleCascade.parseBlendMode;

/// Compiles XML geometry and bounded local references into an immutable document.
@NotNullByDefault
final class SVGTreeBuilder {
    /// Parsed XML root element.
    private final XMLElement xmlRoot;
    /// Parsing limits and DPI.
    final SVGParseOptions options;
    /// Resolves styles and paint references for this document.
    private final SVGStyleCascade styles;
    /// All elements indexed by `id`.
    private final Map<String, XMLElement> idIndex = new HashMap<>();
    /// Active `<use>` resolution stack to detect cycles cleanly.
    private final List<String> useStack = new ArrayList<>();
    /// Resolved document `viewBox` used for percentage lengths.
    private Rect viewBox = new Rect(0, 0, 300, 150);
    /// Normalized diagonal reference for percentage radii and strokes.
    float diagRef = (float) (Math.hypot(300, 150) / Math.sqrt(2.0));
    /// Total compiled nodes.
    private int nodeCount;

    /// Increments the compiled node count and enforces {@link SVGParseOptions#maxNodes()}.
    private void countNode() {
        if (++nodeCount > options.maxNodes()) {
            throw new SVGException("Compiled SVG node count exceeds limit of " + options.maxNodes());
        }
    }

    /// Creates a compiler for the given root `<svg>` element.
    SVGTreeBuilder(XMLElement xmlRoot, SVGParseOptions options) {
        this.xmlRoot = xmlRoot;
        this.options = options;
        this.styles = new SVGStyleCascade(this, CSSStylesheet.parseFromTree(xmlRoot));
        indexIds(xmlRoot);
    }

    /// Recursively records all `id` attributes across the document.
    private void indexIds(XMLElement element) {
        @Nullable String id = element.attr("id");
        if (id != null && !id.isEmpty()) {
            idIndex.putIfAbsent(id, element);
        }
        for (XMLElement child : element.children()) {
            indexIds(child);
        }
    }

    /// Child to retain at each ancestor of the selected glyph.
    private final Map<XMLElement, XMLElement> selected = new java.util.IdentityHashMap<>();

    /// Builds an ancestor path without pruning CSS, gradient, clip or use reference targets.
    private boolean select(XMLElement node, XMLElement target) {
        if (node == target) return true;
        for (var child : node.children()) {
            if (select(child, target)) {
                selected.put(node, child);
                return true;
            }
        }
        return false;
    }

    /// Unindexed documents represent a single root glyph.
    @Nullable SVGDocument glyph(int id) {
        selected.clear();
        nodeCount = 0;
        styles.usesCurrentColor = false;
        useStack.clear();
        @Nullable var target = idIndex.get("glyph" + id);
        if (target == null) {
            for (String key : idIndex.keySet())
                if (key.startsWith("glyph") && key.length() > 5 && key.substring(5).chars().allMatch(Character::isDigit))
                    return null;
        } else select(xmlRoot, target);
        return compile();
    }

    /// Compiles the full document.
    SVGDocument compile() {
        @Nullable Rect viewBox = parseViewBox(xmlRoot.attr("viewBox"));
        float dpi = options.defaultDPI();
        @Nullable Float attrW = parseLength(xmlRoot.attr("width"), viewBox != null ? viewBox.width() : 0f, dpi);
        @Nullable Float attrH = parseLength(xmlRoot.attr("height"), viewBox != null ? viewBox.height() : 0f, dpi);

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
        SVGGroup rootGroup = compileGroup(xmlRoot, InheritedState.INITIAL, Affine.IDENTITY, 0);
        return new SVGDocument(new Size(width, height), finalViewBox, aspectRatio,
                rootGroup, styles.usesCurrentColor, nodeCount);
    }

    /// Compiles a container element (`<svg>`, `<g>`, `<symbol>`) into an {@link SVGGroup}.
    private SVGGroup compileGroup(XMLElement element, InheritedState parent, Affine extraTransform, int useDepth) {
        countNode();
        var props = styles.resolveProps(element);
        InheritedState state = styles.deriveState(props, parent);
        float opacity = clampOpacity(props.get("opacity"));
        BlendMode blend = parseBlendMode(props.get("mix-blend-mode"));
        Affine tx = extraTransform.multiply(SVGTransformParser.parse(element.attr("transform")));
        @Nullable ClipDef clip = resolveClipPath(props.get("clip-path"));

        var children = new ArrayList<SVGNode>();
        Rect objectBounds = Rect.EMPTY;
        for (XMLElement child : element.children()) {
            if (useDepth == 0 && selected.containsKey(element) && selected.get(element) != child) continue;
            @Nullable SVGNode node = compileNode(child, state, useDepth);
            if (node != null) {
                children.add(node);
                Rect childBounds = switch (node) {
                    case SVGGroup g -> g.objectBounds().isEmpty() ? Rect.EMPTY
                            : g.transform().isIdentity() ? g.objectBounds()
                            : g.transform().transformBounds(g.objectBounds());
                    case SVGShape s -> s.objectBounds().isEmpty() ? Rect.EMPTY
                            : s.transform().isIdentity() ? s.objectBounds()
                            : s.transform().transformBounds(s.objectBounds());
                };
                if (!childBounds.isEmpty()) {
                    objectBounds = objectBounds.isEmpty() ? childBounds : objectBounds.union(childBounds);
                }
            }
        }
        return new SVGGroup(objectBounds, tx, opacity, blend, clip, List.copyOf(children));
    }

    /// Compiles any SVG element, returning `null` for non-rendering or hidden elements.
    private @Nullable SVGNode compileNode(XMLElement element, InheritedState parent, int useDepth) {
        String tag = element.tag();
        switch (tag) {
            case "defs", "style", "title", "desc", "metadata", "clipPath",
                 "linearGradient", "radialGradient", "symbol", "filter", "mask", "pattern" -> {
                return null;
            }
            default -> {}
        }
        var props = styles.resolveProps(element);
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
    private @Nullable SVGNode compileUse(
            XMLElement element, InheritedState parent, Map<String, String> props, int useDepth) {
        if (useDepth >= options.maxUseDepth()) {
            throw new SVGException("<use> recursion depth exceeds limit of " + options.maxUseDepth());
        }
        @Nullable String href = element.attr("href", "xlink:href");
        @Nullable String id = extractFragmentId(href);
        if (id == null) {
            return null;
        }
        if (useStack.contains(id)) {
            throw new SVGException("Cyclic <use> reference detected for #" + id);
        }
        @Nullable XMLElement target = idIndex.get(id);
        if (target == null) {
            return null;
        }
        float x = parseFloatOr(element.attr("x"), 0f, viewBox.width());
        float y = parseFloatOr(element.attr("y"), 0f, viewBox.height());
        Affine tx = SVGTransformParser.parse(element.attr("transform")).multiply(Affine.translate(x, y));
        InheritedState state = styles.deriveState(props, parent);
        float opacity = clampOpacity(props.get("opacity"));
        BlendMode blend = parseBlendMode(props.get("mix-blend-mode"));
        @Nullable ClipDef clip = resolveClipPath(props.get("clip-path"));

        useStack.add(id);
        try {
            @Nullable SVGNode resolved;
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
                case SVGGroup g -> g.objectBounds().isEmpty() ? Rect.EMPTY
                        : g.transform().isIdentity() ? g.objectBounds()
                        : g.transform().transformBounds(g.objectBounds());
                case SVGShape s -> s.objectBounds().isEmpty() ? Rect.EMPTY
                        : s.transform().isIdentity() ? s.objectBounds()
                        : s.transform().transformBounds(s.objectBounds());
            };
            return new SVGGroup(childBounds, tx, opacity, blend, clip, List.of(resolved));
        } finally {
            useStack.remove(useStack.size() - 1);
        }
    }

    /// Compiles one basic shape or `<path>` element into an {@link SVGShape}.
    private @Nullable SVGShape compileShape(
            XMLElement element, InheritedState parent, Map<String, String> props) {
        InheritedState state = styles.deriveState(props, parent);
        if (!state.visible()) {
            return null;
        }
        Path path = buildShapePath(element);
        if (path.isEmpty()) {
            return null;
        }
        countNode();
        Rect bounds = path.controlBounds();
        Affine tx = SVGTransformParser.parse(element.attr("transform"));
        float opacity = clampOpacity(props.get("opacity"));
        BlendMode blend = parseBlendMode(props.get("mix-blend-mode"));
        @Nullable ClipDef clip = resolveClipPath(props.get("clip-path"));

        @Nullable Stroke strokeStyle = null;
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
        return new SVGShape(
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
    private Path buildShapePath(XMLElement el) {
        return switch (el.tag()) {
            case "path" -> SVGPathParser.parse(el.attr("d"));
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
    private Path buildRect(XMLElement el) {
        float x = parseFloatOr(el.attr("x"), 0f, viewBox.width());
        float y = parseFloatOr(el.attr("y"), 0f, viewBox.height());
        float w = parseFloatOr(el.attr("width"), 0f, viewBox.width());
        float h = parseFloatOr(el.attr("height"), 0f, viewBox.height());
        if (w <= 0f || h <= 0f) {
            return Path.EMPTY;
        }
        @Nullable String rxAttr = el.attr("rx");
        @Nullable String ryAttr = el.attr("ry");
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
    private Path buildEllipse(XMLElement el) {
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

    /// Resolves a `<clipPath>` element referenced via `url(#id)`.
    private @Nullable ClipDef resolveClipPath(@Nullable String clipAttr) {
        if (clipAttr == null || clipAttr.equalsIgnoreCase("none")) {
            return null;
        }
        @Nullable String id = extractURLId(clipAttr);
        if (id == null) {
            return null;
        }
        @Nullable XMLElement el = idIndex.get(id);
        if (el == null || !el.tag().equals("clipPath")) {
            return null;
        }
        boolean bbox = "objectBoundingBox".equalsIgnoreCase(el.attr("clipPathUnits"));
        Affine tx = SVGTransformParser.parse(el.attr("transform"));
        FillRule rule = "evenodd".equalsIgnoreCase(el.attr("clip-rule"))
                ? FillRule.EVEN_ODD : FillRule.NON_ZERO;
        var paths = new ArrayList<Path>();
        for (XMLElement child : el.children()) {
            Path p = buildShapePath(child);
            if (!p.isEmpty()) {
                Affine childTx = SVGTransformParser.parse(child.attr("transform"));
                paths.add(childTx.isIdentity() ? p : p.transformed(childTx));
            }
        }
        @Unmodifiable List<Path> immutablePaths = List.copyOf(paths);
        @Nullable Path staticPath = (!bbox && !immutablePaths.isEmpty()) ? SVGCanvasRenderer.combinePaths(immutablePaths, tx) : null;
        return new ClipDef(immutablePaths, staticPath, rule, bbox, tx);
    }

    /// Resolves `<linearGradient>` or `<radialGradient>` including `href`/`xlink:href` inheritance.
    @Nullable GradientDef resolveGradient(String id, int depth) {
        if (depth > options.maxUseDepth()) {
            return null;
        }
        @Nullable XMLElement el = idIndex.get(id);
        if (el == null) {
            return null;
        }
        boolean isLinear = el.tag().equals("linearGradient");
        boolean isRadial = el.tag().equals("radialGradient");
        if (!isLinear && !isRadial) {
            return null;
        }
        @Nullable GradientDef inherited = null;
        @Nullable String href = el.attr("href", "xlink:href");
        @Nullable String refId = extractFragmentId(href);
        if (refId != null && !refId.equals(id)) {
            inherited = resolveGradient(refId, depth + 1);
        }

        boolean bbox = el.attr("gradientUnits") != null
                ? !"userSpaceOnUse".equalsIgnoreCase(el.attr("gradientUnits"))
                : (inherited == null || inherited.objectBoundingBox());

        GradientSpread spread = inherited != null ? inherited.spread() : GradientSpread.CLAMP;
        @Nullable String spreadAttr = el.attr("spreadMethod");
        if (spreadAttr != null) {
            spread = switch (spreadAttr.trim().toLowerCase(Locale.ROOT)) {
                case "reflect" -> GradientSpread.REFLECT;
                case "repeat" -> GradientSpread.REPEAT;
                default -> GradientSpread.CLAMP;
            };
        }

        Affine tx = el.attr("gradientTransform") != null
                ? SVGTransformParser.parse(el.attr("gradientTransform"))
                : (inherited != null ? inherited.transform() : Affine.IDENTITY);

        float x1 = parseCoord(el.attr("x1"), inherited != null ? inherited.x1() : 0f, bbox, viewBox.width());
        float y1 = parseCoord(el.attr("y1"), inherited != null ? inherited.y1() : 0f, bbox, viewBox.height());
        float x2 = parseCoord(el.attr("x2"), inherited != null ? inherited.x2() : 1f, bbox, viewBox.width());
        float y2 = parseCoord(el.attr("y2"), inherited != null ? inherited.y2() : 0f, bbox, viewBox.height());
        float cx = parseCoord(el.attr("cx"), inherited != null ? inherited.cx() : 0.5f, bbox, viewBox.width());
        float cy = parseCoord(el.attr("cy"), inherited != null ? inherited.cy() : 0.5f, bbox, viewBox.height());
        float r = parseCoord(el.attr("r"), inherited != null ? inherited.r() : 0.5f, bbox, diagRef);

        var stops = new ArrayList<StopDef>();
        for (XMLElement child : el.children()) {
            if (!child.tag().equals("stop")) {
                continue;
            }
            var stopProps = styles.resolveProps(child);
            float offset = parsePercentOrFloat(stopProps.get("offset"), 0f);
            @Nullable String colorStr = stopProps.get("stop-color");
            Color color = Color.BLACK;
            ColorValue.@Nullable Palette palette = null;
            boolean usesCurr = false;
            if (colorStr != null) {
                @Nullable ColorValue cv = SVGColorParser.parse(colorStr);
                if (cv instanceof ColorValue.Palette p) {
                    palette = p;
                    styles.usesCurrentColor = true;
                } else if (cv instanceof ColorValue.Solid solid) {
                    color = solid.color();
                } else if (cv instanceof ColorValue.CurrentColor) {
                    usesCurr = true;
                    styles.usesCurrentColor = true;
                }
            }
            float opacity = clampOpacity(stopProps.get("stop-opacity"));
            stops.add(new StopDef(offset, color, usesCurr, opacity, palette));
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
        @Nullable Float len = parseLength(raw, userRef, options.defaultDPI());
        return len != null ? len : fallback;
    }

    /// Parses a single length using document DPI and optional percentage reference, or returns `fallback`.
    float parseFloatOr(@Nullable String raw, float fallback, float reference) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        @Nullable Float parsed = parseLength(raw, reference, options.defaultDPI());
        return parsed != null && Float.isFinite(parsed) ? parsed : fallback;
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

    /// Extracts the fragment ID from `url(#id)`.
    static @Nullable String extractURLId(String raw) {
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
    static @Nullable Float parseLength(@Nullable String raw, float reference, float dpi) {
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
    static float clampOpacity(@Nullable String raw) {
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
    static float[] parseFloatList(String raw) {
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
                throw new SVGException("Invalid number '" + tokens[i] + "' in numeric list", ex);
            }
            if (!Float.isFinite(v)) {
                throw new SVGException("Non-finite number '" + tokens[i] + "' in numeric list");
            }
            arr[i] = v;
        }
        return arr;
    }
}
