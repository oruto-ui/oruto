package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene.resource.RenderStats;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SoftwareRefreshHint;
import org.glavo.oruto.spi.surface.SoftwareRegionPresentCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

/// Renders translucent scenes with premultiplied alpha. Use one presenter per render thread.
@NotNullByDefault
public final class CPUSurfacePresenter implements SceneSurfacePresenter {
    /// Default number of consecutive partial e-paper updates before requesting a ghost-clearing refresh.
    public static final int DEFAULT_FULL_CLEAN_THRESHOLD = 16;

    /// Reusable tile storage.
    private final CPURenderer renderer;
    /// Borrowed resource resolvers.
    private final SceneRenderResources resources;
    /// Target panel medium controlling refresh hints.
    private DisplayMedium displayMedium = DisplayMedium.STANDARD;
    /// Maximum partial e-paper refreshes before emitting {@link SoftwareRefreshHint#FULL_CLEAN}.
    private int fullCleanThreshold = DEFAULT_FULL_CLEAN_THRESHOLD;
    /// Consecutive partial e-paper refreshes submitted since the last full clean cycle.
    private int partialRefreshCount;

    /// Active physical underlay hole-punch rectangles cleared to `alpha = 0` during the primary UI pass.
    private @UnmodifiableView List<IntRect> underlayHolePunchRects = List.of();

    /// Configures physical pixel rectangles where the primary UI pass punches `alpha = 0` for hardware underlays.
    @Override
    public void setUnderlayHolePunchRects(@UnmodifiableView List<IntRect> holePunchRects) {
        this.underlayHolePunchRects = holePunchRects;
        renderer.setUnderlayHolePunchRects(holePunchRects);
    }

    /// Snapshot from the last successful presentation.
    private RenderStats lastStats = RenderStats.EMPTY;

    /// Includes synchronization reported by the surface lease.
    @Override public RenderStats lastRenderStats() { return lastStats; }

    /// Creates a presenter for scenes without external resources.
    public CPUSurfacePresenter() {
        this(SceneRenderResources.EMPTY);
    }

    /// Creates a presenter with shared resource resolvers.
    public CPUSurfacePresenter(SceneRenderResources resources) {
        this(resources, RasterWorkers.recommended());
    }

    /// Requests a positive thread count including the caller, capped at eight.
    /// Pass one to render entirely on the calling thread.
    public CPUSurfacePresenter(SceneRenderResources resources, int parallelism) {
        this.resources = Objects.requireNonNull(resources);
        renderer = new CPURenderer(parallelism);
    }

    /// Configures refresh waveform hinting for the target display medium using the default threshold.
    public void configureDisplayMedium(DisplayMedium medium) {
        configureDisplayMedium(medium, DEFAULT_FULL_CLEAN_THRESHOLD);
    }

    /// Configures refresh waveform hinting and the partial-refresh limit before requesting a full clean cycle.
    public void configureDisplayMedium(DisplayMedium medium, int fullCleanThreshold) {
        this.displayMedium = Objects.requireNonNull(medium);
        if (fullCleanThreshold < 1) {
            throw new IllegalArgumentException("fullCleanThreshold must be >= 1");
        }
        this.fullCleanThreshold = fullCleanThreshold;
        this.partialRefreshCount = 0;
    }

    /// Configures the byte budget for the opt-in static subtree raster cache (`0` disables caching).
    public void configureRasterCache(long maxBudgetBytes) {
        renderer.configureRasterCache(maxBudgetBytes);
    }

    /// Returns diagnostic statistics for the opt-in static subtree raster cache.
    public RasterCacheStats rasterCacheStats() {
        return renderer.rasterCacheStats();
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
                if (!renderer.renderRegions(scene, pose, session, resources, logicalDamage, this::nextRefreshHint)) {
                    return false;
                }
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
            var format = CPURenderTarget.toSceneFormat(frame.pixelLayout());
            var alpha = !format.hasAlpha() || (scene.backgroundColor().alpha() == 1f && underlayHolePunchRects.isEmpty())
                    ? SceneAlphaMode.OPAQUE : SceneAlphaMode.PREMULTIPLIED;
            boolean dither = format == ScenePixelFormat.RGB565 || format == ScenePixelFormat.RGB565_SWAPPED;
            var target = CPURenderTarget.of(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                    format, alpha, ColorSpace.SRGB, dither, frame.rotation());
            renderer.render(scene, pose, target, resources, logicalDamage);
            @Nullable var physical = renderer.lastRenderedPhysicalDamageRegion();
            var hint = nextRefreshHint(physical, frame.width(), frame.height(), frame.pixelLayout());
            long submitStart = System.nanoTime();
            frame.presentExact(physical, hint);
            long submitNanos = System.nanoTime() - submitStart;
            var stats = renderer.lastRenderStats();
            int transferRegions = physical == null ? 1 : physical.size();
            lastStats = new RenderStats(stats.damageRects(), stats.dirtyTiles(), stats.totalTiles(),
                    stats.renderNanos(), frame.lastSyncedBytes(), acquireWaitNanos, submitNanos, transferRegions);
            return true;
        }
    }

    /// Selects the refresh waveform hint for the completed frame based on display medium, layout, and damage ratio.
    private SoftwareRefreshHint nextRefreshHint(@Nullable IntDamageRegion physical, int width, int height,
                                                SoftwarePixelLayout layout) {
        if (displayMedium != DisplayMedium.E_PAPER) {
            return SoftwareRefreshHint.AUTO;
        }
        long area = (long) width * height;
        if (physical == null || physical.totalPixels() * 5L >= area * 3L || partialRefreshCount >= fullCleanThreshold) {
            partialRefreshCount = 0;
            return SoftwareRefreshHint.FULL_CLEAN;
        }
        if (!physical.isEmpty()) {
            partialRefreshCount++;
            boolean multiLevelGrayscale = layout == SoftwarePixelLayout.I2
                    || layout == SoftwarePixelLayout.I4
                    || layout == SoftwarePixelLayout.L8_UNORM;
            if (multiLevelGrayscale && physical.totalPixels() * 4L >= area) {
                return SoftwareRefreshHint.GRAYSCALE_QUALITY;
            }
        }
        return SoftwareRefreshHint.FAST_PARTIAL;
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
