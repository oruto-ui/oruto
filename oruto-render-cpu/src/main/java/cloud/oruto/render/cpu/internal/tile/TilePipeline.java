package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.scene.SubpixelLayout;
import cloud.oruto.scene.GlyphHintingMode;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.IntRect;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.ImageView;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.render.cpu.internal.sdf.BrushEvaluator;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.raster.RasterWorkers;
import cloud.oruto.scene.tree.Scene;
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
    /// Destination borrowed until all helpers return.
    private @Nullable CpuRenderTarget output;
    /// Requested LCD configuration for opaque destinations.
    private SubpixelLayout order = SubpixelLayout.NONE;

    /// Exclusive physical bounds of the last partial tile submission.
    private int lastDamageLeft, lastDamageTop, lastDamageRight, lastDamageBottom;
    /// Full presentation is distinct from an empty dirty rectangle.
    private boolean lastDamageFull;

    /// Creates a pipeline with a fixed upper bound on concurrent compositors.
    public TilePipeline(int parallelism) {
        workers = new RasterWorkers(parallelism, this::paint);
        compositors = new TileCompositor[workers.parallelism()];
        compositors[0] = new TileCompositor(t, bins, background);
    }

    /// Materializes a rectangle only for callers that request presentation metadata.
    public @Nullable IntRect lastRenderedPhysicalDamage() {
        if (lastDamageFull) return null;
        if (lastDamageLeft >= lastDamageRight || lastDamageTop >= lastDamageBottom) return IntRect.EMPTY;
        return new IntRect(lastDamageLeft, lastDamageTop, lastDamageRight - lastDamageLeft,
                lastDamageBottom - lastDamageTop);
    }

    /// Renders a retained tree or a single immutable fragment.
    public void render(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                       CpuRenderTarget target, RenderResources resources, @Nullable Rect damage) {
        lastDamageFull = damage == null;
        if (damage != null && damage.isEmpty()) {
            lastDamageLeft = lastDamageTop = lastDamageRight = lastDamageBottom = 0;
            return;
        }
        t.order = clear.alpha() == 1 ? order : SubpixelLayout.NONE;
        t.begin(target, factor, resources);
        try {
            bins.select(t, factor, damage);
            if (scene != null) {
                if (!scene.hasBackdropEffects() && (scene.fontDependencies().isEmpty() || !resources.colors().mayDrawOutsideRun()))
                    t.limit(bins);
                t.visit(scene.root());
            } else {
                var fragment = Objects.requireNonNull(list);
                if (!fragment.hasUnboundedLens() && fragment.lensArea().isEmpty()
                        && (fragment.fontDependencies().isEmpty() || !resources.colors().mayDrawOutsideRun()))
                    t.limit(bins);
                fragment.replayFlattened(t);
            }
            background.prepare(clear, t.gradients);
            bins.build(t, damage != null);
            if (!lastDamageFull) {
                lastDamageLeft = Math.min(target.width(), bins.left * 32);
                lastDamageTop = Math.min(target.height(), bins.top * 32);
                lastDamageRight = Math.min(target.width(), bins.right * 32);
                lastDamageBottom = Math.min(target.height(), bins.bottom * 32);
            }
            int count = (bins.right - bins.left) * (bins.bottom - bins.top);
            if (workers.parallelism() > 1 && count >= 64 && independent(target)) {
                output = target;
                next.set(0);
                workers.run(Math.ceilDiv(count, 32));
            } else {
                var compositor = Objects.requireNonNull(compositors[0]);
                for (int y = bins.top; y < bins.bottom; y++) {
                    for (int x = bins.left; x < bins.right; x++) compositor.render(target, x, y);
                }
            }
        } finally {
            output = null;
            t.release();
            for (@Nullable var compositor : compositors) {
                if (compositor != null) compositor.release();
            }
        }
    }

    /// Source and destination aliasing requires the serial visit order.
    private boolean independent(CpuRenderTarget target) {
        @Nullable ImageView previous = null;
        for (int i = 0; i < t.count; i++) {
            @Nullable var image = t.image[i];
            if (image == null || image == previous) continue;
            if (image.segment().asOverlappingSlice(target.segment()).isPresent()) return false;
            previous = image;
        }
        return true;
    }

    /// Leaves confined image memory and targets entirely to the calling thread.
    private boolean accessible(CpuRenderTarget target) {
        var thread = Thread.currentThread();
        if (!target.segment().isAccessibleBy(thread)) return false;
        for (int i = 0; i < t.count; i++) {
            @Nullable var image = t.image[i];
            if (image != null && !image.segment().isAccessibleBy(thread)) return false;
        }
        return true;
    }

    /// Small contiguous chunks balance empty regions, dense text and expensive shared filters.
    private void paint(int lane) {
        var target = Objects.requireNonNull(output);
        if (lane != 0 && !accessible(target)) return;
        @Nullable var compositor = compositors[lane];
        if (compositor == null) compositors[lane] = compositor = new TileCompositor(t, bins, background);
        int columns = bins.right - bins.left;
        int count = columns * (bins.bottom - bins.top);
        for (int first; (first = next.getAndAdd(8)) < count;) {
            int y = bins.top + first / columns, x = bins.left + first % columns;
            int end = Math.min(first + 8, count);
            for (int i = first; i < end; i++) {
                compositor.render(target, x, y);
                if (++x == bins.right) {
                    x = bins.left;
                    y++;
                }
            }
        }
    }

    /// Selects text layout and hinting for future frames.
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        order = layout;
        t.hinting = hinting;
    }
}
