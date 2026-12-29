package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies submitted physical damage independently of CPU internals.
@NotNullByDefault
final class CpuSurfacePresenterDamageTest implements Surface, SoftwareFrame {
    /// Retained pixels with non-tile-aligned edges.
    private final MemorySegment pixels = MemorySegment.ofArray(new byte[100 * 90 * 4]);
    /// Most recently submitted region.
    private @Nullable IntRect damage;
    /// Number of submitted leases.
    private int count;

    /// Single-threaded presentation can resume with partial damage after releasing scratch storage.
    @Test void explicitParallelism() {
        assertThrows(IllegalArgumentException.class, () -> new CpuSurfacePresenter(SceneRenderResources.EMPTY, 0));
        var presenter = new CpuSurfacePresenter(SceneRenderResources.EMPTY, 1);
        var group = new GroupNode(1, List.of());
        var size = metrics().logicalSize();
        assertTrue(presenter.present(this, Scene.of(1, size, 2, Color.WHITE, group), (Rect) null));
        assertEquals(-1, pixels.get(ValueLayout.JAVA_BYTE, 0));
        presenter.hibernate();
        assertTrue(presenter.present(this, Scene.of(2, size, 2, Color.BLACK, group), new Rect(0, 0, 1, 1)));
        assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 0));
        assertEquals(-1, pixels.get(ValueLayout.JAVA_BYTE, pixels.byteSize() - 4));
        assertEquals(new IntRect(0, 0, 32, 32), damage);
        assertEquals(2, count);
    }

    /// Empty damage must reset previous bounds and backdrop reads must expand the submission.
    @Test void physicalBounds() {
        var presenter = new CpuSurfacePresenter();
        var group = new GroupNode(1, List.of());
        var scene = Scene.of(1, metrics().logicalSize(), 2, Color.WHITE, group);
        assertTrue(presenter.present(this, scene, (Rect) null));
        assertNull(damage);
        var small = new Rect(16, 16, 1, 1);
        presenter.present(this, scene, small);
        assertEquals(new IntRect(32, 32, 32, 32), damage);
        presenter.present(this, scene, Rect.EMPTY);
        assertSame(IntRect.EMPTY, damage);
        presenter.present(this, scene, new Rect(48, 40, 9, 9));
        assertEquals(new IntRect(96, 64, 4, 26), damage);
        // Damage just outside the viewport can still touch its last physical tile.
        presenter.present(this, scene, new Rect(51, 0, 1, 1));
        assertEquals(new IntRect(96, 0, 4, 32), damage);
        presenter.present(this, scene, new Rect(80, 0, 1, 1));
        assertSame(IntRect.EMPTY, damage);
        var layer = new LayerNode(2, new LayerSpec(1, BlendMode.SRC_OVER, null, 2), group);
        presenter.present(this, Scene.of(2, metrics().logicalSize(), 2, Color.WHITE, layer), small);
        assertEquals(new IntRect(0, 0, 64, 64), damage);
        assertEquals(7, count);

        // Zero-sized scenes must return false without acquiring a frame.
        assertFalse(presenter.present(this, Scene.of(3, new Size(0, 45), 2, Color.WHITE, group), (Rect) null));
        assertFalse(presenter.present(this, Scene.of(4, new Size(50, 0), 2, Color.WHITE, group), (Rect) null));
        assertEquals(7, count);
    }

    /// Full-frame path separates acquireFrame wait, pure CPU rasterization, and presentExact latency.
    @Test void fullFrameThreeStageTiming() {
        var presenter = new CpuSurfacePresenter(SceneRenderResources.EMPTY, 1);
        var group = new GroupNode(1, List.of());
        var scene = Scene.of(1, metrics().logicalSize(), 2, Color.WHITE, group);
        Surface delayed = new Surface() {
            private final SoftwareFrame frame = new SoftwareFrame() {
                @Override public int width() { return 100; }
                @Override public int height() { return 90; }
                @Override public int strideBytes() { return 400; }
                @Override public MemorySegment pixels() { return pixels; }
                @Override public boolean bgraOrder() { return false; }
                @Override public long frameId() { return 1; }
                @Override public void present() {}
                @Override public void presentExact(@Nullable IntDamageRegion exact) {
                    long end = System.nanoTime() + 4_000_000L;
                    while (System.nanoTime() < end) Thread.onSpinWait();
                }
                @Override public void close() {}
            };
            @Override public <C> @Nullable C queryCapability(Class<C> type) {
                SoftwarePresentCapability cap = (w, h) -> {
                    long end = System.nanoTime() + 4_000_000L;
                    while (System.nanoTime() < end) Thread.onSpinWait();
                    return frame;
                };
                return type == SoftwarePresentCapability.class ? type.cast(cap) : null;
            }
            @Override public long surfaceId() { return 1; }
            @Override public long surfaceGeneration() { return 1; }
            @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
            @Override public SurfaceMetrics metrics() {
                return new SurfaceMetrics(new Size(50, 45), new IntSize(100, 90), 2, Rect.EMPTY);
            }
            @Override public void setFramePacing(FramePacingConfig config) {}
            @Override public void requestWakeup() {}
            @Override public void close() {}
        };
        assertTrue(presenter.present(delayed, scene, (DamageRegion) null));
        var stats = presenter.lastRenderStats();
        assertEquals(1, stats.transferRegions());
        assertTrue(stats.acquireWaitNanos() >= 3_500_000L, "acquireWaitNanos=" + stats.acquireWaitNanos());
        assertTrue(stats.submitNanos() >= 3_500_000L, "submitNanos=" + stats.submitNanos());
        assertTrue(stats.renderNanos() < 4_000_000L, "renderNanos must exclude waits: " + stats.renderNanos());
    }

    /// Exposes a single retained lease.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        SoftwarePresentCapability capability = (w, h) -> {
            assertTrue(w > 0 && h > 0, "acquireFrame must not be called for empty dimensions");
            return this;
        };
        return type == SoftwarePresentCapability.class ? type.cast(capability) : null;
    }

    /// Captures the submitted rectangle.
    @Override public void present(@Nullable IntRect physicalDamage) { damage = physicalDamage; count++; }
    /// The presenter must use the damage-aware overload.
    @Override public void present() { fail(); }
    /// Fixed logical size at 2x.
    @Override public SurfaceMetrics metrics() {
        return new SurfaceMetrics(new Size(50, 45), new IntSize(width(), height()), 2, Rect.EMPTY);
    }
    /// Physical extent.
    @Override public int width() { return 100; }
    /// Physical extent.
    @Override public int height() { return 90; }
    /// Packed rows.
    @Override public int strideBytes() { return width() * 4; }
    /// Writable storage.
    @Override public MemorySegment pixels() { return pixels; }
    /// RGBA.
    @Override public boolean bgraOrder() { return false; }
    /// Next submission.
    @Override public long frameId() { return count + 1; }
    /// Stable test surface.
    @Override public long surfaceId() { return 1; }
    /// Single lifetime.
    @Override public long surfaceGeneration() { return 1; }
    /// Always available.
    @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
    /// Synchronous submissions.
    @Override public void setFramePacing(FramePacingConfig config) {}
    /// No loop.
    @Override public void requestWakeup() {}
    /// Heap-owned pixels need no release.
    @Override public void close() {}
}
