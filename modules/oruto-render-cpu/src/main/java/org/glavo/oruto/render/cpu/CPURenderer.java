package org.glavo.oruto.render.cpu;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.render.cpu.internal.tile.TilePipeline;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene.resource.RenderStats;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.SoftwareRegionSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

/// Reusable synchronous CPU renderer. Calls on one instance must not overlap.
/// Large draws can use helpers with shared source images. Caller-confined targets use
/// a temporary buffer for up to 32 MiB of output, with larger writes confined to the caller.
/// Bicubic image draws use an area prefilter on axes reduced by at least a factor of two.
@NotNullByDefault
public final class CPURenderer {
    /// Requested physical channel layout, preserved across scratch resets.
    private SubpixelLayout order = SubpixelLayout.NONE;
    /// Requested grid fitting, preserved across scratch resets.
    private GlyphHintingMode hinting = GlyphHintingMode.NONE;
    /// Active HDR target headroom multiplier, preserved across scratch resets.
    private float targetHeadroom = 1.0f;
    /// Active tone-mapping operator, preserved across scratch resets.
    private ToneMappingMode toneMapping = ToneMappingMode.BT2408;
    /// Active color-management policy, preserved across scratch resets.
    private ColorManagementPolicy colorPolicy = ColorManagementPolicy.MANAGED;
    /// Active SDR reference white luminance in nits.
    private float sdrWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Byte budget preserved across scratch resets for the opt-in static subtree raster cache.
    private long rasterCacheBudgetBytes = 16L * 1024 * 1024;
    /// Requested maximum concurrency including the caller.
    private final int parallelism;
    /// Mutable scratch storage retained until trimmed.
    private TilePipeline pipeline;

    /// Uses up to four rendering threads, bounded by the available processors.
    public CPURenderer() {
        this(RasterWorkers.recommended());
    }

    /// Requests a positive thread count, capped at eight. One confines all work to the caller.
    public CPURenderer(int parallelism) {
        this.parallelism = parallelism;
        pipeline = new TilePipeline(parallelism);
    }

    /// Redraws a scene without external resources.
    public void render(Scene scene, CPURenderTarget target) {
        render(scene, target, SceneRenderResources.EMPTY);
    }

    /// Redraws the complete target.
    public void render(Scene scene, CPURenderTarget target, SceneRenderResources resources) {
        render(scene, target, resources, (DamageRegion) null);
    }

    /// Repaints intersecting tiles, expanding logical damage for backdrop sampling.
    /// Null requests a full repaint and an empty rectangle leaves storage untouched.
    public void render(Scene scene, CPURenderTarget target, SceneRenderResources resources, @Nullable Rect logicalDamage) {
        pipeline.render(scene, null, scene.backgroundColor(), scene.scaleFactor(), target, resources, logicalDamage);
    }

    /// Repaints only tiles touched by the region and dependent filters. Null repaints everything.
    public void render(Scene scene, CPURenderTarget target, SceneRenderResources resources, @Nullable DamageRegion logicalDamage) {
        render(scene, null, target, resources, logicalDamage);
    }

    /// Renders sampled decorators with exact logical damage.
    public void render(Scene scene, @Nullable EvaluatedPose pose, CPURenderTarget target, SceneRenderResources resources,
                       @Nullable DamageRegion logicalDamage) {
        pipeline.render(scene, null, scene.backgroundColor(), scene.scaleFactor(), target, resources, pose, logicalDamage);
    }

    /// Streams and commits a frame. The caller closes the session even on failure.
    public boolean renderRegions(Scene scene, SoftwareRegionSession session, SceneRenderResources resources,
                                 @Nullable DamageRegion logicalDamage) {
        return renderRegions(scene, null, session, resources, logicalDamage);
    }

    /// Streams sampled decorators and returns false if a region lease becomes unavailable.
    public boolean renderRegions(Scene scene, @Nullable EvaluatedPose pose, SoftwareRegionSession session,
                                 SceneRenderResources resources, @Nullable DamageRegion logicalDamage) {
        return renderRegions(scene, pose, session, resources, logicalDamage, null);
    }

