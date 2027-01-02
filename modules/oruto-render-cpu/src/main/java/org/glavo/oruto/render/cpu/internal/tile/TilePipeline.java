package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.RenderStats;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.RasterCacheStats;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.render.cpu.internal.sdf.BrushEvaluator;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRefreshHint;
import org.glavo.oruto.spi.surface.SoftwareRegionSession;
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
    /// First unclaimed tile in the current dispatch.
    private final AtomicInteger next = new AtomicInteger();
    /// Number of consecutive tiles claimed per iteration of a parallel draw.
    private int chunk;
    /// Upper bound on work claimed by helpers in this dispatch.
    private int sliceEnd;
    /// Reusable half-open tile ranges per transfer.
    private int[] starts = new int[0], ends = new int[0];
    /// Direct or caller-staged output for the selected tiles.
    private final TileOutput output = new TileOutput();
    /// Requested LCD configuration for opaque destinations.
    private SubpixelLayout order = SubpixelLayout.NONE;
    /// Active HDR target headroom multiplier.
    private float targetHeadroom = 1.0f;
    /// Active SDR reference white luminance in nits.
    private float sdrWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Active tone-mapping operator.
    private ToneMappingMode toneMapping = ToneMappingMode.BT2408;
    /// Active color-management policy.
    private ColorManagementPolicy colorPolicy = ColorManagementPolicy.MANAGED;

    /// Last partial submission, null for an unrestricted redraw.
    private @Nullable IntDamageRegion lastDamageRegion;
    /// Counts retained without allocating a record on the render path.
    private int lastDamageRects, lastDirtyTiles, lastTotalTiles, lastTransferRegions;
    /// Three-stage timing counters retained without allocating on the render path.
    private long lastRenderNanos, lastAcquireWaitNanos, lastSubmitNanos;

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
    public RenderStats lastRenderStats() {
        return new RenderStats(lastDamageRects, lastDirtyTiles, lastTotalTiles, lastRenderNanos, 0,
                lastAcquireWaitNanos, lastSubmitNanos, lastTransferRegions);
    }

    /// Renders a single logical rectangle.
    public void render(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                       CPURenderTarget target, SceneRenderResources resources, @Nullable Rect damage) {
        render(scene, list, clear, factor, target, resources, damage == null ? null : DamageRegion.of(damage));
    }

    /// Renders a retained tree or a single immutable fragment.
    public void render(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                       CPURenderTarget target, SceneRenderResources resources, @Nullable DamageRegion damage) {
        render(scene, list, clear, factor, target, resources, null, damage);
    }

    /// Selects the refresh hint submitted with a streamed frame.
    @FunctionalInterface
    public interface RefreshHintSelector {
        /// Computes a waveform hint for {@code physicalDamage} on a frame with {@code layout}.
        SoftwareRefreshHint select(@Nullable IntDamageRegion physicalDamage, int width, int height,
                                   SoftwarePixelLayout layout);
    }

    /// Renders with the same sample for backdrop planning and drawing.
    public void render(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                       CPURenderTarget target, SceneRenderResources resources, @Nullable EvaluatedPose pose,
                       @Nullable DamageRegion damage) {
        long start = System.nanoTime();
        if (damage != null && damage.isEmpty()) {
            empty(target.width(), target.height(), System.nanoTime() - start, 0);
            return;
        }
        bins.packed = !target.pixelFormat().hasAlpha() && !target.pixelFormat().isSubByte();
        try {
            prepare(scene, list, clear, factor, target.width(), target.height(), target.colorSpace(),
                    resources, pose, damage, true);
            configureOutputColor(scene, list, target.colorSpace(), target.pixelFormat());
            bins.build(t);
            output.damage = damage == null ? null : bins.packed ? bins.packedDamage : physicalDamage();
            int count = bins.dirtyCount;
            boolean parallel = output.bind(target, bins, parallel(target, count));
            dispatch(0, count, parallel);
            if (parallel) output.present(target, bins);
            int regions = output.damage == null ? 1 : output.damage.size();
            completed(damage, output.damage, 0, System.nanoTime() - start, 0, regions);
        } finally {
            release();
        }
    }

    /// Streams one flattened scene into bounded transfer leases. The caller owns the session.
    public boolean renderRegions(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                                 SoftwareRegionSession session, SceneRenderResources resources, @Nullable EvaluatedPose pose,
                                 @Nullable DamageRegion damage) {
        return renderRegions(scene, list, clear, factor, session, resources, pose, damage, null);
    }

    /// Streams one flattened scene into bounded transfer leases, optionally forwarding a refresh hint.
    public boolean renderRegions(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                                 SoftwareRegionSession session, SceneRenderResources resources, @Nullable EvaluatedPose pose,
                                 @Nullable DamageRegion damage, @Nullable RefreshHintSelector hintSelector) {
        long start = System.nanoTime();
        long rasterNanos = 0, acquireNanos = 0, submitNanos = 0;
        int regionCount = 0;
        int width = session.width(), height = session.height();
        var constraints = session.constraints();
        if (!constraints.retainsPixels()) damage = null;
        if (damage != null && damage.isEmpty()) {
            long submitStart = System.nanoTime();
            if (hintSelector != null) {
                session.commitFrame(IntDamageRegion.EMPTY,
                        hintSelector.select(IntDamageRegion.EMPTY, width, height, constraints.pixelLayout()));
            } else {
                session.commitFrame(IntDamageRegion.EMPTY);
            }
            submitNanos = System.nanoTime() - submitStart;
            empty(width, height, Math.max(0L, submitStart - start), submitNanos);
            return true;
        }
        var format = switch (constraints.pixelLayout()) {
            case RGBA8_UNORM -> ScenePixelFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> ScenePixelFormat.BGRA8_UNORM;
            case RGB565 -> ScenePixelFormat.RGB565;
            case RGB565_SWAPPED -> ScenePixelFormat.RGB565_SWAPPED;
            case L8_UNORM -> ScenePixelFormat.L8_UNORM;
            case I1 -> ScenePixelFormat.I1;
            case I2 -> ScenePixelFormat.I2;
            case I4 -> ScenePixelFormat.I4;
        };
        var alpha = !format.hasAlpha() || clear.alpha() == 1f ? SceneAlphaMode.OPAQUE : SceneAlphaMode.PREMULTIPLIED;
        // Every leased pixel must be initialized, even for reduced-precision displays.
        bins.packed = false;
        try {
            prepare(scene, list, clear, factor, width, height, ColorSpace.SRGB, resources, pose, damage,
                    !RegionPartitioner.expandsDamage(width, constraints));
            configureOutputColor(scene, list, ColorSpace.SRGB, format);
            @Nullable var physical = damage == null ? null : physicalDamage();
            // Retain exact damage even if the transport requires padding it to whole bands.
            var regions = RegionPartitioner.partition(bins, width, height, constraints, physical);
            if (starts.length < regions.size()) {
                starts = new int[regions.size()];
                ends = new int[regions.size()];
            }
            bins.assignRegions(regions, starts, ends);
            bins.build(t);
            rasterNanos += System.nanoTime() - start;
            for (int k = 0; k < regions.size(); k++) {
                if (starts[k] >= ends[k]) continue;
                var rect = regions.get(k);
                long acquireStart = System.nanoTime();
                @Nullable var region = session.acquireRegion(rect);
                acquireNanos += System.nanoTime() - acquireStart;
                if (region == null) return false;
                try (region) {
                    long paintStart = System.nanoTime();
                    if (!rect.equals(region.bounds()) || region.pixelLayout() != constraints.pixelLayout()) {
                        throw new IllegalArgumentException("Unexpected region bounds or pixel layout");
                    }
                    var target = CPURenderTarget.of(region.pixels(), rect.width(), rect.height(), region.strideBytes(),
                            format, alpha, ColorSpace.SRGB, constraints.dither());
                    boolean parallel = output.bindRegion(target, rect, width, height, parallel(target, ends[k] - starts[k]));
                    dispatch(starts[k], ends[k], parallel);
                    output.presentRegion(target);
                    rasterNanos += System.nanoTime() - paintStart;
                    long submitStart = System.nanoTime();
                    region.present();
                    submitNanos += System.nanoTime() - submitStart;
                    regionCount++;
                } finally {
                    output.release();
                }
            }
            long commitStart = System.nanoTime();
            if (hintSelector != null) {
                session.commitFrame(physical,
                        hintSelector.select(physical, width, height, constraints.pixelLayout()));
            } else {
                session.commitFrame(physical);
            }
            submitNanos += System.nanoTime() - commitStart;
            completed(damage, physical, acquireNanos, rasterNanos, submitNanos, regionCount);
            return true;
        } finally {
            release();
        }
    }

    /// Configures the byte budget for the opt-in static subtree raster cache (`0` disables caching).
    public void configureRasterCache(long maxBudgetBytes) {
        if (maxBudgetBytes < 0L) {
            throw new IllegalArgumentException("Raster cache budget must be non-negative");
        }
        t.rasterCacheBudgetBytes = maxBudgetBytes;
        if (maxBudgetBytes == 0L) {
            t.rasterCache = null;
        } else if (t.rasterCache != null) {
            t.rasterCache.setBudgetBytes(maxBudgetBytes);
        }
    }

    /// Returns diagnostic statistics for the opt-in static subtree raster cache.
    public RasterCacheStats rasterCacheStats() {
        @Nullable var cache = t.rasterCache;
        if (cache == null) {
            return t.rasterCacheBudgetBytes == 0L
                    ? RasterCacheStats.EMPTY
                    : new RasterCacheStats(0L, 0L, 0L, 0L, 0, 0L, t.rasterCacheBudgetBytes);
        }
        return cache.stats();
    }

    /// Configures physical underlay hole-punch rectangles cleared to `alpha = 0` during composition.
    public void setUnderlayHolePunchRects(java.util.List<IntRect> holePunchRects) {
        t.setUnderlayHolePunchRects(holePunchRects);
    }

    /// Returns whether any underlay hole-punch rectangle is currently configured.
    public boolean hasUnderlayHolePunchRects() {
        return t.holeCount > 0;
    }

    /// Flattens once in full-frame coordinates. Wide bands may need commands outside initial damage.
    private void prepare(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                         int width, int height, ColorSpace colorSpace, SceneRenderResources resources,
                         @Nullable EvaluatedPose pose, @Nullable DamageRegion damage, boolean limit) {
        t.usePose(pose);
        t.resetHoleMatches();
        t.order = clear.alpha() == 1 ? order : SubpixelLayout.NONE;
        if (t.rasterCache != null) {
            t.rasterCache.beginFrame();
        }
        boolean hasText = scene != null ? !scene.fontDependencies().isEmpty()
                : !Objects.requireNonNull(list).fontDependencies().isEmpty();
        boolean bounded = t.begin(width, height, colorSpace, colorPolicy, factor, resources, hasText) && limit;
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
        bins.propagate(t, damage != null);
    }

    /// Materializes disjoint physical tile runs for a partial request.
    private IntDamageRegion physicalDamage() {
        return bins.dirtyCount == 0 ? IntDamageRegion.EMPTY
                : IntDamageRegion.fromTileBitmap(bins.dirtyBits, bins.pitch, bins.rows, t.width, t.height);
    }

    /// Records a retained frame without raster work.
    private void empty(int width, int height, long renderNanos, long submitNanos) {
        lastDamageRegion = IntDamageRegion.EMPTY;
        lastDamageRects = lastDirtyTiles = lastTransferRegions = 0;
        lastTotalTiles = Math.multiplyExact(Math.ceilDiv(width, 32), Math.ceilDiv(height, 32));
        lastAcquireWaitNanos = 0;
        lastRenderNanos = renderNanos;
        lastSubmitNanos = submitNanos;
    }

    /// Publishes counters only for a completed frame.
    private void completed(@Nullable DamageRegion damage, @Nullable IntDamageRegion physical,
                           long acquireNanos, long renderNanos, long submitNanos, int transferRegions) {
        lastDamageRegion = physical;
        lastDamageRects = damage == null ? 1 : damage.size();
        lastDirtyTiles = bins.dirtyCount;
        lastTotalTiles = bins.pitch * bins.rows;
        lastAcquireWaitNanos = acquireNanos;
        lastRenderNanos = renderNanos;
        lastSubmitNanos = submitNanos;
        lastTransferRegions = transferRegions;
    }

    /// Drops borrowed references after the final worker joins.
    private void release() {
        if (t.rasterCache != null) {
            t.rasterCache.endFrame();
        }
        t.usePose(null);
        output.release();
        t.release();
        for (@Nullable var compositor : compositors) {
            if (compositor != null) compositor.release();
        }
    }

    /// A thumbnail can read millions of samples in just a few output tiles.
    private boolean parallel(CPURenderTarget target, int count) {
        return workers.parallelism() > 1 && count >= (t.largeReduction ? 2 : 64) && independent(target);
    }

    /// Dispatches only the current output slice and waits before the lease can be reused.
    private void dispatch(int first, int end, boolean parallel) {
        if (!parallel) {
            paintRange(Objects.requireNonNull(compositors[0]), first, end);
            return;
        }
        int count = end - first;
        boolean small = count < 128 && t.largeReduction;
        next.set(first);
        sliceEnd = end;
        chunk = small ? 1 : 8;
        workers.run(small ? count : Math.ceilDiv(count, 32));
    }

    /// Confined sources require the calling thread, aliased sources require serial visit order.
    private boolean independent(CPURenderTarget target) {
        @Nullable SceneImageView previous = null;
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
        int count = sliceEnd;
        for (int first; (first = next.getAndAdd(chunk)) < count;)
            paintRange(compositor, first, Math.min(first + chunk, count));
    }

    /// Uses a dense walk for full frames and packed work indices for sparse frames.
    private void paintRange(TileCompositor compositor, int first, int end) {
        if (!bins.fullFrame || bins.regionOrder) {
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

    /// Sets output color-resolve flags, keeping plain SDR sRGB scenes on the zero-overhead fast path.
    private void configureOutputColor(@Nullable Scene scene, @Nullable DisplayList list,
                                      ColorSpace targetSpace, ScenePixelFormat targetFormat) {
        int flags = scene != null ? scene.colorFlags() : Objects.requireNonNull(list).colorFlags();
        float peak = scene != null ? scene.peakLuminance() : Objects.requireNonNull(list).peakLuminance();
        boolean wideOrHdrImage = false;
        for (int i = 0; i < t.imageCount; i++) {
            @Nullable SceneImageView image = t.image[i];
            if (image == null) continue;
            if (image.pixelFormat() == ScenePixelFormat.RGBA16_FLOAT
                    || image.colorSpace().isWideGamut() || image.colorSpace().isHDR()) {
                wideOrHdrImage = true;
                if (image.pixelFormat() == ScenePixelFormat.RGBA16_FLOAT || image.colorSpace().isHDR()) {
                    peak = Float.POSITIVE_INFINITY;
                }
                break;
            }
        }
        output.targetHeadroom = targetHeadroom;
        output.contentPeak = peak;
        output.sdrWhiteNits = sdrWhiteNits;
        output.toneMapping = toneMapping;
        output.policy = colorPolicy;
        output.needsColorResolve = targetFormat == ScenePixelFormat.RGBA16_FLOAT
                || (targetSpace != ColorSpace.SRGB && targetSpace != ColorSpace.LINEAR_SRGB)
                || colorPolicy != ColorManagementPolicy.MANAGED
                || flags != 0
                || wideOrHdrImage;
    }

    /// Selects text layout and hinting for future frames.
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        order = layout;
        t.hinting = hinting;
    }

    /// Configures HDR tone mapping, SDR white luminance, and color-management policy for future frames.
    public void configureColor(float targetHeadroom, float sdrWhiteNits,
                               ToneMappingMode toneMapping, ColorManagementPolicy policy) {
        this.targetHeadroom = targetHeadroom;
        this.sdrWhiteNits = sdrWhiteNits;
        this.toneMapping = toneMapping;
        this.colorPolicy = policy;
    }
}
