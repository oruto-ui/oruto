package org.glavo.oruto.devtools.ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Lightweight coarse-grid overdraw and layer/clip/cache-boundary analyzer for published {@link Scene}s.
@NotNullByDefault
public final class OverdrawAnalyzer {
    /// Logical edge length of each heatmap cell (`16dp` keeps 1080p under 16 KiB).
    public static final int DEFAULT_CELL_SIZE = 16;

    /// Classification of outlined scene boundary nodes.
    @NotNullByDefault
    public enum BoundaryKind {
        /// Isolated layer without static-subtree raster caching.
        LAYER,
        /// Isolated layer opting into {@link RasterCachePolicy#STATIC_SUBTREE}.
        STATIC_SUBTREE_LAYER,
        /// Clipping boundary node.
        CLIP,
        /// Scroll viewport node.
        SCROLL
    }

    /// World-space bounding box of one scene layer, clip, or scroll node.
    @NotNullByDefault
    public record LayerBoundary(BoundaryKind kind, Rect bounds) {}

    /// Immutable analysis result consumed by {@link DevToolsOverlayPainter} and diagnostic tests.
    @NotNullByDefault
    public record Result(
            int cellSize,
            int cols,
            int rows,
            int[] counts,
            float averageOverdraw,
            int maxOverdraw,
            @Unmodifiable List<LayerBoundary> boundaries) {
        /// Returns the recorded draw count at grid cell `(col, row)`.
        public int countAt(int col, int row) {
            if (col < 0 || row < 0 || col >= cols || row >= rows) return 0;
            return counts[row * cols + col];
        }
    }

    /// Utility analyzer only.
    private OverdrawAnalyzer() {}

    /// Analyzes {@code scene} across {@code area} using {@link #DEFAULT_CELL_SIZE}-logical-pixel cells.
    public static Result analyze(Scene scene, Rect area) {
        return analyze(scene, area, DEFAULT_CELL_SIZE, true, true);
    }

    /// Analyzes {@code scene} across {@code area} computing only the requested diagnostics.
    public static Result analyze(
            Scene scene,
            Rect area,
            int cellSize,
            boolean computeOverdraw,
            boolean computeBoundaries) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(area, "area");
        if (cellSize <= 0) throw new IllegalArgumentException("cellSize must be > 0");
        if (area.isEmpty() || (!computeOverdraw && !computeBoundaries)) {
            return new Result(cellSize, 0, 0, new int[0], 0f, 0, List.of());
        }
        int cols = Math.max(1, (int) Math.ceil(area.width() / cellSize));
        int rows = Math.max(1, (int) Math.ceil(area.height() / cellSize));
        int[] counts = computeOverdraw ? new int[cols * rows] : new int[0];
        var boundaries = computeBoundaries ? new ArrayList<LayerBoundary>() : List.<LayerBoundary>of();
        var collector = new Collector(area, cellSize, cols, rows, counts, boundaries, computeOverdraw, computeBoundaries);
        collector.visit(scene.root());

