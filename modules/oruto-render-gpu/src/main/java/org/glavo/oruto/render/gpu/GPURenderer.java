package org.glavo.oruto.render.gpu;

import org.glavo.oruto.render.gpu.graph.RGTransientPool;
import org.glavo.oruto.render.gpu.graph.RenderGraph;
import org.glavo.oruto.render.gpu.internal.PagedAtlasCache;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.GlyphHintingMode;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.SharedRenderTarget;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-threaded scene submitter. The caller owns the device, swapchains and render targets.
/// A partial repaint requires retained pixels. Targets used with backdrop blur must also be sampleable.
/// The HAL must preserve queue ordering between uploads and submitted reads.
@NotNullByDefault
public final class GPURenderer implements AutoCloseable {
    /// Shared submission device.
    private final GPUDevice device;
    /// Reusable scene workspace.
    private final SceneBatcher batcher;
    /// Shared retirement queue.
    private final ResourceLifecycleTracker tracker;
    /// Whether this renderer owns its image cache.
    private final boolean privateAtlas;
    /// Permanent shutdown flag.
    private boolean closed;

    /// Creates private image and retirement caches.
    public GPURenderer(GPUDevice device) {
        this(device, new ResourceLifecycleTracker());
    }

    /// Creates a private 32 MiB image cache.
    public GPURenderer(GPUDevice device, ResourceLifecycleTracker tracker) {
        this(new PagedAtlasCache(device, tracker, 32L << 20), true);
    }

    /// Shares one cache and its queue across multiple surfaces. The caller owns the cache.
    GPURenderer(PagedAtlasCache atlas) {
        this(atlas, false);
    }

    /// Uses the same device and collector for every allocation.
    private GPURenderer(PagedAtlasCache atlas, boolean privateAtlas) {
        device = atlas.device;
        tracker = atlas.tracker;
        this.privateAtlas = privateAtlas;
        batcher = new SceneBatcher(atlas);
    }

    /// Submits the affected region and flushes the shared texture. Returns the render queue fence.
    public long renderToSharedTarget(Scene scene, SharedRenderTarget target,
                                     GPURenderResources resources, @Nullable Rect logicalDamage) {
        long fence = renderToTexture(scene, target.texture(), resources, logicalDamage);
        target.flushForExport();
        return fence;
    }

    /// Submits the affected region and returns the latest queue fence. Null damage redraws everything.
    public long renderToTexture(Scene scene, GPUTexture target, GPURenderResources resources,
                                @Nullable Rect logicalDamage) {
        return renderToTexture(scene, null, target, resources, logicalDamage);
    }

    /// Draws a borrowed sample into a texture.
    public long renderToTexture(Scene scene, @Nullable EvaluatedPose pose, GPUTexture target,
                                GPURenderResources resources, @Nullable Rect logicalDamage) {
        if (closed) throw new IllegalStateException("Renderer closed");
        try {
            return submit(scene, pose, target, resources, logicalDamage, false);
        } catch (GPUDeviceLostException lost) {
            invalidate(lost);
            throw lost;
        }
    }

    /// Serializes uploads and submission for users of the same atlas.
    private long submit(Scene scene, @Nullable EvaluatedPose pose, GPUTexture target, GPURenderResources resources, @Nullable Rect damage,
                        boolean forceSubmit) {
        if (device.isLost()) throw new GPUDeviceLostException("GPU device lost");
        tracker.signalQueueFence(device.primaryQueue(), device.completedFence());
        tracker.collectReclaimable();
        synchronized (batcher.atlas) {
            batcher.atlas.beginFrame();
            try {
                long fence = batcher.render(scene, pose, target, resources, damage);
                if (forceSubmit && !batcher.lastSubmitted()) {
                    try (var encoder = device.beginFrame()) {
                        encoder.beginRenderPass(target, GPULoadOp.load(),
                                new GPUViewport(0, 0, target.width(), target.height()));
                        encoder.endRenderPass();
                        fence = device.submit(encoder);
                    }
                }
                return fence;
            } finally {
                batcher.atlas.endFrame(batcher.stream.fence);
                batcher.release();
            }
        }
    }

    /// Presents a borrowed backbuffer. A temporarily unavailable swapchain returns null.
    public @Nullable PresentationFeedback renderToSwapchain(Scene scene, GPUSwapchain swapchain,
                                                           GPURenderResources resources, @Nullable Rect logicalDamage) {
        return renderToSwapchain(scene, null, swapchain, resources, logicalDamage);
    }

