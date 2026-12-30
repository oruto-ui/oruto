package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises both capabilities on the same surface, including unsuccessful transfers.
@NotNullByDefault
final class CPUSurfacePresenterRegionTest implements Surface, SoftwareRegionPresentCapability, SoftwareFrame {
    /// Logical scene with 2x physical scaling.
    private final Scene scene = Scene.of(1, new Size(50, 45), 2, Color.WHITE, new GroupNode(1, List.of()));
    /// Bounded transfer session.
    private final RegionRecorder session = new RegionRecorder(100, 90, SoftwareRegionConstraints.rgba8(4096), false, false);
    /// Legacy frame submissions.
    private int legacy;
    /// Whether to advertise streaming.
    private boolean available = true;
    /// Whether to request streaming.
    private boolean preferred = true;
    /// Simulated frame availability.
    private boolean ready = true;

    /// Verifies exact physical runs and byte accounting across edge tiles.
    @Test void streaming() {
        var presenter = new CPUSurfacePresenter();
        var damage = DamageRegion.of(new Rect(0, 0, 2, 2)).union(new Rect(49, 44, 1, 1));
        assertTrue(presenter.present(this, scene, damage));
        assertTrue(session.closed && session.committed);
        assertEquals(0, legacy);
        assertEquals(IntDamageRegion.of(List.of(new IntRect(0, 0, 32, 32), new IntRect(96, 64, 4, 26))), session.damage);
        var stats = presenter.lastRenderStats();
        assertEquals(2, stats.damageRects());
        assertEquals(2, stats.dirtyTiles());
        assertEquals(12, stats.totalTiles());
        assertEquals((1024 + 4 * 26) * 4, stats.syncedBytes());
        assertTrue(stats.renderNanos() > 0);
        assertEquals(2, stats.transferRegions());
    }

    /// Busy-waits deterministically without depending on OS sleep timer resolution.
    private static void waitNanos(long nanos) {
        long end = System.nanoTime() + nanos;
        while (System.nanoTime() < end) Thread.onSpinWait();
    }

