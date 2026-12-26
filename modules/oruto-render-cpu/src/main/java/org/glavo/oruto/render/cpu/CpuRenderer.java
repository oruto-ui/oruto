package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.render.cpu.internal.tile.TilePipeline;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable synchronous CPU renderer. Calls on one instance must not overlap.
/// Large draws can use helpers with shared source images. Caller-confined targets use
/// a temporary buffer for up to 32 MiB of output, with larger writes confined to the caller.
/// Bicubic image draws use an area prefilter on axes reduced by at least a factor of two.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CpuRenderer {
    /// Requested physical channel layout, preserved across scratch resets.
    private SubpixelLayout order = SubpixelLayout.NONE;
    /// Requested grid fitting, preserved across scratch resets.
    private GlyphHintingMode hinting = GlyphHintingMode.NONE;
    /// Requested maximum concurrency including the caller.
    private final int parallelism;
    /// Mutable scratch storage retained until trimmed.
    private TilePipeline pipeline;

    /// Uses up to four rendering threads, bounded by the available processors.
    public CpuRenderer() {
        this(RasterWorkers.recommended());
    }

    /// Requests a positive thread count, capped at eight. One confines all work to the caller.
    public CpuRenderer(int parallelism) {
        this.parallelism = parallelism;
        pipeline = new TilePipeline(parallelism);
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
        pipeline = new TilePipeline(parallelism);
        pipeline.configureText(order, hinting);
    }

    /// Selects physical text rasterization for subsequent frames. Repaint the entire target after changes.
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        this.order = layout;
        this.hinting = hinting;
        pipeline.configureText(layout, hinting);
    }
}