        float avg = 0f;
        int max = 0;
        if (computeOverdraw && counts.length > 0) {
            long sum = 0;
            int covered = 0;
            for (int c : counts) {
                if (c > 0) {
                    sum += c;
                    covered++;
                    if (c > max) max = c;
                }
            }
            avg = covered == 0 ? 0f : (float) sum / covered;
        }
        return new Result(cellSize, cols, rows, counts, avg, max,
                computeBoundaries ? List.copyOf(boundaries) : List.of());
    }

    /// Walks scene nodes and replays display lists into the coarse overdraw grid and boundary list.
    @NotNullByDefault
    private static final class Collector implements DisplayListSink {
        /// Viewport origin/extent limiting recorded coverage.
        private final Rect area;
        /// Grid cell edge in logical pixels.
        private final int cellSize, cols, rows;
        /// Accumulated draw counts per cell.
        private final int[] counts;
        /// Collected layer/clip/scroll boundaries.
        private final List<LayerBoundary> boundaries;
        /// Feature toggles.
        private final boolean computeOverdraw, computeBoundaries;
        /// Transform stack.
        private final Deque<Affine> transforms = new ArrayDeque<>();
        /// World-space clip stack.
        private final Deque<Rect> clips = new ArrayDeque<>();

        /// Initializes stacks to identity and {@code area}.
        Collector(Rect area, int cellSize, int cols, int rows, int[] counts,
                  List<LayerBoundary> boundaries, boolean computeOverdraw, boolean computeBoundaries) {
            this.area = area;
            this.cellSize = cellSize;
            this.cols = cols;
            this.rows = rows;
            this.counts = counts;
            this.boundaries = boundaries;
            this.computeOverdraw = computeOverdraw;
            this.computeBoundaries = computeBoundaries;
            transforms.push(Affine.IDENTITY);
            clips.push(area);
        }

        /// Recursively traverses a {@link SceneNode}.
        void visit(SceneNode node) {
            switch (node) {
                case GroupNode group -> {
                    for (var child : group.children()) visit(child);
                }
                case TransformNode t -> {
                    pushTransform(t.transform());
                    visit(t.child());
                    popTransform();
                }
                case ClipNode c -> {
                    var world = mapBounds(c.clip().bounds());
                    if (computeBoundaries) {
                        var clipped = world.intersect(clips.peek());
                        if (!clipped.isEmpty()) boundaries.add(new LayerBoundary(BoundaryKind.CLIP, clipped));
                    }
                    clips.push(world.intersect(clips.peek()));
                    visit(c.child());
                    clips.pop();
                }
                case ScrollNode s -> {
                    var world = mapBounds(s.viewport());
                    if (computeBoundaries) {
                        var clipped = world.intersect(clips.peek());
                        if (!clipped.isEmpty()) boundaries.add(new LayerBoundary(BoundaryKind.SCROLL, clipped));
                    }
                    clips.push(world.intersect(clips.peek()));
                    pushTransform(Affine.translate(s.viewport().x() - (float) s.scrollX(),
                            s.viewport().y() - (float) s.scrollY()));
                    visit(s.child());
                    popTransform();
                    clips.pop();
                }
                case LayerNode l -> {
                    var local = l.spec().bounds() != null ? l.spec().bounds() : l.localBounds();
                    if (computeBoundaries) {
                        var world = mapBounds(local).intersect(clips.peek());
                        if (!world.isEmpty()) {
                            var kind = l.spec().cachePolicy() == RasterCachePolicy.STATIC_SUBTREE
                                    ? BoundaryKind.STATIC_SUBTREE_LAYER : BoundaryKind.LAYER;
                            boundaries.add(new LayerBoundary(kind, world));
                        }
                    }
                    visit(l.child());
                }
                case DisplayListNode d -> {
                    pushTransform(Affine.translate(d.offset().x(), d.offset().y()));
                    d.displayList().replay(this);
                    popTransform();
                }
            }
        }

        /// Pushes an affine transform composed with the top of stack.
        private void pushTransform(Affine local) {
            transforms.push(transforms.peek().multiply(local));
        }

        /// Maps a local bounding rectangle to world space conservatively.
        private Rect mapBounds(Rect local) {
            if (local.isEmpty()) return Rect.EMPTY;
            return transforms.peek().transformBounds(local);
        }

        /// Increments every cell overlapping the clipped world-space bounding box of a draw operation.
        private void mark(float x, float y, float w, float h) {
            if (!computeOverdraw || w <= 0f || h <= 0f) return;
            var world = mapBounds(new Rect(x, y, w, h)).intersect(clips.peek());
            if (world.isEmpty()) return;
            int c0 = Math.clamp((int) Math.floor((world.x() - area.x()) / cellSize), 0, cols - 1);
            int r0 = Math.clamp((int) Math.floor((world.y() - area.y()) / cellSize), 0, rows - 1);
            int c1 = Math.clamp((int) Math.ceil((world.maxX() - area.x()) / cellSize) - 1, 0, cols - 1);
            int r1 = Math.clamp((int) Math.ceil((world.maxY() - area.y()) / cellSize) - 1, 0, rows - 1);
            for (int r = r0; r <= r1; r++) {
                int base = r * cols;
                for (int c = c0; c <= c1; c++) {
                    counts[base + c]++;
                }
            }
        }

        @Override public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
            pushTransform(new Affine(m00, m01, m02, m10, m11, m12));
        }

        @Override public void popTransform() {
            if (transforms.size() > 1) transforms.pop();
        }

        @Override public void pushRectClip(float x, float y, float width, float height) {
            clips.push(mapBounds(new Rect(x, y, width, height)).intersect(clips.peek()));
        }

        @Override public void pushRoundedRectClip(float x, float y, float width, float height,
                                                  float tl, float tr, float br, float bl) {
            pushRectClip(x, y, width, height);
        }

        @Override public void pushPathClip(Path path, FillRule fillRule) {
            var b = path.controlBounds();
            pushRectClip(b.x(), b.y(), b.width(), b.height());
        }

        @Override public void popClip() {
            if (clips.size() > 1) clips.pop();
        }

        @Override public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds,
                                        float bx, float by, float bw, float bh, float backdropBlurRadius) {}

        @Override public void popLayer() {}

        @Override public void fillRect(float x, float y, float width, float height, Brush brush) {
            mark(x, y, width, height);
        }

        @Override public void fillRoundedRect(float x, float y, float width, float height,
                                              float tl, float tr, float br, float bl, Brush brush) {
            mark(x, y, width, height);
        }

        @Override public void strokeRoundedRect(float x, float y, float width, float height,
                                                float tl, float tr, float br, float bl,
                                                float strokeWidth, Brush brush) {
            float half = strokeWidth * 0.5f;
            mark(x - half, y - half, width + strokeWidth, height + strokeWidth);
        }

        @Override public void drawTriangleMesh(TriangleMesh mesh) {
            var b = mesh.bounds();
            mark(b.x(), b.y(), b.width(), b.height());
        }

        @Override public void drawOpticalGlass(RoundedRect bounds, OpticalGlassSpec spec) {
            var b = bounds.bounds();
            mark(b.x(), b.y(), b.width(), b.height());
        }

        @Override public void drawShadow(float x, float y, float width, float height,
                                         float tl, float tr, float br, float bl,
                                         float offsetX, float offsetY, float blurRadius,
                                         float spreadRadius, Color color, boolean inset) {
            float pad = Math.max(0f, spreadRadius) + blurRadius;
            mark(x + offsetX - pad, y + offsetY - pad, width + pad * 2f, height + pad * 2f);
        }

        @Override public void fillPath(Path path, FillRule fillRule, Brush brush) {
            var b = path.controlBounds();
            mark(b.x(), b.y(), b.width(), b.height());
        }

        @Override public void strokePath(Path path, Stroke stroke, Brush brush) {
            var b = path.controlBounds();
            float half = stroke.width() * 0.5f;
            mark(b.x() - half, b.y() - half, b.width() + stroke.width(), b.height() + stroke.width());
        }

        @Override public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                                        boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                                        ImageSampling sampling, float opacity) {
            mark(dstX, dstY, dstW, dstH);
        }

        @Override public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
            var b = run.bounds();
            mark(x + b.x(), y + b.y(), b.width(), b.height());
        }

        @Override public void drawDisplayList(DisplayList child) {
            child.replay(this);
        }

        @Override public void drawExternalSurface(ExternalSurfaceId id, long revision, Rect destination,
                                                  ImageSampling sampling, float opacity) {
            mark(destination.x(), destination.y(), destination.width(), destination.height());
        }
    }
}
