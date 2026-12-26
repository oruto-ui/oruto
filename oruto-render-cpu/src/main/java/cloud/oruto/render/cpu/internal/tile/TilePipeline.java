package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.scene.SubpixelLayout;
import cloud.oruto.scene.GlyphHintingMode;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.IntRect;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.render.cpu.internal.sdf.BrushEvaluator;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.tree.Scene;
import java.util.Objects;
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
    /// Scratch owned by the calling thread.
    private final TileCompositor compositor = new TileCompositor(t, bins, background);
    /// Requested LCD configuration for opaque destinations.
    private SubpixelLayout order = SubpixelLayout.NONE;

    /// Exclusive physical bounds of the last partial tile submission.
    private int lastDamageLeft, lastDamageTop, lastDamageRight, lastDamageBottom;
    /// Full presentation is distinct from an empty dirty rectangle.
    private boolean lastDamageFull;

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
            for (int y = bins.top; y < bins.bottom; y++) {
                for (int x = bins.left; x < bins.right; x++) {
                    compositor.render(target, x, y);
                }
            }
        } finally {
            t.release();
            compositor.release();
        }
    }

    /// Selects text layout and hinting for future frames.
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        order = layout;
        t.hinting = hinting;
    }
}
