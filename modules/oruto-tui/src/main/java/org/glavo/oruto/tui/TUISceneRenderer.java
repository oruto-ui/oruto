package org.glavo.oruto.tui;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.PathClip;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.scene.geometry.LineSegmentSink;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Projects any Oruto {@link Scene} onto a {@link CellBuffer} using Box-Drawing borders,
/// reverse-cmap text decoding, and 2x4 Braille sub-cell path rasterization.
@NotNullByDefault
public final class TUISceneRenderer implements DisplayListSink {
    /// Box-drawing connector bitmask flags.
    private static final int BOX_UP = 1;
    private static final int BOX_DOWN = 2;
    private static final int BOX_LEFT = 4;
    private static final int BOX_RIGHT = 8;

    /// Braille dot bit masks indexed by `[subY][subX]` inside one 2x4 terminal cell.
    private static final int[][] BRAILLE_BITS = {
            {0x01, 0x08},
            {0x02, 0x10},
            {0x04, 0x20},
            {0x40, 0x80}
    };

    /// Integer cell clip rectangle.
    @NotNullByDefault
    private record CellClip(int x0, int y0, int x1, int y1) {
        /// Intersects this clip with another half-open cell rectangle.
        CellClip intersect(int nx0, int ny0, int nx1, int ny1) {
            int ix0 = Math.max(x0, nx0);
            int iy0 = Math.max(y0, ny0);
            int ix1 = Math.min(x1, nx1);
            int iy1 = Math.min(y1, ny1);
            return new CellClip(ix0, iy0, Math.max(ix0, ix1), Math.max(iy0, iy1));
        }

        /// Whether the clip region contains at least one cell.
        boolean isEmpty() {
            return x0 >= x1 || y0 >= y1;
        }
    }

    /// Resolver mapping scene {@link FontResourceId} handles back to immutable {@link FontFace} instances.
    private final Function<FontResourceId, @Nullable FontFace> fontResolver;
    /// Cached reverse character maps per font face (`glyphId -> codepoint`).
    private final Map<FontResourceId, Map<Integer, Integer>> reverseCmaps = new HashMap<>();
    /// Affine transform stack.
    private final Deque<Affine> transforms = new ArrayDeque<>();
    /// Cell clip stack.
    private final Deque<CellClip> clips = new ArrayDeque<>();
    /// Cumulative opacity stack.
    private final Deque<Float> opacities = new ArrayDeque<>();
    /// Target buffer active during {@link #render(Scene, EvaluatedPose, CellBuffer)}.
    private @Nullable CellBuffer target;
    /// Optional composition pose evaluated for the current frame.
    private @Nullable EvaluatedPose activePose;

    /// Creates a scene renderer with an optional font face lookup function.
    public TUISceneRenderer(@Nullable Function<FontResourceId, @Nullable FontFace> fontResolver) {
        this.fontResolver = fontResolver == null ? ignored -> null : fontResolver;
    }

    /// Creates a scene renderer using {@link TUIFont#defaultFace()} for all glyph runs.
    public TUISceneRenderer() {
        this(ignored -> TUIFont.defaultFace());
    }

    /// Clears {@code buffer} to the scene background and replays the entire scene graph into it.
    public void render(Scene scene, CellBuffer buffer) {
        render(scene, null, buffer);
    }