    /// Presents a sampled scene using its commit version as the default identifier.
    public @Nullable PresentationFeedback renderToSwapchain(Scene scene, @Nullable EvaluatedPose pose,
            GPUSwapchain swapchain, GPURenderResources resources, @Nullable Rect logicalDamage) {
        return renderToSwapchain(scene, pose, swapchain, resources, logicalDamage, scene.commitVersion());
    }

    /// Associates presentation feedback with a submission independently of the device fence.
    public @Nullable PresentationFeedback renderToSwapchain(Scene scene, @Nullable EvaluatedPose pose,
            GPUSwapchain swapchain, GPURenderResources resources, @Nullable Rect logicalDamage, long presentationId) {
        if (closed) throw new IllegalStateException("Renderer closed");
        int prevW = swapchain.width(), prevH = swapchain.height();
        @Nullable Rect effectiveDamage = logicalDamage;
        if (swapchain.retainsPreviousFrame() && effectiveDamage != null && prevW > 0 && prevH > 0) {
            var bounds = new Rect(0, 0, prevW / scene.scaleFactor(), prevH / scene.scaleFactor());
            effectiveDamage = effectiveDamage.intersect(bounds);
            if (effectiveDamage.isEmpty()) return null;
        } else if (prevW <= 0 || prevH <= 0) {
            effectiveDamage = null;
        }
        try {
            @Nullable GPUTexture target = swapchain.acquireNextBackbuffer();
            if (target == null) return null;
            boolean resized = target.width() != prevW || target.height() != prevH;
            submit(scene, pose, target, resources, !resized && swapchain.retainsPreviousFrame() ? effectiveDamage : null, true);
            return swapchain.present(presentationId);
        } catch (GPUDeviceLostException lost) {
            invalidate(lost);
            throw lost;
        }
    }

    /// Preserves the device failure for the fallback presenter even if a release callback fails.
    private void invalidate(GPUDeviceLostException lost) {
        tracker.invalidateDevice(device.deviceGeneration());
        batcher.purge();
        batcher.atlas.purgeAll();
        try {
            tracker.collectReclaimable();
        } catch (RuntimeException failure) {
            if (failure != lost) lost.addSuppressed(failure);
        }
    }

    /// Releases private storage. Outstanding reads defer destruction until their fences complete.
    /// Shared atlas owners should purge their cache after hibernating all its windows.
    public void hibernate() {
        batcher.purge();
        if (privateAtlas) batcher.atlas.purgeAll();
        collectCompleted();
    }

    /// Reaps deferred releases after asynchronous completion, including after close.
    /// Owners of asynchronous devices must call this once the final submission drains.
    public void collectCompleted() {
        if (device.isLost()) tracker.invalidateDevice(device.deviceGeneration());
        else {
            try {
                tracker.signalQueueFence(device.primaryQueue(), device.completedFence());
            } catch (GPUDeviceLostException lost) {
                invalidate(lost);
                throw lost;
            }
        }
        tracker.collectReclaimable();
    }

    /// Retires renderer storage without closing the device.
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            hibernate();
        }
    }

    /// Selects physical text rasterization for subsequent frames. Repaint the entire target after changes.
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        batcher.order = device.capabilities().supportsDualSourceBlending() ? layout : SubpixelLayout.NONE;
        batcher.hinting = hinting;
    }

    /// Configures output color management and HDR tone mapping for subsequent frames.
    public void configureColor(GPUColorConfig config) {
        batcher.colorConfig = java.util.Objects.requireNonNull(config, "config");
    }

    /// Returns the active output color-management configuration.
    public GPUColorConfig colorConfig() {
        return batcher.colorConfig;
    }

    /// Returns the reusable frame {@link RenderGraph} shared by 2D and optional 3D passes.
    public RenderGraph frameRenderGraph() {
        return batcher.frameGraph;
    }

    /// Returns the shared {@link RGTransientPool} backing offscreen layers and render-graph transients.
    public RGTransientPool transientPool() {
        return batcher.pool.transientPool();
    }

    /// Returns the statistics snapshot from the most recently compiled frame render graph.
    public RenderGraphStats lastRenderGraphStats() {
        return batcher.frameGraph.lastStats();
    }
}
