package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.host.FallbackSurfacePresenter;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests device lifetime, swapchain presentation and same-frame CPU recovery.
@NotNullByDefault
class GPUDeviceLossAndHibernationTest {
    /// Reclaims all private storage and lazily rebuilds it on the next frame.
    @Test
    void hibernation() {
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d);
             var chain = d.createSwapchain(new MemorySurface(), 512, 512, FramePacingConfig.DEFAULT)) {
            var scene = GPUBatchingTest.complex();
            var resources = GPUBatchingTest.resources();
            for (int i = 0; i < 2; i++) {
                var feedback = renderer.renderToSwapchain(scene, chain, resources, null);
                assertEquals(scene.commitVersion(), feedback.commitVersion());
                assertTrue(d.textures >= 5);
                assertEquals(1, d.buffers);
                renderer.hibernate();
                assertEquals(0, d.textures);
                assertEquals(0, d.buffers);
            }
        }
    }

    /// Unknown buffer age discards partial damage. Delayed submissions survive shutdown until completion.
    @Test
    void asynchronousSwapchain() {
        try (var d = new RecordingGPUDevice(); var chain = new RecordingGPUDevice.Swapchain(d.target(512, 512))) {
            d.autoComplete = false;
            var renderer = new GPURenderer(d);
            var scene = GPUBatchingTest.scene(DisplayList.record(c ->
                    c.fillRect(new Rect(20, 20, 80, 100), Brush.solid(Color.BLACK))));
            renderer.renderToSwapchain(scene, chain, GPURenderResources.EMPTY, new Rect(25, 25, 10, 10));
            assertEquals(512, d.encoder.w);
            renderer.close();
            assertEquals(1, d.buffers);
            d.completed = d.submitted;
            renderer.collectCompleted();
            assertEquals(0, d.buffers);
        }
    }

    /// A stuck queue cannot keep allocations alive after device loss.
    @Test
    void switchesImmediately() {
        var tracker = new ResourceLifecycleTracker();
        var scene = GPUBatchingTest.complex();
        var resources = GPUBatchingTest.resources();
        var surface = new MemorySurface();
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d, tracker)) {
            d.autoComplete = false;
            var target = d.target(512, 512);
            renderer.renderToTexture(scene, target, resources, null);
            renderer.hibernate();
            assertTrue(tracker.pendingReclamationCount() > 0);
            assertTrue(d.textures > 0);
            d.failSubmit = true;
            var presenter = new FallbackSurfacePresenter((s, frame, pose, damage, id) -> {
                renderer.renderToTexture(frame, target, resources, damage == null ? null : damage.bounds());
                return true;
            }, new CPUSurfacePresenter()::present);
            assertTrue(presenter.present(surface, scene, new Rect(0, 0, 10, 10)));
            assertTrue(presenter.isDegraded());
            assertEquals(1, surface.presents);
            assertEquals(-1, surface.pixels.get(ValueLayout.JAVA_BYTE, surface.pixels.byteSize() - 1));
            assertEquals(0, d.buffers);
            assertEquals(0, d.textures);
            assertEquals(0, tracker.activeResourceCount());
            assertEquals(0, d.completed);
            assertTrue(presenter.present(surface, scene, (Rect) null));
            assertEquals(2, surface.presents);
        }
    }

    /// A temporarily unavailable primary also requests a full fallback repaint.
    @Test
    void unavailable() {
        var fallback = new FallbackSurfacePresenter((_, _, _, _, _) -> false, (_, _, _, damage, _) -> damage == null);
        assertTrue(fallback.present(new MemorySurface(), GPUBatchingTest.complex(), Rect.EMPTY));
        assertTrue(fallback.isDegraded());
    }

    /// Retained RGBA target for the real CPU presenter.
    @NotNullByDefault
    private static final class MemorySurface implements Surface, SoftwarePresentCapability, SoftwareFrame {
        /// Physical pixels.
        final MemorySegment pixels = MemorySegment.ofArray(new byte[512 * 512 * 4]);
        /// Completed presentations.
        int presents;

        /// Exposes only software presentation.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == SoftwarePresentCapability.class ? type.cast(this) : null;
        }
        /// Stable identity.
        @Override public long surfaceId() { return 1; }
        /// Stable generation.
        @Override public long surfaceGeneration() { return 1; }
        /// Always drawable.
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        /// Fixed geometry.
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(512, 512), new IntSize(512, 512), 1, Rect.EMPTY);
        }
        /// No frame clock.
        @Override public void setFramePacing(FramePacingConfig config) {}
        /// No event loop.
        @Override public void requestWakeup() {}
        /// Reuses retained storage.
        @Override public SoftwareFrame acquireFrame(int w, int h) { return this; }
        /// RGBA bytes.
        @Override public MemorySegment pixels() { return pixels; }
        /// Width.
        @Override public int width() { return 512; }
        /// Height.
        @Override public int height() { return 512; }
        /// Bytes per row.
        @Override public int strideBytes() { return 2048; }
        /// Red first.
        @Override public boolean bgraOrder() { return false; }
        /// Frame number.
        @Override public long frameId() { return presents + 1; }
        /// Records presentation.
        @Override public void present() { presents++; }
        /// Retained heap storage.
        @Override public void close() {}
    }
}