    /// Clears {@code buffer} to the scene background and replays {@code scene} honoring {@code pose}
    /// overrides on animated transforms, layer opacities, and clips.
    public void render(Scene scene, @Nullable EvaluatedPose pose, CellBuffer buffer) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(buffer, "buffer");
        target = buffer;
        activePose = pose;
        transforms.clear();
        clips.clear();
        opacities.clear();
        int bg = CellBuffer.packRGB(scene.backgroundColor());
        int defaultFg = luminance(bg) > 0.55f ? 0x111827 : 0xF3F4F6;
        buffer.clear(defaultFg, bg);
        transforms.push(Affine.IDENTITY);
        clips.push(new CellClip(0, 0, buffer.columns(), buffer.rows()));
        opacities.push(1f);
        try {
            visitNode(scene.root());
        } finally {
            activePose = null;
            target = null;
        }
    }

    /// Traverses one immutable scene node recursively.
    private void visitNode(SceneNode node) {
        switch (node) {
            case GroupNode group -> {
                for (SceneNode child : group.children()) {
                    visitNode(child);
                }
            }
            case TransformNode t -> {
                pushAffine(t.effectiveTransform(activePose));
                try {
                    visitNode(t.child());
                } finally {
                    popTransform();
                }
            }
            case ClipNode c -> {
                if (c.compositionSlot() != 0 && activePose != null) {
                    Rect b = c.effectiveClipBounds(activePose);
                    pushRectClip(b.x(), b.y(), b.width(), b.height());
                } else {
                    pushClipShape(c.clip());
                }
                try {
                    visitNode(c.child());
                } finally {
                    popClip();
                }
            }
            case LayerNode l -> {
                float nextOpacity = currentOpacity() * l.effectiveOpacity(activePose);
                opacities.push(nextOpacity);
                boolean hasBounds = l.spec().bounds() != null;
                if (hasBounds) {
                    Rect b = Objects.requireNonNull(l.spec().bounds());
                    pushRectClip(b.x(), b.y(), b.width(), b.height());
                }
                try {
                    if (nextOpacity > 0.01f) {
                        visitNode(l.child());
                    }
                } finally {
                    if (hasBounds) popClip();
                    opacities.pop();
                }
            }
            case ScrollNode s -> {
                Rect vp = s.viewport();
                pushRectClip(vp.x(), vp.y(), vp.width(), vp.height());
                pushAffine(Affine.translate((float) (vp.x() - s.scrollX()), (float) (vp.y() - s.scrollY())));
                try {
                    visitNode(s.child());
                } finally {
                    popTransform();
                    popClip();
                }
            }
            case DisplayListNode leaf -> {
                var offset = leaf.offset();
                if (offset.x() != 0f || offset.y() != 0f) {
                    pushAffine(Affine.translate(offset.x(), offset.y()));
                    try {
                        leaf.displayList().replay(this);
                    } finally {
                        popTransform();
                    }
                } else {
                    leaf.displayList().replay(this);
                }
            }
        }
    }

    /// Applies one {@link ClipShape} in current local coordinates.
    private void pushClipShape(ClipShape shape) {
        switch (shape) {
            case RectClip r -> pushRectClip(r.rect().x(), r.rect().y(), r.rect().width(), r.rect().height());
            case RoundedRectClip rr -> {
                Rect b = rr.roundedRect().bounds();
                pushRectClip(b.x(), b.y(), b.width(), b.height());
            }
            case PathClip p -> {
                Rect b = p.path().controlBounds();
                pushRectClip(b.x(), b.y(), b.width(), b.height());
            }
        }
    }

    @Override
    public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
        pushAffine(new Affine(m00, m01, m02, m10, m11, m12));
    }

    /// Pushes a concatenated affine transform onto the stack.
    private void pushAffine(Affine local) {
        transforms.push(currentTransform().multiply(local));
    }

    @Override
    public void popTransform() {
        if (transforms.size() > 1) {
            transforms.pop();
        }
    }

    @Override
    public void pushRectClip(float x, float y, float width, float height) {
        CellBuffer buf = Objects.requireNonNull(target);
        Rect world = mapBounds(x, y, width, height);
        int cx0 = Math.clamp((int) Math.floor(world.x() / TUIMetrics.CELL_WIDTH_PX), 0, buf.columns());
        int cy0 = Math.clamp((int) Math.floor(world.y() / TUIMetrics.CELL_HEIGHT_PX), 0, buf.rows());
        int cx1 = Math.clamp((int) Math.ceil(world.maxX() / TUIMetrics.CELL_WIDTH_PX), 0, buf.columns());
        int cy1 = Math.clamp((int) Math.ceil(world.maxY() / TUIMetrics.CELL_HEIGHT_PX), 0, buf.rows());
        clips.push(currentClip().intersect(cx0, cy0, cx1, cy1));
    }

    @Override
    public void pushRoundedRectClip(float x, float y, float width, float height,
                                    float tl, float tr, float br, float bl) {
        pushRectClip(x, y, width, height);
    }

    @Override
    public void pushPathClip(Path path, FillRule fillRule) {
        Rect b = path.controlBounds();
        pushRectClip(b.x(), b.y(), b.width(), b.height());
    }

    @Override
    public void popClip() {
        if (clips.size() > 1) {
            clips.pop();
        }
    }

    @Override
    public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds,
                          float bx, float by, float bw, float bh, float backdropBlurRadius) {
        opacities.push(currentOpacity() * opacity);
        if (hasBounds) {
            pushRectClip(bx, by, bw, bh);
        } else {
            clips.push(currentClip());
        }
    }

    @Override
    public void popLayer() {
        if (clips.size() > 1) clips.pop();
        if (opacities.size() > 1) opacities.pop();
    }

    @Override
    public void fillRect(float x, float y, float width, float height, Brush brush) {
        fillRoundedRect(x, y, width, height, 0f, 0f, 0f, 0f, brush);
    }

    @Override
    public void fillRoundedRect(float x, float y, float width, float height,
                                float tl, float tr, float br, float bl, Brush brush) {
        CellBuffer buf = Objects.requireNonNull(target);
        CellClip clip = currentClip();
        if (clip.isEmpty() || width <= 0f || height <= 0f) return;

        Color color = sampleBrush(brush);
        float alpha = color.alpha() * currentOpacity();
        if (alpha <= 0.01f) return;
        Color effective = Color.of(color.space(), color.c0(), color.c1(), color.c2(), alpha);

        Rect world = mapBounds(x, y, width, height);
        // Thin horizontal/vertical dividers render as crisp box-drawing lines.
        if (world.height() <= 4f && world.width() >= TUIMetrics.CELL_WIDTH_PX) {
            int row = TUIMetrics.rowForY(world.centerY());
            int c0 = Math.max(clip.x0, Math.round(world.x() / TUIMetrics.CELL_WIDTH_PX));
            int c1 = Math.min(clip.x1, Math.round(world.maxX() / TUIMetrics.CELL_WIDTH_PX));
            if (row >= clip.y0 && row < clip.y1) {
                int fg = buf.blendFg(Math.min(c0, buf.columns() - 1), row, effective);
                for (int c = c0; c < c1; c++) {
                    putMergedBox(buf, c, row, BOX_LEFT | BOX_RIGHT, fg, false, false);
                }
            }
            return;
        }
        if (world.width() <= 4f && world.height() >= TUIMetrics.CELL_HEIGHT_PX) {
            int col = TUIMetrics.columnForX(world.centerX());
            int r0 = Math.max(clip.y0, Math.round(world.y() / TUIMetrics.CELL_HEIGHT_PX));
            int r1 = Math.min(clip.y1, Math.round(world.maxY() / TUIMetrics.CELL_HEIGHT_PX));
            if (col >= clip.x0 && col < clip.x1) {
                int fg = buf.blendFg(col, Math.min(r0, buf.rows() - 1), effective);
                for (int r = r0; r < r1; r++) {
                    putMergedBox(buf, col, r, BOX_UP | BOX_DOWN, fg, false, false);
                }
            }
            return;
        }

        int c0 = Math.max(clip.x0, Math.round(world.x() / TUIMetrics.CELL_WIDTH_PX));
        int r0 = Math.max(clip.y0, Math.round(world.y() / TUIMetrics.CELL_HEIGHT_PX));
        int c1 = Math.min(clip.x1, Math.round(world.maxX() / TUIMetrics.CELL_WIDTH_PX));
        int r1 = Math.min(clip.y1, Math.round(world.maxY() / TUIMetrics.CELL_HEIGHT_PX));
        for (int r = r0; r < r1; r++) {
            for (int c = c0; c < c1; c++) {
                buf.blendBg(c, r, effective);
                if (alpha >= 0.99f) {
                    buf.putGlyphKeepColors(c, r, ' ', buf.fgRGB(c, r), 0);
                }
            }
        }
    }

    @Override
    public void strokeRoundedRect(float x, float y, float width, float height,
                                  float tl, float tr, float br, float bl, float strokeWidth, Brush brush) {
        CellBuffer buf = Objects.requireNonNull(target);
        CellClip clip = currentClip();
        if (clip.isEmpty() || width <= 0f || height <= 0f) return;

        Color color = sampleBrush(brush);
        float alpha = color.alpha() * currentOpacity();
        if (alpha <= 0.01f) return;
        Color effective = Color.of(color.space(), color.c0(), color.c1(), color.c2(), alpha);

        Rect world = mapBounds(x, y, width, height);
        int c0 = Math.round(world.x() / TUIMetrics.CELL_WIDTH_PX);
        int r0 = Math.round(world.y() / TUIMetrics.CELL_HEIGHT_PX);
        int c1 = Math.round(world.maxX() / TUIMetrics.CELL_WIDTH_PX) - 1;
        int r1 = Math.round(world.maxY() / TUIMetrics.CELL_HEIGHT_PX) - 1;
        if (c1 < c0) c1 = c0;
        if (r1 < r0) r1 = r0;

        boolean heavy = strokeWidth >= 2f;
        boolean rounded = !heavy && (tl > 0.5f || tr > 0.5f || br > 0.5f || bl > 0.5f);

        for (int c = c0; c <= c1; c++) {
            drawBoxCell(buf, clip, c, r0, boxMaskForRect(c, r0, c0, r0, c1, r1), effective, rounded, heavy);
            if (r1 != r0) {
                drawBoxCell(buf, clip, c, r1, boxMaskForRect(c, r1, c0, r0, c1, r1), effective, rounded, heavy);
            }
        }
        for (int r = r0 + 1; r < r1; r++) {
            drawBoxCell(buf, clip, c0, r, BOX_UP | BOX_DOWN, effective, rounded, heavy);
            if (c1 != c0) {
                drawBoxCell(buf, clip, c1, r, BOX_UP | BOX_DOWN, effective, rounded, heavy);
            }
        }
    }

    @Override
    public void drawShadow(float x, float y, float width, float height,
                           float tl, float tr, float br, float bl,
                           float offsetX, float offsetY, float blurRadius, float spreadRadius,
                           Color color, boolean inset) {
        // Shadows are intentionally suppressed in terminal cell grids to keep borders crisp.
    }

    @Override
    public void fillPath(Path path, FillRule fillRule, Brush brush) {
        rasterizePathBraille(path, brush);
    }

    @Override
    public void strokePath(Path path, Stroke stroke, Brush brush) {
        rasterizePathBraille(path, brush);
    }

    @Override
    public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                          boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                          ImageSampling sampling, float opacity) {
        // Placeholder block tint for images on text-only terminal cells.
        fillRect(dstX, dstY, dstW, dstH, Brush.solid(Color.srgb(0.35f, 0.4f, 0.5f, 0.35f * opacity)));
    }

    @Override
    public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
        CellBuffer buf = Objects.requireNonNull(target);
        CellClip clip = currentClip();
        if (clip.isEmpty() || run.isEmpty()) return;

        Color color = sampleBrush(brush);
        float alpha = color.alpha() * currentOpacity();
        if (alpha <= 0.01f) return;
        Color effective = Color.of(color.space(), color.c0(), color.c1(), color.c2(), alpha);

        @Nullable FontFace face = fontResolver.apply(run.fontId());
        boolean isTuiFont = face == TUIFont.defaultFace();
        @Nullable Map<Integer, Integer> cmap = isTuiFont ? null : lookupReverseCmap(run.fontId(), face, run);

        Affine xf = currentTransform();
        int attr = run.syntheticBold() ? CellBuffer.ATTR_BOLD : 0;
        if (Math.abs(run.syntheticObliqueSkew()) > 0.01f) {
            attr |= CellBuffer.ATTR_ITALIC;
        }

        int prevRow = -1;
        int nextMinCol = -1;
        for (int i = 0; i < run.glyphCount(); i++) {
            int gid = run.glyphId(i);
            int cp = isTuiFont
                    ? TUIFont.codepointForGlyph(gid)
                    : (cmap == null ? -1 : cmap.getOrDefault(gid, -1));
            if (cp <= 0) {
                continue;
            }
            float gx = x + run.xOffset(i);
            // Offset upward slightly from baseline to locate the containing terminal row reliably.
            float gy = y + run.yOffset(i) - run.fontSize() * 0.35f;
            float wx = xf.m00() * gx + xf.m01() * gy + xf.m02();
            float wy = xf.m10() * gx + xf.m11() * gy + xf.m12();
            int col = TUIMetrics.columnForX(wx + 0.5f);
            int row = TUIMetrics.rowForY(wy);
            if (!run.verticalLayout() && row == prevRow && col < nextMinCol) {
                col = nextMinCol;
            }
            int w = TerminalCharWidth.cellWidth(cp);
            if (w == 0) continue;
            if (row < clip.y0 || row >= clip.y1 || col < clip.x0 || col + w > clip.x1) {
                continue;
            }
            int fg = buf.blendFg(col, row, effective);
            buf.putChar(col, row, cp, fg, buf.bgRGB(col, row), attr);
            prevRow = row;
            nextMinCol = col + w;
        }
    }

    @Override
    public void drawDisplayList(DisplayList child) {
        child.replay(this);
    }

    @Override
    public void drawTriangleMesh(TriangleMesh mesh) {
        // 3D triangle meshes are unsupported in text-only terminal cells.
    }

    @Override
    public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec) {
        fillRect(bounds.bounds().x(), bounds.bounds().y(),
                bounds.bounds().width(), bounds.bounds().height(),
                Brush.solid(Color.srgb(0.5f, 0.6f, 0.7f, 0.15f)));
    }

    @Override
    public void drawExternalSurface(org.glavo.oruto.base.resource.ExternalSurfaceId id, long revision,
                                    Rect destination, ImageSampling sampling, float opacity) {
        strokeRoundedRect(destination.x(), destination.y(), destination.width(), destination.height(),
                0f, 0f, 0f, 0f, 1f, Brush.solid(Color.srgb(0.45f, 0.55f, 0.7f, opacity)));
    }

    /// Rasterizes a path onto a `(cols * 2) x (rows * 4)` virtual sub-pixel grid using Braille characters.
    private void rasterizePathBraille(Path path, Brush brush) {
        CellBuffer buf = Objects.requireNonNull(target);
        CellClip clip = currentClip();
        if (clip.isEmpty()) return;

        Color color = sampleBrush(brush);
        float alpha = color.alpha() * currentOpacity();
        if (alpha <= 0.01f) return;
        Color effective = Color.of(color.space(), color.c0(), color.c1(), color.c2(), alpha);

        Rect b = path.controlBounds();
        Rect worldBounds = mapBounds(b.x(), b.y(), b.width(), b.height());
        int c0 = Math.max(clip.x0, (int) Math.floor(worldBounds.x() / TUIMetrics.CELL_WIDTH_PX) - 1);
        int r0 = Math.max(clip.y0, (int) Math.floor(worldBounds.y() / TUIMetrics.CELL_HEIGHT_PX) - 1);
        int c1 = Math.min(clip.x1, (int) Math.ceil(worldBounds.maxX() / TUIMetrics.CELL_WIDTH_PX) + 1);
        int r1 = Math.min(clip.y1, (int) Math.ceil(worldBounds.maxY() / TUIMetrics.CELL_HEIGHT_PX) + 1);
        if (c0 >= c1 || r0 >= r1) return;

        int gridW = c1 - c0;
        int gridH = r1 - r0;
        int[] masks = new int[gridW * gridH];
        float subScaleX = 2f / TUIMetrics.CELL_WIDTH_PX;
        float subScaleY = 4f / TUIMetrics.CELL_HEIGHT_PX;

        PathFlattener.flatten(path, currentTransform(), 1.5f, false, new LineSegmentSink() {
            @Override
            public void beginContour(float x, float y) {}

            @Override
            public void accept(float x0, float y0, float x1, float y1) {
                float sx0 = x0 * subScaleX - c0 * 2;
                float sy0 = y0 * subScaleY - r0 * 4;
                float sx1 = x1 * subScaleX - c0 * 2;
                float sy1 = y1 * subScaleY - r0 * 4;
                plotLine(sx0, sy0, sx1, sy1);
            }

            @Override
            public void endContour(boolean closed) {}

            private void plotLine(float x0, float y0, float x1, float y1) {
                int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))));
                int maxPx = gridW * 2;
                int maxPy = gridH * 4;
                for (int i = 0; i <= steps; i++) {
                    float t = i / (float) steps;
                    int px = Math.round(x0 + (x1 - x0) * t);
                    int py = Math.round(y0 + (y1 - y0) * t);
                    if (px < 0 || py < 0 || px >= maxPx || py >= maxPy) continue;
                    int cellIdx = (py / 4) * gridW + (px / 2);
                    masks[cellIdx] |= BRAILLE_BITS[py & 3][px & 1];
                }
            }
        });

        for (int gy = 0; gy < gridH; gy++) {
            for (int gx = 0; gx < gridW; gx++) {
                int dotMask = masks[gy * gridW + gx];
                if (dotMask == 0) continue;
                int col = c0 + gx;
                int row = r0 + gy;
                int existing = buf.codepoint(col, row);
                int combined = (existing >= 0x2800 && existing <= 0x28FF)
                        ? (existing | dotMask)
                        : (0x2800 | dotMask);
                int fg = buf.blendFg(col, row, effective);
                buf.putChar(col, row, combined, fg, buf.bgRGB(col, row), 0);
            }
        }
    }

    /// Resolves and caches a reverse glyph-ID-to-codepoint map for non-synthetic fonts.
    private @Nullable Map<Integer, Integer> lookupReverseCmap(FontResourceId id, @Nullable FontFace face, GlyphRun run) {
        if (face == null) return null;
        var existing = reverseCmaps.get(id);
        var missing = new HashSet<Integer>();
        for (int i = 0; i < run.glyphCount(); i++) {
            int gid = run.glyphId(i);
            if (gid > 0 && (existing == null || !existing.containsKey(gid))) {
                missing.add(gid);
            }
        }
        if (missing.isEmpty()) {
            return existing;
        }
        var merged = existing == null ? new HashMap<Integer, Integer>() : new HashMap<>(existing);
        merged.putAll(face.unicodeMappingsForGlyphs(missing));
        reverseCmaps.put(id, merged);
        return merged;
    }

    /// Draws one box-drawing cell when inside {@code clip}, merging junctions with existing lines.
    private static void drawBoxCell(CellBuffer buf, CellClip clip, int col, int row,
                                    int mask, Color effective, boolean rounded, boolean heavy) {
        if (col < clip.x0 || col >= clip.x1 || row < clip.y0 || row >= clip.y1) return;
        int fg = buf.blendFg(col, row, effective);
        putMergedBox(buf, col, row, mask, fg, rounded, heavy);
    }

    /// Computes connector bitmask for a perimeter cell of an axis-aligned rectangle.
    private static int boxMaskForRect(int col, int row, int c0, int r0, int c1, int r1) {
        int mask = 0;
        if (row == r0 && col > c0) mask |= BOX_LEFT;
        if (row == r0 && col < c1) mask |= BOX_RIGHT;
        if (row == r1 && col > c0) mask |= BOX_LEFT;
        if (row == r1 && col < c1) mask |= BOX_RIGHT;
        if (col == c0 && row > r0) mask |= BOX_UP;
        if (col == c0 && row < r1) mask |= BOX_DOWN;
        if (col == c1 && row > r0) mask |= BOX_UP;
        if (col == c1 && row < r1) mask |= BOX_DOWN;
        if (mask == 0) mask = BOX_LEFT | BOX_RIGHT;
        return mask;
    }

    /// Writes a box-drawing glyph merged with any existing box glyph at `(col, row)`.
    private static void putMergedBox(CellBuffer buf, int col, int row, int newMask, int fg,
                                     boolean rounded, boolean heavy) {
        int existingMask = boxMaskForChar(buf.codepoint(col, row));
        int merged = existingMask | newMask;
        // Preserve rounded corners only when not merging into a T-junction or cross.
        boolean useRounded = rounded && existingMask == 0;
        int glyph = charForBoxMask(merged, useRounded, heavy);
        buf.putGlyphKeepColors(col, row, glyph, fg, 0);
    }

    /// Decodes a box-drawing Unicode character into its connector bitmask, or `0` otherwise.
    private static int boxMaskForChar(int cp) {
        return switch (cp) {
            case '─', '━' -> BOX_LEFT | BOX_RIGHT;
            case '│', '┃' -> BOX_UP | BOX_DOWN;
            case '┌', '╭', '┏' -> BOX_DOWN | BOX_RIGHT;
            case '┐', '╮', '┓' -> BOX_DOWN | BOX_LEFT;
            case '└', '╰', '┗' -> BOX_UP | BOX_RIGHT;
            case '┘', '╯', '┛' -> BOX_UP | BOX_LEFT;
            case '├', '┣' -> BOX_UP | BOX_DOWN | BOX_RIGHT;
            case '┤', '┫' -> BOX_UP | BOX_DOWN | BOX_LEFT;
            case '┬', '┳' -> BOX_DOWN | BOX_LEFT | BOX_RIGHT;
            case '┴', '┻' -> BOX_UP | BOX_LEFT | BOX_RIGHT;
            case '┼', '╋' -> BOX_UP | BOX_DOWN | BOX_LEFT | BOX_RIGHT;
            default -> 0;
        };
    }

    /// Maps a connector bitmask back to its corresponding Unicode Box Drawing character.
    private static int charForBoxMask(int mask, boolean rounded, boolean heavy) {
        if (heavy) {
            return switch (mask) {
                case BOX_LEFT | BOX_RIGHT, BOX_LEFT, BOX_RIGHT -> '━';
                case BOX_UP | BOX_DOWN, BOX_UP, BOX_DOWN -> '┃';
                case BOX_DOWN | BOX_RIGHT -> '┏';
                case BOX_DOWN | BOX_LEFT -> '┓';
                case BOX_UP | BOX_RIGHT -> '┗';
                case BOX_UP | BOX_LEFT -> '┛';
                case BOX_UP | BOX_DOWN | BOX_RIGHT -> '┣';
                case BOX_UP | BOX_DOWN | BOX_LEFT -> '┫';
                case BOX_DOWN | BOX_LEFT | BOX_RIGHT -> '┳';
                case BOX_UP | BOX_LEFT | BOX_RIGHT -> '┻';
                case BOX_UP | BOX_DOWN | BOX_LEFT | BOX_RIGHT -> '╋';
                default -> '━';
            };
        }
        return switch (mask) {
            case BOX_LEFT | BOX_RIGHT, BOX_LEFT, BOX_RIGHT -> '─';
            case BOX_UP | BOX_DOWN, BOX_UP, BOX_DOWN -> '│';
            case BOX_DOWN | BOX_RIGHT -> rounded ? '╭' : '┌';
            case BOX_DOWN | BOX_LEFT -> rounded ? '╮' : '┐';
            case BOX_UP | BOX_RIGHT -> rounded ? '╰' : '└';
            case BOX_UP | BOX_LEFT -> rounded ? '╯' : '┘';
            case BOX_UP | BOX_DOWN | BOX_RIGHT -> '├';
            case BOX_UP | BOX_DOWN | BOX_LEFT -> '┤';
            case BOX_DOWN | BOX_LEFT | BOX_RIGHT -> '┬';
            case BOX_UP | BOX_LEFT | BOX_RIGHT -> '┴';
            case BOX_UP | BOX_DOWN | BOX_LEFT | BOX_RIGHT -> '┼';
            default -> '─';
        };
    }

    /// Samples a representative solid color from any brush type.
    private static Color sampleBrush(Brush brush) {
        return switch (brush) {
            case SolidBrush s -> s.color();
            case LinearGradient lg -> lg.stops().getFirst().color();
            case RadialGradient rg -> rg.stops().getFirst().color();
        };
    }

    /// Transforms an axis-aligned rectangle through the current affine matrix and computes its bounding box.
    private Rect mapBounds(float x, float y, float width, float height) {
        Affine m = currentTransform();
        float x0 = m.m00() * x + m.m01() * y + m.m02();
        float y0 = m.m10() * x + m.m11() * y + m.m12();
        float x1 = m.m00() * (x + width) + m.m01() * y + m.m02();
        float y1 = m.m10() * (x + width) + m.m11() * y + m.m12();
        float x2 = m.m00() * x + m.m01() * (y + height) + m.m02();
        float y2 = m.m10() * x + m.m11() * (y + height) + m.m12();
        float x3 = m.m00() * (x + width) + m.m01() * (y + height) + m.m02();
        float y3 = m.m10() * (x + width) + m.m11() * (y + height) + m.m12();
        float minX = Math.min(Math.min(x0, x1), Math.min(x2, x3));
        float maxX = Math.max(Math.max(x0, x1), Math.max(x2, x3));
        float minY = Math.min(Math.min(y0, y1), Math.min(y2, y3));
        float maxY = Math.max(Math.max(y0, y1), Math.max(y2, y3));
        return Rect.ofLTRB(minX, minY, maxX, maxY);
    }

    /// Computes relative perceptual luminance of a packed RGB color.
    private static float luminance(int rgb) {
        float r = ((rgb >>> 16) & 0xFF) / 255f;
        float g = ((rgb >>> 8) & 0xFF) / 255f;
        float b = (rgb & 0xFF) / 255f;
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }

    /// Active transform at top of stack.
    private Affine currentTransform() {
        return Objects.requireNonNull(transforms.peek());
    }

    /// Active clip at top of stack.
    private CellClip currentClip() {
        return Objects.requireNonNull(clips.peek());
    }

    /// Renders compact inverted-color `[KEY]` KeyTip badges onto a terminal buffer when active.
    public void renderKeyTips(java.util.List<org.glavo.oruto.core.input.KeyTipEntry> tips,
                              float cellWidth, float cellHeight, CellBuffer buffer) {
        Objects.requireNonNull(tips, "tips");
        Objects.requireNonNull(buffer, "buffer");
        if (tips.isEmpty() || !(cellWidth > 0f) || !(cellHeight > 0f)) return;
        for (var entry : tips) {
            if (!entry.matchesPrefix()) continue;
            String badge = "[" + entry.sequence() + "]";
            int col = Math.clamp(Math.round(entry.anchorWorldBounds().x() / cellWidth),
                    0, Math.max(0, buffer.columns() - badge.length()));
            int row = Math.clamp(Math.round(entry.anchorWorldBounds().y() / cellHeight),
                    0, Math.max(0, buffer.rows() - 1));
            buffer.putText(col, row, badge, 0x111827, 0xFACC15, CellBuffer.ATTR_BOLD);
        }
    }

    /// Active opacity multiplier at top of stack.
    private float currentOpacity() {
        return Objects.requireNonNull(opacities.peek());
    }
}
