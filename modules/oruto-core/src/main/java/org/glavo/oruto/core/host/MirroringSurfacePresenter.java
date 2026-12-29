package org.glavo.oruto.core.host;

import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.Surface;
import java.util.function.BooleanSupplier;

/// Fans immutable scenes out to an independently leased, coalescing render worker.
/// The caller owns the native presenter and both surfaces.
@NotNullByDefault
public final class MirroringSurfacePresenter implements SurfacePresenter, AutoCloseable {
    /// Reports whether the selected backend depends on platform dispatch.
    @Override public boolean supportsIndependentPresentation(Surface surface) {
        return primary.supportsIndependentPresentation(surface);
    }

    /// Native owner and corresponding browser target.
    private final Surface source, destination;
    /// Independent rendering state for each consumer.
    private final SurfacePresenter primary, mirror;
    /// Shared device and scene lifetimes.
    private final ResourceLifecycleTracker tracker;
    /// Thread-safe demand check.
    private final BooleanSupplier viewers;
    /// Most recent immutable commit for late joins.
    private volatile @Nullable Scene latest;
    /// Allocated only on the first observed frame.
    private @Nullable FramePump pump;
    /// Prevents late callbacks from restarting rendering.
    private boolean closed;

    /// Attaches a secondary presenter owned by this wrapper.
    public MirroringSurfacePresenter(Surface primarySurface, SurfacePresenter primary, Surface mirrorSurface,
                                      SurfacePresenter mirror, ResourceLifecycleTracker tracker,
                                      BooleanSupplier hasViewers) {
        source = primarySurface;
        this.primary = primary;
        destination = mirrorSurface;
        this.mirror = mirror;
        this.tracker = tracker;
        viewers = hasViewers;
    }

    /// Forwards text rasterization policy to both primary and mirror presenters.
    @Override public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        primary.configureText(layout, hinting);
        mirror.configureText(layout, hinting);
    }

    /// Forwards display color configuration to both primary and mirror presenters.
    @Override public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                                         ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        primary.configureColor(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
        mirror.configureColor(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
    }

    /// Returns native presentation success independently of the mirror.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
        return present(surface, scene, damage == null ? null : DamageRegion.of(damage));
    }

    /// Reports the most recent work of the selected backend.
    @Override public @Nullable PresentationMetrics lastPresentationMetrics() {
        return primary.lastPresentationMetrics();
    }

    /// Preserves disjoint damage through the presentation chain.
    @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion damage) {
        return present(surface, scene, null, damage);
    }

    /// Presents sampled values with the default submission identity.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion damage) {
        return present(surface, scene, pose, damage, scene.commitVersion());
    }

    /// Preserves the submission identity across backend boundaries.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion damage, long presentationId) {
        boolean result = primary.present(surface, scene, pose, damage, presentationId);
        if (surface == source) {
            latest = scene;
            if (viewers.getAsBoolean()) publish(false);
        }
        return result;
    }

    /// Replays a full scene on join, backend transition or recovery from backpressure.
    public void requestMirrorRefresh() { publish(true); }

    /// Serializes joins and renegotiations with native submissions.
    private synchronized void publish(boolean refresh) {
        if (closed) return;
        if (!viewers.getAsBoolean()) {
            if (pump != null) pump.suspendMirror();
            return;
        }
        @Nullable var scene = latest;
        if (scene == null) return;
        if (pump == null) {
            pump = new FramePump(destination, new SurfacePresenter() {
                @Override public boolean present(Surface surface, Scene frame, @Nullable Rect damage) {
                    return present(surface, frame, damage == null ? null : DamageRegion.of(damage));
                }

                /// Delivers sparse mirror updates independently of the primary frame.
                @Override public boolean present(Surface surface, Scene frame, @Nullable DamageRegion damage) {
                    return present(surface, frame, null, damage);
                }

                /// Presents sampled values with the default submission identity.
                @Override public boolean present(Surface surface, Scene frame, @Nullable EvaluatedPose pose,
                                                 @Nullable DamageRegion damage) {
                    return present(surface, frame, pose, damage, frame.commitVersion());
                }

                /// Preserves the submission identity across backend boundaries.
                @Override public boolean present(Surface surface, Scene frame, @Nullable EvaluatedPose pose,
                                                 @Nullable DamageRegion damage, long presentationId) {
                    if (!viewers.getAsBoolean()) return false;
                    try {
                        return mirror.present(surface, frame, pose, damage, presentationId);
                    } catch (RuntimeException failure) {
                        System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Mirror frame failed", failure);
                        return false;
                    }
                }

                @Override public void hibernate() { mirror.hibernate(); }
            }, tracker, RenderExecutor.fromMode(RenderThreadingMode.DEDICATED_RENDER_THREAD), true, System::nanoTime,
                    destination::compositionIntervalNanos, viewers);
        }
        pump.mirror(scene, refresh);
    }

    /// Drains the worker before dropping resource holds.
    private void retire() {
        @Nullable var worker = pump;
        pump = null;
        if (worker == null) return;
        try (worker) {
            worker.hibernate();
        } finally {
            worker.releasePins();
        }
    }

    /// Suspends both renderers until the next native frame.
    @Override public synchronized void hibernate() {
        latest = null;
        try { retire(); }
        finally { primary.hibernate(); }
    }

    /// Releases the secondary presenter and outstanding leases.
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        latest = null;
        try { retire(); }
        finally {
            if (mirror instanceof AutoCloseable resource) {
                try { resource.close(); }
                catch (Exception failure) { throw new IllegalStateException("Mirror cleanup failed", failure); }
            }
        }
    }
}
