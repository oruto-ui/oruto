package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SoftwareRegionPresentCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Renders translucent scenes with premultiplied alpha. Use one presenter per render thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CpuSurfacePresenter {
    /// Reusable tile storage.
    private final CpuRenderer renderer;
    /// Borrowed resource resolvers.
    private final RenderResources resources;

    /// Snapshot from the last successful presentation.
    private CpuRenderStats lastStats = CpuRenderStats.EMPTY;

    /// Includes synchronization reported by the surface lease.
    public CpuRenderStats lastRenderStats() { return lastStats; }

    /// Creates a presenter for scenes without external resources.
    public CpuSurfacePresenter() {
        this(RenderResources.EMPTY);
    }

    /// Creates a presenter with shared resource resolvers.
    public CpuSurfacePresenter(RenderResources resources) {
        this(resources, RasterWorkers.recommended());
    }

    /// Requests a positive thread count including the caller, capped at eight.
    /// Pass one to render entirely on the calling thread.
    public CpuSurfacePresenter(RenderResources resources, int parallelism) {
        this.resources = Objects.requireNonNull(resources);
        renderer = new CpuRenderer(parallelism);
    }

    /// Releases retained raster scratch storage between presentations.
    public void hibernate() {
        renderer.trimScratchMemory();
    }

    /// Returns false if the surface cannot supply a frame. Partial damage requires retained pixels.
    public boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : DamageRegion.of(logicalDamage));
    }

    /// Renders and submits disjoint tile runs to a retained software frame.
    public boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, null, logicalDamage);
    }

    /// Presents a borrowed sample to the software frame.
    public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                           @Nullable DamageRegion logicalDamage) {
        int width = Math.round(scene.viewportSize().width() * scene.scaleFactor());
        int height = Math.round(scene.viewportSize().height() * scene.scaleFactor());
        if (width <= 0 || height <= 0) return false;
        @Nullable var regions = surface.queryCapability(SoftwareRegionPresentCapability.class);
        if (regions != null && regions.prefersRegionPresentation()) {
            try (@Nullable var session = regions.beginFrame(width, height)) {
                if (session == null || !renderer.renderRegions(scene, pose, session, resources, logicalDamage)) return false;
                var stats = renderer.lastRenderStats();
                lastStats = new CpuRenderStats(stats.damageRects(), stats.dirtyTiles(), stats.totalTiles(),
                        stats.renderNanos(), session.lastSyncedBytes());
                return true;
            }
        }
        @Nullable var capability = surface.queryCapability(SoftwarePresentCapability.class);
        if (capability == null) return false;
        try (var frame = capability.acquireFrame(width, height)) {
            if (frame == null) return false;
            var format = frame.bgraOrder() ? CpuPixelFormat.BGRA8_UNORM : CpuPixelFormat.RGBA8_UNORM;
            var target = CpuRenderTarget.of(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                    format, scene.backgroundColor().alpha() == 1f ? CpuAlphaMode.OPAQUE : CpuAlphaMode.PREMULTIPLIED,
                    ColorSpace.SRGB);
            renderer.render(scene, pose, target, resources, logicalDamage);
            frame.presentExact(renderer.lastRenderedPhysicalDamageRegion());
            var stats = renderer.lastRenderStats();
            lastStats = new CpuRenderStats(stats.damageRects(), stats.dirtyTiles(), stats.totalTiles(),
                    stats.renderNanos(), frame.lastSyncedBytes());
            return true;
        }
    }

    /// Configures text on the owning presentation thread.
    public void configureText(org.glavo.oruto.scene.SubpixelLayout layout, org.glavo.oruto.scene.GlyphHintingMode hinting) {
        renderer.configureText(layout, hinting);
    }
}