    /// Separates acquireRegion wait, pure CPU rasterization, and region.present/commitFrame latency.
    @Test void threeStageTiming() {
        var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);
        var damage = DamageRegion.of(new Rect(0, 0, 2, 2)).union(new Rect(49, 44, 1, 1));
        var timed = new SoftwareRegionSession() {
            private final RegionRecorder delegate = new RegionRecorder(100, 90, SoftwareRegionConstraints.rgba8(4096), false, false);
            @Override public long frameId() { return delegate.frameId(); }
            @Override public int width() { return delegate.width(); }
            @Override public int height() { return delegate.height(); }
            @Override public SoftwareRegionConstraints constraints() { return delegate.constraints(); }
            @Override public long lastSyncedBytes() { return delegate.lastSyncedBytes(); }
            @Override public @Nullable SoftwareRegion acquireRegion(IntRect rect) {
                waitNanos(3_000_000L);
                var r = delegate.acquireRegion(rect);
                if (r == null) return null;
                return new SoftwareRegion() {
                    @Override public IntRect bounds() { return r.bounds(); }
                    @Override public MemorySegment pixels() { return r.pixels(); }
                    @Override public int strideBytes() { return r.strideBytes(); }
                    @Override public SoftwarePixelLayout pixelLayout() { return r.pixelLayout(); }
                    @Override public void present() {
                        waitNanos(3_000_000L);
                        r.present();
                    }
                    @Override public void close() { r.close(); }
                };
            }
            @Override public void commitFrame(@Nullable IntDamageRegion d) {
                waitNanos(2_000_000L);
                delegate.commitFrame(d);
            }
            @Override public void close() { delegate.close(); }
        };
        Surface surface = new Surface() {
            @Override public <C> @Nullable C queryCapability(Class<C> type) {
                SoftwareRegionPresentCapability cap = (w, h) -> timed;
                return type == SoftwareRegionPresentCapability.class ? type.cast(cap) : null;
            }
            @Override public long surfaceId() { return 2; }
            @Override public long surfaceGeneration() { return 1; }
            @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
            @Override public SurfaceMetrics metrics() {
                return new SurfaceMetrics(scene.viewportSize(), new IntSize(100, 90), 2, Rect.EMPTY);
            }
            @Override public void setFramePacing(FramePacingConfig config) {}
            @Override public void requestWakeup() {}
            @Override public void close() {}
        };
        assertTrue(presenter.present(surface, scene, damage));
        var stats = presenter.lastRenderStats();
        assertEquals(2, stats.transferRegions());
        assertTrue(stats.acquireWaitNanos() >= 5_500_000L, "acquireWaitNanos=" + stats.acquireWaitNanos());
        assertTrue(stats.submitNanos() >= 7_500_000L, "submitNanos=" + stats.submitNanos());
        assertTrue(stats.renderNanos() < 5_000_000L, "renderNanos must exclude waits: " + stats.renderNanos());
    }

    /// A missing or explicitly disabled stream preserves legacy frame leases.
    @Test void legacy() {
        var presenter = new CPUSurfacePresenter();
        preferred = false;
        assertTrue(presenter.present(this, scene, (DamageRegion) null));
        preferred = true;
        available = false;
        assertTrue(presenter.present(this, scene, (DamageRegion) null));
        assertEquals(2, legacy);
        assertTrue(session.acquired.isEmpty());
    }

    /// Temporary unavailability and invalidation never fall through to a different lease.
    @Test void invalidated() {
        var presenter = new CPUSurfacePresenter();
        ready = false;
        assertFalse(presenter.present(this, scene, (DamageRegion) null));
        ready = true;
        session.invalidate = true;
        assertFalse(presenter.present(this, scene, (DamageRegion) null));
        assertEquals(0, legacy);
        assertTrue(session.closed);
        assertFalse(session.committed);
        assertEquals(1, session.acquired.size());
    }

    /// A throwing sink aborts both lease and session without publishing partial statistics.
    @Test void uploadFailure() {
        session.failUpload = true;
        var presenter = new CPUSurfacePresenter();
        assertThrows(IllegalStateException.class, () -> presenter.present(this, scene, (DamageRegion) null));
        assertTrue(session.closed);
        assertFalse(session.committed || session.leased);
        assertEquals(0, presenter.lastRenderStats().syncedBytes());
    }

    /// Selectable capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (available && type == SoftwareRegionPresentCapability.class) return type.cast(this);
        SoftwarePresentCapability frames = (w, h) -> this;
        return type == SoftwarePresentCapability.class ? type.cast(frames) : null;
    }
    /// Checks physical dimensions before granting a frame.
    @Override public @Nullable SoftwareRegionSession beginFrame(int w, int h) {
        assertEquals(width(), w);
        assertEquals(height(), h);
        return ready ? session : null;
    }
    /// Test-controlled preference.
    @Override public boolean prefersRegionPresentation() { return preferred; }
    /// Physical width.
    @Override public int width() { return 100; }
    /// Physical height.
    @Override public int height() { return 90; }
    /// Packed rows.
    @Override public int strideBytes() { return width() * 4; }
    /// Legacy storage.
    @Override public MemorySegment pixels() { return MemorySegment.ofArray(new byte[strideBytes() * height()]); }
    /// Red-first output.
    @Override public boolean bgraOrder() { return false; }
    /// Next legacy frame.
    @Override public long frameId() { return legacy + 1; }
    /// Records one legacy submission.
    @Override public void present() { legacy++; }
    /// Stable surface.
    @Override public long surfaceId() { return 1; }
    /// Single lifetime.
    @Override public long surfaceGeneration() { return 1; }
    /// Always visible.
    @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
    /// Double-density display.
    @Override public SurfaceMetrics metrics() {
        return new SurfaceMetrics(scene.viewportSize(), new IntSize(width(), height()), 2, Rect.EMPTY);
    }
    /// No pacing.
    @Override public void setFramePacing(FramePacingConfig config) {}
    /// No event loop.
    @Override public void requestWakeup() {}
    /// Heap storage needs no release.
    @Override public void close() {}
}
