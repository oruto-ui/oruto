package org.glavo.oruto.render.cpu.internal.tile;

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
            if (!lastDamageFull) {
                lastDamageLeft = Math.min(target.width(), bins.left * 32);
                lastDamageTop = Math.min(target.height(), bins.top * 32);
                lastDamageRight = Math.min(target.width(), bins.right * 32);
                lastDamageBottom = Math.min(target.height(), bins.bottom * 32);
            }
            int count = (bins.right - bins.left) * (bins.bottom - bins.top);
            // A thumbnail can read millions of samples in just a few output tiles.
            boolean small = count < 128 && t.largeReduction;
            boolean parallel = workers.parallelism() > 1 && count >= (small ? 2 : 64) && independent(target);
            if (output.bind(target, bins, parallel)) {
                next.set(0);
                chunk = small ? 1 : 8;
                workers.run(small ? count : Math.ceilDiv(count, 32));
                output.present(target);
            } else {
                var compositor = Objects.requireNonNull(compositors[0]);
                for (int y = bins.top; y < bins.bottom; y++) {
                    for (int x = bins.left; x < bins.right; x++) compositor.render(output, x, y);
                }
            }
        } finally {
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
        int columns = bins.right - bins.left;
        int count = columns * (bins.bottom - bins.top);
        for (int first; (first = next.getAndAdd(chunk)) < count;) {
            int y = bins.top + first / columns, x = bins.left + first % columns;
            int end = Math.min(first + chunk, count);
            for (int i = first; i < end; i++) {
                compositor.render(output, x, y);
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