    /// Streams sampled decorators and forwards refresh waveform hints to the session.
    boolean renderRegions(Scene scene, @Nullable EvaluatedPose pose, SoftwareRegionSession session,
                          SceneRenderResources resources, @Nullable DamageRegion logicalDamage,
                          @Nullable TilePipeline.RefreshHintSelector hintSelector) {
        return pipeline.renderRegions(scene, null, scene.backgroundColor(), scene.scaleFactor(), session, resources,
                pose, logicalDamage, hintSelector);
    }

    /// Exact pixels written by the last partial update, or null after a full repaint.
    public @Nullable IntDamageRegion lastRenderedPhysicalDamageRegion() {
        return pipeline.lastRenderedPhysicalDamageRegion();
    }

    /// Returns the most recent frame statistics.
    public RenderStats lastRenderStats() { return pipeline.lastRenderStats(); }

    /// Draws a standalone fragment at the requested physical scale.
    public void renderDisplayList(DisplayList displayList, Color backgroundColor, float scaleFactor,
                                  CPURenderTarget target, SceneRenderResources resources) {
        pipeline.render(null, displayList, backgroundColor, scaleFactor, target, resources, (DamageRegion) null);
    }

    /// Physical writes from the last successful render, or null for a full repaint.
    public @Nullable IntRect lastRenderedPhysicalDamage() {
        return pipeline.lastRenderedPhysicalDamage();
    }

    /// Releases retained frame storage between rendering sessions.
    public void trimScratchMemory() {
        pipeline = new TilePipeline(parallelism);
        pipeline.configureText(order, hinting);
        pipeline.configureColor(targetHeadroom, sdrWhiteNits, toneMapping, colorPolicy);
        pipeline.configureRasterCache(rasterCacheBudgetBytes);
    }

    /// Configures the byte budget for the opt-in static subtree raster cache (`0` disables caching).
    public void configureRasterCache(long maxBudgetBytes) {
        if (maxBudgetBytes < 0L) {
            throw new IllegalArgumentException("Raster cache budget must be non-negative");
        }
        this.rasterCacheBudgetBytes = maxBudgetBytes;
        pipeline.configureRasterCache(maxBudgetBytes);
    }

    /// Returns diagnostic statistics for the opt-in static subtree raster cache.
    public RasterCacheStats rasterCacheStats() {
        return pipeline.rasterCacheStats();
    }

    /// Selects physical text rasterization for subsequent frames. Repaint the entire target after changes.
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        this.order = layout;
        this.hinting = hinting;
        pipeline.configureText(layout, hinting);
    }

    /// Configures physical underlay hole-punch rectangles cleared to `alpha = 0` during composition.
    public void setUnderlayHolePunchRects(@UnmodifiableView List<IntRect> holePunchRects) {
        pipeline.setUnderlayHolePunchRects(holePunchRects);
    }

    /// Configures HDR tone mapping and color-management policy using BT.2408 reference white (203 nits).
    public void configureColor(float targetHeadroom, ToneMappingMode toneMapping, ColorManagementPolicy policy) {
        configureColor(targetHeadroom, Color.REFERENCE_SDR_WHITE_NITS, toneMapping, policy);
    }

    /// Configures HDR headroom, SDR white luminance, tone mapping, and color-management policy.
    public void configureColor(float targetHeadroom, float sdrWhiteNits,
                               ToneMappingMode toneMapping, ColorManagementPolicy policy) {
        this.targetHeadroom = Math.max(1.0f, Float.isFinite(targetHeadroom) ? targetHeadroom : 1.0f);
        this.sdrWhiteNits = Float.isFinite(sdrWhiteNits) && sdrWhiteNits > 0f
                ? sdrWhiteNits : Color.REFERENCE_SDR_WHITE_NITS;
        this.toneMapping = java.util.Objects.requireNonNull(toneMapping);
        this.colorPolicy = java.util.Objects.requireNonNull(policy);
        pipeline.configureColor(this.targetHeadroom, this.sdrWhiteNits, this.toneMapping, this.colorPolicy);
    }
}
