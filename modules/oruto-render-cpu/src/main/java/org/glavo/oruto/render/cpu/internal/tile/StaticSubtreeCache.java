package org.glavo.oruto.render.cpu.internal.tile;

import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.RasterCacheStats;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Bounded LRU offscreen bitmap cache for opt-in {@link RasterCachePolicy#STATIC_SUBTREE} layers.
@NotNullByDefault
final class StaticSubtreeCache {
    /// Default total LRU memory budget (16 MiB).
    static final long DEFAULT_BUDGET_BYTES = 16L * 1024 * 1024;
    /// Maximum cached entry width or height in device pixels.
    static final int MAX_ENTRY_DIMENSION = 2048;
    /// Maximum single cached entry size in bytes (8 MiB).
    static final long MAX_ENTRY_BYTES = 8L * 1024 * 1024;
    /// Consecutive identical frames required before allocating an offscreen bitmap.
    static final int STABILITY_THRESHOLD = 2;
    /// Frames without observation before an entry is evicted.
    static final int STALE_FRAME_LIMIT = 16;

    /// Immutable placement and bitmap returned on a cache hit or fresh materialization.
    @NotNullByDefault
    record CachedPlacement(SceneImageView image, float dstLocalX, float dstLocalY, float dstLocalW, float dstLocalH) {}

    /// Content- and transform-sensitive key guarding bitmap reuse.
    @NotNullByDefault
    private record CacheKey(
            int scaleBits,
            int subX16,
            int subY16,
            int width,
            int height,
            @Nullable Rect layerBounds,
            GlyphHintingMode hinting,
            @Nullable Object glyphCacheKey,
            Map<ImageResourceId, @Nullable SceneImageView> images
    ) {}

    /// Per-layer tracking slot stored in access-order LRU order.
    @NotNullByDefault
    private static final class Slot {
        /// Retained child reference from the most recent observation.
        @Nullable SceneNode child;
        /// Last inspected eligibility flag when {@link #child} matches.
        boolean eligible;
        /// Cached key corresponding to {@link #bitmap} or pending stability tracking.
        @Nullable CacheKey key;
        /// Materialized premultiplied RGBA8 bitmap, or `null` while awaiting stability or evicted.
        @Nullable SceneImageView bitmap;
        /// Size in bytes of {@link #bitmap}.
        long byteSize;
        /// Consecutive frames with identical child and key.
        int stableFrames;
        /// Frame serial when this slot was last observed.
        long lastSeenFrame;
    }

    /// Access-order LRU table keyed by {@link LayerNode#nodeId()}.
    private final LinkedHashMap<Long, Slot> slots = new LinkedHashMap<>(16, 0.75f, true);
    /// Lazily allocated single-threaded child pipeline used solely for offscreen materialization.
    private @Nullable TilePipeline materializer;
    /// Maximum total retained bitmap bytes.
    private long budgetBytes = DEFAULT_BUDGET_BYTES;
    /// Total bytes occupied by currently materialized bitmaps.
    private long retainedBytes;
    /// Monotonic frame counter incremented once per top-level render.
    private long frameSerial;
    /// Cache hit counter.
    private long hits;
    /// Cache miss counter.
    private long misses;
    /// Materialization counter.
    private long materializations;
    /// Eviction counter (LRU budget or stale sweep).
    private long evictions;

    /// Configures the maximum byte budget (`0` disables caching and clears existing entries).
    void setBudgetBytes(long budgetBytes) {
        if (budgetBytes < 0L) {
            throw new IllegalArgumentException("Raster cache budget must be non-negative");
        }
        this.budgetBytes = budgetBytes;
        if (budgetBytes == 0L) {
            clear();
        } else {
            evictToBudget(0L);
        }
    }

    /// Current configured byte budget.
    long budgetBytes() {
        return budgetBytes;
    }

    /// Advances the frame serial before scene traversal.
    void beginFrame() {
        frameSerial++;
    }

    /// Sweeps stale entries not observed for {@link #STALE_FRAME_LIMIT} frames.
    void endFrame() {
        if (slots.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Long, Slot>> it = slots.entrySet().iterator();
        while (it.hasNext()) {
            Slot slot = it.next().getValue();
            if (frameSerial - slot.lastSeenFrame > STALE_FRAME_LIMIT) {
                releaseBitmap(slot);
                it.remove();
            }
        }
    }

    /// Releases all retained bitmaps, tracking slots, and the lazy materializer pipeline.
    void clear() {
        slots.clear();
        materializer = null;
        retainedBytes = 0L;
        hits = 0L;
        misses = 0L;
        materializations = 0L;
        evictions = 0L;
    }

    /// Returns a snapshot of current cache diagnostics.
    RasterCacheStats stats() {
        int liveEntries = 0;
        for (Slot slot : slots.values()) {
            if (slot.bitmap != null) {
                liveEntries++;
            }
        }
        return new RasterCacheStats(hits, misses, materializations, evictions, liveEntries, retainedBytes, budgetBytes);
    }

    /// Resolves a cached or newly materialized bitmap for {@code node}, or returns `null` to render live vectors.
    @Nullable CachedPlacement tryResolve(
            LayerNode node,
            @Nullable EvaluatedPose pose,
            double m00, double m01, double tx, double m10, double m11, double ty,
            int workL, int workT, int workR, int workB,
            ColorSpace targetColorSpace,
            ColorManagementPolicy colorPolicy,
            GlyphHintingMode hinting,
            SceneRenderResources resources,
            boolean planning
    ) {
        if (planning || budgetBytes <= 0L) {
            return null;
        }
        var spec = node.spec();
        if (spec.cachePolicy() != RasterCachePolicy.STATIC_SUBTREE
                || spec.blendMode() != BlendMode.SRC_OVER
                || spec.backdropBlurRadius() > 0f) {
            return null;
        }
        if (targetColorSpace != ColorSpace.SRGB || colorPolicy != ColorManagementPolicy.MANAGED) {
            return null;
        }
        // Reject rotation, skew, reflection, and non-uniform scaling to keep vectors crisp.
        if (m01 != 0.0 || m10 != 0.0 || m00 <= 0.0 || m11 <= 0.0
                || Math.abs(m00 - m11) > 1e-4 * Math.max(m00, m11)) {
            invalidate(node.nodeId());
            return null;
        }
        double physScale = m00;
        Rect localBounds = node.localBounds(pose);
        if (localBounds.isEmpty() || !Float.isFinite(localBounds.x()) || !Float.isFinite(localBounds.y())
                || !Float.isFinite(localBounds.width()) || !Float.isFinite(localBounds.height())) {
            return null;
        }
        double px0 = physScale * localBounds.x() + tx;
        double py0 = physScale * localBounds.y() + ty;
        double px1 = physScale * localBounds.maxX() + tx;
        double py1 = physScale * localBounds.maxY() + ty;
        int devL = (int) Math.floor(px0);
        int devT = (int) Math.floor(py0);
        int devR = (int) Math.ceil(px1);
        int devB = (int) Math.ceil(py1);
        if (devR <= workL || devL >= workR || devB <= workT || devT >= workB) {
            return null;
        }
        int pixW = devR - devL;
        int pixH = devB - devT;
        if (pixW <= 0 || pixH <= 0 || pixW > MAX_ENTRY_DIMENSION || pixH > MAX_ENTRY_DIMENSION) {
            invalidate(node.nodeId());
            return null;
        }
        long entryBytes = (long) pixW * pixH * 4L;
        if (entryBytes > Math.min(MAX_ENTRY_BYTES, budgetBytes)) {
            invalidate(node.nodeId());
            return null;
        }

        Slot slot = slots.computeIfAbsent(node.nodeId(), ignored -> new Slot());
        SceneNode child = node.child();
        var images = new HashMap<ImageResourceId, @Nullable SceneImageView>();
        boolean contentChanged = slot.child != child;
        if (contentChanged) {
            boolean eligible = inspectSubtree(child, resources, images);
            if (!eligible) {
                releaseBitmap(slot);
                slot.child = child;
                slot.eligible = false;
                slot.key = null;
                slot.stableFrames = 0;
                slot.lastSeenFrame = frameSerial;
                return null;
            }
            slot.eligible = true;
        } else {
            if (!slot.eligible) {
                slot.lastSeenFrame = frameSerial;
                return null;
            }
            if (!inspectSubtree(child, resources, images)) {
                releaseBitmap(slot);
                slot.eligible = false;
                slot.key = null;
                slot.stableFrames = 0;
                slot.lastSeenFrame = frameSerial;
                return null;
            }
        }

        int subX16 = Math.round((float) ((px0 - devL) * 16.0));
        int subY16 = Math.round((float) ((py0 - devT) * 16.0));
        var key = new CacheKey(
                Float.floatToIntBits((float) physScale),
                subX16,
                subY16,
                pixW,
                pixH,
                spec.bounds(),
                hinting,
                resources.glyphs().glyphCacheKey(),
                images
        );

        boolean sameContent = slot.child == child || (slot.child != null && slot.child.equals(child));
        if (sameContent && key.equals(slot.key)) {
            if (slot.lastSeenFrame != frameSerial) {
                if (slot.stableFrames < Integer.MAX_VALUE) {
                    slot.stableFrames++;
                }
                slot.lastSeenFrame = frameSerial;
            }
            if (slot.bitmap != null) {
                hits++;
                return placement(slot.bitmap, devL, devT, pixW, pixH, tx, ty, physScale);
            }
            if (slot.stableFrames < STABILITY_THRESHOLD) {
                misses++;
                return null;
            }
            // Materialize the static subtree into a managed premultiplied RGBA8 bitmap.
            @Nullable SceneImageView view = materialize(node, localBounds, px0, py0, devL, devT,
                    pixW, pixH, (float) physScale, hinting, resources);
            if (view == null) {
                misses++;
                return null;
            }
            evictToBudget(entryBytes);
            slot.bitmap = view;
            slot.byteSize = entryBytes;
            retainedBytes += entryBytes;
            materializations++;
            return placement(view, devL, devT, pixW, pixH, tx, ty, physScale);
        }

        releaseBitmap(slot);
        slot.child = child;
        slot.key = key;
        slot.stableFrames = 1;
        slot.lastSeenFrame = frameSerial;
        misses++;
        return null;
    }

    /// Computes local destination placement so the cached pixels map onto the exact device grid.
    private static CachedPlacement placement(SceneImageView image, int devL, int devT,
                                             int pixW, int pixH, double tx, double ty, double physScale) {
        return new CachedPlacement(
                image,
                (float) ((devL - tx) / physScale),
                (float) ((devT - ty) / physScale),
                (float) (pixW / physScale),
                (float) (pixH / physScale)
        );
    }

    /// Releases any cached bitmap belonging to {@code nodeId} when it becomes ineligible.
    private void invalidate(long nodeId) {
        @Nullable Slot slot = slots.get(nodeId);
        if (slot != null) {
            releaseBitmap(slot);
            slot.stableFrames = 0;
            slot.key = null;
            slot.lastSeenFrame = frameSerial;
        }
    }

    /// Drops the bitmap attached to {@code slot} and updates retained byte accounting.
    private void releaseBitmap(Slot slot) {
        if (slot.bitmap != null) {
            slot.bitmap = null;
            retainedBytes -= slot.byteSize;
            slot.byteSize = 0L;
            evictions++;
        }
    }

    /// Evicts oldest materialized entries until {@code retainedBytes + neededBytes <= budgetBytes}.
    private void evictToBudget(long neededBytes) {
        if (retainedBytes + neededBytes <= budgetBytes) {
            return;
        }
        for (Slot slot : slots.values()) {
            if (slot.bitmap != null) {
                releaseBitmap(slot);
                if (retainedBytes + neededBytes <= budgetBytes) {
                    return;
                }
            }
        }
    }

    /// Renders a static subtree into a managed premultiplied RGBA8 sRGB bitmap with grayscale text AA.
    private @Nullable SceneImageView materialize(LayerNode node, Rect localBounds,
                                                 double px0, double py0, int devL, int devT,
                                                 int pixW, int pixH, float physScale,
                                                 GlyphHintingMode hinting, SceneRenderResources resources) {
        TilePipeline childPipeline = materializer;
        if (childPipeline == null) {
            childPipeline = new TilePipeline(1);
            childPipeline.configureRasterCache(0L);
            materializer = childPipeline;
        }
        childPipeline.configureText(SubpixelLayout.NONE, hinting);
        childPipeline.configureColor(1f, Color.REFERENCE_SDR_WHITE_NITS,
                org.glavo.oruto.base.color.ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED);

        SceneNode content = node.child();
        @Nullable Rect layerBounds = node.spec().bounds();
        if (layerBounds != null) {
            content = new ClipNode(Long.MIN_VALUE + 1, new RectClip(layerBounds), content);
        }
        float offsetX = (float) ((px0 - devL) / physScale - localBounds.x());
        float offsetY = (float) ((py0 - devT) / physScale - localBounds.y());
        SceneNode shifted = new TransformNode(Long.MIN_VALUE, Affine.translate(offsetX, offsetY), content);
        var scene = org.glavo.oruto.scene.tree.Scene.of(
                0L,
                new org.glavo.oruto.base.geometry.Size(pixW / physScale, pixH / physScale),
                physScale,
                Color.TRANSPARENT,
                shifted
        );
        byte[] buffer = new byte[pixW * pixH * 4];
        var target = CPURenderTarget.of(MemorySegment.ofArray(buffer), pixW, pixH, pixW * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB, false);
        childPipeline.render(scene, null, Color.TRANSPARENT, physScale, target, resources, (DamageRegion) null);
        return new SceneImageView(MemorySegment.ofArray(buffer), pixW, pixH, pixW * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
    }

    /// Recursively verifies that a subtree contains only cache-safe, static SDR primitives.
    private static boolean inspectSubtree(SceneNode node, SceneRenderResources resources,
                                          Map<ImageResourceId, @Nullable SceneImageView> images) {
        return switch (node) {
            case GroupNode group -> {
                var children = group.children();
                for (int i = 0; i < children.size(); i++) {
                    if (!inspectSubtree(children.get(i), resources, images)) {
                        yield false;
                    }
                }
                yield true;
            }
            case TransformNode transform -> transform.compositionSlot() == 0
                    && inspectSubtree(transform.child(), resources, images);
            case ClipNode clip -> clip.compositionSlot() == 0
                    && inspectSubtree(clip.child(), resources, images);
            case ScrollNode scroll -> inspectSubtree(scroll.child(), resources, images);
            case LayerNode layer -> layer.compositionSlot() == 0
                    && layer.spec().backdropBlurRadius() <= 0f
                    && inspectSubtree(layer.child(), resources, images);
            case DisplayListNode leaf -> {
                var dl = leaf.displayList();
                if (dl.hasExternalSurfaces()
                        || dl.hasUnboundedWrites()
                        || dl.hasUnboundedLens()
                        || !dl.lensArea().isEmpty()
                        || dl.colorFlags() != 0
                        || (!dl.fontDependencies().isEmpty() && resources.colors().mayDrawOutsideRun())) {
                    yield false;
                }
                for (ImageResourceId id : dl.imageDependencies()) {
                    images.putIfAbsent(id, resources.images().resolve(id));
                }
                yield true;
            }
        };
    }
}
