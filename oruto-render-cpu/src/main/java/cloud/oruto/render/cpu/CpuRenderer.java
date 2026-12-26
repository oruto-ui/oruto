package cloud.oruto.render.cpu;

import cloud.oruto.scene.SubpixelLayout;
import cloud.oruto.scene.GlyphHintingMode;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.IntRect;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.render.cpu.internal.tile.TilePipeline;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable single-threaded CPU renderer with linear-light image reconstruction.
/// Bicubic image draws use an area prefilter on axes reduced by at least a factor of two.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CpuRenderer {
    /// Reusable high-water workspaces.
    private SubpixelLayout order = SubpixelLayout.NONE;
    private GlyphHintingMode hinting = GlyphHintingMode.NONE;
    private TilePipeline pipeline = new TilePipeline();

    /// Creates a renderer with independent scratch storage.
    public CpuRenderer() {
    }

    /// Redraws a scene without external resources.
    public void render(Scene scene, CpuRenderTarget target) {
        render(scene, target, RenderResources.EMPTY);
    }

    /// Redraws the complete target.
    public void render(Scene scene, CpuRenderTarget target, RenderResources resources) {
        render(scene, target, resources, null);
    }

    /// Repaints intersecting tiles, expanding logical damage for backdrop sampling.
    /// Null requests a full repaint and an empty rectangle leaves storage untouched.
    public void render(Scene scene, CpuRenderTarget target, RenderResources resources, @Nullable Rect logicalDamage) {
        pipeline.render(scene, null, scene.backgroundColor(), scene.scaleFactor(), target, resources, logicalDamage);
    }

    /// Draws a standalone fragment at the requested physical scale.
    public void renderDisplayList(DisplayList displayList, Color backgroundColor, float scaleFactor,
                                  CpuRenderTarget target, RenderResources resources) {
        pipeline.render(null, displayList, backgroundColor, scaleFactor, target, resources, null);
    }

    /// Physical writes from the last successful render, or null for a full repaint.
    @Nullable IntRect lastRenderedPhysicalDamage() {
        return pipeline.lastRenderedPhysicalDamage();
    }

    /// Releases retained frame storage between rendering sessions.
    public void trimScratchMemory() {
        pipeline = new TilePipeline();
        pipeline.configureText(order, hinting);
    }

    /// Selects physical text rasterization for subsequent frames. Repaint the entire target after changes.
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        this.order = layout;
        this.hinting = hinting;
        pipeline.configureText(layout, hinting);
    }
}
