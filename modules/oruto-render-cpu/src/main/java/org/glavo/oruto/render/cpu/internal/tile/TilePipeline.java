package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.render.cpu.CpuRenderStats;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.render.cpu.CpuRenderTarget;
import org.glavo.oruto.render.cpu.ImageView;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.render.cpu.internal.sdf.BrushEvaluator;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene.tree.Scene;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Prepares and bins frame commands before compositing the selected output tiles.
@NotNullByDefault
public final class TilePipeline {
    /// Flattened frame.
    private final Commands t = new Commands();
    /// Tile index.
    private final TileBins bins = new TileBins();
    /// Background color conversion.
    private final BrushEvaluator background = new BrushEvaluator();
    /// One reusable compositor per active lane.
    private final @Nullable TileCompositor[] compositors;
    /// Shared helper dispatcher.
    private final RasterWorkers workers;
    /// First dirty tile not yet claimed in row-major order.
    private final AtomicInteger next = new AtomicInteger();
    /// Number of consecutive tiles claimed per iteration of a parallel draw.
    private int chunk;
    /// Direct or caller-staged output for the selected tiles.
    private final TileOutput output = new TileOutput();
    /// Requested LCD configuration for opaque destinations.
    private SubpixelLayout order = SubpixelLayout.NONE;

    /// Last partial submission, null for an unrestricted redraw.
    private @Nullable IntDamageRegion lastDamageRegion;
    /// Counts retained without allocating a record on the render path.
    private int lastDamageRects, lastDirtyTiles, lastTotalTiles;
    /// Elapsed rendering time before presentation.
    private long lastRenderNanos;

    /// Creates a pipeline with a fixed upper bound on concurrent compositors.
    public TilePipeline(int parallelism) {
        workers = new RasterWorkers(parallelism, this::paint);
        compositors = new TileCompositor[workers.parallelism()];
        compositors[0] = new TileCompositor(t, bins, background);
    }

    /// Materializes a rectangle only for callers that request presentation metadata.
    public @Nullable IntRect lastRenderedPhysicalDamage() {
        return lastDamageRegion == null ? null : lastDamageRegion.bounds();
    }

    /// Exact physical coverage of the last update.
    public @Nullable IntDamageRegion lastRenderedPhysicalDamageRegion() { return lastDamageRegion; }

    /// Snapshots the most recent render counters.
    public CpuRenderStats lastRenderStats() {
        return new CpuRenderStats(lastDamageRects, lastDirtyTiles, lastTotalTiles, lastRenderNanos, 0);
    }

    /// Renders a single logical rectangle.
    public void render(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                       CpuRenderTarget target, RenderResources resources, @Nullable Rect damage) {
        render(scene, list, clear, factor, target, resources, damage == null ? null : DamageRegion.of(damage));
    }

    /// Renders a retained tree or a single immutable fragment.
    public void render(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                       CpuRenderTarget target, RenderResources resources, @Nullable DamageRegion damage) {
        render(scene, list, clear, factor, target, resources, null, damage);
    }

    /// Renders with the same sample for backdrop planning and drawing.
    public void render(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                       CpuRenderTarget target, RenderResources resources, @Nullable EvaluatedPose pose,
                       @Nullable DamageRegion damage) {
        long start = System.nanoTime();
        if (damage != null && damage.isEmpty()) {
            lastDamageRegion = IntDamageRegion.EMPTY;
            lastDamageRects = lastDirtyTiles = 0;
            lastTotalTiles = Math.multiplyExact(Math.ceilDiv(target.width(), 32), Math.ceilDiv(target.height(), 32));
            lastRenderNanos = System.nanoTime() - start;
            return;
        }
        bins.packed = !target.pixelFormat().hasAlpha();
        t.usePose(pose);
        t.order = clear.alpha() == 1 ? order : SubpixelLayout.NONE;
        try {
            boolean hasText = scene != null ? !scene.fontDependencies().isEmpty()
                    : !Objects.requireNonNull(list).fontDependencies().isEmpty();
            boolean bounded = t.begin(target, factor, resources, hasText);
            bins.select(t, factor, damage);
            if (scene != null) {
                if (bounded) {
                    if (!scene.hasBackdropEffects()) {
                        t.limit(bins);
                    } else if (damage != null && bins.partial()) {
                        t.limitBackdrop(scene.root(), bins);
                        bins.select(t, factor, damage);
                    }
                }
                t.visit(scene.root());
            } else {
                var fragment = Objects.requireNonNull(list);
                if (bounded && !fragment.hasUnboundedLens() && fragment.lensArea().isEmpty()) t.limit(bins);
                fragment.replayFlattened(t);
            }
            background.prepare(clear, t.gradients);
            bins.build(t, damage != null);
            int count = bins.dirtyCount;
            output.damage = damage == null ? null : bins.packed ? bins.packedDamage
                    : count == 0 ? IntDamageRegion.EMPTY
                    : IntDamageRegion.fromTileBitmap(bins.dirtyBits, bins.pitch, bins.rows, target.width(), target.height());
            // A thumbnail can read millions of samples in just a few output tiles.
            boolean small = count < 128 && t.largeReduction;
            boolean parallel = workers.parallelism() > 1 && count >= (small ? 2 : 64) && independent(target);
            boolean useWorkers = output.bind(target, bins, parallel);
            if (useWorkers) {
                next.set(0);
                chunk = small ? 1 : 8;
                workers.run(small ? count : Math.ceilDiv(count, 32));
                output.present(target, bins);
            } else {
                var compositor = Objects.requireNonNull(compositors[0]);
                paintRange(compositor, 0, count);
            }
            lastDamageRegion = output.damage;
            lastDamageRects = damage == null ? 1 : damage.size();
            lastDirtyTiles = count;
            lastTotalTiles = bins.pitch * bins.rows;
            lastRenderNanos = System.nanoTime() - start;
        } finally {
            t.usePose(null);
            output.release();
            t.release();
            for (@Nullable var compositor : compositors) {
                if (compositor != null) compositor.release();
            }
        }
    }

    /// Confined sources require the calling thread, aliased sources require serial visit order.
    private boolean independent(CpuRenderTarget target) {
        @Nullable ImageView previous = null;
        for (int i = 0; i < t.imageCount; i++) {
            @Nullable var image = t.image[i];
            if (image == null || image == previous) continue;
            if (!TileOutput.shared(image.segment())
                    || image.segment().asOverlappingSlice(target.segment()).isPresent()) return false;
            previous = image;
        }
        return true;
    }

    /// Small contiguous chunks balance empty regions, dense text and expensive shared filters.
    private void paint(int lane) {
        @Nullable var compositor = compositors[lane];
        if (compositor == null) compositors[lane] = compositor = new TileCompositor(t, bins, background);
        int count = bins.dirtyCount;
        for (int first; (first = next.getAndAdd(chunk)) < count;)
            paintRange(compositor, first, Math.min(first + chunk, count));
    }

    /// Uses a dense walk for full frames and packed work indices for sparse frames.
    private void paintRange(TileCompositor compositor, int first, int end) {
        if (!bins.fullFrame) {
            for (int i = first; i < end; i++) {
                int tile = bins.dirtyTiles[i];
                compositor.render(output, tile % bins.pitch, tile / bins.pitch);
            }
            return;
        }
        int y = first / bins.pitch, x = first % bins.pitch;
        for (int i = first; i < end; i++) {
            compositor.render(output, x, y);
            if (++x == bins.pitch) {
                x = 0;
                y++;
            }
        }
    }

    /// Selects text layout and hinting for future frames.
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        order = layout;
        t.hinting = hinting;
    }
}
