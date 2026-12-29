package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene.resource.RenderStats;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SoftwareRegionPresentCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Renders translucent scenes with premultiplied alpha. Use one presenter per render thread.
@NotNullByDefault
public final class CpuSurfacePresenter implements SceneSurfacePresenter {
    /// Reusable tile storage.
    private final CpuRenderer renderer;
    /// Borrowed resource resolvers.
    private final SceneRenderResources resources;

    /// Snapshot from the last successful presentation.
    private RenderStats lastStats = RenderStats.EMPTY;

    /// Includes synchronization reported by the surface lease.
    @Override public RenderStats lastRenderStats() { return lastStats; }

    /// Creates a presenter for scenes without external resources.
    public CpuSurfacePresenter() {
        this(SceneRenderResources.EMPTY);
    }

    /// Creates a presenter with shared resource resolvers.
    public CpuSurfacePresenter(SceneRenderResources resources) {
        this(resources, RasterWorkers.recommended());
    }

    /// Requests a positive thread count including the caller, capped at eight.
    /// Pass one to render entirely on the calling thread.
    public CpuSurfacePresenter(SceneRenderResources resources, int parallelism) {
        this.resources = Objects.requireNonNull(resources);
        renderer = new CpuRenderer(parallelism);
    }

    /// Releases retained raster scratch storage between presentations.
    @Override public void hibernate() {
        renderer.trimScratchMemory();
    }

    /// Returns false if the surface cannot supply a frame. Partial damage requires retained pixels.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : DamageRegion.of(logicalDamage));
    }

    /// Renders and submits disjoint tile runs to a retained software frame.
    @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, null, logicalDamage);
    }

    /// Presents a borrowed sample to the software frame.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                           @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, pose, logicalDamage, resources);
    }

    /// Borrows resource resolvers for one submission so worker scratch can serve isolated contexts.
    public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                           @Nullable DamageRegion logicalDamage, SceneRenderResources resources) {
        int width = Math.round(scene.viewportSize().width() * scene.scaleFactor());
        int height = Math.round(scene.viewportSize().height() * scene.scaleFactor());
        if (width <= 0 || height <= 0) return false;
        @Nullable var regions = surface.queryCapability(SoftwareRegionPresentCapability.class);
        if (regions != null && regions.prefersRegionPresentation()) {
            long beginStart = System.nanoTime();
            @Nullable var session = regions.beginFrame(width, height);
            long beginWait = System.nanoTime() - beginStart;
            if (session == null) return false;
            try (session) {
                if (!renderer.renderRegions(scene, pose, session, resources, logicalDamage)) return false;
                var stats = renderer.lastRenderStats();
                lastStats = new RenderStats(stats.damageRects(), stats.dirtyTiles(), stats.totalTiles(),
                        stats.renderNanos(), session.lastSyncedBytes(),
                        beginWait + stats.acquireWaitNanos(), stats.submitNanos(), stats.transferRegions());
                return true;
            }
        }
        @Nullable var capability = surface.queryCapability(SoftwarePresentCapability.class);
        if (capability == null) return false;
        long acquireStart = System.nanoTime();
        @Nullable var frame = capability.acquireFrame(width, height);
        long acquireWaitNanos = System.nanoTime() - acquireStart;
        if (frame == null) return false;
        try (frame) {
            var format = frame.bgraOrder() ? ScenePixelFormat.BGRA8_UNORM : ScenePixelFormat.RGBA8_UNORM;
            var target = CpuRenderTarget.of(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                    format, scene.backgroundColor().alpha() == 1f ? SceneAlphaMode.OPAQUE : SceneAlphaMode.PREMULTIPLIED,
                    ColorSpace.SRGB);
            renderer.render(scene, pose, target, resources, logicalDamage);
            @Nullable var physical = renderer.lastRenderedPhysicalDamageRegion();
            long submitStart = System.nanoTime();
            frame.presentExact(physical);
            long submitNanos = System.nanoTime() - submitStart;
            var stats = renderer.lastRenderStats();
            int transferRegions = physical == null ? 1 : physical.size();
            lastStats = new RenderStats(stats.damageRects(), stats.dirtyTiles(), stats.totalTiles(),
                    stats.renderNanos(), frame.lastSyncedBytes(), acquireWaitNanos, submitNanos, transferRegions);
            return true;
        }
    }

    /// Configures text on the owning presentation thread.
    @Override public void configureText(org.glavo.oruto.scene.SubpixelLayout layout, org.glavo.oruto.scene.GlyphHintingMode hinting) {
        renderer.configureText(layout, hinting);
    }

    /// Configures HDR tone mapping and color-management policy on the owning presentation thread.
    public void configureColor(float targetHeadroom, ToneMappingMode toneMapping, ColorManagementPolicy policy) {
        renderer.configureColor(targetHeadroom, Color.REFERENCE_SDR_WHITE_NITS, toneMapping, policy);
    }

    /// Configures HDR headroom, SDR white luminance, tone mapping, and color-management policy.
    @Override public void configureColor(float targetHeadroom, float sdrWhiteNits,
                               ToneMappingMode toneMapping, ColorManagementPolicy policy) {
        renderer.configureColor(targetHeadroom, sdrWhiteNits, toneMapping, policy);
    }
}
